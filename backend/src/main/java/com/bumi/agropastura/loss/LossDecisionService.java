package com.bumi.agropastura.loss;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.harvest.HarvestJobs;
import com.bumi.agropastura.loss.LossDtos.LossDecisionDto;
import com.bumi.agropastura.loss.LossDtos.LossDecisionRequest;
import com.bumi.agropastura.loss.LossDtos.LossReviewDto;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.service.AttachmentService;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.coldchain.ColdLotBalance;
import com.bumi.agropastura.engine.modules.cold.ColdStorageModule;
import com.bumi.agropastura.engine.modules.cold.ColdUnitCostModule;
import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.livestock.HerdLedger;
import com.bumi.agropastura.platform.ModuleRecalcService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lists flagged losses and signs them off. A rejection never edits the loss: it appends the entry that cancels it,
 * dated like the loss, so every day since then is right again. A rejected harvest write-off needs no such entry; the
 * calculations leave it out.
 */
@Service
@RequiredArgsConstructor
public class LossDecisionService {

    private static final String REJECTED = "rejected";
    private static final Set<String> DECISIONS = Set.of("approved", REJECTED);
    private static final int MAX_LISTED = 500;
    private static final int MAX_COLD_REASON = 500;

    /** A pond entry that was corrected is replaced by its correction, which is judged on its own. */
    private static final String REPLACED = "(r.loss_type = 'pond_mortality' and exists (select 1"
            + " from aqua_cohort_events n where n.corrects_event_id = r.record_id and not n.voided))";

    /** Heads added by hand to the herd since the loss was recorded: a rejection would add the loss a second time. */
    private static final String MANUAL_ADDED = "coalesce((select sum(m.head) from livestock_events le"
            + " join livestock_events m on m.group_id = le.group_id and m.event_type = 'adjustment' and m.head > 0"
            + " and m.reference_id is null and m.trip_id is null and m.created_at >="
            + " case when le.event_type = 'transfer_out' then r.created_at else le.created_at end"
            + " where r.loss_type = 'cattle_death' and le.id = r.record_id), 0)";

    /** Another active animal holds the tag or RFID of the animal this loss removed. */
    private static final String TAG_IN_USE = "exists (select 1 from livestock_events le"
            + " join lvs_animals a on a.id = le.animal_id and a.status <> 'active'"
            + " join lvs_animals o on o.status = 'active' and o.id <> a.id"
            + " and ((o.farm_id = a.farm_id and o.tag = a.tag)"
            + "   or (o.organization_id = a.organization_id and o.rfid = a.rfid))"
            + " where r.loss_type = 'cattle_death' and le.id = r.record_id)";

    private static final String SELECT = "select r.*, (select case le.event_type when 'mortality' then 'death'"
            + " when 'cull' then 'cull' else 'trip' end from livestock_events le"
            + " where r.loss_type = 'cattle_death' and le.id = r.record_id) as event_kind,"
            + " case when d.decision is null then " + MANUAL_ADDED + " else 0 end as manual_added,"
            + " d.decision is null and " + TAG_IN_USE + " as tag_in_use, d.decision, d.note, d.no_photo_reason, d.self_signed,"
            + " d.reversal_id, d.decided_by, d.decided_at, rp.display_name as recorded_by_name,"
            + " dp.display_name as decided_by_name,"
            + " coalesce(g.code || ' - ' || g.name, c.code, z.code, t.lot_code) as subject_label"
            + " from loss_reviews r left join loss_decisions d on d.review_id = r.id"
            + " left join user_profiles rp on rp.user_id = r.recorded_by"
            + " left join user_profiles dp on dp.user_id = d.decided_by"
            + " left join animal_groups g on r.loss_type = 'cattle_death' and g.id = r.subject_id"
            + " left join aqua_cohorts c on r.loss_type = 'pond_mortality' and c.id = r.subject_id"
            + " left join zones z on r.loss_type = 'harvest_writeoff' and z.id = r.subject_id"
            + " left join cold_chain_lots l on r.loss_type = 'cold_spoilage' and l.id = r.subject_id"
            + " left join trace_lots t on t.id = l.trace_lot_id";

    private final JdbcTemplate jdbc;
    private final LossReviewService reviews;
    private final HerdEventService herds;
    private final HarvestJobs harvestJobs;
    private final AttachmentService attachments;
    private final DomainEventPublisher events;
    private final HerdLedger ledger;
    private final ModuleRecalcService recalc;

    private record Review(UUID id, UUID farmId, LossType type, UUID recordId, UUID subjectId, LocalDate day,
                          BigDecimal quantity, UUID recordedBy) {}

