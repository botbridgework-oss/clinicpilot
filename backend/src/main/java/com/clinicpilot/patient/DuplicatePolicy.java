package com.clinicpilot.patient;

/**
 * What a clinic treats as a duplicate registration. Stored per clinic in
 * {@code clinics.patient_duplicate_policy}.
 */
public enum DuplicatePolicy {
    /** No check. */
    NONE,
    /** Same phone and same name. Family members sharing a phone are allowed. */
    NAME_AND_PHONE,
    /** Same phone, whatever the name. */
    PHONE
}
