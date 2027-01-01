package com.bumi.agropastura.livestock;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.inventory.InventoryDtos.IssueRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.livestock.LivestockDtos.*;
import com.bumi.agropastura.livestock.vaccine.VaccinationService;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Animals, head changes, weighing, feeding, breeding and grazing on the herds of {@code animal_groups}.
 * Every herd fact is a {@code livestock_events} row, the same ledger the mobile app writes, so head count,
 * quarantine and withdrawal rules are shared ({@link HerdEventService}). Every change locks the group row.
 */
@Service
@RequiredArgsConstructor
public class LivestockService {

    private static final Set<String> SEXES = Set.of("female", "male", "unknown");
    private static final Set<String> QURBAN_SPECIES = Set.of("cattle", "buffalo", "goat", "sheep");
    /** Events a caller may post directly; births and transfers have their own calls. */
    static final Set<String> HEAD_EVENTS = Set.of("purchase", "sale", "death", "cull", "adjustment");
    private static final Map<String, String> ANIMAL_STATUS = Map.of("sale", "sold", "death", "dead", "cull", "culled");
    /** API name to ledger name; the ledger already calls a death "mortality". */
    private static final Map<String, String> LEDGER_TYPE = Map.of("death", "mortality");

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;
    private final InventoryService inventory;
    private final IdempotencyService idempotency;
    private final HerdEventService herds;
    private final HerdLedger ledger;
    private final com.bumi.agropastura.service.WithdrawalAuditService audit;
    private final VaccinationService vaccinations;
    private final com.bumi.agropastura.service.FaunaRationTrigger rations;
    private final FeedingService feeding;
    private final LossReviewService losses;
    private final MotherCareReader mothers;

    private record Animal(UUID id, UUID groupId, String sex, String status) {
    }

    // ------------------------------------------------------------------ animals

    @Transactional
    public UUID registerAnimal(UUID farmId, UUID orgId, UUID user, AnimalRequest r) {
        HerdLedger.Group group = lockGroup(farmId, r.groupId());
        if (registered(group.id()) >= herds.headCount(group.id())) {
            throw conflict("every head in this group is already registered; record the head first");
        }
        requireParent(farmId, r.damId(), "female");
        requireParent(farmId, r.sireId(), "male");
        UUID animal = insertAnimal(farmId, orgId, user, group.id(), r.tag(), r.rfid(), r.sex(), r.birthDate(),
                r.damId(), r.sireId());
        if (r.vaccinationIds() != null) {
            vaccinations.carryOver(farmId, group.id(), animal, r.vaccinationIds());
        }
        return animal;
    }

    public List<AnimalDto> animals(UUID farmId, UUID groupId) {
        return animalsPage(farmId, groupId,
                com.bumi.agropastura.dto.PageResponse.MAX_LIMIT, 0).items();
    }

    public com.bumi.agropastura.dto.PageResponse<AnimalDto> animalsPage(
            UUID farmId, UUID groupId, int limit, int offset) {
        int safeLimit = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        RowMapper<AnimalDto> mapper = (rs, n) -> new AnimalDto(rs.getObject("id", UUID.class),
                rs.getObject("group_id", UUID.class), rs.getString("tag"), rs.getString("rfid"),
                rs.getString("sex"), rs.getObject("birth_date", LocalDate.class),
                rs.getObject("dam_id", UUID.class), rs.getObject("sire_id", UUID.class), rs.getString("status"), null);
        String where = groupId == null ? " where farm_id = ?" : " where farm_id = ? and group_id = ?";
        Object[] countArgs = groupId == null ? new Object[]{farmId} : new Object[]{farmId, groupId};
        Long totalObj = jdbc.queryForObject("select count(*) from lvs_animals" + where, Long.class, countArgs);
        long total = totalObj == null ? 0L : totalObj;
        Object[] dataArgs = groupId == null
                ? new Object[]{farmId, safeLimit, safeOffset}
                : new Object[]{farmId, groupId, safeLimit, safeOffset};
        String sql = "select id, group_id, tag, rfid, sex, birth_date, dam_id, sire_id, status"
                + " from lvs_animals" + where + " order by tag, id limit ? offset ?";
        List<AnimalDto> items = withMotherState(farmId, jdbc.query(sql, mapper, dataArgs));
        return com.bumi.agropastura.dto.PageResponse.of(items, safeLimit, safeOffset, total);
    }

    /** Adds the mother state of the female animals on a page with one query for all of them. */
    private List<AnimalDto> withMotherState(UUID farmId, List<AnimalDto> animals) {
        List<UUID> females = animals.stream().filter(a -> "female".equals(a.sex())).map(AnimalDto::id).toList();
        if (females.isEmpty()) return animals;
        LocalDate today = LocalDate.now(zone(farmId));
        Map<UUID, MotherCareReader.Dam> dams = mothers.dams(farmId, today, females);
        return animals.stream().map(a -> {
            MotherCareReader.Dam dam = dams.get(a.id());
            return dam == null ? a : new AnimalDto(a.id(), a.groupId(), a.tag(), a.rfid(), a.sex(), a.birthDate(),
                    a.damId(), a.sireId(), a.status(), dam.dto(today));
        }).toList();
    }

