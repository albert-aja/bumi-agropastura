package com.bumi.agropastura.livestock.vaccine;

import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.inventory.InventoryService.PartialIssue;
import com.bumi.agropastura.livestock.vaccine.HerdOnDay.Animal;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.*;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Birth;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Dam;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Due;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Schedule;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.State;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * PMK and LSD shots. Each shot is one {@code vaccination} row in the herd ledger plus a detail row and the named
 * animals. The ledger row never changes, so voiding a detail leaves its withdrawal period in place.
 */
@Service
@RequiredArgsConstructor
public class VaccinationService {

    static final Map<String, Set<String>> DISEASE_SPECIES = Map.of(
            "PMK", Set.of("cattle", "buffalo", "goat", "sheep", "pig"),
            "LSD", Set.of("cattle", "buffalo"));
    private static final Set<String> COVERED_SPECIES = DISEASE_SPECIES.values().stream()
            .flatMap(Set::stream).collect(Collectors.toUnmodifiableSet());
    private static final Set<String> DOSES = Set.of("first", "second", "repeat");
    /** The order of the due list, most urgent first. */
    private static final List<State> URGENCY = List.of(State.OVERDUE, State.PARTLY_DONE, State.DUE_SOON,
            State.UNKNOWN, State.POSTPONED, State.UP_TO_DATE);

    private static final String SHOTS = "select v.*,"
            + " coalesce(v.vaccine_expires_on < v.given_on, false) as vaccine_expired,"
            + " v.untagged_heads - (select count(*) from lvs_vaccination_animals a"
            + "   where a.vaccination_id = v.id and a.from_untagged) as untagged_left,"
            + " array(select a.animal_id from lvs_vaccination_animals a"
            + "   where a.vaccination_id = v.id order by a.animal_id) as animal_ids"
            + " from lvs_vaccinations v where v.farm_id = ?";

    private final JdbcTemplate jdbc;
    private final HerdEventService herds;
    private final HerdOnDay herdOnDay;
    private final VaccineScheduleService schedules;
    private final InventoryService inventory;
    private final ModuleConfigService modules;
    private final FarmMapper farms;

    /** The heads a shot was given to. */
    private record Heads(List<UUID> animalIds, int untagged) {
    }

    private record Shot(UUID id, UUID eventId, UUID groupId, String disease, String dose, String vaccine,
                        String batchNo, LocalDate vaccineExpiresOn, Timestamp at, LocalDate givenOn, String givenBy,
                        Integer withdrawalDays, boolean elsewhere, String note, Heads heads) {
    }

    /** What the checks found: the animals as they are now, and all untagged heads of the herd that day. */
    private record Checked(List<Animal> animals, int untaggedTotal) {
    }

    /** heads: all heads in the herd now, tagged ones too. */
    private record Herd(UUID id, String name, String species, int heads) {
    }

    private record Tagged(UUID id, UUID groupId, String tag, LocalDate birthDate, UUID damId) {
    }

    /** What a shot or a postponement is about: a tagged animal, or a herd for its untagged heads. */
    private record Target(String disease, UUID id) {
    }

    // ------------------------------------------------------------------ recording

    @Transactional
    public VaccinationDto record(UUID farmId, UUID user, VaccinationRequest r) {
        requireCodes(r.disease(), r.dose());
        Heads heads = heads(r.animalIds(), r.untaggedHeads());
        Timestamp at = WorkOrderService.deviceTime(r.givenAt());
        Set<UUID> locked = lockHerds(farmId, r.groupId(), heads);
        // checked after the lock, so a concurrent retry of the same shot is seen here
        if (alreadyRecorded(r.id(), r.groupId(), user)) return shot(farmId, r.id());
        com.bumi.agropastura.service.HerdEventService.requireOpen(jdbc, r.groupId(), herdOnDay.day(farmId, at), 0);

        Shot s = new Shot(r.id(), r.id(), r.groupId(), r.disease(), r.dose(), r.vaccine().trim(),
                blankToNull(r.batchNo()), r.vaccineExpiresOn(), at, herdOnDay.day(farmId, at),
                blankToNull(r.givenBy()), r.elsewhere() ? null : r.withdrawalDays(), r.elsewhere(), r.note(), heads);
        Checked checked = check(farmId, s, locked);
        herds.insertVaccination(farmId, s.groupId(), s.eventId(), s.vaccine(), s.withdrawalDays(), s.note(), s.at(),
                user, null);
        UUID itemId = resolveInvItemId(farmId, r.disease(), s.givenOn(), r.invItemId());
        insertDetail(farmId, user, s, checked.untaggedTotal(), itemId);
        // Never block a field shot: deduct available unheld FEFO stock and record any shortage.
        if (!s.elsewhere()) {
            recordStockDeduction(farmId, user, s, itemId);
        }
        holdOtherHerds(farmId, user, s, checked.animals());
        return shot(farmId, s.id());
    }

