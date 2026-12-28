package com.clinicpilot.patient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PageResponse;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

import jakarta.persistence.criteria.Predicate;

@Service
public class PatientService {

    static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_AGE_YEARS = 120;
    /** V1 serves clinics in India only, so "today" is the Indian calendar date. */
    private static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Kolkata");
    private static final Map<String, String> SORTABLE = Map.of(
            "createdAt", "createdAt",
            "fullName", "fullName",
            "patientCode", "patientCode");

    private final PatientRepository patients;
    private final ClinicPatientSettings clinicSettings;
    private final PhoneNumberPolicy phonePolicy;
    private final AuditLogger audit;

    public PatientService(PatientRepository patients, ClinicPatientSettings clinicSettings,
                          PhoneNumberPolicy phonePolicy, AuditLogger audit) {
        this.patients = patients;
        this.clinicSettings = clinicSettings;
        this.phonePolicy = phonePolicy;
        this.audit = audit;
    }

    @Transactional
    public PatientResponse create(PatientRequest request, CurrentUser user) {
        UUID clinicId = TenantContext.require();
        String phone = phonePolicy.normalize(request.phone());
        String fullName = cleanName(request.fullName());

        DuplicatePolicy policy = clinicSettings.lockAndGetDuplicatePolicy(clinicId);
        rejectIfDuplicate(policy, phone, fullName, null);

        String patientCode = String.format(Locale.ROOT, "P-%06d", clinicSettings.nextPatientNumber(clinicId));
        Patient patient = new Patient(patientCode, user.userId());
        apply(patient, request, phone, fullName);
        patients.saveAndFlush(patient);

        audit.record(user.userId(), "PATIENT_CREATED", "PATIENT", patient.getId(), null, snapshot(patient));
        return toResponse(patient);
    }

    /**
     * The patient an online booking is for. Someone already registered with
     * this number and name is used as they are: nothing about them is changed
     * by what a stranger could have typed, their WhatsApp consent included.
     * Otherwise they are registered, with no member of staff on the record.
     *
     * <p>A clinic that allows one patient per number gets the booking under
     * the patient who has the number; the name typed is kept with the booking.
     */
    @Transactional
    public UUID findOrRegisterOnline(String name, String rawPhone, Gender gender, boolean whatsappOptIn) {
        String phone = phonePolicy.normalize(rawPhone);
        String fullName = cleanName(name);
        UUID clinicId = TenantContext.require();
        DuplicatePolicy policy = clinicSettings.lockAndGetDuplicatePolicy(clinicId);
        Optional<Patient> existing = patients.findByPhone(phone).stream()
                .filter(patient -> nameKey(patient.getFullName()).equals(nameKey(fullName)))
                .findFirst();
        if (existing.isEmpty() && policy == DuplicatePolicy.PHONE) {
            existing = patients.findByPhone(phone).stream().findFirst();
        }
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        Patient patient = new Patient(
                String.format(Locale.ROOT, "P-%06d", clinicSettings.nextPatientNumber(clinicId)), null);
        apply(patient, new PatientRequest(fullName, phone, null, null, gender, null, null, null, null, null, null,
                whatsappOptIn, null), phone, fullName);
        patients.saveAndFlush(patient);
        Map<String, Object> values = snapshot(patient);
        values.put("registeredBy", "ONLINE_BOOKING");
        audit.record(null, "PATIENT_CREATED", "PATIENT", patient.getId(), null, values);
        return patient.getId();
    }

    @Transactional
    public PatientResponse update(UUID id, PatientRequest request, CurrentUser user) {
        UUID clinicId = TenantContext.require();
        if (request.version() == null) {
            throw new InvalidFieldException("version", "Version is required when updating a patient");
        }
        String phone = phonePolicy.normalize(request.phone());
        String fullName = cleanName(request.fullName());

        DuplicatePolicy policy = clinicSettings.lockAndGetDuplicatePolicy(clinicId);
        Patient patient = patients.findOneById(id).orElseThrow(PatientService::notFound);
        if (patient.getVersion() != request.version()) {
            throw new ConflictException("This patient was changed by someone else. Reload and try again.");
        }
        rejectIfDuplicate(policy, phone, fullName, patient.getId());

        Map<String, Object> before = snapshot(patient);
        apply(patient, request, phone, fullName);
        patients.saveAndFlush(patient);
        Map<String, Object> after = snapshot(patient);

        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, Object> newValues = new LinkedHashMap<>();
        after.forEach((field, value) -> {
            if (!Objects.equals(before.get(field), value)) {
                oldValues.put(field, before.get(field));
                newValues.put(field, value);
            }
        });
        if (!newValues.isEmpty()) {
            audit.record(user.userId(), "PATIENT_UPDATED", "PATIENT", patient.getId(), oldValues, newValues);
        }
        return toResponse(patient);
    }

    @Transactional(readOnly = true)
    public PatientResponse get(UUID id) {
        return patients.findOneById(id).map(this::toResponse).orElseThrow(PatientService::notFound);
    }

