package com.clinicpilot.notification;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.clinicpilot.config.ClinicPilotProperties;

/**
 * Builds the values that fill the approved WhatsApp templates.
 *
 * <p>This is the only place message content is decided, and it is
 * deliberately limited to: the patient's name, the clinic's name and phone,
 * and a date and time. It never receives the reason for the visit, the
 * diagnosis, a prescription, notes or the doctor's speciality, so none of
 * those can reach a message.
 *
 * <p>The parameter order must match the templates registered with Meta; see
 * docs/whatsapp-setup.md.
 */
@Component
public class MessageTemplates {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    /** WhatsApp rejects parameters with line breaks, tabs or runs of spaces. */
    private static final int MAX_PARAM_LENGTH = 60;

    private final ClinicPilotProperties.Templates templates;

    @Autowired
    public MessageTemplates(ClinicPilotProperties properties) {
        this(properties.whatsapp().templates());
    }

    MessageTemplates(ClinicPilotProperties.Templates templates) {
        this.templates = templates;
    }

    public record Message(String templateName, String languageCode, List<String> params) {
    }

    /** {{1}} patient name, {{2}} clinic name, {{3}} date, {{4}} time. */
    public Message appointmentConfirmation(String patientName, String clinicName, LocalDate date, LocalTime time) {
        return new Message(templates.confirmation(), templates.language(),
                List.of(clean(patientName), clean(clinicName), DATE.format(date), TIME.format(time)));
    }

    /** {{1}} patient name, {{2}} clinic name, {{3}} date, {{4}} time. */
    public Message appointmentReminder(String patientName, String clinicName, LocalDate date, LocalTime time) {
        return new Message(templates.reminder(), templates.language(),
                List.of(clean(patientName), clean(clinicName), DATE.format(date), TIME.format(time)));
    }

    /** {{1}} patient name, {{2}} clinic name, {{3}} follow-up date, {{4}} clinic phone. */
    public Message followUp(String patientName, String clinicName, LocalDate followUpDate, String clinicPhone) {
        return new Message(templates.followUp(), templates.language(),
                List.of(clean(patientName), clean(clinicName), DATE.format(followUpDate), clean(clinicPhone)));
    }

    /**
     * {{1}} patient name, {{2}} clinic name, {{3}} the last part of the patient's
     * private link. Says nothing about the illness or the medicine.
     */
    public Message treatmentCheck(String patientName, String clinicName, String linkToken) {
        return new Message(templates.treatmentCheck(), templates.language(),
                List.of(clean(patientName), clean(clinicName), linkToken));
    }

    private static String clean(String value) {
        String singleLine = value == null ? "" : value.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= MAX_PARAM_LENGTH ? singleLine : singleLine.substring(0, MAX_PARAM_LENGTH).trim();
    }
}
