package com.clinicpilot.prescription;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The medicine names a clinic uses, for the name suggestions in the
 * prescription editor. Names only: dosage, frequency and duration are always
 * the doctor's to enter.
 */
@Service
public class MedicineNameService {

    /** Keeps the response small enough to load once and filter in the browser. */
    private static final int MAX_NAMES = 2000;

    private final NamedParameterJdbcTemplate jdbc;

    public MedicineNameService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Names in the clinic's catalogue and in its signed prescriptions, most
     * prescribed first. Drafts are left out: they may hold half-typed names.
     * Spellings that differ only in capitals are one name, shown as most often written.
     */
    @Transactional(readOnly = true)
    public List<String> names(UUID clinicId) {
        return jdbc.queryForList("""
                select mode() within group (order by used.name)
                from (
                    select btrim(i.medicine_name) as name, 1 as uses
                    from prescription_items i
                    join prescriptions p on p.clinic_id = i.clinic_id and p.id = i.prescription_id
                    where i.clinic_id = :clinic and p.status = 'FINALIZED'
                    union all
                    select btrim(m.name), 0
                    from medicine_catalog m
                    where m.clinic_id = :clinic and m.deleted_at is null
                ) used
                group by lower(used.name)
                order by sum(used.uses) desc, lower(used.name)
                limit :max
                """, Map.of("clinic", clinicId, "max", MAX_NAMES), String.class);
    }
}