    /** Adds the disease and heads to a ledger shot that has no detail, or whose detail was voided. */
    @Transactional
    public VaccinationDto nameOld(UUID farmId, UUID user, UUID eventId, DetailRequest r) {
        requireCodes(r.disease(), r.dose());
        Heads heads = heads(r.animalIds(), r.untaggedHeads());
        UUID groupId = jdbc.queryForList("select group_id from livestock_events where id = ? and farm_id = ?",
                        UUID.class, eventId, farmId)
                .stream().findFirst().orElseThrow(VaccinationService::denied);
        Set<UUID> locked = lockHerds(farmId, groupId, heads);
        if (exists("select 1 from livestock_events where id = ?"
                + " and (event_type <> 'vaccination' or reference_id is not null)", eventId)) {
            throw new ConflictException("this event is not a vaccination that can be named");
        }
        if (exists("select 1 from lvs_vaccinations where event_id = ? and voided_at is null", eventId)) {
            throw new ConflictException("this vaccination already has its details");
        }
        // a voided detail was wrong about the disease, dose or heads; its other facts are kept
        Shot s = jdbc.queryForObject("select e.item, e.observed_at, e.withdrawal_days, e.note,"
                        + " livestock_day(e.farm_id, e.observed_at) as given_on, v.batch_no, v.vaccine_expires_on,"
                        + " v.given_by, coalesce(v.elsewhere, false) as elsewhere"
                        + " from livestock_events e left join lvs_vaccinations v on v.event_id = e.id"
                        + " where e.id = ? order by v.created_at desc limit 1",
                (rs, i) -> new Shot(UUID.randomUUID(), eventId, groupId, r.disease(), r.dose(),
                        // the old call accepts a blank name, the detail does not
                        Objects.requireNonNullElse(blankToNull(rs.getString("item")), "-"),
                        rs.getString("batch_no"), rs.getObject("vaccine_expires_on", LocalDate.class),
                        rs.getTimestamp("observed_at"), rs.getObject("given_on", LocalDate.class),
                        rs.getString("given_by"), (Integer) rs.getObject("withdrawal_days"),
                        rs.getBoolean("elsewhere"), rs.getString("note"), heads), eventId);
        Checked checked = check(farmId, s, locked);
        insertDetail(farmId, user, s, checked.untaggedTotal(), null);
        holdOtherHerds(farmId, user, s, checked.animals());
        return shot(farmId, s.id());
    }

    /**
     * A head just got its tag: these herd shots now count for the animal. Call with the group locked, inside the
     * caller's transaction.
     */
    public void carryOver(UUID farmId, UUID groupId, UUID animalId, List<UUID> vaccinationIds) {
        for (UUID id : vaccinationIds.stream().distinct().toList()) {
            int added = jdbc.update("insert into lvs_vaccination_animals (vaccination_id, animal_id, from_untagged)"
                    + " select v.id, ?, true from lvs_vaccinations v"
                    + " where v.id = ? and v.farm_id = ? and v.group_id = ? and v.voided_at is null"
                    + " and v.untagged_heads > (select count(*) from lvs_vaccination_animals a"
                    + "   where a.vaccination_id = v.id and a.from_untagged)", animalId, id, farmId, groupId);
            if (added == 0) {
                throw new ConflictException("vaccination is not of this group, is voided or has no untagged head left");
            }
            if (exists("select 1 from lvs_vaccinations v join lvs_animals a on a.birth_date > v.given_on"
                    + " where v.id = ? and a.id = ?", id, animalId)) {
                throw new ConflictException("the animal was not born yet on the day of the vaccination");
            }
        }
    }

    @Transactional
    public VaccinationDto voidShot(UUID farmId, UUID user, UUID id, VoidRequest r) {
        UUID groupId = jdbc.queryForList("select group_id from lvs_vaccinations where id = ? and farm_id = ?",
                        UUID.class, id, farmId)
                .stream().findFirst().orElseThrow(VaccinationService::denied);
        herds.lockGroup(farmId, groupId);
        int voided = jdbc.update("update lvs_vaccinations set voided_at = now(), voided_by = ?, void_reason = ?"
                + " where id = ? and voided_at is null", user, r.reason().trim(), id);
        if (voided == 0) throw new ConflictException("vaccination is already voided");
        return shot(farmId, id);
    }

