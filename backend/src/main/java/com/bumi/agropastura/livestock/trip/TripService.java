package com.bumi.agropastura.livestock.trip;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.livestock.HerdLedger;
import com.bumi.agropastura.livestock.trip.TripChecks.AnimalRow;
import com.bumi.agropastura.livestock.trip.TripChecks.HeadsRow;
import com.bumi.agropastura.livestock.trip.TripChecks.TripRef;
import com.bumi.agropastura.livestock.trip.TripDtos.*;
import com.bumi.agropastura.livestock.vaccine.VaccinationService;
import com.bumi.agropastura.livestock.vaccine.VaccinationService.LastShot;
import com.bumi.agropastura.service.AttachmentService;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Draft movement trips, papers, checks, leaving, closing, coming back, and cross-farm arrival.
 * Lock order everywhere: trip row first, then herds in Java UUID order, then animals.
 */
@Service
@RequiredArgsConstructor
public class TripService {

    private final JdbcTemplate jdbc;
    private final HerdLedger ledger;
    private final DomainEventPublisher events;
    private final TripChecks checks;
    private final VaccinationService vaccinations;
    private final AttachmentService attachments;
    private final IdempotencyService idempotency;
    private final com.bumi.agropastura.service.WithdrawalAuditService audit;
    private final ObjectMapper json;

    // ------------------------------------------------------------------ reads

    public List<DestinationFarmDto> destinations(UUID farmId, UUID orgId) {
        return jdbc.query("select id, name from farms where organization_id = ? and id <> ? order by name",
                (rs, i) -> new DestinationFarmDto(rs.getObject("id", UUID.class), rs.getString("name")),
                orgId, farmId);
    }

