package com.clinicpilot.prescription;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.appointment.AppointmentRepository;
import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.InvalidFieldsException;
import com.clinicpilot.common.InvalidFieldsException.FieldProblem;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.config.ClockConfig;
import com.clinicpilot.notification.ReminderPlanner;
import com.clinicpilot.patient.Patient;
import com.clinicpilot.recall.RecallDtos.FollowUpDetails;
import com.clinicpilot.recall.RecallService;
import com.clinicpilot.prescription.PrescriptionDtos.DoctorRef;
import com.clinicpilot.prescription.PrescriptionDtos.ItemRequest;
import com.clinicpilot.prescription.PrescriptionDtos.ItemResponse;
import com.clinicpilot.prescription.PrescriptionDtos.PatientRef;
import com.clinicpilot.prescription.PrescriptionDtos.PrescriptionResponse;
import com.clinicpilot.prescription.PrescriptionDtos.PrescriptionSummary;
import com.clinicpilot.prescription.PrescriptionDtos.SaveRequest;
import com.clinicpilot.prescription.PrescriptionDtos.VisitPrescription;
import com.clinicpilot.prescription.PrescriptionDtos.Vitals;
import com.clinicpilot.prescription.pdf.PrescriptionDocument;
import com.clinicpilot.prescription.pdf.PrescriptionPdf;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;
import com.clinicpilot.staff.StaffUser;
import com.clinicpilot.treatmentcheck.TreatmentCheckPlanner;

/**
 * Prescriptions: drafted and signed by the doctor of the visit, read by the
 * clinic. Every piece of content is what the doctor typed; nothing here
 * suggests, completes or looks up a medicine. Each change is written to the
 * audit log in the same transaction.
 */
@Service
public class PrescriptionService {

    public static final String PRESCRIPTION_EXISTS = "PRESCRIPTION_EXISTS";
    public static final String VISIT_NOT_READY = "VISIT_NOT_READY";
    public static final String ALREADY_SIGNED = "ALREADY_SIGNED";
    public static final String STALE = "STALE";

    private static final int MAX_FOLLOW_UP_DAYS = 365;

