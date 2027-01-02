package com.bumi.agropastura.cropprotection;

import com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationCheckDto;
import com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationWarningDto;
import com.bumi.agropastura.cropprotection.ResistanceRotationMath.RotationEvaluation;
import com.bumi.agropastura.service.AlertService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Advisory mode-of-action (MoA) resistance rotation checker for blocks/zones and herds.
 * Raises WARNING alerts when the same MoA group is used 3+ times in a row. Never blocks recording.
 */
@Service
@RequiredArgsConstructor
public class ResistanceRotationService {

    private static final int LOOKBACK_LIMIT = 20;

    private final JdbcTemplate jdbc;
    private final AlertService alerts;

    /** Herd treatment events with the mode-of-action group of whatever item each one used. */
    private static final String HERD_MOA = "select coalesce("
                + "   ii_direct.mode_of_action_group,"
                + "   ii_lot.mode_of_action_group,"
                + "   ii_ledger.mode_of_action_group,"
                + "   ii_text.mode_of_action_group"
                + " ) as moa_group, e.group_id, row_number() over (partition by e.group_id"
                + "     order by e.observed_at desc, e.created_at desc, e.id desc) as recency"
                + " from livestock_events e"
                + " join farms f on f.id = e.farm_id"
                + " left join inv_items ii_direct on ii_direct.id = e.item_id"
                + " left join inv_lots il on il.id = e.inv_lot_id"
                + " left join inv_items ii_lot on ii_lot.id = il.item_id"
                + " left join inv_ledger lg on lg.id = e.inv_ledger_id"
                + " left join inv_items ii_ledger on ii_ledger.id = lg.item_id"
                + " left join lateral ("
                + "   select i.mode_of_action_group"
                + "     from inv_items i"
                + "    where i.organization_id = f.organization_id"
                + "      and i.category = 'veterinary'"
                + "      and i.mode_of_action_group is not null"
                + "      and e.item is not null"
                + "      and btrim(e.item) <> ''"
                + "      and (lower(i.code) = lower(btrim(e.item)) or lower(i.name) = lower(btrim(e.item)))"
                + "    limit 1"
                + " ) ii_text on true";

    private record ZoneScope(String scopeType, UUID scopeId, String scopeLabel, UUID blockId) {}

    private record HerdScope(UUID groupId, String label) {}

    public RotationWarningDto evaluateAndAlertForZoneTreatment(UUID farmId, UUID zoneId, LocalDate appliedDate) {
        ZoneScope scope = resolveZoneScope(farmId, zoneId);
        List<String> groups = recentZoneOrBlockMoaGroups(farmId, zoneId, scope.blockId());
        RotationEvaluation eval = ResistanceRotationMath.evaluateConsecutive(groups);
        if (!eval.warned()) {
            return null;
        }
        String key = scope.scopeType() + ":" + scope.scopeId() + ":" + ResistanceRotationMath.ALERT_CODE
                + ":" + ResistanceRotationMath.canonicalKey(eval.modeOfActionGroup());
        String msg = "Mode-of-action group " + eval.modeOfActionGroup() + " used "
                + eval.consecutiveCount() + " times in a row on " + scope.scopeLabel()
                + " (advisory resistance rotation warning)";
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("modeOfActionGroup", eval.modeOfActionGroup());
        details.put("consecutiveCount", eval.consecutiveCount());
        details.put("scopeType", scope.scopeType());
        details.put("scopeId", scope.scopeId().toString());
        details.put("scopeLabel", scope.scopeLabel());
        alerts.raiseSystemAlert(farmId, zoneId, key, ResistanceRotationMath.ALERT_CODE,
                "WARNING", msg, details, appliedDate);
        return new RotationWarningDto(
                eval.modeOfActionGroup(), eval.consecutiveCount(),
                scope.scopeType(), scope.scopeId(), scope.scopeLabel());
    }

    public RotationWarningDto evaluateAndAlertForHerdTreatment(UUID farmId, UUID groupId, LocalDate observedDate) {
        HerdScope scope = resolveHerdScope(farmId, groupId);
        List<String> groups = recentHerdMoaGroups(farmId, groupId);
        RotationEvaluation eval = ResistanceRotationMath.evaluateConsecutive(groups);
        if (!eval.warned()) {
            return null;
        }
        String key = "herd:" + groupId + ":" + ResistanceRotationMath.ALERT_CODE
                + ":" + ResistanceRotationMath.canonicalKey(eval.modeOfActionGroup());
        String msg = "Mode-of-action group " + eval.modeOfActionGroup() + " used "
                + eval.consecutiveCount() + " times in a row on herd " + scope.label()
                + " (advisory resistance rotation warning)";
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("modeOfActionGroup", eval.modeOfActionGroup());
        details.put("consecutiveCount", eval.consecutiveCount());
        details.put("scopeType", "herd");
        details.put("scopeId", groupId.toString());
        details.put("scopeLabel", scope.label());
        alerts.raiseSystemAlert(farmId, null, key, ResistanceRotationMath.ALERT_CODE,
                "WARNING", msg, details, observedDate);
        return new RotationWarningDto(
                eval.modeOfActionGroup(), eval.consecutiveCount(),
                "herd", groupId, scope.label());
    }

    public RotationCheckDto previewForZone(UUID farmId, UUID zoneId, String candidateGroup) {
        ZoneScope scope = resolveZoneScope(farmId, zoneId);
        List<String> prior = recentZoneOrBlockMoaGroups(farmId, zoneId, scope.blockId());
        String normCandidate = ResistanceRotationMath.normalizeGroup(candidateGroup);
        RotationEvaluation eval = normCandidate != null
                ? ResistanceRotationMath.evaluateUpcoming(normCandidate, prior)
                : ResistanceRotationMath.evaluateConsecutive(prior);
        return new RotationCheckDto(
                eval.modeOfActionGroup(), eval.consecutiveCount(), eval.warned(),
                scope.scopeType(), scope.scopeId(), scope.scopeLabel());
    }

