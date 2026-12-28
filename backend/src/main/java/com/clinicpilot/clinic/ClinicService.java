package com.clinicpilot.clinic;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.common.PhoneNumberPolicy;
import com.clinicpilot.config.DemoMode;
import com.clinicpilot.patient.DuplicatePolicy;
import com.clinicpilot.security.CurrentUser;
import com.clinicpilot.security.tenant.TenantContext;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The signed-in clinic's own profile: the details printed on prescriptions
 * and used in messages, and its patient-registration policy. Every staff
 * member can read it; only the clinic owner can change it.
 */
@Service
public class ClinicService {

    public static final String STALE = "STALE";

    private final JdbcTemplate jdbc;
    private final AuditLogger audit;
    private final PhoneNumberPolicy phonePolicy;
    private final DemoMode demoMode;

    public ClinicService(JdbcTemplate jdbc, AuditLogger audit, PhoneNumberPolicy phonePolicy, DemoMode demoMode) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.phonePolicy = phonePolicy;
        this.demoMode = demoMode;
    }

    @Transactional(readOnly = true)
    public ClinicResponse get() {
        return load(TenantContext.require());
    }

    @Transactional
    public ClinicResponse update(ClinicRequest request, CurrentUser user) {
        if (!(user.isDoctor() && user.owner())) {
            throw new AccessDeniedException("Only the clinic owner can change the clinic profile");
        }
        UUID clinicId = TenantContext.require();
        ClinicResponse before = load(clinicId);
        String phone = phonePolicy.normalize(request.phone());

        int updated = jdbc.update("""
                update clinics
                set name = ?, address_line1 = ?, address_line2 = ?, city = ?, state = ?, pincode = ?, phone = ?,
                    email = ?, letterhead_tagline = ?, prescription_footer = ?, patient_duplicate_policy = ?,
                    version = version + 1
                where id = ? and version = ?
                """,
                clean(request.name()), clean(request.addressLine1()), clean(request.addressLine2()),
                clean(request.city()), clean(request.state()), request.pincode().trim(), phone,
                clean(request.email()), clean(request.letterheadTagline()), clean(request.prescriptionFooter()),
                request.patientDuplicatePolicy().name(), clinicId, request.version());
        if (updated == 0) {
            throw new ConflictException(STALE, "The clinic profile was changed by someone else. Reload and try again.");
        }

        ClinicResponse after = load(clinicId);
        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, Object> newValues = new LinkedHashMap<>();
        Map<String, Object> was = before.auditView();
        after.auditView().forEach((field, value) -> {
            if (!Objects.equals(was.get(field), value)) {
                oldValues.put(field, was.get(field));
                newValues.put(field, value);
            }
        });
        if (!newValues.isEmpty()) {
            audit.record(user.userId(), "CLINIC_UPDATED", "CLINIC", clinicId, oldValues, newValues);
        }
        return after;
    }

    private ClinicResponse load(UUID clinicId) {
        List<ClinicResponse> rows = jdbc.query("""
                select id, name, address_line1, address_line2, city, state, pincode, phone, email,
                       letterhead_tagline, prescription_footer, patient_duplicate_policy, version
                from clinics where id = ?
                """, (rs, n) -> new ClinicResponse(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("address_line1"),
                rs.getString("address_line2"), rs.getString("city"), rs.getString("state"), rs.getString("pincode"),
                rs.getString("phone"), rs.getString("email"), rs.getString("letterhead_tagline"),
                rs.getString("prescription_footer"),
                DuplicatePolicy.valueOf(rs.getString("patient_duplicate_policy")), rs.getLong("version"),
                demoMode.isDemo()), clinicId);
        return rows.stream().findFirst().orElseThrow(() -> new NotFoundException("Clinic not found"));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim().replaceAll("[ \\t]+", " ");
    }

    public record ClinicRequest(
            @NotNull(message = "Version is required") Long version,

            @NotBlank(message = "Clinic name is required")
            @Size(max = 120, message = "Clinic name must be at most 120 characters")
            String name,

            @NotBlank(message = "Address is required")
            @Size(max = 200, message = "Address must be at most 200 characters")
            String addressLine1,

            @Size(max = 200, message = "Address line 2 must be at most 200 characters")
            String addressLine2,

            @NotBlank(message = "City is required")
            @Size(max = 80, message = "City must be at most 80 characters")
            String city,

            @NotBlank(message = "State is required")
            @Size(max = 80, message = "State must be at most 80 characters")
            String state,

            @NotBlank(message = "PIN code is required")
            @Pattern(regexp = "^\\s*[1-9][0-9]{5}\\s*$", message = "PIN code must be 6 digits")
            String pincode,

            @NotBlank(message = "Phone number is required")
            String phone,

            @Email(message = "Enter a valid email address")
            @Size(max = 160, message = "Email must be at most 160 characters")
            String email,

            @Size(max = 160, message = "Tagline must be at most 160 characters")
            String letterheadTagline,

            @Size(max = 300, message = "Prescription footer must be at most 300 characters")
            String prescriptionFooter,

            @NotNull(message = "Duplicate patient policy is required")
            DuplicatePolicy patientDuplicatePolicy) {
    }

    /**
     * @param demoMode true on a demonstration system (synthetic clinics, simulated messaging);
     *                 the frontend shows a banner and accepts the test phone range
     */
    public record ClinicResponse(UUID id, String name, String addressLine1, String addressLine2, String city,
                                 String state, String pincode, String phone, String email,
                                 String letterheadTagline, String prescriptionFooter,
                                 DuplicatePolicy patientDuplicatePolicy, long version, boolean demoMode) {

        Map<String, Object> auditView() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("name", name);
            values.put("addressLine1", addressLine1);
            values.put("addressLine2", addressLine2);
            values.put("city", city);
            values.put("state", state);
            values.put("pincode", pincode);
            values.put("phone", phone);
            values.put("email", email);
            values.put("letterheadTagline", letterheadTagline);
            values.put("prescriptionFooter", prescriptionFooter);
            values.put("patientDuplicatePolicy", patientDuplicatePolicy.name());
            return values;
        }
    }
}
