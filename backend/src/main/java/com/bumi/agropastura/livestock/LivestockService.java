package com.bumi.agropastura.livestock;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.inventory.InventoryDtos.IssueRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.livestock.LivestockDtos.*;
import com.bumi.agropastura.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Herds, animals, head count ledger, weighing, feeding, breeding and grazing.
 * Rules: head count is the sum of the ledger and may never be negative on any date, and it may never
 * be lower than the number of registered active animals in the group. Every change locks the group row.
 */
@Service
@RequiredArgsConstructor
public class LivestockService {

    private static final Set<String> SPECIES = Set.of("cattle", "buffalo", "goat", "sheep", "pig", "horse",
            "rabbit", "chicken", "duck", "quail", "fish", "shrimp", "other");
    private static final Set<String> AQUATIC = Set.of("fish", "shrimp");
    private static final Set<String> PURPOSES = Set.of("meat", "dairy", "eggs", "wool", "breeding", "draft", "other");
    private static final Set<String> SEXES = Set.of("female", "male", "unknown");
    /** Events a caller may post directly; births and transfers have their own calls. */
    static final Set<String> HEAD_EVENTS = Set.of("opening", "purchase", "sale", "death", "cull", "adjustment");
    private static final Map<String, String> ANIMAL_STATUS = Map.of("sale", "sold", "death", "dead", "cull", "culled");

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final IdempotencyService idempotency;

    @Value("${bumi.livestock.aquaculture-enabled:false}")
    private boolean aquacultureEnabled;

    private record Group(UUID id, String species) {
    }

    private record Animal(UUID id, UUID groupId, String sex, String status) {
    }

    // ------------------------------------------------------------------ groups and animals

    @Transactional
    public UUID createGroup(UUID farmId, UUID orgId, UUID user, GroupRequest r) {
        requireOneOf(SPECIES, r.species(), "species");
        requireOneOf(PURPOSES, r.purpose(), "purpose");
        if (AQUATIC.contains(r.species()) && !aquacultureEnabled) {
            throw new AccessDeniedException("aquaculture is not enabled");
        }
        return jdbc.queryForObject(
                "insert into lvs_groups (organization_id, farm_id, code, name, species, purpose, created_by)"
                        + " values (?,?,?,?,?,?,?) returning id",
                UUID.class, orgId, farmId, r.code().trim(), r.name().trim(), r.species(), r.purpose(), user);
    }

