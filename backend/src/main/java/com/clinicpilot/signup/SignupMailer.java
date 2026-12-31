package com.clinicpilot.signup;

/** Emails the codes that prove someone owns an email address: a registering doctor, or a user who forgot a password. */
public interface SignupMailer {

    /** False when no email service is set up; registration is then closed. */
    boolean available();

    /** @throws MailFailedException when the email could not be handed over */
    void sendCode(String email, String code);

    /** @throws MailFailedException when the email could not be handed over */
    void sendPasswordCode(String email, String code);

    class MailFailedException extends RuntimeException {
        public MailFailedException(String message) {
            super(message);
        }
    }
}