    /**
     * The same postponement sent twice on one day is one row. Only the newest row of the target counts as a repeat,
     * since that is the one in force.
     */
    @Transactional
    public UUID postpone(UUID farmId, UUID user, PostponeRequest r) {
        requireDisease(r.disease());
        if ((r.groupId() == null) == (r.animalId() == null)) {
            throw new IllegalArgumentException("name either a group or an animal");
        }
        if (r.untilOn() == null || !r.untilOn().isAfter(herdOnDay.today(farmId))) {
            throw new IllegalArgumentException("untilOn must be after today");
        }
        UUID herd = r.groupId() != null ? r.groupId()
                : jdbc.queryForList("select group_id from lvs_animals where id = ? and farm_id = ?",
                                UUID.class, r.animalId(), farmId)
                        .stream().findFirst().orElseThrow(VaccinationService::denied);
        herds.lockGroup(farmId, herd);
        String reason = r.reason().trim();
        // checked after the lock, so a concurrent retry is seen here
        List<UUID> same = jdbc.queryForList("select id from (select * from lvs_vaccine_postponements where farm_id = ?"
                        + " and disease = ? and group_id is not distinct from ? and animal_id is not distinct from ?"
                        + " order by created_at desc limit 1) newest"
                        + " where until_on = ? and reason = ? and created_by = ?"
                        + " and livestock_day(farm_id, created_at) = livestock_day(farm_id, now())",
                UUID.class, farmId, r.disease(), r.groupId(), r.animalId(), r.untilOn(), reason, user);
        if (!same.isEmpty()) return same.get(0);
        return jdbc.queryForObject("insert into lvs_vaccine_postponements"
                        + " (farm_id, disease, group_id, animal_id, until_on, reason, created_by)"
                        + " values (?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.disease(), r.groupId(), r.animalId(), r.untilOn(), reason, user);
    }

    // ------------------------------------------------------------------ reading

    /** Every shot of the herd, voided ones too, newest first. */
    public List<VaccinationDto> history(UUID farmId, UUID groupId) {
        herds.species(farmId, groupId); // refuses another farm's herd
        return jdbc.query(SHOTS + " and v.group_id = ? order by v.given_on desc, v.created_at desc",
                VaccinationService::shotRow, farmId, groupId);
    }

    /**
     * Ledger shots that never got a detail, newest first. A herd of a species that neither disease covers is left
     * out: its shots are for other diseases and can never be named.
     */
    public List<UnnamedShotDto> unnamed(UUID farmId) {
        return jdbc.query("select e.id, e.group_id, e.item, e.note,"
                        + " livestock_day(e.farm_id, e.observed_at) as given_on from livestock_events e"
                        + " join animal_groups g on g.id = e.group_id and g.species = any(?)"
                        + " where e.farm_id = ? and e.event_type = 'vaccination' and e.reference_id is null"
                        + " and not exists (select 1 from lvs_vaccinations v where v.event_id = e.id)"
                        + " order by e.observed_at desc, e.id",
                ps -> {
                    ps.setArray(1, ps.getConnection().createArrayOf("text", COVERED_SPECIES.toArray()));
                    ps.setObject(2, farmId);
                },
                (rs, i) -> new UnnamedShotDto(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                        rs.getString("item"), rs.getObject("given_on", LocalDate.class), rs.getString("note")));
    }

    // ------------------------------------------------------------------ due list

    /** The due list on the farm's today. */
    @Transactional(readOnly = true)
    public DueListDto due(UUID farmId) {
        return due(farmId, herdOnDay.today(farmId));
    }

    /**
     * One row per active tagged animal and one per herd with untagged heads, for the species a schedule covers.
     * {@code today} is the farm's day. Every table is read once, whatever the number of rows.
     */
    @Transactional(readOnly = true)
    public DueListDto due(UUID farmId, LocalDate today) {
        List<Schedule> active = schedules.active(farmId, today);
        if (active.isEmpty()) return new DueListDto(today, List.of(), List.of(), Map.of(), List.of());

        List<Herd> farmHerds = farmHerds(farmId);
        Map<UUID, List<Tagged>> animals = activeAnimals(farmId);
        Map<Target, List<VaccineRules.Shot>> shots = liveShots(farmId);
        Map<UUID, List<Birth>> births = untaggedBirths(farmId);
        Map<Target, LocalDate> postponed = postponements(farmId);

        List<DueRowDto> rows = new ArrayList<>();
        for (Schedule s : active) {
            for (Herd herd : farmHerds) {
                if (!s.species().contains(herd.species())) continue;
                List<Tagged> tagged = animals.getOrDefault(herd.id(), List.of());
                for (Tagged a : tagged) {
                    Target target = new Target(s.disease(), a.id());
                    LocalDate until = postponed.get(target);
                    rows.add(dueRow(s, herd, a, until, VaccineRules.animal(s, a.birthDate(), dam(s, a, shots),
                            shots.getOrDefault(target, List.of()), until, today)));
                }
                int untagged = herd.heads() - tagged.size();
                if (untagged > 0) {
                    Target target = new Target(s.disease(), herd.id());
                    LocalDate until = postponed.get(target);
                    rows.add(dueRow(s, herd, null, until, VaccineRules.untagged(s, untagged,
                            births.getOrDefault(herd.id(), List.of()), shots.getOrDefault(target, List.of()), until,
                            today)));
                }
            }
        }
        rows.sort(Comparator.<DueRowDto>comparingInt(row -> URGENCY.indexOf(State.valueOf(row.state())))
                .thenComparing(DueRowDto::dueOn, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DueRowDto::tag, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DueRowDto::groupName));
        Map<String, Integer> withdrawalDays = active.stream().filter(s -> s.withdrawalDays() != null)
                .collect(Collectors.toMap(Schedule::disease, Schedule::withdrawalDays));
        List<String> singleDose = active.stream().filter(s -> s.dose2GapDays() == null).map(Schedule::disease).toList();
        return new DueListDto(today, active.stream().map(Schedule::disease).toList(), rows, withdrawalDays, singleDose);
    }

    private static DueRowDto dueRow(Schedule s, Herd herd, Tagged a, LocalDate postponedUntil, Due due) {
        return new DueRowDto(s.disease(), herd.id(), herd.name(), a == null ? null : a.id(),
                a == null ? null : a.tag(), due.dose(), due.dueOn(), due.state().name(), due.covered(), due.needed(),
                due.missing(), due.state() == State.POSTPONED ? postponedUntil : null);
    }

    /** Without a recorded shot of the mother before the birth nothing is known: a missing record is no proof. */
    private static Dam dam(Schedule s, Tagged a, Map<Target, List<VaccineRules.Shot>> shots) {
        if (a.damId() == null) return Dam.UNKNOWN;
        boolean before = a.birthDate() != null && shots.getOrDefault(new Target(s.disease(), a.damId()), List.of())
                .stream().anyMatch(shot -> shot.givenOn().isBefore(a.birthDate()));
        return before ? Dam.VACCINATED : Dam.UNKNOWN;
    }

    private List<Herd> farmHerds(UUID farmId) {
        return jdbc.query("select g.id, g.name, g.species, g.initial_head + coalesce((select"
                        + " sum(livestock_head_delta(e)) from livestock_events e where e.group_id = g.id), 0) as heads"
                        + " from animal_groups g where g.farm_id = ?",
                (rs, i) -> new Herd(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("species"),
                        rs.getInt("heads")), farmId);
    }

    /** By the herd they stand in now. */
    private Map<UUID, List<Tagged>> activeAnimals(UUID farmId) {
        return jdbc.query("select id, group_id, tag, birth_date, dam_id from lvs_animals"
                                + " where farm_id = ? and status = 'active'",
                        (rs, i) -> new Tagged(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                                rs.getString("tag"), rs.getObject("birth_date", LocalDate.class),
                                rs.getObject("dam_id", UUID.class)), farmId)
                .stream().collect(Collectors.groupingBy(Tagged::groupId));
    }

    /** Newest live shot per disease for an animal, following its {@code previous_id} line across farms. */
    public record LastShot(String disease, String dose, LocalDate givenOn) {
    }

    public Map<UUID, List<LastShot>> lastShots(java.util.Collection<UUID> animalIds) {
        if (animalIds == null || animalIds.isEmpty()) return Map.of();
        UUID[] ids = animalIds.stream().distinct().toArray(UUID[]::new);
        Map<UUID, List<LastShot>> result = new HashMap<>();
        jdbc.query("with recursive line as ("
                        + "  select id as root_id, id as member_id, previous_id from lvs_animals where id = any(?)"
                        + "  union all"
                        + "  select l.root_id, a.id, a.previous_id from lvs_animals a join line l on a.id = l.previous_id"
                        + "), ranked as ("
                        + "  select distinct on (l.root_id, v.disease) l.root_id, v.disease, v.dose, v.given_on"
                        + "  from line l"
                        + "  join lvs_vaccination_animals va on va.animal_id = l.member_id"
                        + "  join lvs_vaccinations v on v.id = va.vaccination_id and v.voided_at is null"
                        + "  order by l.root_id, v.disease, v.given_on desc, v.created_at desc"
                        + ") select root_id, disease, dose, given_on from ranked order by root_id, disease",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("uuid", ids)),
                rs -> {
                    result.computeIfAbsent(rs.getObject("root_id", UUID.class), k -> new ArrayList<>())
                            .add(new LastShot(rs.getString("disease"), rs.getString("dose"),
                                    rs.getObject("given_on", LocalDate.class)));
                });
        return result;
    }