    /** The ledger entry of a cattle loss; {@code animalId} is null for untagged heads. */
    private record Removal(String eventType, UUID animalId) {}

    /** {@code status} is pending, approved, rejected, or null for all. */
    public List<LossReviewDto> list(UUID farmId, List<LossType> types, String status) {
        if (status != null && !status.equals("pending") && !DECISIONS.contains(status)) {
            throw new IllegalArgumentException("status must be pending, approved or rejected");
        }
        if (types.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        types.forEach(t -> args.add(t.db()));
        String where = " where r.farm_id = ? and r.loss_type in (" + String.join(",", Collections.nCopies(types.size(), "?"))
                + ") and not " + REPLACED;
        if (status != null) {
            where += " and coalesce(d.decision, 'pending') = ?";
            args.add(status);
        }
        Map<LossType, Map<UUID, List<AttachmentRefDto>>> photos = new EnumMap<>(LossType.class);
        types.forEach(t -> photos.put(t, attachments.refs(farmId, t.photoSubject())));
        return jdbc.query(SELECT + where + " order by r.created_at desc, r.id limit " + MAX_LISTED,
                (rs, i) -> dto(rs, photos), args.toArray());
    }

    public LossType type(UUID farmId, UUID reviewId) {
        return review(farmId, reviewId).type();
    }

    @Transactional
    public LossReviewDto decide(UUID farmId, UUID reviewId, LossDecisionRequest r, UUID user) {
        if (!DECISIONS.contains(r.decision())) {
            throw new IllegalArgumentException("decision must be approved or rejected");
        }
        boolean reject = r.decision().equals(REJECTED);
        String note = text(r.note());
        if (reject && note == null) throw new IllegalArgumentException("a rejection needs a note");

        Review review = review(farmId, reviewId);
        lock(review);
        if (!jdbc.queryForList("select 1 from loss_decisions where review_id = ?", reviewId).isEmpty()) {
            throw new ConflictException("this loss was already approved or rejected");
        }
        if (!jdbc.queryForList("select 1 from loss_reviews r where r.id = ? and " + REPLACED, reviewId).isEmpty()) {
            throw new ConflictException("this entry was corrected; decide on the correction instead");
        }
        String noPhotoReason = null;
        if (!reject && !hasPhoto(review)) {
            noPhotoReason = text(r.noPhotoReason());
            if (noPhotoReason == null) {
                throw new IllegalArgumentException("an approval without a photo needs noPhotoReason");
            }
        }

        if (reject && review.type() == LossType.CATTLE_DEATH) requireCattleRejectable(review, r);
        UUID reversal = reject ? reverse(review, r, note, user) : null;
        jdbc.update("insert into loss_decisions (review_id, farm_id, decision, note, no_photo_reason, self_signed,"
                        + " reversal_id, decided_by) values (?,?,?,?,?,?,?,?)",
                reviewId, farmId, r.decision(), note, noPhotoReason, user.equals(review.recordedBy()), reversal, user);
        if (reject && review.type() == LossType.CATTLE_DEATH) {
            // after the decision: the database only lets an animal back when its death was rejected
            reviveAnimal(review);
            herds.checkBalance(review.subjectId());
        }
        if (reject && review.type() == LossType.HARVEST_WRITEOFF) harvestJobs.block(farmId, review.subjectId());
        if (reject) recalculate(review);

        Map<LossType, Map<UUID, List<AttachmentRefDto>>> photos =
                Map.of(review.type(), attachments.refs(farmId, review.type().photoSubject()));
        return jdbc.queryForObject(SELECT + " where r.id = ?", (rs, i) -> dto(rs, photos), reviewId);
    }

    private void requireCattleRejectable(Review review, LossDecisionRequest r) {
        long added = jdbc.queryForObject("select " + MANUAL_ADDED + " from loss_reviews r where r.id = ?",
                Long.class, review.id());
        if (added > 0 && !Boolean.TRUE.equals(r.confirmManualAdjustment())) {
            throw new ConflictException("MANUAL_ADJUSTMENT_SINCE_LOSS: " + added + " head were added by manual"
                    + " adjustment since this loss, so rejecting it may count them twice");
        }
        boolean taken = jdbc.queryForObject("select " + TAG_IN_USE + " from loss_reviews r where r.id = ?",
                Boolean.class, review.id());
        String tag = text(r.replacementTag()), rfid = text(r.replacementRfid());
        if (!taken) {
            if (tag != null || rfid != null) {
                throw new IllegalArgumentException("a replacement tag is only for an animal whose tag or RFID is taken");
            }
            return;
        }
        if (tag == null) {
            throw new ConflictException("ANIMAL_TAG_IN_USE: another active animal now uses this animal's tag or RFID;"
                    + " give this animal a replacement tag");
        }
        if (!jdbc.queryForList("select 1 from lvs_animals o join farms f on f.organization_id = o.organization_id"
                + " where f.id = ? and o.status = 'active' and ((o.farm_id = f.id and o.tag = ?) or o.rfid = ?)",
                review.farmId(), tag, rfid).isEmpty()) {
            throw new ConflictException("ANIMAL_TAG_IN_USE: the replacement tag or RFID is also in use");
        }
    }

    /** Results already calculated from the day of the loss used it, so those days are queued again. */
    private void recalculate(Review review) {
        UUID farmId = review.farmId();
        switch (review.type()) {
            case CATTLE_DEATH -> costing(farmId, "herd", review.subjectId(), review.day());
            case POND_MORTALITY -> costing(farmId, "aqua_cohort", review.subjectId(), review.day());
            case COLD_SPOILAGE -> {
                List<UUID> rooms = jdbc.queryForList("select distinct cold_room_id from cold_lot_movements"
                        + " where lot_id = ? and cold_room_id is not null", UUID.class, review.subjectId());
                for (UUID room : rooms) {
                    for (String module : List.of(ColdStorageModule.KEY, ColdUnitCostModule.KEY)) {
                        recalc.enqueueFrom(module, ColdStorageModule.SUBJECT, farmId, room, review.day());
                    }
                }
                costing(farmId, "lot", jdbc.queryForObject("select trace_lot_id from cold_chain_lots where id = ?",
                        UUID.class, review.subjectId()), review.day());
            }
            // costing reads harvested weight, not write-offs; the block is queued above
            case HARVEST_WRITEOFF -> { }
        }
    }

    private void costing(UUID farmId, String subjectType, UUID subjectId, LocalDate from) {
        recalc.enqueueFrom(CostingBatchModule.KEY, subjectType, farmId, subjectId, from);
    }

    /** The same locks, in the same order, as the services that write the losses. */
    private void lock(Review review) {
        switch (review.type()) {
            case CATTLE_DEATH -> herds.lockGroup(review.farmId(), review.subjectId());
            case POND_MORTALITY -> jdbc.queryForList("select id from aqua_cohorts where id = ? for update",
                    review.subjectId());
            // also holds back a new movement of the lot, whose foreign key needs this row
            case COLD_SPOILAGE -> jdbc.queryForList("select id from cold_chain_lots where id = ? for update",
                    review.subjectId());
            case HARVEST_WRITEOFF -> { }
        }
        reviews.lockSubject(review.type(), review.subjectId());
    }

    /** Appends the entry that cancels the loss and returns its id; null when nothing has to be appended. */
    private UUID reverse(Review review, LossDecisionRequest r, String note, UUID user) {
        UUID id = UUID.randomUUID();
        switch (review.type()) {
            case CATTLE_DEATH -> {
                // bringing the animals back would revive a closed flock
                com.bumi.agropastura.service.HerdEventService.requireOpen(jdbc, review.subjectId(), review.day(),
                        review.quantity().intValueExact());
                Removal removal = removal(review);
                UUID animal = replacement(review, removal, r, user);
                // a trip death counts on the day the trip arrived, not the day the animals left
                Timestamp at = "transfer_out".equals(removal.eventType())
                        ? ledger.at(review.farmId(), review.day()) : null;
                jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, animal_id,"
                                + " reference_id, note, observed_at, recorded_by) select ?, farm_id, group_id,"
                                + " 'adjustment', ?, ?, id, ?, coalesce(?, observed_at), ? from livestock_events"
                                + " where id = ?",
                        id, review.quantity().intValueExact(), animal, note, at, user, review.recordId());
                events.publish(review.farmId(), DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", id,
                        Map.of("groupId", review.subjectId(), "type", "adjustment"));
            }
            case POND_MORTALITY -> jdbc.update("insert into aqua_cohort_events (id, farm_id, cohort_id, event_at,"
                            + " event_type, count_qty, weight_kg, notes, corrects_event_id, voided, recorded_by)"
                            + " select ?, farm_id, cohort_id, event_at, event_type, count_qty, weight_kg, ?, id, true, ?"
                            + " from aqua_cohort_events where id = ?",
                    id, note, user, review.recordId());
            case HARVEST_WRITEOFF -> {
                return null;
            }
            case COLD_SPOILAGE -> {
                // someone may have reversed all or part of it by hand
                BigDecimal missing = jdbc.queryForObject("select -sum(quantity_kg) from cold_lot_movements"
                        + " where lot_id = ? and (id = ? or (reverses_movement_id = ? and movement_type = 'REVERSAL'))",
                        BigDecimal.class, review.subjectId(), review.recordId(), review.recordId());
                // an unlinked reversal may have given it back already
                missing = missing.min(ColdLotBalance.removedKg(jdbc, review.subjectId()));
                if (missing.signum() <= 0) return null;
                jdbc.update("insert into cold_lot_movements (id, farm_id, lot_id, cold_room_id, movement_type,"
                                + " moved_at, calc_date, quantity_kg, reverses_movement_id, recorded_by, reason)"
                                + " select ?, farm_id, lot_id, cold_room_id, 'REVERSAL', moved_at, calc_date, ?, id, ?, ?"
                                + " from cold_lot_movements where id = ?",
                        id, missing, user,
                        note.length() > MAX_COLD_REASON ? note.substring(0, MAX_COLD_REASON) : note,
                        review.recordId());
            }
        }
        return id;
    }

