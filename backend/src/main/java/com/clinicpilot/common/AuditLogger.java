package com.clinicpilot.common;

import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.clinicpilot.security.tenant.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Appends to {@code audit_logs}. Call it inside the transaction that makes
 * the change, so the change and its audit row are saved or rolled back
 * together.
 */
@Component
public class AuditLogger {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditLogger(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public void record(UUID userId, String action, String entityType, UUID entityId,
                       Map<String, ?> oldValue, Map<String, ?> newValue) {
        jdbc.update("""
                insert into audit_logs (clinic_id, user_id, action, entity_type, entity_id, old_value, new_value)
                values (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)
                """,
                TenantContext.require(), userId, action, entityType, entityId,
                toJson(oldValue), toJson(newValue));
    }

    private String toJson(Map<String, ?> value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise audit value", e);
        }
    }
}
