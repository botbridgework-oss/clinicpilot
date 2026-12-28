package com.clinicpilot.patient;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

/** Pure unit test: needs no database. */
class PatientQueryParsingTest {

    @Test
    void defaultsToNewestFirst() {
        assertThat(PatientService.parseSort(null))
                .isEqualTo(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        assertThat(PatientService.parseSort("  ")).isEqualTo(PatientService.parseSort(null));
    }

    @Test
    void parsesAllowedFieldAndDirection() {
        assertThat(PatientService.parseSort("fullName"))
                .isEqualTo(Sort.by(Sort.Order.asc("fullName"), Sort.Order.asc("id")));
        assertThat(PatientService.parseSort("patientCode,desc"))
                .isEqualTo(Sort.by(Sort.Order.desc("patientCode"), Sort.Order.asc("id")));
        assertThat(PatientService.parseSort("fullName,DESC"))
                .isEqualTo(Sort.by(Sort.Order.desc("fullName"), Sort.Order.asc("id")));
    }

    @Test
    void ignoresFieldsThatAreNotSortable() {
        // Sorting by an arbitrary column name must not reach the database.
        assertThat(PatientService.parseSort("medicalNotes,asc")).isEqualTo(PatientService.parseSort(null));
        assertThat(PatientService.parseSort("clinicId")).isEqualTo(PatientService.parseSort(null));
    }
}
