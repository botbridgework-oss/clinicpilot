package com.clinicpilot.prescription;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.security.CurrentUser;

/** Medicine names for the prescription editor; only doctors write prescriptions. */
@RestController
@RequestMapping("/api/v1/medicines")
public class MedicineNameController {

    private final MedicineNameService medicineNames;

    public MedicineNameController(MedicineNameService medicineNames) {
        this.medicineNames = medicineNames;
    }

    @GetMapping
    @PreAuthorize("hasRole('DOCTOR')")
    public List<String> names(@AuthenticationPrincipal Jwt jwt) {
        return medicineNames.names(CurrentUser.from(jwt).clinicId());
    }
}