    public List<BlockDto> blocks(UUID farmId) {
        return jdbc.query("select id, code, name from blocks where farm_id = ? order by code",
                (rs, n) -> new BlockDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId);
    }

    // ------------------------------------------------------------------ head ledger

    @Transactional
    public IdDto headEvent(UUID farmId, UUID user, HeadEventRequest r, String key) {
        return once(farmId, user, "livestock/head-events", key, r, () -> {
            requireOneOf(HEAD_EVENTS, r.eventType(), "event type");
            boolean adjustment = "adjustment".equals(r.eventType());
            if (r.heads() == 0 || (!adjustment && r.heads() < 0)) {
                throw bad("heads must be positive; only an adjustment may be negative, never zero");
            }
            if (adjustment && (r.reason() == null || r.reason().isBlank())) {
                throw bad("an adjustment needs a reason");
            }
            if ("sale".equals(r.eventType())) {
                throw new com.bumi.agropastura.service.ConflictException(
                        "Sales are recorded as a trip by a supervisor on the web. / Penjualan dicatat sebagai perjalanan oleh supervisor di web.");
            }
            requireNotFuture(farmId, r.eventDate());
            HerdLedger.Group group = lockGroup(farmId, r.groupId());
            if ("cull".equals(r.eventType()) || (adjustment && r.heads() < 0)) {
                ledger.requireNotAway(group.id(), r.animalId(), Math.abs(r.heads()));
            }
            if (r.animalId() != null) {
                if (!ANIMAL_STATUS.containsKey(r.eventType()) || r.heads() != 1) {
                    throw bad("an animal can only be sold, die or be culled, one head at a time");
                }
                Animal a = activeAnimal(farmId, r.animalId());
                if (!a.groupId().equals(group.id())) {
                    throw conflict("animal is not in this group");
                }
                jdbc.update("update lvs_animals set status = ? where id = ?",
                        ANIMAL_STATUS.get(r.eventType()), a.id());
            }
            if ("cull".equals(r.eventType())) {
                // culling under quarantine is disease control; a treated animal must not be culled into food
                ledger.requireNoWithdrawal(farmId, group.id(), r.eventDate());
            }
            UUID id = insertEvent(farmId, group.id(), LEDGER_TYPE.getOrDefault(r.eventType(), r.eventType()),
                    r.heads(), r.animalId(), null, r.reason(), r.eventDate(), user);
            herds.checkBalance(group.id());
            if ("death".equals(r.eventType()) || "cull".equals(r.eventType())) {
                losses.onRecorded(farmId, LossType.CATTLE_DEATH, id, group.id(), r.eventDate(),
                        BigDecimal.valueOf(r.heads()), null, user);
            }
            if ("sale".equals(r.eventType()) || "cull".equals(r.eventType())) {
                audit.onLedgerEvent(farmId, at(farmId, r.eventDate()));
            }
            return new IdDto(id);
        });
    }

    @Transactional
    public IdDto move(UUID farmId, UUID user, MovementRequest r, String key) {
        return once(farmId, user, "livestock/movements", key, r, () -> {
            if (r.fromGroupId().equals(r.toGroupId())) {
                throw bad("from and to group must differ");
            }
            requireNotFuture(farmId, r.eventDate());
            // lock in id order so two opposite moves cannot deadlock
            boolean fromFirst = r.fromGroupId().compareTo(r.toGroupId()) < 0;
            HerdLedger.Group first = lockGroup(farmId, fromFirst ? r.fromGroupId() : r.toGroupId());
            HerdLedger.Group second = lockGroup(farmId, fromFirst ? r.toGroupId() : r.fromGroupId());
            if (!first.species().equals(second.species())) {
                throw conflict("cannot move animals between species");
            }
            // moving heads out must not launder a quarantine or a withdrawal period
            requireFreeToLeave(farmId, r.fromGroupId(), r.eventDate());
            ledger.requireNotAway(r.fromGroupId(), r.animalId(), r.heads());
            if (r.animalId() != null) {
                if (r.heads() != 1) {
                    throw bad("one animal is one head");
                }
                Animal a = activeAnimal(farmId, r.animalId());
                if (!a.groupId().equals(r.fromGroupId())) {
                    throw conflict("animal is not in the source group");
                }
                jdbc.update("update lvs_animals set group_id = ? where id = ?", r.toGroupId(), a.id());
            }
            UUID movement = UUID.randomUUID();
            insertEvent(farmId, r.fromGroupId(), "transfer_out", r.heads(), r.animalId(), movement, null,
                    r.eventDate(), user);
            insertEvent(farmId, r.toGroupId(), "transfer_in", r.heads(), r.animalId(), movement, null,
                    r.eventDate(), user);
            herds.checkBalance(r.fromGroupId());
            herds.checkBalance(r.toGroupId());
            audit.onLedgerEvent(farmId, at(farmId, r.eventDate()));
            return new IdDto(movement);
        });
    }

    // ------------------------------------------------------------------ breeding

