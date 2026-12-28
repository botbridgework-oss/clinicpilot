package com.clinicpilot.onlinebooking;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.DoctorPage;

/**
 * "Find a doctor", without a sign-in: doctors of the clinics whose owner chose
 * to be listed. What may be shown is decided by the database function.
 */
@RestController
@RequestMapping("/api/v1/public/doctors")
public class DoctorDirectoryController {

    private static final int MAX_RESULTS = 50;
    private static final int MAX_SEARCH_LENGTH = 100;

    /** The specialities a visitor can choose, and how clinics write them. */
    private static final Map<String, String[]> SPECIALITIES = Map.of(
            "general-physician", new String[] {"general physician", "general medicine", "general practi",
                    "family medicine", "family physician", "internal medicine"},
            "dentist", new String[] {"dentist", "dental", "odont", "bds"},
            "pediatrician", new String[] {"pediatr", "paediatr", "child"},
            "dermatologist", new String[] {"dermat", "skin"});

    private final JdbcTemplate jdbc;
    private final PublicBookingService booking;

    public DoctorDirectoryController(JdbcTemplate jdbc, PublicBookingService booking) {
        this.jdbc = jdbc;
        this.booking = booking;
    }

    /** @param slug the doctor's own page, /dr/{slug} */
    public record ListedDoctor(UUID id, String fullName, String qualification, String speciality, String clinicName,
                               String address, String city, String state, String slug) {
    }

    @GetMapping
    public List<ListedDoctor> search(@RequestParam(name = "q", defaultValue = "") String q,
                                     @RequestParam(name = "speciality", defaultValue = "") String speciality) {
        String[] fragments = speciality.isEmpty() ? new String[0] : SPECIALITIES.get(speciality);
        if (fragments == null) {
            throw new NotFoundException("Speciality not found");
        }
        String text = q.substring(0, Math.min(q.length(), MAX_SEARCH_LENGTH)).replace("\0", "");
        String[] words = Arrays.stream(text.toLowerCase(Locale.ROOT).split("[\\s,]+"))
                .filter(word -> !word.isEmpty()).toArray(String[]::new);
        return jdbc.query(connection -> {
            var statement = connection.prepareStatement("select * from public_doctor_directory(?, ?, ?)");
            statement.setArray(1, connection.createArrayOf("text", words));
            statement.setArray(2, connection.createArrayOf("text", fragments));
            statement.setInt(3, MAX_RESULTS);
            return statement;
        }, (rs, n) -> new ListedDoctor(rs.getObject("doctor_id", UUID.class), rs.getString("doctor_name"),
                rs.getString("qualification"), rs.getString("speciality"), rs.getString("clinic_name"),
                rs.getString("address"), rs.getString("city"), rs.getString("state"),
                rs.getString("slug")));
    }

    /** One doctor's page. Booking goes on through the clinic's ordinary booking link. */
    @GetMapping("/{slug}")
    public DoctorPage page(@PathVariable("slug") String slug) {
        return booking.doctorPage(slug);
    }
}