    private final PrescriptionRepository prescriptions;
    private final AppointmentRepository appointments;
    private final AuditLogger audit;
    private final ReminderPlanner reminders;
    private final RecallService recalls;
    private final TreatmentCheckPlanner treatmentChecks;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public PrescriptionService(PrescriptionRepository prescriptions, AppointmentRepository appointments,
                               AuditLogger audit, ReminderPlanner reminders, RecallService recalls,
                               TreatmentCheckPlanner treatmentChecks, JdbcTemplate jdbc, Clock clock) {
        this.prescriptions = prescriptions;
        this.appointments = appointments;
        this.audit = audit;
        this.reminders = reminders;
        this.recalls = recalls;
        this.treatmentChecks = treatmentChecks;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // -- reading -------------------------------------------------------------

    @Transactional(readOnly = true)
    public PrescriptionResponse get(UUID id, CurrentUser user) {
        return toResponse(viewable(id, user), user);
    }

    /** The prescription of a visit if there is one the caller may see, and whether they may start one. */
    @Transactional(readOnly = true)
    public VisitPrescription forVisit(UUID appointmentId, CurrentUser user) {
        Appointment appointment = appointments.findWithDetails(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
        Prescription existing = prescriptions.findByAppointment(appointmentId).orElse(null);
        if (existing != null) {
            if (PrescriptionRules.canView(user, existing.getStatus())) {
                return new VisitPrescription(appointmentId, toResponse(existing, user), false, null);
            }
            return new VisitPrescription(appointmentId, null, false,
                    "The doctor has not signed the prescription for this visit yet.");
        }
        String reason = null;
        if (!user.isDoctor()) {
            reason = "Only a doctor can write a prescription.";
        } else if (!PrescriptionRules.canCreate(user, appointment.getDoctor().getId())) {
            reason = "Only " + appointment.getDoctor().getFullName() + " can write the prescription for this visit.";
        } else if (!PrescriptionRules.visitAllowsPrescription(appointment.getStatus())) {
            reason = "A prescription can be written once the patient has been checked in.";
        }
        return new VisitPrescription(appointmentId, null, reason == null, reason);
    }

    /** A patient's prescriptions, newest first. Drafts are listed for doctors only. */
    @Transactional(readOnly = true)
    public List<PrescriptionSummary> history(UUID patientId, CurrentUser user) {
        List<Prescription> visible = prescriptions.findHistory(patientId).stream()
                .filter(p -> PrescriptionRules.canView(user, p.getStatus()))
                .toList();
        Map<UUID, Appointment> visits = appointments
                .findAllById(visible.stream().map(Prescription::getAppointmentId).toList()).stream()
                .collect(Collectors.toMap(Appointment::getId, Function.identity()));
        return visible.stream()
                .map(p -> new PrescriptionSummary(p.getId(), p.getStatus(), p.getAppointmentId(),
                        visitDate(visits.get(p.getAppointmentId())), p.getDoctor().getFullName(), p.getDiagnosis(),
                        p.getItems().size(), p.getFinalizedAt()))
                .toList();
    }

    // -- writing -------------------------------------------------------------

    /** Starts an empty draft for a visit. Only the doctor of that appointment may. */
    @Transactional
    public PrescriptionResponse create(UUID appointmentId, CurrentUser user) {
        // Locking the visit makes two "start prescription" clicks run one after the other.
        Appointment appointment = appointments.findForUpdate(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
        if (!PrescriptionRules.canCreate(user, appointment.getDoctor().getId())) {
            throw new AccessDeniedException("Only the doctor of this appointment can write its prescription");
        }
        if (!PrescriptionRules.visitAllowsPrescription(appointment.getStatus())) {
            throw new ConflictException(VISIT_NOT_READY,
                    "A prescription can be written once the patient has been checked in.");
        }
        if (prescriptions.findByAppointment(appointmentId).isPresent()) {
            throw new ConflictException(PRESCRIPTION_EXISTS, "This visit already has a prescription.");
        }
        Prescription prescription = prescriptions.saveAndFlush(
                new Prescription(appointment.getId(), appointment.getPatient(), appointment.getDoctor()));
        audit.record(user.userId(), "PRESCRIPTION_CREATED", "PRESCRIPTION", prescription.getId(), null,
                Map.of("appointmentId", appointmentId.toString(), "status", "DRAFT"));

        // Starting to write is starting the consultation: nobody has to press "Start" first.
        if (appointment.getStatus() == AppointmentStatus.CHECKED_IN) {
            appointment.startConsultation(clock.instant());
            appointments.saveAndFlush(appointment);
            audit.record(user.userId(), "APPOINTMENT_STARTED", "APPOINTMENT", appointment.getId(),
                    Map.of("status", AppointmentStatus.CHECKED_IN.name()),
                    Map.of("status", AppointmentStatus.IN_CONSULTATION.name(), "automatic", "PRESCRIPTION_STARTED"));
        }
        return toResponse(prescription, user);
    }

    /** Saves the whole content of a draft. May be incomplete; completeness is checked at signing. */
    @Transactional
    public PrescriptionResponse save(UUID id, SaveRequest request, CurrentUser user) {
        Prescription prescription = editable(id, request.version(), user);
        Appointment visit = visitOf(prescription);
        requireValidFollowUp(request.followUpDate(), visit);

        Map<String, Object> before = snapshot(prescription);
        prescription.replaceContent(toMap(request.vitals()), clean(request.complaints()), clean(request.diagnosis()),
                clean(request.advice()), request.followUpDate(),
                request.items().stream().map(PrescriptionService::toLine).toList());
        prescription.setFollowUpDetails(clean(request.followUpInstructions()), request.followUpReminderDays());
        prescriptions.saveAndFlush(prescription);
        Map<String, Object> after = snapshot(prescription);

        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, Object> newValues = new LinkedHashMap<>();
        after.forEach((field, value) -> {
            if (!Objects.equals(before.get(field), value)) {
                oldValues.put(field, before.get(field));
                newValues.put(field, value);
            }
        });
        if (!newValues.isEmpty()) {
            audit.record(user.userId(), "PRESCRIPTION_UPDATED", "PRESCRIPTION", prescription.getId(), oldValues,
                    newValues);
        }
        return toResponse(prescription, user);
    }

    /**
     * Signs the draft as it was last saved, after which it can never change.
     * Refused, listing what is missing, if it is not complete.
     */
    @Transactional
    public PrescriptionResponse sign(UUID id, long version, CurrentUser user) {
        Prescription prescription = editable(id, version, user);
        List<PrescriptionItem.Line> lines = prescription.getItems().stream().map(PrescriptionItem::toLine).toList();
        List<PrescriptionRules.Problem> missing = PrescriptionRules.missingForSigning(
                prescription.getDiagnosis(), lines, prescription.getDoctor().getRegistrationNo());
        if (!missing.isEmpty()) {
            throw new InvalidFieldsException("The prescription is not complete enough to sign",
                    missing.stream().map(p -> new FieldProblem(p.field(), p.message())).toList());
        }
        // Locked, because signing may also complete the visit.
        Appointment visit = appointments.findForUpdate(prescription.getAppointmentId())
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
        requireValidFollowUp(prescription.getFollowUpDate(), visit);

        prescription.sign(clock.instant());
        prescriptions.saveAndFlush(prescription);
        audit.record(user.userId(), "PRESCRIPTION_SIGNED", "PRESCRIPTION", prescription.getId(),
                Map.of("status", "DRAFT"), snapshotWithStatus(prescription));

        // A signed prescription ends the consultation: nobody has to press
        // "Complete" as well. A visit already completed by hand is left as it is.
        AppointmentStatus before = visit.getStatus();
        if (before == AppointmentStatus.CHECKED_IN || before == AppointmentStatus.IN_CONSULTATION) {
            visit.complete(clock.instant(), prescription.getFollowUpDate());
            appointments.saveAndFlush(visit);
            audit.record(user.userId(), "APPOINTMENT_COMPLETED", "APPOINTMENT", visit.getId(),
                    Map.of("status", before.name()),
                    Map.of("status", AppointmentStatus.COMPLETED.name(), "automatic", "PRESCRIPTION_SIGNED"));
            // The patient came back: recalls from earlier visits are completed.
            recalls.patientChanged(visit.getPatient().getId());
        }

        if (prescription.getFollowUpDate() != null) {
            // The follow-up becomes the visit's patient recall. If the visit
            // was completed by hand with a follow-up, that recall is updated.
            // This also plans the WhatsApp reminder, if the patient has
            // agreed to messages.
            recalls.consultationCompleted(visit, new FollowUpDetails(prescription.getFollowUpDate(),
                    prescription.getFollowUpInstructions(), prescription.getFollowUpReminderDays()), user);
        }
        // If the clinic uses it: ask how they feel once a short course ends.
        treatmentChecks.prescriptionSigned(visit, LocalDate.now(clock),
                prescription.getItems().stream().map(item -> item.toLine().duration()).toList(),
                prescription.getFollowUpDate());
        return toResponse(prescription, user);
    }

    /** Throws a draft away. A signed prescription cannot be discarded. */
    @Transactional
    public void discard(UUID id, CurrentUser user) {
        Prescription prescription = editable(id, null, user);
        Map<String, Object> last = snapshot(prescription);
        prescriptions.delete(prescription);
        prescriptions.flush();
        audit.record(user.userId(), "PRESCRIPTION_DISCARDED", "PRESCRIPTION", id, last, null);
    }

    // -- PDF -----------------------------------------------------------------

    /** The prescription as an A4 PDF. A draft comes out marked as not valid. */
    @Transactional(readOnly = true)
    public PdfFile pdf(UUID id, CurrentUser user) {
        Prescription prescription = viewable(id, user);
        Patient patient = prescription.getPatient();
        StaffUser doctor = prescription.getDoctor();
        Appointment visit = visitOf(prescription);

        Map<String, String> vitals = new LinkedHashMap<>();
        Map<String, String> stored = prescription.getVitals();
        vitals.put("BP", stored.get("bloodPressure"));
        vitals.put("Pulse", stored.get("pulse"));
        vitals.put("Temperature", stored.get("temperature"));
        vitals.put("Weight", stored.get("weight"));

        PrescriptionDocument document = new PrescriptionDocument(
                clinicLetterhead(),
                new PrescriptionDocument.Doctor(doctor.getFullName(), doctor.getQualification(),
                        doctor.getSpecialization(), doctor.getRegistrationNo()),
                new PrescriptionDocument.PatientInfo(patient.getFullName(), patient.getPatientCode(), age(patient),
                        patient.isDobEstimated(), genderLabel(patient), patient.getPhone()),
                visitDate(visit),
                prescription.isDraft(),
                prescription.getFinalizedAt(),
                vitals,
                prescription.getComplaints(),
                prescription.getDiagnosis(),
                prescription.getAdvice(),
                prescription.getFollowUpDate(),
                prescription.getItems().stream()
                        .map(item -> new PrescriptionDocument.Item(item.getMedicineName(), item.getDosage(),
                                item.getFrequency(), item.getDuration(), item.getInstructions()))
                        .toList());
        String name = "prescription-" + patient.getPatientCode() + "-" + visitDate(visit)
                + (prescription.isDraft() ? "-draft" : "") + ".pdf";
        return new PdfFile(name, PrescriptionPdf.render(document, ClockConfig.CLINIC_ZONE));
    }

    public record PdfFile(String filename, byte[] content) {
    }

    private PrescriptionDocument.Clinic clinicLetterhead() {
        return jdbc.queryForObject("""
                select name, letterhead_tagline, address_line1, address_line2, city, state, pincode, phone, email,
                       prescription_footer
                from clinics where id = ?
                """, (rs, n) -> new PrescriptionDocument.Clinic(rs.getString("name"),
                rs.getString("letterhead_tagline"), rs.getString("address_line1"), rs.getString("address_line2"),
                rs.getString("city"), rs.getString("state"), rs.getString("pincode"), rs.getString("phone"),
                rs.getString("email"), rs.getString("prescription_footer")), TenantContext.require());
    }

    // -- access --------------------------------------------------------------

    /** Loads a prescription the caller may see; otherwise it does not exist as far as they can tell. */
    private Prescription viewable(UUID id, CurrentUser user) {
        return prescriptions.findWithDetails(id)
                .filter(p -> PrescriptionRules.canView(user, p.getStatus()))
                .orElseThrow(PrescriptionService::notFound);
    }

    /**
     * Loads and locks a prescription the caller may change, or explains why
     * they may not: not theirs, already signed, or changed since it was read.
     *
     * @param version the version the caller last read; null skips the check (discard)
     */
    private Prescription editable(UUID id, Long version, CurrentUser user) {
        Prescription prescription = prescriptions.findForUpdate(id).orElseThrow(PrescriptionService::notFound);
        if (!PrescriptionRules.canView(user, prescription.getStatus())) {
            throw notFound();
        }
        if (!prescription.isDraft()) {
            throw new ConflictException(ALREADY_SIGNED, "A signed prescription cannot be changed.");
        }
        if (!PrescriptionRules.canEdit(user, prescription.getDoctor().getId(), prescription.getStatus())) {
            throw new AccessDeniedException("Only the doctor who wrote this prescription can change it");
        }
        if (version != null && prescription.getVersion() != version) {
            throw new ConflictException(STALE,
                    "This prescription was changed in another window. Reload it and try again.");
        }
        return prescription;
    }

    private Appointment visitOf(Prescription prescription) {
        return appointments.findById(prescription.getAppointmentId())
                .orElseThrow(() -> new NotFoundException("Appointment not found"));
    }

    private void requireValidFollowUp(LocalDate followUpDate, Appointment visit) {
        if (followUpDate == null) {
            return;
        }
        if (!followUpDate.isAfter(visit.getAppointmentDate())) {
            throw new InvalidFieldException("followUpDate", "The follow-up date must be after the visit");
        }
        if (followUpDate.isAfter(LocalDate.now(clock).plusDays(MAX_FOLLOW_UP_DAYS))) {
            throw new InvalidFieldException("followUpDate", "The follow-up date can be at most a year ahead");
        }
    }

    // -- mapping -------------------------------------------------------------

    private PrescriptionResponse toResponse(Prescription p, CurrentUser user) {
        Patient patient = p.getPatient();
        StaffUser doctor = p.getDoctor();
        Map<String, String> vitals = p.getVitals();
        return new PrescriptionResponse(
                p.getId(),
                p.getStatus(),
                p.getAppointmentId(),
                visitDate(appointments.findById(p.getAppointmentId()).orElse(null)),
                new PatientRef(patient.getId(), patient.getPatientCode(), patient.getFullName(), age(patient),
                        patient.getGender() == null ? null : patient.getGender().name()),
                new DoctorRef(doctor.getId(), doctor.getFullName(), doctor.getQualification(),
                        doctor.getRegistrationNo()),
                new Vitals(vitals.get("bloodPressure"), vitals.get("pulse"), vitals.get("temperature"),
                        vitals.get("weight")),
                p.getComplaints(),
                p.getDiagnosis(),
                p.getAdvice(),
                p.getFollowUpDate(),
                p.getFollowUpInstructions(),
                p.getFollowUpReminderDays(),
                p.getItems().stream()
                        .map(item -> new ItemResponse(item.getMedicineName(), item.getDosage(), item.getFrequency(),
                                item.getDuration(), item.getInstructions()))
                        .toList(),
                p.getFinalizedAt(),
                p.getCreatedAt(),
                p.getUpdatedAt(),
                p.getVersion(),
                PrescriptionRules.canEdit(user, doctor.getId(), p.getStatus()));
    }

    private static LocalDate visitDate(Appointment visit) {
        return visit == null ? null : visit.getAppointmentDate();
    }

    private Integer age(Patient patient) {
        return patient.getDateOfBirth() == null
                ? null
                : Period.between(patient.getDateOfBirth(), LocalDate.now(clock)).getYears();
    }

    private static String genderLabel(Patient patient) {
        if (patient.getGender() == null) {
            return null;
        }
        return switch (patient.getGender()) {
            case MALE -> "Male";
            case FEMALE -> "Female";
            case OTHER -> "Other";
        };
    }

    private static Map<String, String> toMap(Vitals vitals) {
        Map<String, String> map = new LinkedHashMap<>();
        if (vitals != null) {
            put(map, "bloodPressure", vitals.bloodPressure());
            put(map, "pulse", vitals.pulse());
            put(map, "temperature", vitals.temperature());
            put(map, "weight", vitals.weight());
        }
        return map;
    }

    private static void put(Map<String, String> map, String key, String value) {
        String cleaned = clean(value);
        if (cleaned != null) {
            map.put(key, cleaned);
        }
    }

    private static PrescriptionItem.Line toLine(ItemRequest item) {
        return new PrescriptionItem.Line(item.medicineName().trim(), clean(item.dosage()), clean(item.frequency()),
                clean(item.duration()), clean(item.instructions()));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** The editable content, in the form recorded in the audit log. */
    private static Map<String, Object> snapshot(Prescription p) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("vitals", new LinkedHashMap<>(p.getVitals()));
        values.put("complaints", p.getComplaints());
        values.put("diagnosis", p.getDiagnosis());
        values.put("advice", p.getAdvice());
        values.put("followUpDate", p.getFollowUpDate() == null ? null : p.getFollowUpDate().toString());
        values.put("followUpInstructions", p.getFollowUpInstructions());
        values.put("followUpReminderDays", p.getFollowUpReminderDays());
        List<String> lines = new ArrayList<>();
        for (PrescriptionItem item : p.getItems()) {
            lines.add(String.join(" | ", orDash(item.getMedicineName()), orDash(item.getDosage()),
                    orDash(item.getFrequency()), orDash(item.getDuration()), orDash(item.getInstructions())));
        }
        values.put("items", lines);
        return values;
    }

    private static Map<String, Object> snapshotWithStatus(Prescription p) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("status", p.getStatus().name());
        values.putAll(snapshot(p));
        return values;
    }

    private static String orDash(String value) {
        return value == null ? "-" : value;
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Prescription not found");
    }
}