    /** Resolved breeding traits for a herd on a given date (profile values stay null if unconfigured). */
    public record BreedingTraits(Integer gestationDays, Integer oestrousCycleDays, Integer dryOffDaysBeforeDue,
                                 Integer lactationDays, Integer weaningAgeDays, Integer rebreedAfterDays) {
        public BreedingTraits(Integer gestationDays, Integer oestrousCycleDays) {
            this(gestationDays, oestrousCycleDays, null, null, null, null);
        }
    }

    /** Trait columns of {@code species_profile_versions v}, in the order of {@link BreedingTraits}. */
    public static final String TRAIT_COLUMNS = "v.gestation_days, v.oestrous_cycle_days, v.dry_off_days_before_due,"
            + " v.lactation_days, v.weaning_age_days, v.rebreed_after_days";

    public static BreedingTraits traits(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BreedingTraits(
                (Integer) rs.getObject("gestation_days"),
                (Integer) rs.getObject("oestrous_cycle_days"),
                (Integer) rs.getObject("dry_off_days_before_due"),
                (Integer) rs.getObject("lactation_days"),
                (Integer) rs.getObject("weaning_age_days"),
                (Integer) rs.getObject("rebreed_after_days"));
    }

    /**
     * Resolution order:
     * 1. Dated herd_profile_assignments row active on {@code onDate} (even if its traits are NULL).
     * 2. Latest global species_profile_versions row matching {@code species_key = species} (even if its traits are NULL).
     * 3. Fallback LivestockMath species defaults for species without a seeded profile yet (buffalo, sheep, pig).
     */
    public BreedingTraits resolveBreedingTraits(UUID farmId, UUID groupId, String species, LocalDate onDate) {
        List<BreedingTraits> assigned = jdbc.query(
                "select " + TRAIT_COLUMNS
                        + " from herd_profile_assignments a"
                        + " join species_profile_versions v on v.id = a.species_profile_version_id"
                        + " where a.farm_id = ? and a.group_id = ? and a.effective_from <= ?"
                        + " order by a.effective_from desc, a.created_at desc, a.id desc"
                        + " limit 1",
                (rs, n) -> traits(rs),
                farmId, groupId, onDate);
        if (!assigned.isEmpty()) return assigned.get(0);

        List<BreedingTraits> global = jdbc.query(
                "select " + TRAIT_COLUMNS
                        + " from species_profiles p"
                        + " join species_profile_versions v on v.species_profile_id = p.id"
                        + " where p.organization_id is null and p.species_key = ?"
                        + " order by v.version desc"
                        + " limit 1",
                (rs, n) -> traits(rs),
                species);
        if (!global.isEmpty()) return global.get(0);

        return new BreedingTraits(
                LivestockMath.defaultGestationDays(species),
                LivestockMath.defaultHeatCycleDays(species));
    }

    @Transactional
    public UUID mate(UUID farmId, UUID user, MatingRequest r) {
        requireOneOf(Set.of("natural", "ai"), r.method(), "method");
        requireNotFuture(farmId, r.bredOn());
        Animal dam = activeAnimal(farmId, r.damId());
        requireParent(farmId, r.damId(), "female");
        requireParent(farmId, r.sireId(), "male");
        String species = lockGroup(farmId, dam.groupId()).species();
        BreedingTraits traits = resolveBreedingTraits(farmId, dam.groupId(), species, r.bredOn());
        return jdbc.queryForObject(
                "insert into lvs_matings (farm_id, dam_id, sire_id, bred_on, method, expected_due_on, recorded_by)"
                        + " values (?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.damId(), r.sireId(), r.bredOn(), r.method(),
                LivestockMath.expectedDueDate(r.bredOn(), traits.gestationDays()), user);
    }

    public List<MatingDto> matings(UUID farmId) {
        return jdbc.query(
                "select id, dam_id, sire_id, bred_on, method, expected_due_on from lvs_matings"
                        + " where farm_id = ? order by bred_on desc",
                (rs, n) -> new MatingDto(rs.getObject("id", UUID.class), rs.getObject("dam_id", UUID.class),
                        rs.getObject("sire_id", UUID.class), rs.getObject("bred_on", LocalDate.class),
                        rs.getString("method"), rs.getObject("expected_due_on", LocalDate.class)),
                farmId);
    }

    /** Records a pregnancy check on a mating. A wrong check is followed by a newer one; nothing is edited. */
    @Transactional
    public IdDto checkPregnancy(UUID farmId, UUID user, PregnancyCheckRequest r, String key) {
        return once(farmId, user, "livestock/pregnancy-checks", key, r, () -> {
            requireOneOf(Set.of("pregnant", "not_pregnant", "unsure"), r.result(), "result");
            requireOneOf(Set.of("palpation", "ultrasound", "observation", "other"), r.method(), "method");
            List<LocalDate> bredOn = jdbc.query("select bred_on from lvs_matings where id = ? and farm_id = ?",
                    (rs, n) -> rs.getObject("bred_on", LocalDate.class), r.matingId(), farmId);
            if (bredOn.isEmpty()) {
                throw new AccessDeniedException("access denied");
            }
            requireNotFuture(farmId, r.checkedOn());
            if (r.checkedOn().isBefore(bredOn.get(0))) {
                throw bad("a pregnancy check cannot be dated before the mating");
            }
            return new IdDto(jdbc.queryForObject(
                    "insert into lvs_pregnancy_checks (farm_id, mating_id, checked_on, result, method, note,"
                            + " recorded_by) values (?,?,?,?,?,?,?) returning id",
                    UUID.class, farmId, r.matingId(), r.checkedOn(), r.result(), r.method(), r.note(), user));
        });
    }