    public List<GroupDto> groups(UUID farmId) {
        return jdbc.query(
                "select g.id, g.code, g.name, g.species, g.purpose,"
                        + " (select coalesce(sum(quantity), 0) from lvs_head_ledger l where l.group_id = g.id) heads,"
                        + " (select count(*) from lvs_animals a where a.group_id = g.id and a.status = 'active') tagged"
                        + " from lvs_groups g where g.farm_id = ? order by g.code",
                (rs, n) -> new GroupDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                        rs.getString("species"), rs.getString("purpose"), rs.getInt("heads"), rs.getInt("tagged")),
                farmId);
    }

    @Transactional
    public UUID registerAnimal(UUID farmId, UUID orgId, UUID user, AnimalRequest r) {
        Group group = lockGroup(farmId, r.groupId());
        if (registered(group.id()) >= headCount(group.id())) {
            throw conflict("every head in this group is already registered; record the head first");
        }
        requireParent(farmId, r.damId(), "female");
        requireParent(farmId, r.sireId(), "male");
        return insertAnimal(farmId, orgId, user, group.id(), r.tag(), r.rfid(), r.sex(), r.birthDate(),
                r.damId(), r.sireId());
    }

    public List<AnimalDto> animals(UUID farmId, UUID groupId) {
        RowMapper<AnimalDto> mapper = (rs, n) -> new AnimalDto(rs.getObject("id", UUID.class),
                rs.getObject("group_id", UUID.class), rs.getString("tag"), rs.getString("rfid"),
                rs.getString("sex"), rs.getObject("birth_date", LocalDate.class),
                rs.getObject("dam_id", UUID.class), rs.getObject("sire_id", UUID.class), rs.getString("status"));
        String sql = "select id, group_id, tag, rfid, sex, birth_date, dam_id, sire_id, status"
                + " from lvs_animals where farm_id = ?";
        return groupId == null
                ? jdbc.query(sql + " order by tag", mapper, farmId)
                : jdbc.query(sql + " and group_id = ? order by tag", mapper, farmId, groupId);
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
            requireNotFuture(r.eventDate());
            Group group = lockGroup(farmId, r.groupId());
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
            boolean removal = ANIMAL_STATUS.containsKey(r.eventType());
            UUID id = insertHead(farmId, group.id(), r.animalId(), r.eventType(),
                    removal ? -r.heads() : r.heads(), r.eventDate(), r.reason(), null, user);
            checkBalance(group.id());
            return new IdDto(id);
        });
    }

    @Transactional
    public IdDto move(UUID farmId, UUID user, MovementRequest r, String key) {
        return once(farmId, user, "livestock/movements", key, r, () -> {
            if (r.fromGroupId().equals(r.toGroupId())) {
                throw bad("from and to group must differ");
            }
            requireNotFuture(r.eventDate());
            // lock in id order so two opposite moves cannot deadlock
            boolean fromFirst = r.fromGroupId().compareTo(r.toGroupId()) < 0;
            Group first = lockGroup(farmId, fromFirst ? r.fromGroupId() : r.toGroupId());
            Group second = lockGroup(farmId, fromFirst ? r.toGroupId() : r.fromGroupId());
            if (!first.species().equals(second.species())) {
                throw conflict("cannot move animals between species");
            }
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
            insertHead(farmId, r.fromGroupId(), r.animalId(), "transfer_out", -r.heads(), r.eventDate(),
                    null, movement, user);
            insertHead(farmId, r.toGroupId(), r.animalId(), "transfer_in", r.heads(), r.eventDate(),
                    null, movement, user);
            checkBalance(r.fromGroupId());
            checkBalance(r.toGroupId());
            return new IdDto(movement);
        });
    }

    // ------------------------------------------------------------------ breeding

    @Transactional
    public UUID mate(UUID farmId, UUID user, MatingRequest r) {
        requireOneOf(Set.of("natural", "ai"), r.method(), "method");
        requireNotFuture(r.bredOn());
        Animal dam = activeAnimal(farmId, r.damId());
        requireParent(farmId, r.damId(), "female");
        requireParent(farmId, r.sireId(), "male");
        String species = lockGroup(farmId, dam.groupId()).species();
        return jdbc.queryForObject(
                "insert into lvs_matings (farm_id, dam_id, sire_id, bred_on, method, expected_due_on, recorded_by)"
                        + " values (?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.damId(), r.sireId(), r.bredOn(), r.method(),
                LivestockMath.expectedDue(species, r.bredOn()), user);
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

    /** Adds the live born to the dam's group and registers the tagged ones with lineage. */
    @Transactional
    public IdDto birth(UUID farmId, UUID orgId, UUID user, BirthRequest r, String key) {
        return once(farmId, user, "livestock/births", key, r, () -> {
            requireNotFuture(r.bornOn());
            List<Offspring> offspring = r.offspring() == null ? List.of() : r.offspring();
            if (offspring.size() > r.liveBorn()) {
                throw bad("more tagged offspring than live born");
            }
            Group group = lockGroup(farmId, activeAnimal(farmId, r.damId()).groupId());
            requireParent(farmId, r.damId(), "female");
            requireParent(farmId, r.sireId(), "male");
            UUID event = insertHead(farmId, group.id(), null, "birth", r.liveBorn(), r.bornOn(), null,
                    r.damId(), user);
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
            requireNotFuture(r.weighedOn());
            Group group = lockGroup(farmId, r.groupId());
            if (r.animalId() != null) {
                if (r.headCount() != 1 || !activeAnimal(farmId, r.animalId()).groupId().equals(group.id())) {
                    throw bad("an animal weighing is one head of this group");
                }
            } else if (r.headCount() > headCount(group.id())) {
                throw conflict("more heads weighed than the group holds");
            }
            return new IdDto(jdbc.queryForObject(
                    "insert into lvs_weighings (farm_id, group_id, animal_id, weighed_on, head_count,"
                            + " total_weight_kg, recorded_by) values (?,?,?,?,?,?,?) returning id",
                    UUID.class, farmId, group.id(), r.animalId(), r.weighedOn(), r.headCount(),
                    r.totalWeightKg(), user));
        });
    }

    @Transactional
    public UUID planRation(UUID farmId, UUID orgId, UUID user, RationRequest r) {
        Group group = lockGroup(farmId, r.groupId());
        kgFactor(orgId, r.itemId());
        return jdbc.queryForObject(
                "insert into lvs_ration_plans (farm_id, group_id, item_id, kg_per_head_day, valid_from, created_by)"
                        + " values (?,?,?,?,?,?) returning id",
                UUID.class, farmId, group.id(), r.itemId(), r.kgPerHeadDay(), r.validFrom(), user);
    }

    /** The plan in force today, one line per feed item. */
    public List<RationDto> ration(UUID farmId, UUID groupId) {
        requireGroup(farmId, groupId);
        BigDecimal heads = BigDecimal.valueOf(headCount(groupId));
        return jdbc.query(
                "select distinct on (p.item_id) p.item_id, i.code, p.kg_per_head_day, p.valid_from"
                        + " from lvs_ration_plans p join inv_items i on i.id = p.item_id"
                        + " where p.farm_id = ? and p.group_id = ? and p.valid_from <= ?"
                        + " order by p.item_id, p.valid_from desc, p.created_at desc",
                (rs, n) -> {
                    BigDecimal perHead = rs.getBigDecimal("kg_per_head_day");
                    return new RationDto(rs.getObject("item_id", UUID.class), rs.getString("code"), perHead,
                            rs.getObject("valid_from", LocalDate.class), perHead.multiply(heads));
                }, farmId, groupId, LocalDate.now());
    }

    /** Logs the feed and draws the same quantity from inventory, both or neither. */
    @Transactional
    public IdDto feed(UUID farmId, UUID orgId, UUID user, FeedingRequest r, String key) {
        return once(farmId, user, "livestock/feedings", key, r, () -> {
            requireNotFuture(r.fedOn());
            Group group = lockGroup(farmId, r.groupId());
            int heads = headCount(group.id());
            if (heads <= 0) {
                throw conflict("group has no animals to feed");
            }
            BigDecimal kg = r.quantity().multiply(kgFactor(orgId, r.itemId())).setScale(4, RoundingMode.HALF_UP);
            inventory.issue(farmId, orgId, user,
                    new IssueRequest(r.itemId(), r.quantity(), "herd", group.id(), null));
            return new IdDto(jdbc.queryForObject(
                    "insert into lvs_feeding_logs (farm_id, group_id, item_id, fed_on, quantity, quantity_kg,"
                            + " head_count, recorded_by) values (?,?,?,?,?,?,?,?) returning id",
                    UUID.class, farmId, group.id(), r.itemId(), r.fedOn(), r.quantity(), kg, heads, user));
        });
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
                "select weighed_on, sum(total_weight_kg) / sum(head_count) avg_kg from lvs_weighings"
                        + " where farm_id = ? and group_id = ? and animal_id is null"
                        + " group by weighed_on order by weighed_on",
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
                "select coalesce(sum(quantity_kg), 0) from lvs_feeding_logs"
                        + " where farm_id = ? and group_id = ? and fed_on > ? and fed_on <= ?",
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
        requireNotFuture(r.enteredOn());
        Group group = lockGroup(farmId, r.groupId());
        if (count("select count(*) from blocks where id = ? and farm_id = ?", r.blockId(), farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (count("select count(*) from lvs_grazing where group_id = ? and exited_on is null", group.id()) > 0) {
            throw conflict("group is still in a paddock; record the exit first");
        }
        return jdbc.queryForObject(
                "insert into lvs_grazing (farm_id, group_id, block_id, entered_on, recorded_by)"
                        + " values (?,?,?,?,?) returning id",
                UUID.class, farmId, group.id(), r.blockId(), r.enteredOn(), user);
    }

    @Transactional
    public GrazingDto exitPaddock(UUID farmId, UUID id, GrazingExitRequest r) {
        requireNotFuture(r.exitedOn());
        List<GrazingDto> rows = jdbc.query(
                "select id, group_id, block_id, entered_on, exited_on from lvs_grazing"
                        + " where id = ? and farm_id = ? for update",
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
        jdbc.update("update lvs_grazing set exited_on = ? where id = ?", r.exitedOn(), id);
        return new GrazingDto(g.id(), g.groupId(), g.blockId(), g.enteredOn(), r.exitedOn());
    }

    public List<GrazingDto> grazing(UUID farmId) {
        return jdbc.query("select id, group_id, block_id, entered_on, exited_on from lvs_grazing"
                + " where farm_id = ? order by entered_on desc", grazingRow(), farmId);
    }

    // ------------------------------------------------------------------ helpers

    private static RowMapper<GrazingDto> grazingRow() {
        return (rs, n) -> new GrazingDto(rs.getObject("id", UUID.class), rs.getObject("group_id", UUID.class),
                rs.getObject("block_id", UUID.class), rs.getObject("entered_on", LocalDate.class),
                rs.getObject("exited_on", LocalDate.class));
    }

    private IdDto once(UUID farmId, UUID user, String endpoint, String key, Object payload, Supplier<IdDto> action) {
        return idempotency.execute(farmId, user, endpoint, key, payload, 201, action, IdDto.class);
    }

    private Group lockGroup(UUID farmId, UUID groupId) {
        List<Group> rows = jdbc.query(
                "select id, species from lvs_groups where id = ? and farm_id = ? for update",
                (rs, n) -> new Group(rs.getObject("id", UUID.class), rs.getString("species")), groupId, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return rows.get(0);
    }

    private void requireGroup(UUID farmId, UUID groupId) {
        if (count("select count(*) from lvs_groups where id = ? and farm_id = ?", groupId, farmId) == 0) {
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

    private UUID insertHead(UUID farmId, UUID groupId, UUID animalId, String type, int quantity,
                            LocalDate date, String reason, UUID reference, UUID user) {
        return jdbc.queryForObject(
                "insert into lvs_head_ledger (farm_id, group_id, animal_id, event_type, quantity, event_date,"
                        + " reason, reference_id, recorded_by) values (?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, groupId, animalId, type, quantity, date, reason, reference, user);
    }

    /** Runs after the insert; the exception rolls the whole change back. */
    private void checkBalance(UUID groupId) {
        int lowest = count(
                "select coalesce(min(running), 0) from (select sum(sum(quantity)) over (order by event_date) running"
                        + " from lvs_head_ledger where group_id = ? group by event_date) t",
                groupId);
        if (lowest < 0) {
            throw conflict("head count would become negative");
        }
        if (headCount(groupId) < registered(groupId)) {
            throw conflict("head count would drop below the registered animals; name the animal");
        }
    }

    private int headCount(UUID groupId) {
        return count("select coalesce(sum(quantity), 0) from lvs_head_ledger where group_id = ?", groupId);
    }

    private int headCountOn(UUID groupId, LocalDate day) {
        return count("select coalesce(sum(quantity), 0) from lvs_head_ledger where group_id = ? and event_date <= ?",
                groupId, day);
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

    private static void requireNotFuture(LocalDate date) {
        if (date.isAfter(LocalDate.now())) {
            throw bad("date cannot be in the future");
        }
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
