package com.bumi.agropastura.livestock;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

/**
 * Shared head-ledger writes and "may it leave" checks used by both {@link LivestockService} and
 * {@code livestock.trip}. Every caller must hold the herd lock(s) in UUID order first.
 */
@Component
@RequiredArgsConstructor
public class HerdLedger {

    private final JdbcTemplate jdbc;
    private final HerdEventService herds;
    private final DomainEventPublisher events;

    public record Group(UUID id, String species) {
    }

    public record Window(Timestamp from, Timestamp to) {
    }

    public ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    public LocalDate today(UUID farmId) {
        return LocalDate.now(zone(farmId));
    }

    public Group lockGroup(UUID farmId, UUID groupId) {
        herds.lockGroup(farmId, groupId);
        return new Group(groupId, jdbc.queryForObject("select species from animal_groups where id = ?",
                String.class, groupId));
    }

    public UUID insertEvent(UUID farmId, UUID groupId, String type, int head, UUID animalId, UUID reference,
                            UUID tripId, String note, LocalDate date, UUID user) {
        // the signs match livestock_head_delta
        boolean leaves = type.equals("mortality") || type.equals("sale") || type.equals("cull")
                || type.equals("transfer_out");
        boolean joins = type.equals("birth") || type.equals("purchase") || type.equals("transfer_in")
                || type.equals("adjustment");
        HerdEventService.requireOpen(jdbc, groupId, date, leaves ? -head : joins ? head : 0);
        UUID eventId = jdbc.queryForObject(
                "insert into livestock_events (id, farm_id, group_id, event_type, head, animal_id, reference_id,"
                        + " trip_id, note, observed_at, recorded_by) values (gen_random_uuid(),?,?,?,?,?,?,?,?,?,?)"
                        + " returning id",
                UUID.class, farmId, groupId, type, head, animalId, reference, tripId, note, at(farmId, date), user);
        events.publish(farmId, DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", eventId,
                Map.of("groupId", groupId, "type", type));
        return eventId;
    }

    /** A date becomes now when it is the farm's today, otherwise noon of that day. */
    public Timestamp at(UUID farmId, LocalDate date) {
        ZoneId z = zone(farmId);
        return date.equals(LocalDate.now(z))
                ? new Timestamp(System.currentTimeMillis())
                : Timestamp.from(date.atTime(12, 0).atZone(z).toInstant());
    }

    /** Now for today; for a past date the whole day, since the hour is unknown. */
    public Window window(UUID farmId, LocalDate date) {
        ZoneId z = zone(farmId);
        if (date.equals(LocalDate.now(z))) {
            Timestamp now = new Timestamp(System.currentTimeMillis());
            return new Window(now, now);
        }
        return new Window(Timestamp.from(date.atStartOfDay(z).toInstant()),
                Timestamp.from(date.plusDays(1).atStartOfDay(z).toInstant().minusMillis(1)));
    }

