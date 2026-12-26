package com.bumi.agropastura.service;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Reports whether a calculation run or a farm's active module settings rely on unconfirmed placeholder values. */
@Service
@RequiredArgsConstructor
public class UnconfirmedValuesService {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;
    private final Clock clock;

    /** True when the run's config row or any versioned input reference points at a placeholder row. */
    public boolean run(UUID runId) {
        Boolean flagged = jdbc.queryForObject("""
                select exists (
                    select 1 from calculation_runs r
                    join calc_config_versions c on c.id = r.calc_config_version_id
                    where r.id = ? and c.is_placeholder
                ) or exists (
                    select 1 from run_input_refs ref
                    left join calc_config_versions c       on ref.ref_type = 'calc_config_version'       and c.id = ref.ref_id
                    left join crop_profile_versions cp     on ref.ref_type = 'crop_profile_version'      and cp.id = ref.ref_id
                    left join soil_profile_versions sp     on ref.ref_type = 'soil_profile_version'      and sp.id = ref.ref_id
                    left join crop_water_param_versions cw on ref.ref_type = 'crop_water_param_version'  and cw.id = ref.ref_id
                    left join soil_water_param_versions sw on ref.ref_type = 'soil_water_param_version'  and sw.id = ref.ref_id
                    where ref.run_id = ?
                      and (coalesce(c.is_placeholder, false)
                        or coalesce(cp.is_placeholder, false)
                        or coalesce(sp.is_placeholder, false)
                        or coalesce(cw.is_placeholder, false)
                        or coalesce(sw.is_placeholder, false))
                )""", Boolean.class, runId, runId);
        return Boolean.TRUE.equals(flagged);
    }

    /** Sorted module keys whose effective config row on {@code date} is a placeholder, plus {@code water_balance} if an active batch uses a placeholder crop version. */
    public List<String> modules(UUID farmId, LocalDate date) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        Date d = Date.valueOf(date);
        Set<String> out = new TreeSet<>(jdbc.queryForList("""
                select module from (
                    select distinct on (module) module, is_placeholder
                    from calc_config_versions
                    where effective_from <= ?
                      and (organization_id is null or organization_id = ?)
                    order by module, effective_from desc, organization_id nulls last, version desc
                ) active
                where is_placeholder
                order by module""", String.class, d, farm.getOrganizationId()));
        Boolean placeholderCrop = jdbc.queryForObject("""
                select exists (
                    select 1 from batches b
                    join zones z on z.id = b.zone_id
                    join crop_profile_versions cv on cv.id = b.crop_profile_version_id
                    where z.farm_id = ? and b.status = 'active'
                      and b.start_date <= ? and (b.end_date is null or b.end_date > ?)
                      and cv.is_placeholder
                )""", Boolean.class, farmId, d, d);
        if (Boolean.TRUE.equals(placeholderCrop)) out.add("water_balance");
        return List.copyOf(out);
    }

    /** {@link #modules(UUID, LocalDate)} for the farm's current local date. */
    public List<String> modulesToday(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        return modules(farmId, LocalDate.now(clock.withZone(ZoneId.of(farm.getTimezone()))));
    }
}