    /** Shots that are not voided, for the named animals (along {@code previous_id} across farms) and for the herd. */
    private Map<Target, List<VaccineRules.Shot>> liveShots(UUID farmId) {
        Map<Target, List<VaccineRules.Shot>> shots = new HashMap<>();
        Set<String> seenAnimalShots = new java.util.HashSet<>();
        jdbc.query(SHOTS + " and v.voided_at is null order by v.given_on, v.created_at", rs -> {
            UUID shotId = rs.getObject("id", UUID.class);
            String disease = rs.getString("disease");
            VaccineRules.Shot shot = new VaccineRules.Shot(rs.getString("dose"),
                    rs.getObject("given_on", LocalDate.class), rs.getInt("untagged_heads"),
                    rs.getInt("untagged_total"));
            if (shot.heads() > 0) {
                shots.computeIfAbsent(new Target(disease, rs.getObject("group_id", UUID.class)),
                        k -> new ArrayList<>()).add(shot);
            }
            for (UUID animal : (UUID[]) rs.getArray("animal_ids").getArray()) {
                if (seenAnimalShots.add(shotId + ":" + animal)) {
                    shots.computeIfAbsent(new Target(disease, animal), k -> new ArrayList<>()).add(shot);
                }
            }
        }, farmId);
        // One extra query for linked prior records (returns or arrivals from another farm, or dams with prior rows).
        jdbc.query("with recursive line as ("
                        + "  select id as root_id, previous_id as member_id from lvs_animals"
                        + "  where farm_id = ? and previous_id is not null"
                        + "  union all"
                        + "  select l.root_id, a.previous_id from lvs_animals a"
                        + "  join line l on a.id = l.member_id where a.previous_id is not null"
                        + ") select l.root_id, v.id as shot_id, v.disease, v.dose, v.given_on,"
                        + "  v.untagged_heads, v.untagged_total"
                        + " from line l"
                        + " join lvs_vaccination_animals va on va.animal_id = l.member_id"
                        + " join lvs_vaccinations v on v.id = va.vaccination_id and v.voided_at is null"
                        + " order by v.given_on, v.created_at",
                rs -> {
                    UUID rootId = rs.getObject("root_id", UUID.class);
                    UUID shotId = rs.getObject("shot_id", UUID.class);
                    if (!seenAnimalShots.add(shotId + ":" + rootId)) return;
                    String disease = rs.getString("disease");
                    VaccineRules.Shot shot = new VaccineRules.Shot(rs.getString("dose"),
                            rs.getObject("given_on", LocalDate.class), rs.getInt("untagged_heads"),
                            rs.getInt("untagged_total"));
                    shots.computeIfAbsent(new Target(disease, rootId), k -> new ArrayList<>()).add(shot);
                }, farmId);
        // Re-sort animal lists by given_on after merging prior-farm shots.
        shots.values().forEach(list -> list.sort(Comparator.comparing(VaccineRules.Shot::givenOn)));
        return shots;
    }

