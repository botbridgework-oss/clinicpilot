package com.clinicpilot.selfregistration;

import java.security.SecureRandom;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.patient.Gender;
import com.clinicpilot.patient.PatientRequest;
import com.clinicpilot.patient.PatientResponse;
import com.clinicpilot.patient.PatientService;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Patients registering themselves from the clinic's QR code.
 *
 * <p>The code carries a secret token for one clinic. Anyone holding it can
 * submit the form, so a submission is only a <em>request</em>: it becomes a
 * patient record when a member of staff confirms it, and that goes through
 * the ordinary patient registration with its duplicate check and audit entry.
 * The public side can write a request and read the clinic's name; it can read
 * nothing else.
 */
@Service
public class SelfRegistrationService {

    /** A clinic's desk never has more than this waiting; beyond it the form asks people to see the desk. */
    static final int MAX_PENDING_PER_CLINIC = 100;
    /** Enough for a family sharing one phone; stops one number flooding the list. */
    static final int MAX_PENDING_PER_PHONE = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final PhoneNumberPolicy phonePolicy;
    private final PatientService patients;
    private final AuditLogger audit;

    public SelfRegistrationService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                   PhoneNumberPolicy phonePolicy, PatientService patients, AuditLogger audit) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.phonePolicy = phonePolicy;
        this.patients = patients;
        this.audit = audit;
    }

    // -- the clinic's link ----------------------------------------------------

    /** Any member of staff may see the link, to show or print the code. */
    @Transactional(readOnly = true)
    public LinkResponse link() {
        String token = jdbc.queryForObject("select self_registration_token from clinics where id = ?",
                String.class, TenantContext.require());
        return new LinkResponse(token != null, token);
    }

    /** Switches self-registration on, or replaces the link so that printed codes stop working. */
    @Transactional
    public LinkResponse enable(CurrentUser user) {
        requireOwner(user);
        boolean replaced = link().enabled();
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("update clinics set self_registration_token = ? where id = ?", token, TenantContext.require());
        // The token is a secret; the audit entry records only that it changed.
        audit.record(user.userId(), replaced ? "SELF_REGISTRATION_LINK_REPLACED" : "SELF_REGISTRATION_ENABLED",
                "CLINIC", TenantContext.require(), null, null);
        return new LinkResponse(true, token);
    }

    @Transactional
    public LinkResponse disable(CurrentUser user) {
        requireOwner(user);
        if (link().enabled()) {
            jdbc.update("update clinics set self_registration_token = null where id = ?", TenantContext.require());
            audit.record(user.userId(), "SELF_REGISTRATION_DISABLED", "CLINIC", TenantContext.require(), null, null);
        }
        return new LinkResponse(false, null);
    }

    private static void requireOwner(CurrentUser user) {
        if (!(user.isDoctor() && user.owner())) {
            throw new AccessDeniedException("Only the clinic owner can change the registration link");
        }
    }

    // -- the public form ------------------------------------------------------

    /** The clinic a token belongs to, for the heading of the form. 404 for anything else. */
    public PublicClinic clinicFor(String token) {
        ClinicRef clinic = find(token);
        boolean booking = TenantContext.callAs(clinic.id(), () -> !jdbc.queryForList(
                "select 1 from booking_settings where clinic_id = ? and enabled", clinic.id()).isEmpty());
        return new PublicClinic(clinic.name(), booking);
    }

    /** Saves what the patient entered as a request for the clinic's staff to confirm. */
    public void submit(String token, SubmitRequest request) {
        ClinicRef clinic = find(token);
        String phone = phonePolicy.normalize(request.phone());
        TenantContext.runAs(clinic.id(), () -> transactions.executeWithoutResult(status -> {
            // One clinic's submissions are counted and saved one at a time.
            jdbc.queryForObject("select id from clinics where id = ? for update", UUID.class, clinic.id());
            Integer waiting = jdbc.queryForObject("""
                    select count(*) from patient_registration_requests where clinic_id = ? and status = 'PENDING'
                    """, Integer.class, clinic.id());
            Integer fromPhone = jdbc.queryForObject("""
                    select count(*) from patient_registration_requests
                    where clinic_id = ? and status = 'PENDING' and phone = ?
                    """, Integer.class, clinic.id(), phone);
            if (waiting >= MAX_PENDING_PER_CLINIC || fromPhone >= MAX_PENDING_PER_PHONE) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "Your details could not be taken online just now. Please register at the front desk.");
            }
            jdbc.update("""
                    insert into patient_registration_requests
                        (clinic_id, full_name, phone, gender, date_of_birth, age_years, address, city, pincode,
                         allergies, whatsapp_opt_in)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    clinic.id(), clean(request.fullName()), phone, request.gender().name(),
                    request.dateOfBirth() == null ? null : Date.valueOf(request.dateOfBirth()),
                    request.dateOfBirth() == null ? request.ageYears() : null,
                    clean(request.address()), clean(request.city()), clean(request.pincode()),
                    clean(request.allergies()), request.whatsappOptIn());
        }));
    }

    private ClinicRef find(String token) {
        if (token == null || token.length() < 32 || token.length() > 64) {
            throw notAvailable();
        }
        return jdbc.query("select clinic_id, clinic_name from self_registration_find_clinic(?)",
                        (rs, n) -> new ClinicRef(rs.getObject("clinic_id", UUID.class), rs.getString("clinic_name")),
                        token)
                .stream().findFirst().orElseThrow(SelfRegistrationService::notAvailable);
    }

    private static NotFoundException notAvailable() {
        return new NotFoundException("This registration link is not in use. Please register at the front desk.");
    }

    // -- the front desk -------------------------------------------------------

    /** Requests waiting to be confirmed, oldest first. */
    @Transactional(readOnly = true)
    public List<RequestResponse> pending() {
        return jdbc.query(SELECT + " where clinic_id = ? and status = 'PENDING' order by created_at, id",
                SelfRegistrationService::toResponse, TenantContext.require());
    }

    /**
     * Registers the person as a patient, exactly as if staff had typed the
     * form in. If the clinic's duplicate check finds them already registered
     * the request stays waiting and the caller is told who the existing
     * patient is.
     */
    @Transactional
    public PatientResponse confirm(UUID requestId, CurrentUser user) {
        RequestResponse request = lockPending(requestId);
        PatientResponse patient = patients.create(new PatientRequest(
                request.fullName(), request.phone(), request.dateOfBirth(), request.ageYears(),
                Gender.valueOf(request.gender()), request.address(), request.city(), request.pincode(), null,
                request.allergies(), null, request.whatsappOptIn(), null), user);
        jdbc.update("""
                update patient_registration_requests
                set status = 'CONFIRMED', patient_id = ?, decided_by = ?, decided_at = now()
                where clinic_id = ? and id = ?
                """, patient.id(), user.userId(), TenantContext.require(), requestId);
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("status", "CONFIRMED");
        values.put("patientId", patient.id().toString());
        audit.record(user.userId(), "SELF_REGISTRATION_CONFIRMED", "REGISTRATION_REQUEST", requestId,
                Map.of("status", "PENDING"), values);
        return patient;
    }

    /** Sets a request aside without creating a patient: a mistake, a duplicate, or nobody at the desk. */
    @Transactional
    public void reject(UUID requestId, CurrentUser user) {
        lockPending(requestId);
        jdbc.update("""
                update patient_registration_requests
                set status = 'REJECTED', decided_by = ?, decided_at = now()
                where clinic_id = ? and id = ?
                """, user.userId(), TenantContext.require(), requestId);
        audit.record(user.userId(), "SELF_REGISTRATION_REJECTED", "REGISTRATION_REQUEST", requestId,
                Map.of("status", "PENDING"), Map.of("status", "REJECTED"));
    }

    private RequestResponse lockPending(UUID requestId) {
        return jdbc.query(SELECT + " where clinic_id = ? and id = ? and status = 'PENDING' for update",
                        SelfRegistrationService::toResponse, TenantContext.require(), requestId)
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("This request is no longer waiting"));
    }

    private static final String SELECT = """
            select id, full_name, phone, gender, date_of_birth, age_years, address, city, pincode, allergies,
                   whatsapp_opt_in, created_at
            from patient_registration_requests
            """;

    private static RequestResponse toResponse(ResultSet rs, int row) throws SQLException {
        Date dateOfBirth = rs.getDate("date_of_birth");
        return new RequestResponse(rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("phone"),
                rs.getString("gender"), dateOfBirth == null ? null : dateOfBirth.toLocalDate(),
                (Integer) rs.getObject("age_years"), rs.getString("address"), rs.getString("city"),
                rs.getString("pincode"), rs.getString("allergies"), rs.getBoolean("whatsapp_opt_in"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim().replaceAll("[ \\t]+", " ");
    }

    private record ClinicRef(UUID id, String name) {
    }

    /** @param token null while self-registration is switched off */
    public record LinkResponse(boolean enabled, String token) {
    }

    /** @param bookingEnabled the same link can also be used to book an appointment */
    public record PublicClinic(String clinicName, boolean bookingEnabled) {
    }

    public record RequestResponse(UUID id, String fullName, String phone, String gender, LocalDate dateOfBirth,
                                  Integer ageYears, String address, String city, String pincode, String allergies,
                                  boolean whatsappOptIn, Instant createdAt) {
    }

    /** What a patient may enter about themselves. Clinical fields are left to the clinic. */
    public record SubmitRequest(
            @NotBlank(message = "Name is required")
            @Size(max = 120, message = "Name must be at most 120 characters")
            String fullName,

            @NotBlank(message = "Mobile number is required")
            String phone,

            @NotNull(message = "Gender is required")
            Gender gender,

            @PastOrPresent(message = "Date of birth cannot be in the future")
            LocalDate dateOfBirth,

            @Min(value = 0, message = "Age cannot be negative")
            @Max(value = 120, message = "Age must be 120 or less")
            Integer ageYears,

            @Size(max = 500, message = "Address must be at most 500 characters")
            String address,

            @Size(max = 80, message = "City must be at most 80 characters")
            String city,

            @Pattern(regexp = "^$|^[1-9][0-9]{5}$", message = "PIN code must be 6 digits")
            String pincode,

            @Size(max = 500, message = "Allergies must be at most 500 characters")
            String allergies,

            boolean whatsappOptIn) {
    }
}
