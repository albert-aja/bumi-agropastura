package com.bumi.agropastura.livestock;

import com.bumi.agropastura.livestock.LivestockDtos.MotherStateDto;
import com.bumi.agropastura.livestock.LivestockMath.MatingFact;
import com.bumi.agropastura.livestock.LivestockService.BreedingTraits;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads what mother care needs about the active female animals of a farm, in one query however many there are.
 */
@Component
@RequiredArgsConstructor
public class MotherCareReader {

    /** Matings older than this are ignored, as on the breeding calendar. */
    private static final int MATING_LOOKBACK_DAYS = 400;

    private final JdbcTemplate jdbc;

    /**
     * One dam. {@code mating} is her latest one (or null); its {@code delivered} flag is set once any birth of hers
     * is on record since it. {@code traits} are those of her herd's profile today.
     */
    public record Dam(UUID id, String tag, UUID groupId, MatingFact mating, LocalDate lastBirthOn,
                      BreedingTraits traits) {

        public MotherCareMath.MotherState state(LocalDate asOf) {
            return MotherCareMath.state(mating, mating == null ? null : mating.checkResult(), lastBirthOn, traits,
                    asOf);
        }

        /** What badges show, or null for a dam with no mating or birth on record. */
        public MotherStateDto dto(LocalDate asOf) {
            if (mating == null && lastBirthOn == null) return null;
            MotherCareMath.MotherState s = state(asOf);
            boolean unchecked = mating != null && !mating.delivered()
                    && (mating.checkResult() == null || "unsure".equals(mating.checkResult()))
                    && (mating.expectedDueOn() == null
                    || !asOf.isAfter(mating.expectedDueOn().plusDays(LivestockMath.DUE_GRACE_DAYS)));
            return new MotherStateDto(s.pregnant(), s.lactating(), s.dry(), unchecked, s.dueOn(), s.dryOffOn(),
                    s.weanOn(), s.nextBreedingOn());
        }
    }

    /** The farm's active female animals, or only those in {@code animalIds} when it is not null. */
    public Map<UUID, Dam> dams(UUID farmId, LocalDate asOf, Collection<UUID> animalIds) {
        Map<UUID, Dam> out = new LinkedHashMap<>();
        if (animalIds != null && animalIds.isEmpty()) return out;
        List<Object> args = new ArrayList<>(List.of(farmId, farmId, farmId, java.sql.Date.valueOf(
                asOf.minusDays(MATING_LOOKBACK_DAYS)), java.sql.Date.valueOf(asOf), java.sql.Date.valueOf(asOf), farmId));
        String only = "";
        if (animalIds != null) {
            only = " and a.id in (" + String.join(",", Collections.nCopies(animalIds.size(), "?")) + ")";
            args.addAll(animalIds);
        }
        // the profile assigned to the herd on a day, else the latest global profile of its species
        String profile = "left join lateral ("
                + "(select 0 as pri, pv.* from herd_profile_assignments ha"
                + "  join species_profile_versions pv on pv.id = ha.species_profile_version_id"
                + "  where ha.farm_id = a.farm_id and ha.group_id = a.group_id and ha.effective_from <= %s"
                + "  order by ha.effective_from desc, ha.created_at desc, ha.id desc limit 1)"
                + " union all "
                + "(select 1 as pri, pv.* from species_profiles p"
                + "  join species_profile_versions pv on pv.species_profile_id = p.id"
                + "  where p.organization_id is null and p.species_key = g.species"
                + "  order by pv.version desc limit 1)"
                + " order by pri limit 1) %s on true ";
        List<Dam> dams = jdbc.query(
                "with events as ("
                        + " select e.reference_id as dam_id, e.id, (e.observed_at at time zone f.timezone)::date as born_on"
                        + " from livestock_events e join farms f on f.id = e.farm_id"
                        + " where e.farm_id = ? and e.event_type = 'birth'),"
                        + " births as ("
                        + " select dam_id, max(born_on) as last_on from ("
                        + "  select dam_id, birth_date as born_on from lvs_animals"
                        + "   where farm_id = ? and dam_id is not null and birth_date is not null"
                        + "  union all select dam_id, born_on from events where dam_id is not null"
                        + "  union all select m.dam_id, e.born_on from lvs_mating_birth_links l"
                        + "   join lvs_matings m on m.id = l.mating_id join events e on e.id = l.birth_event_id"
                        + " ) x group by dam_id),"
                        + " matings as ("
                        + " select distinct on (dam_id) * from lvs_matings"
                        + " where farm_id = ? and bred_on >= ? order by dam_id, bred_on desc, created_at desc)"
                        + " select a.id, a.tag, a.group_id, g.species, b.last_on, m.id as mating_id, m.bred_on,"
                        + " m.expected_due_on,"
                        + " (exists (select 1 from lvs_mating_birth_links l where l.mating_id = m.id)) as linked,"
                        + " (select c.result from lvs_pregnancy_checks c where c.farm_id = m.farm_id and c.mating_id = m.id"
                        + "   order by c.checked_on desc, c.created_at desc, c.id desc limit 1) as check_result,"
                        + " h.id as heat_profile, h.oestrous_cycle_days as heat_cycle, v.id as profile_id, "
                        + LivestockService.TRAIT_COLUMNS
                        + " from lvs_animals a"
                        + " join animal_groups g on g.id = a.group_id and g.farm_id = a.farm_id"
                        + " left join matings m on m.dam_id = a.id"
                        + " left join births b on b.dam_id = a.id "
                        + profile.formatted("?", "v")
                        + profile.formatted("coalesce(m.bred_on, ?)", "h")
                        + "where a.farm_id = ? and a.sex = 'female' and a.status = 'active'" + only
                        + " order by a.tag, a.id",
                (rs, n) -> {
                    String species = rs.getString("species");
                    BreedingTraits traits = rs.getObject("profile_id") == null
                            ? new BreedingTraits(LivestockMath.defaultGestationDays(species),
                                    LivestockMath.defaultHeatCycleDays(species))
                            : LivestockService.traits(rs);
                    Integer cycle = rs.getObject("heat_profile") == null
                            ? LivestockMath.defaultHeatCycleDays(species) : (Integer) rs.getObject("heat_cycle");
                    UUID id = rs.getObject("id", UUID.class);
                    String tag = rs.getString("tag");
                    LocalDate lastBirth = rs.getObject("last_on", LocalDate.class);
                    LocalDate bredOn = rs.getObject("bred_on", LocalDate.class);
                    MatingFact mating = null;
                    if (bredOn != null) {
                        boolean delivered = rs.getBoolean("linked") || (lastBirth != null && !lastBirth.isBefore(bredOn));
                        mating = new MatingFact(rs.getObject("mating_id", UUID.class), id, tag, species, bredOn,
                                rs.getObject("expected_due_on", LocalDate.class), delivered, cycle,
                                rs.getString("check_result"));
                    }
                    return new Dam(id, tag, rs.getObject("group_id", UUID.class), mating, lastBirth, traits);
                },
                args.toArray());
        dams.forEach(d -> out.put(d.id(), d));
        return out;
    }
}
