package com.clinicpilot.signup;

/** Delivers the code that proves a registering doctor owns their email address. */
public interface SignupMailer {

    /** False when no email service is set up; registration is then closed. */
    boolean available();

    /** @throws MailFailedException when the email could not be handed over */
    void sendCode(String email, String code);

    class MailFailedException extends RuntimeException {
        public MailFailedException(String message) {
            super(message);
        }
    }
}