    /** Links an untagged litter birth event to close an open mating without mutating lvs_matings. */
    @Transactional
    public UUID linkMatingBirth(UUID farmId, UUID user, UUID matingId, UUID birthEventId) {
        if (jdbc.queryForList("select 1 from lvs_matings where id = ? and farm_id = ?",
                matingId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (jdbc.queryForList(
                "select 1 from livestock_events where id = ? and farm_id = ? and event_type = 'birth'",
                birthEventId, farmId).isEmpty()) {
            throw new IllegalArgumentException("birthEventId must refer to a birth event on this farm");
        }
        if (!jdbc.queryForList("select 1 from lvs_mating_birth_links where mating_id = ?",
                matingId).isEmpty()) {
            throw new ConflictException("mating is already closed by a birth event");
        }
        return jdbc.queryForObject(
                "insert into lvs_mating_birth_links (farm_id, mating_id, birth_event_id, linked_by)"
                        + " values (?, ?, ?, ?) returning id",
                UUID.class, farmId, matingId, birthEventId, user);
    }

    /** Next heat checks and expected births for dams with a recorded mating and no offspring since. */
    public List<BreedingEventDto> breedingCalendar(UUID farmId) {
        LocalDate asOf = LocalDate.now(zone(farmId));
        List<LivestockMath.MatingFact> facts = jdbc.query(
                "select m.id, m.dam_id, a.group_id, a.tag, g.species, m.bred_on, m.expected_due_on,"
                        + " (exists (select 1 from lvs_animals o where o.dam_id = m.dam_id and o.birth_date >= m.bred_on)"
                        + "  or exists (select 1 from lvs_mating_birth_links l where l.mating_id = m.id)) as delivered,"
                        + " (select c.result from lvs_pregnancy_checks c where c.farm_id = m.farm_id and c.mating_id = m.id"
                        + "  order by c.checked_on desc, c.created_at desc, c.id desc limit 1) as check_result"
                        + " from lvs_matings m join lvs_animals a on a.id = m.dam_id"
                        + " join animal_groups g on g.id = a.group_id and g.farm_id = a.farm_id"
                        + " where m.farm_id = ? and a.status = 'active' and m.bred_on >= ?"
                        + " order by m.bred_on desc, m.created_at desc",
                (rs, n) -> {
                    UUID groupId = rs.getObject("group_id", UUID.class);
                    String species = rs.getString("species");
                    LocalDate bredOn = rs.getObject("bred_on", LocalDate.class);
                    BreedingTraits traits = resolveBreedingTraits(farmId, groupId, species, bredOn);
                    return new LivestockMath.MatingFact(rs.getObject("id", UUID.class), rs.getObject("dam_id", UUID.class),
                            rs.getString("tag"), species, bredOn,
                            rs.getObject("expected_due_on", LocalDate.class), rs.getBoolean("delivered"),
                            traits.oestrousCycleDays(), rs.getString("check_result"));
                },
                farmId, asOf.minusDays(400));
        var calCfg = com.bumi.agropastura.settings.RuntimeCalcConfig.parseLivestockCalendar(
                com.bumi.agropastura.settings.RuntimeCalcConfig.forFarm(jdbc, "livestock.calendar", asOf, farmId).orElse(null));
        return LivestockMath.breedingCalendar(facts, asOf, calCfg.heatGraceDays(), calCfg.dueOverdueGraceDays());
    }

    /** Adds the live born to the dam's group and registers the tagged ones with lineage. */
    @Transactional
    public IdDto birth(UUID farmId, UUID orgId, UUID user, BirthRequest r, String key) {
        return once(farmId, user, "livestock/births", key, r, () -> {
            requireNotFuture(farmId, r.bornOn());
            List<Offspring> offspring = r.offspring() == null ? List.of() : r.offspring();
            if (offspring.size() > r.liveBorn()) {
                throw bad("more tagged offspring than live born");
            }
            HerdLedger.Group group = lockGroup(farmId, activeAnimal(farmId, r.damId()).groupId());
            requireParent(farmId, r.damId(), "female");
            requireParent(farmId, r.sireId(), "male");
            UUID event = insertEvent(farmId, group.id(), "birth", r.liveBorn(), null, r.damId(), null,
                    r.bornOn(), user);
            for (Offspring o : offspring) {
                insertAnimal(farmId, orgId, user, group.id(), o.tag(), o.rfid(), o.sex(), r.bornOn(),
                        r.damId(), r.sireId());
            }
            return new IdDto(event);
        });
    }

    // ------------------------------------------------------------------ weighing and feed

    @Transactional
    public IdDto weigh(UUID farmId, UUID user, WeighingRequest r, String key) {
        return once(farmId, user, "livestock/weighings", key, r, () -> {
            requireNotFuture(farmId, r.weighedOn());
            HerdLedger.Group group = lockGroup(farmId, r.groupId());
            if (r.animalId() != null) {
                if (r.headCount() != 1 || !activeAnimal(farmId, r.animalId()).groupId().equals(group.id())) {
                    throw bad("an animal weighing is one head of this group");
                }
            } else if (r.headCount() > herds.headCount(group.id())) {
                throw conflict("more heads weighed than the group holds");
            }
            com.bumi.agropastura.service.HerdEventService.requireOpen(jdbc, group.id(), r.weighedOn(), 0);
            // the ledger stores the average per head, as the mobile weighing form does
            BigDecimal average = r.totalWeightKg().divide(BigDecimal.valueOf(r.headCount()), 3, RoundingMode.HALF_UP);
            UUID eventId = jdbc.queryForObject(
                    "insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom,"
                            + " animal_id, observed_at, recorded_by)"
                            + " values (gen_random_uuid(),?,?,'weighing',?,?,'kg',?,?,?) returning id",
                    UUID.class, farmId, group.id(), r.headCount(), average, r.animalId(), at(farmId, r.weighedOn()), user);
            events.publish(farmId, DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", eventId,
                    Map.of("groupId", group.id(), "type", "weighing"));
            return new IdDto(eventId);
        });
    }

    @Transactional
    public UUID planRation(UUID farmId, UUID orgId, UUID user, RationRequest r) {
        HerdLedger.Group group = lockGroup(farmId, r.groupId());
        kgFactor(orgId, r.itemId());
        UUID plan = jdbc.queryForObject(
                "insert into lvs_ration_plans (farm_id, group_id, item_id, kg_per_head_day, valid_from, created_by)"
                        + " values (?,?,?,?,?,?) returning id",
                UUID.class, farmId, group.id(), r.itemId(), r.kgPerHeadDay(), r.validFrom(), user);
        rations.planChanged(farmId, group.id());
        return plan;
    }

    /** The plan in force today, one line per feed item. */
    public List<RationDto> ration(UUID farmId, UUID groupId) {
        requireGroup(farmId, groupId);
        BigDecimal heads = BigDecimal.valueOf(herds.headCount(groupId));
        return jdbc.query(
                "select distinct on (p.item_id) p.item_id, i.code, p.kg_per_head_day, p.valid_from"
                        + " from lvs_ration_plans p join inv_items i on i.id = p.item_id"
                        + " where p.farm_id = ? and p.group_id = ? and p.valid_from <= ?"
                        + " order by p.item_id, p.valid_from desc, p.created_at desc",
                (rs, n) -> {
                    BigDecimal perHead = rs.getBigDecimal("kg_per_head_day");
                    return new RationDto(rs.getObject("item_id", UUID.class), rs.getString("code"), perHead,
                            rs.getObject("valid_from", LocalDate.class), perHead.multiply(heads));
                }, farmId, groupId, LocalDate.now(zone(farmId)));
    }

    /** Logs the feed and draws available FEFO stock from inventory (or records shortfall). */
    @Transactional
    public FeedingDto feed(UUID farmId, UUID orgId, UUID user, FeedingRequest r) {
        requireNotFuture(farmId, r.fedOn());
        HerdLedger.Group group = lockGroup(farmId, r.groupId());
        int heads = herds.headCount(group.id());
        if (heads <= 0) {
            throw conflict("group has no animals to feed");
        }
        return feeding.record(farmId, orgId, user, new FeedingService.FeedingCommand(
                null, group.id(), r.itemId(), null, r.quantity(), null,
                at(farmId, r.fedOn()).toInstant().atOffset(zone(farmId).getRules().getOffset(java.time.Instant.now())),
                heads, null));
    }

    @Transactional
    public FeedingDto feed(UUID farmId, UUID orgId, UUID user, FeedingRequest r, String key) {
        return idempotency.executeAtomic(farmId, user, "POST /livestock/feedings", key, r, 201,
                () -> feed(farmId, orgId, user, r), FeedingDto.class);
    }

    /**
     * Group averages of the first and last weighing day. Gain uses the mean head count of those days;
     * feed counts from the day after the first weighing up to the last one.
     */
    public PerformanceDto performance(UUID farmId, UUID groupId) {
        requireGroup(farmId, groupId);
        record Day(LocalDate on, BigDecimal avgKg) {
        }
        List<Day> days = jdbc.query(
                "select livestock_day(farm_id, observed_at) weighed_on,"
                        + " coalesce(sum(quantity * head) / sum(head), avg(quantity)) avg_kg from livestock_events"
                        + " where farm_id = ? and group_id = ? and event_type = 'weighing' and animal_id is null"
                        + " and uom = 'kg' group by 1 order by 1",
                (rs, n) -> new Day(rs.getObject("weighed_on", LocalDate.class),
                        rs.getBigDecimal("avg_kg").setScale(3, RoundingMode.HALF_UP)),
                farmId, groupId);
        if (days.size() < 2) {
            Day only = days.isEmpty() ? new Day(null, null) : days.get(0);
            return new PerformanceDto(groupId, only.on(), only.on(), only.avgKg(), only.avgKg(), null, null, null);
        }
        Day first = days.get(0);
        Day last = days.get(days.size() - 1);
        BigDecimal feedKg = jdbc.queryForObject(
                "select coalesce(sum(quantity), 0) from livestock_events where farm_id = ? and group_id = ?"
                        + " and event_type = 'feeding' and uom = 'kg'"
                        + " and livestock_day(farm_id, observed_at) > ? and livestock_day(farm_id, observed_at) <= ?",
                BigDecimal.class, farmId, groupId, first.on(), last.on());
        BigDecimal meanHeads = BigDecimal.valueOf(headCountOn(groupId, first.on()) + headCountOn(groupId, last.on()))
                .divide(BigDecimal.valueOf(2));
        BigDecimal gainKg = last.avgKg().subtract(first.avgKg()).multiply(meanHeads);
        return new PerformanceDto(groupId, first.on(), last.on(), first.avgKg(), last.avgKg(),
                LivestockMath.averageDailyGain(first.avgKg(), first.on(), last.avgKg(), last.on()),
                feedKg, LivestockMath.feedConversion(feedKg, gainKg));
    }

    // ------------------------------------------------------------------ grazing

    @Transactional
    public UUID enterPaddock(UUID farmId, UUID user, GrazingRequest r) {
        requireNotFuture(farmId, r.enteredOn());
        HerdLedger.Group group = lockGroup(farmId, r.groupId());
        if (count("select count(*) from blocks where id = ? and farm_id = ?", r.blockId(), farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (count("select count(*) from lvs_grazing where group_id = ? and exited_on is null", group.id()) > 0) {
            throw conflict("group is still in a paddock; record the exit first");
        }
        return jdbc.queryForObject(
                "insert into lvs_grazing (farm_id, group_id, block_id, entered_on, rest_target_days, recorded_by)"
                        + " values (?,?,?,?,?,?) returning id",
                UUID.class, farmId, group.id(), r.blockId(), r.enteredOn(), r.restTargetDays(), user);
    }

    @Transactional
    public GrazingDto exitPaddock(UUID farmId, UUID id, GrazingExitRequest r) {
        requireNotFuture(farmId, r.exitedOn());
        List<GrazingDto> rows = jdbc.query(
                "select id, group_id, block_id, entered_on, exited_on, rest_target_days, residual_forage_kg_dm_ha"
                        + " from lvs_grazing where id = ? and farm_id = ? for update",
                grazingRow(), id, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        GrazingDto g = rows.get(0);
        if (g.exitedOn() != null) {
            if (g.exitedOn().equals(r.exitedOn())) {
                return g;
            }
            throw conflict("exit already recorded on " + g.exitedOn());
        }
        if (r.exitedOn().isBefore(g.enteredOn())) {
            throw bad("exit cannot be before entry");
        }
        jdbc.update(
                "update lvs_grazing set exited_on = ?, residual_forage_kg_dm_ha = ? where id = ?",
                r.exitedOn(), r.residualForageKgDmHa(), id);
        return new GrazingDto(g.id(), g.groupId(), g.blockId(), g.enteredOn(), r.exitedOn(),
                g.restTargetDays(), r.residualForageKgDmHa());
    }

    public List<GrazingDto> grazing(UUID farmId) {
        return jdbc.query(
                "select id, group_id, block_id, entered_on, exited_on, rest_target_days, residual_forage_kg_dm_ha"
                        + " from lvs_grazing where farm_id = ? order by entered_on desc",
                grazingRow(), farmId);
    }

    // ------------------------------------------------------------------ qurban planner

    @Transactional
    public QurbanPlanDto createQurbanPlan(UUID farmId, UUID user, QurbanPlanRequest r) {
        ZoneId zone = zone(farmId);
        if (r.targetDate().isBefore(LocalDate.now(zone))) {
            throw bad("target date cannot be in the past");
        }
        String species = r.species().trim().toLowerCase(Locale.ROOT);
        requireOneOf(QURBAN_SPECIES, species, "Qurban species");
        QurbanPlanDto plan = jdbc.queryForObject("""
                insert into lvs_qurban_plans
                    (farm_id, name, target_date, species, min_age_months, min_weight_kg, adg_kg_day, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?) returning *
                """, qurbanPlanRow(), farmId, r.name().trim(), r.targetDate(), species,
                r.minAgeMonths(), r.minWeightKg(), r.adgKgDay(), user);
        return withQurbanCandidates(farmId, plan, zone);
    }

    public List<QurbanPlanDto> qurbanPlans(UUID farmId) {
        ZoneId zone = zone(farmId);
        return jdbc.query("select * from lvs_qurban_plans where farm_id = ? order by target_date desc, created_at desc, id",
                        qurbanPlanRow(), farmId)
                .stream().map(p -> withQurbanCandidates(farmId, p, zone)).toList();
    }

    private static RowMapper<QurbanPlanDto> qurbanPlanRow() {
        return (rs, n) -> new QurbanPlanDto(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getObject("target_date", LocalDate.class), rs.getString("species"),
                rs.getInt("min_age_months"), rs.getBigDecimal("min_weight_kg"), rs.getBigDecimal("adg_kg_day"), List.of());
    }

    private QurbanPlanDto withQurbanCandidates(UUID farmId, QurbanPlanDto p, ZoneId zone) {
        return new QurbanPlanDto(p.id(), p.name(), p.targetDate(), p.species(), p.minAgeMonths(),
                p.minWeightKg(), p.adgKgDay(), qurbanCandidates(farmId, p, zone, null));
    }

    private List<QurbanCandidateDto> qurbanCandidates(UUID farmId, QurbanPlanDto p, ZoneId zone, UUID animalId) {
        LocalDate today = LocalDate.now(zone);
        LocalDate asOf = p.targetDate().isBefore(today) ? p.targetDate() : today;
        Timestamp cutoff = Timestamp.from(asOf.plusDays(1).atStartOfDay(zone).toInstant());
        String sql = """
                select a.id, a.tag, a.sex, a.birth_date, a.status, w.weighed_on, w.quantity,
                    r.id reservation_id, r.buyer_name
                from lvs_animals a join animal_groups g on g.id = a.group_id and g.farm_id = a.farm_id
                left join lateral (
                    select livestock_day(e.farm_id, e.observed_at) weighed_on, e.quantity
                    from livestock_events e
                    where e.farm_id = a.farm_id and e.animal_id = a.id and e.event_type = 'weighing'
                        and e.uom = 'kg' and e.quantity > 0 and e.observed_at < ?
                    order by e.observed_at desc, e.created_at desc, e.id desc limit 1
                ) w on true
                left join lvs_qurban_reservations r
                    on r.plan_id = ? and r.farm_id = a.farm_id and r.animal_id = a.id and r.status = 'reserved'
                where a.farm_id = ? and g.species = ? and (a.status = 'active' or r.id is not null)
                """;
        return jdbc.query(sql + (animalId == null ? " order by a.tag" : " and a.id = ? for update of a"),
                (rs, n) -> {
                    LocalDate birthDate = rs.getObject("birth_date", LocalDate.class);
                    Integer ageMonths = LivestockMath.ageMonths(birthDate, p.targetDate());
                    LocalDate weighedOn = rs.getObject("weighed_on", LocalDate.class);
                    BigDecimal current = rs.getBigDecimal("quantity");
                    BigDecimal projected = LivestockMath.projectedWeight(current, p.adgKgDay(), weighedOn, p.targetDate());
                    boolean fit = "active".equals(rs.getString("status")) && ageMonths != null && ageMonths >= p.minAgeMonths()
                            && projected != null && projected.compareTo(p.minWeightKg()) >= 0;
                    return new QurbanCandidateDto(rs.getObject("id", UUID.class), rs.getString("tag"),
                            rs.getString("sex"), birthDate, ageMonths, weighedOn, current, projected, fit,
                            rs.getObject("reservation_id", UUID.class),
                            rs.getString("buyer_name"));
                }, animalId == null ? new Object[]{cutoff, p.id(), farmId, p.species()}
                        : new Object[]{cutoff, p.id(), farmId, p.species(), animalId});
    }

    @Transactional
    public QurbanReservationDto reserveQurbanAnimal(UUID farmId, UUID user, QurbanReservationRequest r) {
        QurbanPlanDto plan = jdbc.query("select * from lvs_qurban_plans where id = ? and farm_id = ?",
                        qurbanPlanRow(), r.planId(), farmId).stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        ZoneId zone = zone(farmId);
        if (plan.targetDate().isBefore(LocalDate.now(zone))) {
            throw conflict("the Qurban target date has passed");
        }
        QurbanCandidateDto candidate = qurbanCandidates(farmId, plan, zone, r.animalId()).stream().findFirst()
                .orElseThrow(() -> conflict("animal is not eligible for this Qurban plan species"));
        if (!candidate.fit()) {
            throw conflict("animal does not meet the Qurban plan age or projected weight");
        }
        if (candidate.reservationId() != null) {
            throw conflict("animal already reserved");
        }
        return jdbc.query("""
                insert into lvs_qurban_reservations (farm_id, plan_id, animal_id, buyer_name, buyer_contact, created_by)
                values (?, ?, ?, ?, ?, ?)
                on conflict (plan_id, animal_id) where status = 'reserved' do nothing returning *
                """, qurbanReservationRow(), farmId, r.planId(), r.animalId(), r.buyerName().trim(),
                r.buyerContact() == null || r.buyerContact().isBlank() ? null : r.buyerContact().trim(), user)
                .stream().findFirst().orElseThrow(() -> conflict("animal already reserved"));
    }

    @Transactional
    public QurbanReservationDto cancelQurbanReservation(UUID farmId, UUID id) {
        return jdbc.query("""
                update lvs_qurban_reservations set status = 'cancelled'
                where id = ? and farm_id = ? and status = 'reserved' returning *
                """, qurbanReservationRow(), id, farmId).stream().findFirst()
                .orElseThrow(() -> conflict("reservation is not active on this farm"));
    }

    private static RowMapper<QurbanReservationDto> qurbanReservationRow() {
        return (rs, n) -> new QurbanReservationDto(rs.getObject("id", UUID.class),
                rs.getObject("plan_id", UUID.class), rs.getObject("animal_id", UUID.class),
                rs.getString("buyer_name"), rs.getString("buyer_contact"), rs.getString("status"));
    }

    // ------------------------------------------------------------------ helpers

    private static RowMapper<GrazingDto> grazingRow() {
        return (rs, n) -> new GrazingDto(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                rs.getObject("block_id", UUID.class), rs.getObject("entered_on", LocalDate.class),
                rs.getObject("exited_on", LocalDate.class),
                (Integer) rs.getObject("rest_target_days"),
                rs.getBigDecimal("residual_forage_kg_dm_ha"));
    }

    private IdDto once(UUID farmId, UUID user, String endpoint, String key, Object payload, Supplier<IdDto> action) {
        return idempotency.execute(farmId, user, endpoint, key, payload, 201, action, IdDto.class);
    }

    private HerdLedger.Group lockGroup(UUID farmId, UUID groupId) {
        return ledger.lockGroup(farmId, groupId);
    }

    private void requireGroup(UUID farmId, UUID groupId) {
        if (count("select count(*) from animal_groups where id = ? and farm_id = ?", groupId, farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private Animal animal(UUID farmId, UUID id) {
        List<Animal> rows = jdbc.query(
                "select id, group_id, sex, status from lvs_animals where id = ? and farm_id = ?",
                (rs, n) -> new Animal(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                        rs.getString("sex"), rs.getString("status")), id, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return rows.get(0);
    }

    private Animal activeAnimal(UUID farmId, UUID id) {
        Animal a = animal(farmId, id);
        if (!"active".equals(a.status())) {
            throw conflict("animal is " + a.status());
        }
        return a;
    }

    /** A parent may already have left the farm, but it must be of this farm and not the wrong sex. */
    private void requireParent(UUID farmId, UUID id, String sex) {
        if (id == null) {
            return;
        }
        String actual = animal(farmId, id).sex();
        if (!actual.equals(sex) && !actual.equals("unknown")) {
            throw conflict("animal is " + actual + ", expected " + sex);
        }
    }

    private UUID insertAnimal(UUID farmId, UUID orgId, UUID user, UUID groupId, String tag, String rfid,
                              String sex, LocalDate birthDate, UUID damId, UUID sireId) {
        requireOneOf(SEXES, sex, "sex");
        return jdbc.queryForObject(
                "insert into lvs_animals (organization_id, farm_id, group_id, tag, rfid, sex, birth_date,"
                        + " dam_id, sire_id, created_by) values (?,?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, orgId, farmId, groupId, tag.trim(),
                rfid == null || rfid.isBlank() ? null : rfid.trim(), sex, birthDate, damId, sireId, user);
    }

    private UUID insertEvent(UUID farmId, UUID groupId, String type, int head, UUID animalId, UUID reference,
                             String note, LocalDate date, UUID user) {
        return ledger.insertEvent(farmId, groupId, type, head, animalId, reference, null, note, date, user);
    }

    private ZoneId zone(UUID farmId) {
        return ledger.zone(farmId);
    }

    /** A date becomes now when it is the farm's today, otherwise noon of that day. */
    private Timestamp at(UUID farmId, LocalDate date) {
        return ledger.at(farmId, date);
    }

    private void requireFreeToLeave(UUID farmId, UUID groupId, LocalDate date) {
        ledger.requireFreeToLeave(farmId, groupId, date);
    }

    private int headCountOn(UUID groupId, LocalDate day) {
        return count("select g.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e"
                        + " where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0) from animal_groups g where g.id = ?",
                day, groupId);
    }

    private int registered(UUID groupId) {
        return count("select count(*) from lvs_animals where group_id = ? and status = 'active'", groupId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** Kilograms per one unit of the item. Feed must be measured by mass. */
    private BigDecimal kgFactor(UUID orgId, UUID itemId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select i.organization_id, u.dimension, u.to_base_factor from inv_items i"
                        + " join uom_definitions u on u.code = i.uom_code where i.id = ?", itemId);
        if (rows.isEmpty() || !orgId.equals(rows.get(0).get("organization_id"))) {
            throw new AccessDeniedException("access denied");
        }
        if (!"mass".equals(rows.get(0).get("dimension"))) {
            throw bad("feed items must use a mass unit");
        }
        return (BigDecimal) rows.get(0).get("to_base_factor");
    }

    private void requireNotFuture(UUID farmId, LocalDate date) {
        ledger.requireNotFuture(farmId, date);
    }

    private static void requireOneOf(Set<String> allowed, String value, String what) {
        if (!allowed.contains(value)) {
            throw bad("unknown " + what + ": " + value);
        }
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
