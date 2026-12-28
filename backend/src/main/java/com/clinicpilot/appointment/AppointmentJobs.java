package com.clinicpilot.appointment;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.clinicpilot.security.tenant.TenantContext;

/**
 * Housekeeping for appointments that nobody closed: a booking from an
 * earlier day whose patient never arrived becomes a no-show. Runs without a
 * signed-in user, so it first asks the database which clinics have such
 * appointments and then works one clinic at a time, under that clinic's
 * isolation.
 */
@Component
public class AppointmentJobs {

    private static final Logger log = LoggerFactory.getLogger(AppointmentJobs.class);

    private final AppointmentService appointments;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AppointmentJobs(AppointmentService appointments, JdbcTemplate jdbc, Clock clock) {
        this.appointments = appointments;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Scheduled(
            initialDelayString = "${clinicpilot.appointments.no-show-sweep-initial-delay:2m}",
            fixedDelayString = "${clinicpilot.appointments.no-show-sweep-interval:1h}")
    public void sweepNoShows() {
        try {
            markOverdueNoShows();
        } catch (RuntimeException e) {
            log.error("No-show sweep failed; it will run again at the next interval", e);
        }
    }

    /** One pass of the sweep. Public so it can be run on demand in tests. */
    public int markOverdueNoShows() {
        LocalDate today = LocalDate.now(clock);
        List<UUID> clinicIds = jdbc.queryForList(
                "select appointment_clinics_with_overdue(?)", UUID.class, Date.valueOf(today));
        int marked = 0;
        for (UUID clinicId : clinicIds) {
            try {
                marked += TenantContext.callAs(clinicId, appointments::markOverdueNoShows);
            } catch (RuntimeException e) {
                // One clinic's problem must not hold up the others.
                log.error("No-show sweep failed for clinic {}", clinicId, e);
            }
        }
        if (marked > 0) {
            log.info("No-show sweep: {} appointment(s) from earlier days marked as no-show", marked);
        }
        return marked;
    }
}