    /** Heads born per herd and day, less the tagged animals born there that day, also those that have left since. */
    private Map<UUID, List<Birth>> untaggedBirths(UUID farmId) {
        Map<UUID, List<Birth>> births = new HashMap<>();
        jdbc.query("select b.group_id, b.born_on, b.heads - (select count(*) from lvs_animals a"
                + "   where a.farm_id = b.farm_id and a.birth_date = b.born_on"
                + "   and (a.group_id = b.group_id or exists (select 1 from livestock_events t"
                + "     where t.group_id = b.group_id and t.animal_id = a.id and t.event_type = 'transfer_out')))"
                + " as untagged from (select e.farm_id, e.group_id,"
                + "   livestock_day(e.farm_id, e.observed_at) as born_on, sum(e.head) as heads"
                + "   from livestock_events e where e.farm_id = ? and e.event_type = 'birth'"
                + "   group by 1, 2, 3) b", rs -> {
            int heads = rs.getInt("untagged");
            if (heads > 0) {
                births.computeIfAbsent(rs.getObject("group_id", UUID.class), k -> new ArrayList<>())
                        .add(new Birth(rs.getObject("born_on", LocalDate.class), heads));
            }
        }, farmId);
        return births;
    }

    /** The newest postponement of each target, also when its date has passed. */
    private Map<Target, LocalDate> postponements(UUID farmId) {
        Map<Target, LocalDate> until = new HashMap<>();
        jdbc.query("select distinct on (disease, group_id, animal_id) disease,"
                + " coalesce(animal_id, group_id) as target_id, until_on from lvs_vaccine_postponements"
                + " where farm_id = ? order by disease, group_id, animal_id, created_at desc", rs -> {
            until.put(new Target(rs.getString("disease"), rs.getObject("target_id", UUID.class)),
                    rs.getObject("until_on", LocalDate.class));
        }, farmId);
        return until;
    }