    public RotationCheckDto previewForHerd(UUID farmId, UUID groupId, String candidateGroup) {
        HerdScope scope = resolveHerdScope(farmId, groupId);
        List<String> prior = recentHerdMoaGroups(farmId, groupId);
        String normCandidate = ResistanceRotationMath.normalizeGroup(candidateGroup);
        RotationEvaluation eval = normCandidate != null
                ? ResistanceRotationMath.evaluateUpcoming(normCandidate, prior)
                : ResistanceRotationMath.evaluateConsecutive(prior);
        return new RotationCheckDto(
                eval.modeOfActionGroup(), eval.consecutiveCount(), eval.warned(),
                "herd", groupId, scope.label());
    }

    private ZoneScope resolveZoneScope(UUID farmId, UUID zoneId) {
        List<ZoneScope> rows = jdbc.query(
                "select z.code as z_code, z.name as z_name, z.block_id,"
                        + " b.code as b_code, b.name as b_name"
                        + " from zones z"
                        + " left join blocks b on b.id = z.block_id and b.farm_id = z.farm_id"
                        + " where z.farm_id = ? and z.id = ?",
                (rs, i) -> {
                    UUID blockId = rs.getObject("block_id", UUID.class);
                    if (blockId != null) {
                        String bc = rs.getString("b_code");
                        String bn = rs.getString("b_name");
                        return new ZoneScope("block", blockId, label(bc, bn, blockId), blockId);
                    }
                    String zc = rs.getString("z_code");
                    String zn = rs.getString("z_name");
                    return new ZoneScope("zone", zoneId, label(zc, zn, zoneId), null);
                },
                farmId, zoneId);
        if (rows.isEmpty()) {
            return new ZoneScope("zone", zoneId, zoneId.toString(), null);
        }
        return rows.get(0);
    }

    private HerdScope resolveHerdScope(UUID farmId, UUID groupId) {
        List<HerdScope> rows = jdbc.query(
                "select code, name from animal_groups where farm_id = ? and id = ?",
                (rs, i) -> new HerdScope(groupId, label(rs.getString("code"), rs.getString("name"), groupId)),
                farmId, groupId);
        return rows.isEmpty() ? new HerdScope(groupId, groupId.toString()) : rows.get(0);
    }

    private List<String> recentZoneOrBlockMoaGroups(UUID farmId, UUID zoneId, UUID blockId) {
        String filter = blockId != null ? "z.block_id = ?" : "t.zone_id = ?";
        UUID scopeId = blockId != null ? blockId : zoneId;
        String sql = "select coalesce("
                + "   cp_ver.mode_of_action_group,"
                + "   cp_item.mode_of_action_group,"
                + "   ii_direct.mode_of_action_group,"
                + "   ii_lot.mode_of_action_group"
                + " ) as moa_group"
                + " from crop_treatments t"
                + " join zones z on z.id = t.zone_id and z.farm_id = t.farm_id"
                + " left join crop_protection_product_versions cpv on cpv.id = t.product_version_id"
                + " left join crop_protection_products cp_ver on cp_ver.id = cpv.product_id"
                + " left join inv_items ii_direct on ii_direct.id = t.inventory_item_id"
                + " left join crop_protection_products cp_item on cp_item.id = ii_direct.crop_protection_product_id"
                + " left join inv_lots il on il.id = t.inv_lot_id"
                + " left join inv_items ii_lot on ii_lot.id = il.item_id"
                + " where t.farm_id = ? and " + filter
                + " order by t.applied_at desc, t.id desc"
                + " limit " + LOOKBACK_LIMIT;
        return jdbc.query(sql, (rs, i) -> rs.getString("moa_group"), farmId, scopeId);
    }

    /** {@link #previewForHerd} without a candidate, for every treated herd of the farm in one query. */
    public Map<UUID, RotationCheckDto> previewForHerds(UUID farmId) {
        Map<UUID, List<String>> history = new LinkedHashMap<>();
        jdbc.query("select group_id, moa_group from (" + HERD_MOA
                        + " where e.farm_id = ? and e.group_id is not null and e.event_type = 'treatment') h"
                        + " where recency <= " + LOOKBACK_LIMIT + " order by group_id, recency",
                rs -> {
                    history.computeIfAbsent(rs.getObject("group_id", UUID.class), id -> new ArrayList<>())
                            .add(rs.getString("moa_group"));
                }, farmId);
        Map<UUID, RotationCheckDto> out = new LinkedHashMap<>();
        history.forEach((groupId, prior) -> {
            RotationEvaluation eval = ResistanceRotationMath.evaluateConsecutive(prior);
            out.put(groupId, new RotationCheckDto(eval.modeOfActionGroup(), eval.consecutiveCount(), eval.warned(),
                    "herd", groupId, null));
        });
        return out;
    }

    private List<String> recentHerdMoaGroups(UUID farmId, UUID groupId) {
        return jdbc.query(HERD_MOA + " where e.farm_id = ? and e.group_id = ? and e.event_type = 'treatment'"
                        + " order by recency limit " + LOOKBACK_LIMIT,
                (rs, i) -> rs.getString("moa_group"), farmId, groupId);
    }

    private static String label(String code, String name, UUID fallback) {
        if (code != null && !code.isBlank() && name != null && !name.isBlank()) {
            return code + " · " + name;
        }
        if (name != null && !name.isBlank()) return name;
        if (code != null && !code.isBlank()) return code;
        return fallback.toString();
    }
}
