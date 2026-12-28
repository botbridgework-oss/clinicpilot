package com.clinicpilot.patient;

import java.util.UUID;

/** The clinic's duplicate policy matched an existing patient of the same clinic. */
public class DuplicatePatientException extends RuntimeException {

    private final UUID existingId;
    private final String existingCode;
    private final String existingName;

    public DuplicatePatientException(Patient existing) {
        super("A patient with these details is already registered: "
                + existing.getFullName() + " (" + existing.getPatientCode() + ")");
        this.existingId = existing.getId();
        this.existingCode = existing.getPatientCode();
        this.existingName = existing.getFullName();
    }

    public UUID getExistingId() {
        return existingId;
    }

    public String getExistingCode() {
        return existingCode;
    }

    public String getExistingName() {
        return existingName;
    }
}
