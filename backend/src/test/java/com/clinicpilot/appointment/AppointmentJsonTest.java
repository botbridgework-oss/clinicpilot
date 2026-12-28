package com.clinicpilot.appointment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.clinicpilot.appointment.AppointmentDtos.BookAppointmentRequest;
import com.clinicpilot.appointment.AppointmentDtos.Slot;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Pins the wire format of times and dates the frontend depends on. Pure unit
 * test: needs no database. The mapper is set up the way Spring Boot does it.
 */
class AppointmentJsonTest {

    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void timesAreWrittenWithSeconds() throws Exception {
        assertThat(mapper.writeValueAsString(new Slot(LocalTime.of(9, 15), true)))
                .isEqualTo("{\"time\":\"09:15:00\",\"available\":true}");
    }

    @Test
    void bookingRequestAcceptsTimesWithOrWithoutSeconds() throws Exception {
        UUID patient = UUID.randomUUID();
        UUID doctor = UUID.randomUUID();
        String template = "{\"patientId\":\"%s\",\"doctorId\":\"%s\",\"type\":\"SCHEDULED\","
                + "\"appointmentDate\":\"2027-03-16\",\"slotTime\":\"%s\"}";

        for (String time : new String[] {"09:15", "09:15:00"}) {
            BookAppointmentRequest request = mapper.readValue(
                    String.format(template, patient, doctor, time), BookAppointmentRequest.class);

            assertThat(request.slotTime()).isEqualTo(LocalTime.of(9, 15));
            assertThat(request.appointmentDate()).isEqualTo(LocalDate.of(2027, 3, 16));
            assertThat(request.type()).isEqualTo(AppointmentType.SCHEDULED);
        }
    }

    @Test
    void walkInRequestNeedsNoDateOrTime() throws Exception {
        BookAppointmentRequest request = mapper.readValue(
                "{\"patientId\":\"" + UUID.randomUUID() + "\",\"doctorId\":\"" + UUID.randomUUID()
                        + "\",\"type\":\"WALK_IN\"}", BookAppointmentRequest.class);

        assertThat(request.appointmentDate()).isNull();
        assertThat(request.slotTime()).isNull();
    }
}