    public void requireNotFuture(UUID farmId, LocalDate date) {
        if (date.isAfter(today(farmId))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "date cannot be in the future");
        }
    }

    public void requireNotQuarantined(UUID farmId, UUID groupId, LocalDate date) {
        Window day = window(farmId, date);
        herds.requireNotQuarantined(groupId, day.from(), day.to());
    }

    public void requireNoWithdrawal(UUID farmId, UUID groupId, LocalDate date) {
        Window day = window(farmId, date);
        herds.requireNoWithdrawal(groupId, day.from(), day.to());
    }

    public void requireFreeToLeave(UUID farmId, UUID groupId, LocalDate date) {
        Window day = window(farmId, date);
        herds.requireNotQuarantined(groupId, day.from(), day.to());
        herds.requireNoWithdrawal(groupId, day.from(), day.to());
    }

    public boolean isQuarantined(UUID farmId, UUID groupId, LocalDate date) {
        try {
            requireNotQuarantined(farmId, groupId, date);
            return false;
        } catch (ConflictException e) {
            return true;
        }
    }

    public boolean isUnderWithdrawal(UUID farmId, UUID groupId, LocalDate date) {
        try {
            requireNoWithdrawal(farmId, groupId, date);
            return false;
        } catch (ConflictException e) {
            return true;
        }
    }

    /** Refuses removing an animal or untagged heads that are currently away on a there_and_back trip. */
    public void requireNotAway(UUID groupId, UUID animalId, int heads) {
        if (animalId != null) {
            Integer away = jdbc.queryForObject(
                    "select count(*) from lvs_trip_animals ta join lvs_trips t on t.id = ta.trip_id"
                            + " where ta.animal_id = ? and ta.open and t.status = 'left'"
                            + " and t.purpose = 'there_and_back'",
                    Integer.class, animalId);
            if (away != null && away > 0) {
                throw new ConflictException("animal is currently away on a there-and-back trip");
            }
            return;
        }
        int available = untaggedAvailable(groupId);
        if (heads > available) {
            throw new ConflictException("only " + available + " untagged head(s) available (others are tagged or away)");
        }
    }

    /** Untagged heads currently away on a left there_and_back trip. */
    public int untaggedAway(UUID groupId) {
        Integer away = jdbc.queryForObject(
                "select coalesce(sum(h.heads - h.came_back - h.arrived - h.lost), 0)"
                        + " from lvs_trip_heads h join lvs_trips t on t.id = h.trip_id"
                        + " where h.group_id = ? and t.status = 'left' and t.purpose = 'there_and_back'",
                Integer.class, groupId);
        return away == null ? 0 : away;
    }

    /** Head count minus active tagged animals minus untagged heads currently away. */
    public int untaggedAvailable(UUID groupId) {
        int total = herds.headCount(groupId);
        Integer tagged = jdbc.queryForObject(
                "select count(*) from lvs_animals where group_id = ? and status = 'active'",
                Integer.class, groupId);
        return total - (tagged == null ? 0 : tagged) - untaggedAway(groupId);
    }

    public int headCount(UUID groupId) {
        return herds.headCount(groupId);
    }

    public void checkBalance(UUID groupId) {
        herds.checkBalance(groupId);
    }

    /**
     * Creates a new active animal row linked via {@code previous_id} to an animal that has already left.
     * Copies tag (or uses {@code newTag}), RFID, sex, birth date, dam and sire.
     * Does not copy weights, matings, Qurban reservation or tracker.
     */
    public UUID insertLinkedAnimal(UUID oldAnimalId, UUID farmId, UUID groupId, String newTag,
                                   Timestamp since, UUID user) {
        return insertLinkedAnimal(oldAnimalId, farmId, groupId, newTag, false, null, since, user);
    }

    /** With {@code newRfidGiven}, the new row takes {@code newRfid} (null for none) instead of the old RFID. */
    public UUID insertLinkedAnimal(UUID oldAnimalId, UUID farmId, UUID groupId, String newTag,
                                   boolean newRfidGiven, String newRfid, Timestamp since, UUID user) {
        record Old(UUID orgId, String tag, String rfid, String sex, LocalDate birthDate,
                   UUID damId, UUID sireId, String status) {
        }
        Old old = jdbc.queryForObject(
                "select organization_id, tag, rfid, sex, birth_date, dam_id, sire_id, status"
                        + " from lvs_animals where id = ?",
                (rs, n) -> new Old(
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("tag"), rs.getString("rfid"), rs.getString("sex"),
                        rs.getObject("birth_date", LocalDate.class),
                        rs.getObject("dam_id", UUID.class),
                        rs.getObject("sire_id", UUID.class),
                        rs.getString("status")),
                oldAnimalId);
        if (old == null || "active".equals(old.status())) {
            throw new ConflictException("cannot link from an active animal record");
        }
        String tag = (newTag == null || newTag.isBlank()) ? old.tag() : newTag.trim();
        String rfid = newRfidGiven ? newRfid : old.rfid();
        Integer taken = jdbc.queryForObject(
                "select count(*) from lvs_animals where farm_id = ? and tag = ? and status = 'active'",
                Integer.class, farmId, tag);
        if (taken != null && taken > 0) {
            throw new ConflictException("tag already used on this farm: " + tag);
        }
        try {
            return jdbc.queryForObject(
                    "insert into lvs_animals (organization_id, farm_id, group_id, tag, rfid, sex, birth_date,"
                            + " dam_id, sire_id, status, previous_id, created_by, created_at, parent_colony_id)"
                            // a hive's parent is only known on the farm where it was split
                            + " values (?,?,?,?,?,?,?,?,?,'active',?,?,?,"
                            + " (select o.parent_colony_id from lvs_animals o where o.id = ? and o.farm_id = ?))"
                            + " returning id",
                    UUID.class, old.orgId(), farmId, groupId, tag, rfid, old.sex(), old.birthDate(),
                    old.damId(), old.sireId(), oldAnimalId, user, since, oldAnimalId, farmId);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("tag or RFID already active on this farm: " + tag);
        }
    }
}