    public List<TripSummaryDto> list(UUID farmId, boolean all) {
        LocalDate today = ledger.today(farmId);
        String filter = all ? "" : " and (t.status in ('draft', 'left') or t.closed_on >= ?)";
        Object[] args = all ? new Object[]{farmId} : new Object[]{farmId, today.minusDays(90)};
        List<TripSummaryDto> out = new ArrayList<>();
        jdbc.query("select t.*,"
                        + " (select count(*) from lvs_trip_animals a where a.trip_id = t.id) +"
                        + " coalesce((select sum(h.heads) from lvs_trip_heads h where h.trip_id = t.id), 0) as total_heads"
                        + " from lvs_trips t where t.farm_id = ?" + filter
                        + " order by case t.status when 'left' then 0 when 'draft' then 1 when 'closed' then 2 else 3 end,"
                        + " coalesce(t.planned_on, t.left_on, t.created_at::date) desc, t.created_at desc",
                rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    String route = rs.getString("route");
                    LocalDate checkOn = rs.getObject("left_on", LocalDate.class);
                    if (checkOn == null) checkOn = rs.getObject("planned_on", LocalDate.class);
                    if (checkOn == null) checkOn = today;
                    List<PaperDto> papers = loadPapers(farmId, id, false);
                    out.add(new TripSummaryDto(
                            id, farmId, rs.getString("code"), rs.getString("purpose"), route,
                            rs.getString("species"), rs.getObject("dest_farm_id", UUID.class),
                            rs.getString("dest_name"), rs.getObject("planned_on", LocalDate.class),
                            rs.getObject("left_on", LocalDate.class), rs.getObject("closed_on", LocalDate.class),
                            rs.getString("status"), rs.getInt("total_heads"),
                            PaperRules.summaryState(route, papers, checkOn)));
                }, args);
        return out;
    }

    @Transactional(readOnly = true)
    public TripDto get(UUID farmId, UUID tripId, LocalDate on) {
        Map<String, Object> row = loadTripRow(farmId, tripId);
        LocalDate day = on != null ? on : defaultCheckDay(farmId, row);
        return toDto(farmId, row, day, true, true);
    }

    /** The list the phone keeps, each trip with its detail. */
    @Transactional(readOnly = true)
    public List<TripDto> openDetails(UUID farmId) {
        return list(farmId, false).stream().map(t -> get(farmId, t.id(), null)).toList();
    }

    /** Trips from another farm of the same organization destined for this farm, status {@code left}. */
    @Transactional(readOnly = true)
    public List<TripDto> arriving(UUID farmId, UUID orgId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from lvs_trips where dest_farm_id = ? and organization_id = ? and status = 'left'"
                        + " order by left_on, created_at",
                farmId, orgId);
        LocalDate today = ledger.today(farmId);
        return rows.stream()
                .map(row -> toDto((UUID) row.get("farm_id"), row, today, false, false))
                .toList();
    }

    // ------------------------------------------------------------------ draft create / edit / cancel

    @Transactional
    public TripDto create(UUID farmId, UUID orgId, UUID user, TripRequest r) {
        List<Map<String, Object>> existing = jdbc.queryForList(
                "select * from lvs_trips where id = ?", r.id());
        if (!existing.isEmpty()) {
            Map<String, Object> ex = existing.get(0);
            if (!farmId.equals(ex.get("farm_id"))) throw new AccessDeniedException("access denied");
            return get(farmId, r.id(), null);
        }
        String destName = validateDestination(farmId, orgId, r);
        List<UUID> animalIds = distinctIds(r.animalIds());
        List<HeadsRequest> untagged = normalizeHeads(r.untagged());
        String species = resolveSpecies(farmId, animalIds, untagged);
        String code = nextCode(farmId);

        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species,"
                        + " dest_farm_id, dest_name, dest_address, dest_regency, dest_province,"
                        + " vehicle_type, vehicle_plate, driver, planned_on, note, status, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'draft',?)",
                r.id(), orgId, farmId, code, r.purpose(), r.route(), species,
                r.destFarmId(), destName, blankToNull(r.destAddress()),
                blankToNull(r.destRegency()), blankToNull(r.destProvince()),
                blankToNull(r.vehicleType()), blankToNull(r.vehiclePlate()),
                blankToNull(r.driver()), r.plannedOn(), blankToNull(r.note()), user);
        replaceRoster(farmId, r.id(), animalIds, untagged, species);
        return get(farmId, r.id(), null);
    }

    @Transactional
    public TripDto update(UUID farmId, UUID orgId, UUID tripId, TripRequest r) {
        Map<String, Object> row = lockTrip(farmId, tripId);
        if (!"draft".equals(row.get("status"))) {
            throw new ConflictException("only a draft trip can be edited");
        }
        String destName = validateDestination(farmId, orgId, r);
        List<UUID> animalIds = distinctIds(r.animalIds());
        List<HeadsRequest> untagged = normalizeHeads(r.untagged());
        String species = resolveSpecies(farmId, animalIds, untagged);

        jdbc.update("update lvs_trips set purpose=?, route=?, species=?, dest_farm_id=?, dest_name=?,"
                        + " dest_address=?, dest_regency=?, dest_province=?, vehicle_type=?, vehicle_plate=?,"
                        + " driver=?, planned_on=?, note=? where id=? and farm_id=?",
                r.purpose(), r.route(), species, r.destFarmId(), destName,
                blankToNull(r.destAddress()), blankToNull(r.destRegency()), blankToNull(r.destProvince()),
                blankToNull(r.vehicleType()), blankToNull(r.vehiclePlate()),
                blankToNull(r.driver()), r.plannedOn(), blankToNull(r.note()), tripId, farmId);
        replaceRoster(farmId, tripId, animalIds, untagged, species);
        return get(farmId, tripId, null);
    }

    @Transactional
    public TripDto cancel(UUID farmId, UUID tripId) {
        Map<String, Object> row = lockTrip(farmId, tripId);
        String status = (String) row.get("status");
        if ("cancelled".equals(status)) return get(farmId, tripId, null);
        if (!"draft".equals(status)) throw new ConflictException("only a draft trip can be cancelled");
        jdbc.update("update lvs_trip_animals set open = false where trip_id = ?", tripId);
        jdbc.update("update lvs_trips set status = 'cancelled' where id = ?", tripId);
        return get(farmId, tripId, null);
    }

    // ------------------------------------------------------------------ papers

    @Transactional
    public PaperDto addPaper(UUID farmId, UUID user, UUID tripId, PaperRequest r) {
        Map<String, Object> row = lockTrip(farmId, tripId);
        if ("cancelled".equals(row.get("status"))) {
            throw new ConflictException("cannot add papers to a cancelled trip");
        }
        List<PaperDto> existing = loadPapers(farmId, tripId, true).stream()
                .filter(p -> p.id().equals(r.id())).toList();
        if (!existing.isEmpty()) return existing.get(0);

        String name = blankToNull(r.name());
        if ("other".equals(r.type()) && name == null) {
            throw bad("other paper type requires a name");
        }
        LocalDate issuedOn = r.issuedOn();
        LocalDate validUntil = r.validUntil();
        if ("vet_certificate".equals(r.type())) {
            if (issuedOn == null) throw bad("vet_certificate requires issuedOn");
            if (validUntil == null) validUntil = issuedOn.plusDays(PaperRules.VET_CERTIFICATE_VALID_DAYS);
            if (validUntil.isAfter(issuedOn.plusDays(PaperRules.VET_CERTIFICATE_VALID_DAYS))) {
                throw bad("vet_certificate validUntil cannot exceed issuedOn + 30 days");
            }
        }
        if (issuedOn != null && validUntil != null && validUntil.isBefore(issuedOn)) {
            throw bad("validUntil cannot be before issuedOn");
        }
        jdbc.update("insert into lvs_trip_papers (id, trip_id, farm_id, type, name, number, issuer,"
                        + " issued_on, valid_until, created_by) values (?,?,?,?,?,?,?,?,?,?)",
                r.id(), tripId, farmId, r.type(), name, blankToNull(r.number()), blankToNull(r.issuer()),
                issuedOn, validUntil, user);
        return loadPapers(farmId, tripId, true).stream()
                .filter(p -> p.id().equals(r.id())).findFirst().orElseThrow();
    }

    @Transactional
    public void deletePaper(UUID farmId, UUID tripId, UUID paperId) {
        Map<String, Object> row = lockTrip(farmId, tripId);
        if (!"draft".equals(row.get("status"))) {
            throw new ConflictException("papers can only be removed while the trip is a draft");
        }
        jdbc.update("delete from lvs_trip_papers where id = ? and trip_id = ? and farm_id = ?",
                paperId, tripId, farmId);
    }

    // ------------------------------------------------------------------ leave / close / came-back

    @Transactional
    public TripDto leave(UUID farmId, UUID orgId, UUID user, UUID tripId, LeaveRequest r, String key) {
        return idempotency.execute(farmId, user, "livestock/trips/" + tripId + "/leave", key, r, 200, () -> {
            Map<String, Object> row = lockTrip(farmId, tripId);
            String status = (String) row.get("status");
            if (!"draft".equals(status)) {
                throw new ConflictException("trip is already " + status);
            }
            ledger.requireNotFuture(farmId, r.on());

            List<UUID> animalIds = r.animalIds() != null ? distinctIds(r.animalIds())
                    : jdbc.queryForList("select animal_id from lvs_trip_animals where trip_id = ?", UUID.class, tripId);
            List<HeadsRequest> untagged = r.untagged() != null ? normalizeHeads(r.untagged())
                    : jdbc.query("select group_id, heads from lvs_trip_heads where trip_id = ?",
                            (rs, i) -> new HeadsRequest(rs.getObject("group_id", UUID.class), rs.getInt("heads")),
                            tripId);
            String species = (String) row.get("species");

            // Lock all involved herds in UUID order.
            Set<UUID> groupIds = new TreeSet<>();
            for (HeadsRequest h : untagged) groupIds.add(h.groupId());
            if (!animalIds.isEmpty()) {
                groupIds.addAll(jdbc.query("select distinct group_id from lvs_animals where farm_id = ? and id = any(?)",
                        ps -> {
                            ps.setObject(1, farmId);
                            ps.setArray(2, ps.getConnection().createArrayOf("uuid", animalIds.toArray()));
                        }, (rs, i) -> rs.getObject("group_id", UUID.class)));
            }
            groupIds.forEach(gid -> ledger.lockGroup(farmId, gid));

            replaceRoster(farmId, tripId, animalIds, untagged, species);

            List<AnimalRow> animalRows = loadAnimalRows(tripId);
            List<HeadsRow> headRows = loadHeadsRows(tripId);
            List<PaperDto> papers = loadPapers(farmId, tripId, false);
            TripRef ref = new TripRef(tripId, orgId, (String) row.get("purpose"), (String) row.get("route"), "draft");
            TripChecksDto result = checks.on(farmId, ref, r.on(), animalRows, headRows, papers);
            if (!result.blocks().isEmpty()) {
                throw new ConflictException("trip has blocking checks: "
                        + result.blocks().stream().map(Finding::code).distinct().collect(Collectors.joining(", ")));
            }
            Set<String> confirmed = r.confirmedWarnings() == null ? Set.of() : new HashSet<>(r.confirmedWarnings());
            List<String> unconfirmed = result.warnings().stream()
                    .map(Finding::code).distinct().filter(c -> !confirmed.contains(c)).toList();
            if (!unconfirmed.isEmpty()) {
                throw new ConflictException("the checks changed, look again: " + String.join(", ", unconfirmed));
            }

            String purpose = (String) row.get("purpose");
            String nextStatus;
            boolean closeOnLeave = false;
            if ("sale".equals(purpose) || "slaughter".equals(purpose)) {
                for (AnimalRow a : animalRows) {
                    jdbc.update("update lvs_animals set status = 'sold' where id = ?", a.animalId());
                    ledger.insertEvent(farmId, a.groupId(), "sale", 1, a.animalId(), null, tripId,
                            purpose + " trip " + row.get("code"), r.on(), user);
                }
                for (HeadsRow h : headRows) {
                    ledger.insertEvent(farmId, h.groupId(), "sale", h.heads(), null, null, tripId,
                            purpose + " trip " + row.get("code"), r.on(), user);
                }
                jdbc.update("update lvs_trip_animals set open = false where trip_id = ?", tripId);
                nextStatus = "closed";
                closeOnLeave = true;
            } else if ("own_farm".equals(purpose)) {
                for (AnimalRow a : animalRows) {
                    jdbc.update("update lvs_animals set status = 'moved' where id = ?", a.animalId());
                    ledger.insertEvent(farmId, a.groupId(), "transfer_out", 1, a.animalId(), null, tripId,
                            "own_farm trip " + row.get("code"), r.on(), user);
                }
                for (HeadsRow h : headRows) {
                    ledger.insertEvent(farmId, h.groupId(), "transfer_out", h.heads(), null, null, tripId,
                            "own_farm trip " + row.get("code"), r.on(), user);
                }
                nextStatus = "left";
            } else {
                // there_and_back: ledger untouched, animals stay active and open
                nextStatus = "left";
            }

            if (!"there_and_back".equals(purpose)) {
                groupIds.forEach(ledger::checkBalance);
                audit.onLedgerEvent(farmId, ledger.at(farmId, r.on()));
            }
            jdbc.update("update lvs_trips set status=?, left_on=?, left_by=?, left_warnings=?::jsonb,"
                            + " closed_on=?, closed_by=? where id=?",
                    nextStatus, r.on(), user, toJson(result.warnings()),
                    closeOnLeave ? r.on() : null, closeOnLeave ? user : null, tripId);
            return get(farmId, tripId, r.on());
        }, TripDto.class);
    }

    @Transactional
    public TripDto close(UUID farmId, UUID user, UUID tripId, CloseRequest r, String key) {
        return idempotency.execute(farmId, user, "livestock/trips/" + tripId + "/close", key, r, 200, () -> {
            Map<String, Object> row = lockTrip(farmId, tripId);
            if (!"there_and_back".equals(row.get("purpose"))) {
                throw new ConflictException("only a there_and_back trip can be closed here");
            }
            if (!"left".equals(row.get("status"))) {
                throw new ConflictException("trip is not in status left");
            }
            LocalDate leftOn = toLocalDate(row.get("left_on"));
            ledger.requireNotFuture(farmId, r.on());
            if (r.on().isBefore(leftOn)) throw bad("close date cannot be before left date");
            jdbc.update("update lvs_trip_animals set open = false where trip_id = ?", tripId);
            jdbc.update("update lvs_trips set status = 'closed', closed_on = ?, closed_by = ? where id = ?",
                    r.on(), user, tripId);
            return get(farmId, tripId, r.on());
        }, TripDto.class);
    }

    @Transactional
    public TripDto cameBack(UUID farmId, UUID user, UUID tripId, CameBackRequest r, String key) {
        return idempotency.execute(farmId, user, "livestock/trips/" + tripId + "/came-back", key, r, 200, () -> {
            Map<String, Object> row = lockTrip(farmId, tripId);
            String purpose = (String) row.get("purpose");
            String status = (String) row.get("status");
            if ("there_and_back".equals(purpose)) {
                throw new ConflictException("use close for a there_and_back trip");
            }
            if (!"left".equals(status) && !"closed".equals(status)) {
                throw new ConflictException("trip has not left");
            }
            LocalDate today = ledger.today(farmId);
            Timestamp since = ledger.at(farmId, today);
            List<ReturnedAnimal> retAnimals = r.animals() == null ? List.of() : r.animals();
            List<HeadsRequest> retHeads = r.untagged() == null ? List.of() : normalizeHeads(r.untagged());

            Set<UUID> groupIds = new TreeSet<>();
            for (HeadsRequest h : retHeads) groupIds.add(h.groupId());
            if (!retAnimals.isEmpty()) {
                List<UUID> ids = retAnimals.stream().map(ReturnedAnimal::animalId).toList();
                groupIds.addAll(jdbc.query("select distinct group_id from lvs_trip_animals where trip_id = ? and animal_id = any(?)",
                        ps -> {
                            ps.setObject(1, tripId);
                            ps.setArray(2, ps.getConnection().createArrayOf("uuid", ids.toArray()));
                        }, (rs, i) -> rs.getObject("group_id", UUID.class)));
            }
            groupIds.forEach(gid -> ledger.lockGroup(farmId, gid));

            for (ReturnedAnimal ra : retAnimals) {
                List<Map<String, Object>> ta = jdbc.queryForList(
                        "select group_id, outcome from lvs_trip_animals where trip_id = ? and animal_id = ?",
                        tripId, ra.animalId());
                if (ta.isEmpty()) throw new AccessDeniedException("animal not on this trip");
                if (ta.get(0).get("outcome") != null) {
                    throw new ConflictException("animal already has an outcome");
                }
                UUID groupId = (UUID) ta.get(0).get("group_id");
                UUID newId = ledger.insertLinkedAnimal(ra.animalId(), farmId, groupId, ra.newTag(), since, user);
                jdbc.update("update lvs_trip_animals set open = false, outcome = 'came_back',"
                                + " outcome_reason = ?, new_animal_id = ? where trip_id = ? and animal_id = ?",
                        r.reason().trim(), newId, tripId, ra.animalId());
                ledger.insertEvent(farmId, groupId, "adjustment", 1, newId, null, tripId,
                        "came back: " + r.reason().trim(), today, user);
            }
            for (HeadsRequest h : retHeads) {
                List<Map<String, Object>> th = jdbc.queryForList(
                        "select heads, came_back, arrived, lost from lvs_trip_heads where trip_id = ? and group_id = ?",
                        tripId, h.groupId());
                if (th.isEmpty()) throw new AccessDeniedException("group not on this trip");
                int left = ((Number) th.get(0).get("heads")).intValue()
                        - ((Number) th.get(0).get("came_back")).intValue()
                        - ((Number) th.get(0).get("arrived")).intValue()
                        - ((Number) th.get(0).get("lost")).intValue();
                if (h.heads() > left) throw new ConflictException("only " + left + " untagged head(s) still away");
                jdbc.update("update lvs_trip_heads set came_back = came_back + ? where trip_id = ? and group_id = ?",
                        h.heads(), tripId, h.groupId());
                ledger.insertEvent(farmId, h.groupId(), "adjustment", h.heads(), null, null, tripId,
                        "came back: " + r.reason().trim(), today, user);
            }

            // Close own_farm trip when everything came back.
            if ("own_farm".equals(purpose) && "left".equals(status)) {
                Integer openAnimals = jdbc.queryForObject(
                        "select count(*) from lvs_trip_animals where trip_id = ? and open", Integer.class, tripId);
                Integer remainingHeads = jdbc.queryForObject(
                        "select coalesce(sum(heads - came_back - arrived - lost), 0) from lvs_trip_heads where trip_id = ?",
                        Integer.class, tripId);
                if ((openAnimals == null || openAnimals == 0) && (remainingHeads == null || remainingHeads == 0)) {
                    jdbc.update("update lvs_trips set status = 'closed', closed_on = ?, closed_by = ? where id = ?",
                            today, user, tripId);
                }
            }
            return get(farmId, tripId, today);
        }, TripDto.class);
    }

    // ------------------------------------------------------------------ cross-farm arrival

    @Transactional
    public TripDto arrive(UUID receivingFarmId, UUID orgId, UUID user, UUID tripId, ArriveRequest r, String key) {
        return idempotency.execute(receivingFarmId, user, "livestock/trips/" + tripId + "/arrive", key, r, 200, () -> {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select * from lvs_trips where id = ? and dest_farm_id = ? and organization_id = ? for update",
                    tripId, receivingFarmId, orgId);
            if (rows.isEmpty()) throw new AccessDeniedException("access denied");
            Map<String, Object> row = rows.get(0);
            if (!"left".equals(row.get("status"))) {
                throw new ConflictException("trip is not in status left");
            }
            LocalDate leftOn = toLocalDate(row.get("left_on"));
            ledger.requireNotFuture(receivingFarmId, r.on());
            if (r.on().isBefore(leftOn)) throw bad("arrival date cannot be before left date");

            HerdLedger.Group toGroup = ledger.lockGroup(receivingFarmId, r.toGroupId());
            if (!toGroup.species().equals(row.get("species"))) {
                throw new ConflictException("receiving herd species does not match trip species");
            }

            Timestamp since = ledger.at(receivingFarmId, r.on());
            List<ArrivedAnimal> answers = r.animals() == null ? List.of() : r.animals();
            Map<UUID, ArrivedAnimal> byAnimal = answers.stream()
                    .collect(Collectors.toMap(ArrivedAnimal::animalId, a -> a, (a, b) -> b));
            List<AnimalRow> openAnimals = jdbc.query(
                    "select animal_id, group_id from lvs_trip_animals where trip_id = ? and open",
                    (rs, i) -> new AnimalRow(rs.getObject("animal_id", UUID.class), rs.getObject("group_id", UUID.class)),
                    tripId);
            for (AnimalRow oa : openAnimals) {
                ArrivedAnimal ans = byAnimal.get(oa.animalId());
                if (ans == null) throw bad("missing outcome for animal " + oa.animalId());
                if (("died".equals(ans.outcome()) || "missing".equals(ans.outcome()))
                        && (ans.reason() == null || ans.reason().isBlank())) {
                    throw bad("reason required when animal died or is missing");
                }
                if ("arrived".equals(ans.outcome())) {
                    UUID newId = ledger.insertLinkedAnimal(oa.animalId(), receivingFarmId, toGroup.id(),
                            ans.newTag(), since, user);
                    ledger.insertEvent(receivingFarmId, toGroup.id(), "transfer_in", 1, newId, null, tripId,
                            "arrived from trip " + row.get("code"), r.on(), user);
                    jdbc.update("update lvs_trip_animals set open = false, outcome = 'arrived',"
                                    + " outcome_reason = ?, new_animal_id = ? where trip_id = ? and animal_id = ?",
                            blankToNull(ans.reason()), newId, tripId, oa.animalId());
                } else {
                    jdbc.update("update lvs_trip_animals set open = false, outcome = ?,"
                                    + " outcome_reason = ? where trip_id = ? and animal_id = ?",
                            ans.outcome(), ans.reason().trim(), tripId, oa.animalId());
                }
            }

            List<ArrivedHeads> headAnswers = r.untagged() == null ? List.of() : r.untagged();
            Map<UUID, ArrivedHeads> byGroup = headAnswers.stream()
                    .collect(Collectors.toMap(ArrivedHeads::fromGroupId, h -> h, (a, b) -> b));
            List<Map<String, Object>> headRows = jdbc.queryForList(
                    "select group_id, heads, came_back, arrived, lost from lvs_trip_heads where trip_id = ?", tripId);
            for (Map<String, Object> hr : headRows) {
                UUID fg = (UUID) hr.get("group_id");
                int remaining = ((Number) hr.get("heads")).intValue()
                        - ((Number) hr.get("came_back")).intValue()
                        - ((Number) hr.get("arrived")).intValue()
                        - ((Number) hr.get("lost")).intValue();
                if (remaining == 0) continue;
                ArrivedHeads ans = byGroup.get(fg);
                if (ans == null) throw bad("missing arrived head count for group " + fg);
                if (ans.arrived() < 0 || ans.arrived() > remaining) {
                    throw bad("arrived heads must be between 0 and " + remaining);
                }
                int lost = remaining - ans.arrived();
                if (lost > 0 && (ans.reason() == null || ans.reason().isBlank())) {
                    throw bad("reason required for lost heads");
                }
                if (ans.arrived() > 0) {
                    ledger.insertEvent(receivingFarmId, toGroup.id(), "transfer_in", ans.arrived(), null, null,
                            tripId, "arrived from trip " + row.get("code"), r.on(), user);
                }
                jdbc.update("update lvs_trip_heads set arrived = arrived + ?, lost = lost + ?,"
                                + " lost_reason = ? where trip_id = ? and group_id = ?",
                        ans.arrived(), lost, blankToNull(ans.reason()), tripId, fg);
            }

            jdbc.update("update lvs_trips set status = 'closed', closed_on = ?, closed_by = ? where id = ?",
                    r.on(), user, tripId);
            events.publish(receivingFarmId, DomainEventPublisher.TRIP_ARRIVED, "livestock_trip", tripId, Map.of());
            return toDto((UUID) row.get("farm_id"), jdbc.queryForMap("select * from lvs_trips where id = ?", tripId),
                    r.on(), false, false);
        }, TripDto.class);
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> loadTripRow(UUID farmId, UUID tripId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from lvs_trips where id = ? and farm_id = ?", tripId, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    private Map<String, Object> lockTrip(UUID farmId, UUID tripId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from lvs_trips where id = ? and farm_id = ? for update", tripId, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    private String validateDestination(UUID farmId, UUID orgId, TripRequest r) {
        if ("own_farm".equals(r.purpose())) {
            if (r.destFarmId() == null) throw bad("own_farm trip requires destFarmId");
            if (r.destFarmId().equals(farmId)) throw bad("destination farm must differ from this farm");
            List<String> names = jdbc.queryForList(
                    "select name from farms where id = ? and organization_id = ?",
                    String.class, r.destFarmId(), orgId);
            if (names.isEmpty()) throw new AccessDeniedException("access denied");
            return names.get(0);
        }
        if (r.destFarmId() != null) throw bad("destFarmId is only allowed for own_farm trips");
        return blankToNull(r.destName());
    }

    private String resolveSpecies(UUID farmId, List<UUID> animalIds, List<HeadsRequest> untagged) {
        if (animalIds.isEmpty() && untagged.isEmpty()) {
            throw bad("select at least one animal or untagged head");
        }
        Set<String> species = new HashSet<>();
        if (!animalIds.isEmpty()) {
            species.addAll(jdbc.query(
                    "select g.species from lvs_animals a join animal_groups g on g.id = a.group_id"
                            + " where a.farm_id = ? and a.id = any(?)",
                    ps -> {
                        ps.setObject(1, farmId);
                        ps.setArray(2, ps.getConnection().createArrayOf("uuid", animalIds.toArray()));
                    }, (rs, i) -> rs.getString(1)));
        }
        if (!untagged.isEmpty()) {
            UUID[] gids = untagged.stream().map(HeadsRequest::groupId).toArray(UUID[]::new);
            species.addAll(jdbc.query(
                    "select species from animal_groups where farm_id = ? and id = any(?)",
                    ps -> {
                        ps.setObject(1, farmId);
                        ps.setArray(2, ps.getConnection().createArrayOf("uuid", gids));
                    }, (rs, i) -> rs.getString(1)));
        }
        if (species.size() != 1) throw bad("all animals on a trip must be of the same species");
        return species.iterator().next();
    }

    private void replaceRoster(UUID farmId, UUID tripId, List<UUID> animalIds,
                               List<HeadsRequest> untagged, String species) {
        jdbc.update("delete from lvs_trip_animals where trip_id = ?", tripId);
        jdbc.update("delete from lvs_trip_heads where trip_id = ?", tripId);
        for (UUID animalId : animalIds) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select a.group_id, a.status, g.species from lvs_animals a"
                            + " join animal_groups g on g.id = a.group_id where a.id = ? and a.farm_id = ?",
                    animalId, farmId);
            if (rows.isEmpty()) throw new AccessDeniedException("access denied");
            Map<String, Object> a = rows.get(0);
            if (!"active".equals(a.get("status"))) throw new ConflictException("animal is not active");
            if (!species.equals(a.get("species"))) throw bad("species mismatch");
            List<String> otherTrips = jdbc.queryForList(
                    "select t.code from lvs_trip_animals ta join lvs_trips t on t.id = ta.trip_id"
                            + " where ta.animal_id = ? and ta.open and ta.trip_id <> ? limit 1",
                    String.class, animalId, tripId);
            if (!otherTrips.isEmpty()) {
                throw new ConflictException("animal is already on open trip " + otherTrips.get(0));
            }
            jdbc.update("insert into lvs_trip_animals (trip_id, farm_id, animal_id, group_id, open)"
                            + " values (?,?,?,?,true)",
                    tripId, farmId, animalId, a.get("group_id"));
        }
        for (HeadsRequest h : untagged) {
            List<String> sp = jdbc.queryForList(
                    "select species from animal_groups where id = ? and farm_id = ?",
                    String.class, h.groupId(), farmId);
            if (sp.isEmpty()) throw new AccessDeniedException("access denied");
            if (!species.equals(sp.get(0))) throw bad("species mismatch");
            jdbc.update("insert into lvs_trip_heads (trip_id, farm_id, group_id, heads) values (?,?,?,?)",
                    tripId, farmId, h.groupId(), h.heads());
        }
    }

    private String nextCode(UUID farmId) {
        Integer n = jdbc.queryForObject(
                "select coalesce(max(cast(substring(code from 3) as int)), 0) + 1"
                        + " from lvs_trips where farm_id = ? and code ~ '^T-[0-9]+$'",
                Integer.class, farmId);
        return "T-" + (n == null ? 1 : n);
    }

    private TripDto toDto(UUID farmId, Map<String, Object> row, LocalDate day,
                          boolean includeChecks, boolean includePhotos) {
        UUID tripId = (UUID) row.get("id");
        List<TripAnimalDto> animals = loadTripAnimals(tripId);
        List<TripHeadsDto> untagged = loadTripHeads(tripId);
        List<PaperDto> papers = loadPapers(farmId, tripId, includePhotos);
        TripChecksDto checkResult = includeChecks && "draft".equals(row.get("status"))
                ? checks.on(farmId, new TripRef(tripId, (UUID) row.get("organization_id"),
                        (String) row.get("purpose"), (String) row.get("route"), (String) row.get("status")),
                day,
                animals.stream().map(a -> new AnimalRow(a.animalId(), a.groupId())).toList(),
                untagged.stream().map(h -> new HeadsRow(h.groupId(), h.heads())).toList(),
                papers)
                : null;
        return new TripDto(
                tripId, farmId, (String) row.get("code"), (String) row.get("purpose"),
                (String) row.get("route"), (String) row.get("species"),
                (UUID) row.get("dest_farm_id"), (String) row.get("dest_name"),
                (String) row.get("dest_address"), (String) row.get("dest_regency"),
                (String) row.get("dest_province"), (String) row.get("vehicle_type"),
                (String) row.get("vehicle_plate"), (String) row.get("driver"),
                toLocalDate(row.get("planned_on")), (String) row.get("note"),
                (String) row.get("status"), toLocalDate(row.get("left_on")),
                toLocalDate(row.get("closed_on")), toOffset(row.get("created_at")),
                animals, untagged, papers, checkResult, parseWarnings(row.get("left_warnings")));
    }

    private List<TripAnimalDto> loadTripAnimals(UUID tripId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select ta.*, a.tag, a.sex, a.birth_date, g.name as group_name, g.species"
                        + " from lvs_trip_animals ta"
                        + " join lvs_animals a on a.id = ta.animal_id"
                        + " join animal_groups g on g.id = ta.group_id"
                        + " where ta.trip_id = ? order by g.name, a.tag",
                tripId);
        List<UUID> ids = rows.stream().map(r -> (UUID) r.get("animal_id")).toList();
        Map<UUID, List<LastShot>> shots = vaccinations.lastShots(ids);
        return rows.stream().map(r -> {
            UUID aid = (UUID) r.get("animal_id");
            return new TripAnimalDto(aid, (UUID) r.get("group_id"), (String) r.get("group_name"),
                    (String) r.get("tag"), (String) r.get("species"), (String) r.get("sex"),
                    toLocalDate(r.get("birth_date")), (Boolean) r.get("open"),
                    (String) r.get("outcome"), (String) r.get("outcome_reason"),
                    (UUID) r.get("new_animal_id"), shots.getOrDefault(aid, List.of()));
        }).toList();
    }

    private List<TripHeadsDto> loadTripHeads(UUID tripId) {
        return jdbc.query(
                "select h.*, g.name as group_name from lvs_trip_heads h"
                        + " join animal_groups g on g.id = h.group_id"
                        + " where h.trip_id = ? order by g.name",
                (rs, i) -> new TripHeadsDto(rs.getObject("group_id", UUID.class), rs.getString("group_name"),
                        rs.getInt("heads"), rs.getInt("came_back"), rs.getInt("arrived"),
                        rs.getInt("lost"), rs.getString("lost_reason")),
                tripId);
    }

    private List<PaperDto> loadPapers(UUID farmId, UUID tripId, boolean includePhotos) {
        Map<UUID, List<AttachmentRefDto>> photos = includePhotos
                ? attachments.refs(farmId, "trip_paper") : Map.of();
        return jdbc.query(
                "select * from lvs_trip_papers where trip_id = ? order by created_at, id",
                (rs, i) -> {
                    UUID pid = rs.getObject("id", UUID.class);
                    return new PaperDto(pid, rs.getString("type"), rs.getString("name"),
                            rs.getString("number"), rs.getString("issuer"),
                            rs.getObject("issued_on", LocalDate.class),
                            rs.getObject("valid_until", LocalDate.class),
                            toOffset(rs.getTimestamp("created_at")),
                            photos.getOrDefault(pid, List.of()));
                }, tripId);
    }

    private List<AnimalRow> loadAnimalRows(UUID tripId) {
        return jdbc.query("select animal_id, group_id from lvs_trip_animals where trip_id = ?",
                (rs, i) -> new AnimalRow(rs.getObject("animal_id", UUID.class), rs.getObject("group_id", UUID.class)),
                tripId);
    }

    private List<HeadsRow> loadHeadsRows(UUID tripId) {
        return jdbc.query("select group_id, heads from lvs_trip_heads where trip_id = ?",
                (rs, i) -> new HeadsRow(rs.getObject("group_id", UUID.class), rs.getInt("heads")),
                tripId);
    }

    private LocalDate defaultCheckDay(UUID farmId, Map<String, Object> row) {
        LocalDate left = toLocalDate(row.get("left_on"));
        if (left != null) return left;
        LocalDate planned = toLocalDate(row.get("planned_on"));
        return planned != null ? planned : ledger.today(farmId);
    }

    private String toJson(Object obj) {
        try {
            return json.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<Finding> parseWarnings(Object raw) {
        if (raw == null) return List.of();
        try {
            return json.readValue(raw.toString(), new TypeReference<>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private static List<UUID> distinctIds(List<UUID> ids) {
        if (ids == null) return List.of();
        return ids.stream().filter(Objects::nonNull).distinct().toList();
    }

    private static List<HeadsRequest> normalizeHeads(List<HeadsRequest> heads) {
        if (heads == null) return List.of();
        Map<UUID, Integer> sum = new LinkedHashMap<>();
        for (HeadsRequest h : heads) {
            if (h.heads() <= 0) throw bad("untagged heads must be positive");
            sum.merge(h.groupId(), h.heads(), Integer::sum);
        }
        return sum.entrySet().stream().map(e -> new HeadsRequest(e.getKey(), e.getValue())).toList();
    }

    private static LocalDate toLocalDate(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(v.toString());
    }

    private static OffsetDateTime toOffset(Object v) {
        if (v == null) return null;
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof Timestamp t) return t.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }
}