    private Removal removal(Review review) {
        return jdbc.queryForObject("select event_type, animal_id from livestock_events where id = ?",
                (rs, i) -> new Removal(rs.getString("event_type"), rs.getObject("animal_id", UUID.class)),
                review.recordId());
    }

    /**
     * A new animal record linked to the old one, for an animal that cannot simply be set active again: culled, lost on
     * a trip, or dead with its tag or RFID taken. Null otherwise.
     */
    private UUID replacement(Review review, Removal removal, LossDecisionRequest r, UUID user) {
        if (removal.animalId() == null) return null;
        String tag = text(r.replacementTag()), rfid = text(r.replacementRfid());
        if (removal.eventType().equals("mortality") && tag == null) return null;
        return ledger.insertLinkedAnimal(removal.animalId(), review.farmId(), review.subjectId(), tag, tag != null,
                rfid, Timestamp.from(Instant.now()), user);
    }

    /** Only an animal that is still dead comes back; one that left for another reason stays gone. */
    private void reviveAnimal(Review review) {
        List<UUID> dead = jdbc.queryForList("select a.id from livestock_events e join lvs_animals a on a.id = e.animal_id"
                + " where e.id = ? and a.status = 'dead' and not exists (select 1 from lvs_animals n"
                + " where n.previous_id = a.id)", UUID.class, review.recordId());
        if (dead.isEmpty()) return;
        UUID animal = dead.get(0);
        jdbc.update("update lvs_animals set status = 'active' where id = ?", animal);
    }