    private VaccinationDto shot(UUID farmId, UUID id) {
        return jdbc.queryForObject(SHOTS + " and v.id = ?", VaccinationService::shotRow, farmId, id);
    }

    private static VaccinationDto shotRow(ResultSet rs, int row) throws SQLException {
        UUID[] animals = (UUID[]) rs.getArray("animal_ids").getArray();
        Timestamp voidedAt = rs.getTimestamp("voided_at");
        return new VaccinationDto(rs.getObject("id", UUID.class), rs.getObject("event_id", UUID.class),
                rs.getObject("group_id", UUID.class), rs.getString("disease"), rs.getString("dose"),
                rs.getString("vaccine"), rs.getString("batch_no"), rs.getObject("given_on", LocalDate.class),
                rs.getBoolean("elsewhere"), rs.getInt("untagged_left"), List.of(animals),
                rs.getBoolean("vaccine_expired"),
                voidedAt == null ? null : voidedAt.toInstant().atOffset(ZoneOffset.UTC), rs.getString("void_reason"));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Locks the shot's herd and the herds its animals stand in now, in id order like a move between herds, so the
     * two cannot deadlock.
     */
    private Set<UUID> lockHerds(UUID farmId, UUID groupId, Heads heads) {
        Set<UUID> ids = new TreeSet<>(herdOnDay.currentHerds(farmId, heads.animalIds()));
        ids.add(groupId);
        ids.forEach(id -> herds.lockGroup(farmId, id));
        return ids;
    }

    /** True for a retry of the same shot by the same user; any other use of the id is refused. */
    private boolean alreadyRecorded(UUID id, UUID groupId, UUID user) {
        List<Boolean> same = jdbc.queryForList("select e.group_id = ? and e.recorded_by = ?"
                        + " and exists (select 1 from lvs_vaccinations v where v.id = e.id)"
                        + " from livestock_events e where e.id = ?",
                Boolean.class, groupId, user, id);
        if (same.isEmpty()) return false;
        if (same.get(0)) return true;
        throw new ConflictException("event id already used");
    }

    private Checked check(UUID farmId, Shot s, Set<UUID> locked) {
        String species = herds.species(farmId, s.groupId());
        if (!DISEASE_SPECIES.get(s.disease()).contains(species)) {
            throw new ConflictException(s.disease() + " vaccination does not apply to " + species);
        }
        if (s.dose().equals("second") && isSingleDose(farmId, s.disease(), s.givenOn())) {
            throw new IllegalArgumentException("the " + s.disease() + " schedule has no second dose");
        }
        List<Animal> animals = herdOnDay.requireAnimals(farmId, s.groupId(), s.givenOn(), s.heads().animalIds());
        if (!animals.stream().map(Animal::groupId).allMatch(locked::contains)) {
            throw new ConflictException("an animal was moved just now; send the vaccination again");
        }
        // a shot given elsewhere may be older than the herd on this farm, so it is held against today's heads
        LocalDate countedOn = s.elsewhere() ? herdOnDay.today(farmId) : s.givenOn();
        int untaggedTotal = herdOnDay.untaggedHeads(s.groupId(), countedOn, s.heads().animalIds());
        if (s.heads().untagged() > untaggedTotal) {
            throw new ConflictException("only " + untaggedTotal + " untagged head in this group");
        }
        return new Checked(animals, untaggedTotal);
    }

    /** Without an active schedule on that day nothing is known about a second dose, so it is accepted. */
    private boolean isSingleDose(UUID farmId, String disease, LocalDate day) {
        return schedules.current(farmId, disease, day).filter(s -> s.dose2GapDays() == null).isPresent();
    }

    private void insertDetail(UUID farmId, UUID user, Shot s, int untaggedTotal, UUID invItemId) {
        jdbc.update("insert into lvs_vaccinations (id, event_id, farm_id, group_id, disease, dose, vaccine, batch_no,"
                        + " vaccine_expires_on, given_on, given_by, elsewhere, untagged_heads, untagged_total,"
                        + " inv_item_id, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                s.id(), s.eventId(), farmId, s.groupId(), s.disease(), s.dose(), s.vaccine(), s.batchNo(),
                s.vaccineExpiresOn(), s.givenOn(), s.givenBy(), s.elsewhere(), s.heads().untagged(), untaggedTotal,
                invItemId, user);
        jdbc.batchUpdate("insert into lvs_vaccination_animals (vaccination_id, animal_id, from_untagged)"
                        + " values (?,?,false)",
                s.heads().animalIds().stream().map(animal -> new Object[]{s.id(), animal}).toList());
    }

    private UUID resolveInvItemId(UUID farmId, String disease, LocalDate givenOn, UUID requestedItemId) {
        if (requestedItemId != null) return requestedItemId;
        List<UUID> found = jdbc.queryForList(
                "select inv_item_id from lvs_vaccine_schedules"
                        + " where farm_id = ? and disease = ? and valid_from <= ? and inv_item_id is not null"
                        + " order by valid_from desc, created_at desc limit 1",
                UUID.class, farmId, disease, givenOn);
        return found.isEmpty() ? null : found.get(0);
    }

    /** Deducts unheld FEFO doses when available; records shortfall without ever blocking a field shot. */
    private void recordStockDeduction(UUID farmId, UUID user, Shot s, UUID itemId) {
        int requestedDoses = s.heads().animalIds().size() + s.heads().untagged();
        if (itemId == null) {
            insertStockEntry(farmId, s.id(), "unlinked", null, requestedDoses, 0, false, user);
            return;
        }
        UUID orgId = farms.selectById(farmId).getOrganizationId();
        if (!modules.isEnabled(orgId, "inventory")) {
            insertStockEntry(farmId, s.id(), "inventory_off", itemId, requestedDoses, 0, false, user);
            return;
        }
        PartialIssue issued = inventory.issueAvailable(
                farmId, orgId, user, itemId, BigDecimal.valueOf(requestedDoses), "herd", s.groupId(), s.givenOn());
        int issuedDoses = issued.issued().intValue();
        for (UUID ledgerId : issued.ledgerIds()) {
            jdbc.update("insert into lvs_vaccination_ledger_links (farm_id, vaccination_id, inv_ledger_id)"
                    + " values (?, ?, ?)", farmId, s.id(), ledgerId);
        }
        String status = computeStockStatus(true, itemId, requestedDoses, issuedDoses);
        boolean heldPresent = "short".equals(status) && inventory.hasBlockedStock(farmId, itemId, s.givenOn());
        insertStockEntry(farmId, s.id(), status, itemId, requestedDoses, issuedDoses, heldPresent, user);
    }

    private void insertStockEntry(UUID farmId, UUID vaccinationId, String status, UUID itemId,
                                  int requestedDoses, int issuedDoses, boolean heldPresent, UUID user) {
        jdbc.update("insert into lvs_vaccination_stock_entries"
                        + " (farm_id, vaccination_id, status, item_id, requested_doses, issued_doses,"
                        + " held_stock_present, recorded_by) values (?, ?, ?, ?, ?, ?, ?, ?)",
                farmId, vaccinationId, status, itemId, requestedDoses, issuedDoses, heldPresent, user);
    }

    /** Computes vaccination stock status matching 072_feeding_stock.sql semantics. */
    static String computeStockStatus(boolean inventoryEnabled, UUID itemId, int requestedDoses, int issuedDoses) {
        if (itemId == null) return "unlinked";
        if (!inventoryEnabled) return "inventory_off";
        return issuedDoses >= requestedDoses ? "posted" : "short";
    }

    /** 30-day (or N-day) dose demand forecast aggregated against current unheld warehouse stock. */
    @Transactional(readOnly = true)
    public VaccinationDemandForecastDto demandForecast(UUID farmId, int horizonDays) {
        int days = Math.max(1, Math.min(90, horizonDays));
        DueListDto dueList = due(farmId);
        Map<String, UUID> itemByDisease = new HashMap<>();
        jdbc.query("select distinct on (disease) disease, inv_item_id from lvs_vaccine_schedules"
                        + " where farm_id = ? and valid_from <= ? and inv_item_id is not null"
                        + " order by disease, valid_from desc, created_at desc",
                rs -> {
                    itemByDisease.put(rs.getString("disease"), rs.getObject("inv_item_id", UUID.class));
                }, farmId, dueList.asOf());

        Map<UUID, BigDecimal> stockByItem = new HashMap<>();
        for (UUID itemId : itemByDisease.values()) {
            BigDecimal avail = jdbc.queryForObject(
                    "select coalesce(sum(qty_delta), 0) from inv_ledger where farm_id = ? and item_id = ?",
                    BigDecimal.class, farmId, itemId);
            stockByItem.put(itemId, avail == null ? BigDecimal.ZERO : avail.max(BigDecimal.ZERO));
        }
        return computeDemandForecast(dueList.asOf(), days, dueList.rows(), itemByDisease, stockByItem);
    }

    static VaccinationDemandForecastDto computeDemandForecast(LocalDate asOf, int horizonDays,
                                                              List<DueRowDto> rows,
                                                              Map<String, UUID> itemByDisease,
                                                              Map<UUID, BigDecimal> stockByItem) {
        LocalDate horizonEnd = asOf.plusDays(horizonDays);
        Map<String, Integer> requiredByDisease = new java.util.TreeMap<>();
        for (DueRowDto row : rows) {
            if (State.UP_TO_DATE.name().equals(row.state()) || State.POSTPONED.name().equals(row.state())) continue;
            if (row.dueOn() != null && row.dueOn().isAfter(horizonEnd)) continue;
            int needed = row.needed() != null ? row.needed() : (row.animalId() != null ? 1 : 0);
            int covered = row.covered() != null ? row.covered() : 0;
            int remaining = Math.max(0, needed - covered);
            if (remaining > 0) {
                requiredByDisease.merge(row.disease(), remaining, Integer::sum);
            }
        }
        List<VaccinationDemandItemDto> items = requiredByDisease.entrySet().stream()
                .map(e -> {
                    UUID itemId = itemByDisease.get(e.getKey());
                    BigDecimal avail = itemId == null ? null : stockByItem.getOrDefault(itemId, BigDecimal.ZERO);
                    BigDecimal shortfall = avail == null ? null
                            : BigDecimal.valueOf(e.getValue()).subtract(avail).max(BigDecimal.ZERO);
                    return new VaccinationDemandItemDto(e.getKey(), itemId, e.getValue(), avail, shortfall);
                })
                .toList();
        return new VaccinationDemandForecastDto(asOf, horizonDays, items);
    }

    /** An animal that was moved since the shot brings the withdrawal period to the herd it stands in now. */
    private void holdOtherHerds(UUID farmId, UUID user, Shot s, List<Animal> animals) {
        if (s.withdrawalDays() == null || s.withdrawalDays() == 0) return;
        Set<UUID> others = new TreeSet<>();
        for (Animal a : animals) {
            if (a.active() && !a.groupId().equals(s.groupId())) others.add(a.groupId());
        }
        for (UUID groupId : others) {
            // already held when the shot is named again after a void
            if (exists("select 1 from livestock_events where group_id = ? and reference_id = ?"
                    + " and event_type = 'vaccination'", groupId, s.eventId())) continue;
            herds.insertVaccination(farmId, groupId, UUID.randomUUID(), s.vaccine(), s.withdrawalDays(), s.note(),
                    s.at(), user, s.eventId());
        }
    }

    private boolean exists(String sql, Object... args) {
        return !jdbc.queryForList(sql, args).isEmpty();
    }

    private static Heads heads(List<UUID> animalIds, Integer untaggedHeads) {
        List<UUID> animals = animalIds == null ? List.of() : animalIds.stream().distinct().toList();
        int untagged = untaggedHeads == null ? 0 : untaggedHeads;
        if (animals.stream().anyMatch(Objects::isNull)) throw new IllegalArgumentException("animalIds has an empty id");
        if (untagged < 0) throw new IllegalArgumentException("untaggedHeads cannot be negative");
        if (animals.isEmpty() && untagged == 0) {
            throw new IllegalArgumentException("name at least one animal or one untagged head");
        }
        return new Heads(animals, untagged);
    }

    private static void requireCodes(String disease, String dose) {
        requireDisease(disease);
        if (dose == null || !DOSES.contains(dose)) throw new IllegalArgumentException("unknown dose: " + dose);
    }

    static void requireDisease(String disease) {
        if (disease == null || !DISEASE_SPECIES.containsKey(disease)) {
            throw new IllegalArgumentException("unknown disease: " + disease);
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("access denied");
    }
}
