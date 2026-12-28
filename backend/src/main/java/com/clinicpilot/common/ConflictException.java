package com.clinicpilot.common;

/** The request is valid but clashes with the current state of the record. */
public class ConflictException extends RuntimeException {

    private final String code;

    public ConflictException(String message) {
        this(null, message);
    }

    /** @param code a stable identifier the client can branch on, e.g. {@code SLOT_TAKEN} */
    public ConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
