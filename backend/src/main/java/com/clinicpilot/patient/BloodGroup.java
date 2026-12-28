package com.clinicpilot.patient;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Stored and exchanged by its label, e.g. {@code "AB+"}. */
public enum BloodGroup {
    A_POSITIVE("A+"),
    A_NEGATIVE("A-"),
    B_POSITIVE("B+"),
    B_NEGATIVE("B-"),
    AB_POSITIVE("AB+"),
    AB_NEGATIVE("AB-"),
    O_POSITIVE("O+"),
    O_NEGATIVE("O-");

    private final String label;

    BloodGroup(String label) {
        this.label = label;
    }

    @JsonValue
    public String label() {
        return label;
    }

    @JsonCreator
    public static BloodGroup fromLabel(String label) {
        for (BloodGroup group : values()) {
            if (group.label.equals(label)) {
                return group;
            }
        }
        throw new IllegalArgumentException("Unknown blood group: " + label);
    }

    @Converter(autoApply = true)
    public static class JpaConverter implements AttributeConverter<BloodGroup, String> {

        @Override
        public String convertToDatabaseColumn(BloodGroup attribute) {
            return attribute == null ? null : attribute.label;
        }

        @Override
        public BloodGroup convertToEntityAttribute(String dbData) {
            return dbData == null ? null : fromLabel(dbData);
        }
    }
}