    /**
     * Lists the clinic's patients, newest first by default. {@code query}
     * matches part of the name or patient number, or part of the phone number
     * when it contains only digits.
     */
    @Transactional(readOnly = true)
    public PageResponse<PatientResponse> search(String query, int page, int size, String sort) {
        PageRequest pageRequest = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                parseSort(sort));
        Page<Patient> result = (query == null || query.isBlank())
                ? patients.findAll(pageRequest)
                : patients.findAll(matching(query), pageRequest);
        return PageResponse.of(result, this::toResponse);
    }

    static Specification<Patient> matching(String query) {
        String term = query.trim().toLowerCase(Locale.ROOT);
        return (root, criteriaQuery, cb) -> {
            String contains = "%" + escapeLike(term) + "%";
            List<Predicate> any = new ArrayList<>();
            any.add(cb.like(cb.lower(root.get("fullName")), contains, '\\'));
            any.add(cb.like(cb.lower(root.get("patientCode")), contains, '\\'));
            if (term.matches("[+0-9\\s-]+")) {
                String digits = term.replaceAll("[^0-9]", "");
                if (digits.length() >= 3) {
                    any.add(cb.like(root.get("phone"), "%" + digits + "%", '\\'));
                }
            }
            return cb.or(any.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** Accepts {@code field} or {@code field,asc|desc}; anything else falls back to newest first. */
    static Sort parseSort(String sort) {
        Sort fallback = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        if (sort == null || sort.isBlank()) {
            return fallback;
        }
        String[] parts = sort.split(",");
        String property = SORTABLE.get(parts[0].trim());
        if (property == null) {
            return fallback;
        }
        boolean descending = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        Sort.Order order = descending ? Sort.Order.desc(property) : Sort.Order.asc(property);
        return Sort.by(order, Sort.Order.asc("id"));
    }

    private void rejectIfDuplicate(DuplicatePolicy policy, String phone, String fullName, UUID selfId) {
        if (policy == DuplicatePolicy.NONE) {
            return;
        }
        String wantedName = nameKey(fullName);
        patients.findByPhone(phone).stream()
                .filter(existing -> !existing.getId().equals(selfId))
                .filter(existing -> policy == DuplicatePolicy.PHONE
                        || nameKey(existing.getFullName()).equals(wantedName))
                .findFirst()
                .ifPresent(existing -> {
                    throw new DuplicatePatientException(existing);
                });
    }

    private void apply(Patient patient, PatientRequest request, String phone, String fullName) {
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        patient.setFullName(fullName);
        patient.setPhone(phone);

        if (request.dateOfBirth() != null) {
            if (request.dateOfBirth().isBefore(today.minusYears(MAX_AGE_YEARS))) {
                throw new InvalidFieldException("dateOfBirth", "Date of birth is too far in the past");
            }
            patient.setDateOfBirth(request.dateOfBirth(), false);
        } else if (request.ageYears() != null) {
            // Keep an earlier estimate if the stated age still agrees with it,
            // so re-saving a record does not shift the birthday.
            boolean sameAsStored = patient.getDateOfBirth() != null && patient.isDobEstimated()
                    && java.time.Period.between(patient.getDateOfBirth(), today).getYears() == request.ageYears();
            if (!sameAsStored) {
                patient.setDateOfBirth(today.minusYears(request.ageYears()), true);
            }
        } else {
            patient.setDateOfBirth(null, false);
        }

        patient.setGender(request.gender());
        patient.setAddress(blankToNull(request.address()));
        patient.setCity(blankToNull(request.city()));
        patient.setPincode(blankToNull(request.pincode()));
        patient.setBloodGroup(request.bloodGroup());
        patient.setAllergies(blankToNull(request.allergies()));
        patient.setMedicalNotes(blankToNull(request.medicalNotes()));
        patient.setWhatsappOptIn(request.whatsappOptIn(), Instant.now());
    }

    /** The fields recorded in the audit log. */
    private static Map<String, Object> snapshot(Patient patient) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("patientCode", patient.getPatientCode());
        values.put("fullName", patient.getFullName());
        values.put("phone", patient.getPhone());
        values.put("dateOfBirth", patient.getDateOfBirth() == null ? null : patient.getDateOfBirth().toString());
        values.put("dobEstimated", patient.isDobEstimated());
        values.put("gender", patient.getGender() == null ? null : patient.getGender().name());
        values.put("address", patient.getAddress());
        values.put("city", patient.getCity());
        values.put("pincode", patient.getPincode());
        values.put("bloodGroup", patient.getBloodGroup() == null ? null : patient.getBloodGroup().label());
        values.put("allergies", patient.getAllergies());
        values.put("medicalNotes", patient.getMedicalNotes());
        values.put("whatsappOptIn", patient.isWhatsappOptIn());
        return values;
    }

    private PatientResponse toResponse(Patient patient) {
        return PatientResponse.from(patient, LocalDate.now(CLINIC_ZONE));
    }

    private static String cleanName(String name) {
        return name.trim().replaceAll("\\s+", " ");
    }

    private static String nameKey(String name) {
        return cleanName(name).toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Patient not found");
    }
}
