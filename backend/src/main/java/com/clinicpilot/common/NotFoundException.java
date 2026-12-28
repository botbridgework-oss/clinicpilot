package com.clinicpilot.common;

/**
 * The record does not exist in the caller's clinic. Also used when it exists
 * in another clinic, so its existence is never revealed.
 */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