    private boolean hasPhoto(Review review) {
        return !jdbc.queryForList("select 1 from attachments where farm_id = ? and subject_type = ? and subject_id = ?"
                + " and status = 'complete' limit 1", review.farmId(), review.type().photoSubject(), review.recordId())
                .isEmpty();
    }

    private Review review(UUID farmId, UUID reviewId) {
        return jdbc.query("select * from loss_reviews where id = ? and farm_id = ?",
                        (rs, i) -> new Review(reviewId, farmId, LossType.fromDb(rs.getString("loss_type")),
                                rs.getObject("record_id", UUID.class), rs.getObject("subject_id", UUID.class),
                                rs.getDate("loss_day").toLocalDate(), rs.getBigDecimal("quantity"),
                                rs.getObject("recorded_by", UUID.class)), reviewId, farmId)
                .stream().findFirst().orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private static String text(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static LossReviewDto dto(ResultSet rs, Map<LossType, Map<UUID, List<AttachmentRefDto>>> photos)
            throws SQLException {
        LossType type = LossType.fromDb(rs.getString("loss_type"));
        UUID record = rs.getObject("record_id", UUID.class);
        String decision = rs.getString("decision");
        return new LossReviewDto(rs.getObject("id", UUID.class), type, record, rs.getObject("subject_id", UUID.class),
                rs.getString("subject_label"), rs.getDate("loss_day").toLocalDate(), rs.getBigDecimal("quantity"),
                rs.getBigDecimal("kg"), rs.getObject("recorded_by", UUID.class), rs.getString("recorded_by_name"),
                rs.getObject("created_at", OffsetDateTime.class), photos.get(type).getOrDefault(record, List.of()),
                decision == null ? "pending" : decision,
                decision == null ? null : new LossDecisionDto(decision, rs.getString("note"),
                        rs.getString("no_photo_reason"), rs.getObject("reversal_id", UUID.class),
                        rs.getObject("decided_by", UUID.class), rs.getString("decided_by_name"),
                        rs.getObject("decided_at", OffsetDateTime.class)),
                rs.getBoolean("self_signed"), rs.getString("event_kind"), rs.getInt("manual_added"),
                rs.getBoolean("tag_in_use"));
    }
}
