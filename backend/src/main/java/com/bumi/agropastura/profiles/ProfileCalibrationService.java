package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.OrgProfileDtos.OrgProfileVersionDto;
import com.bumi.agropastura.profiles.OrgProfileDtos.PublishProfileVersionRequest;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationAuditDto;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationDecisionRequest;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationProposalDto;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.ParamDiffItem;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.ScanCalibrationRequest;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Advisory self-calibrating profile diff proposal service.
 *
 * - Never auto-publishes or mutates existing *_profile_versions rows.
 * - Insufficient samples or missing predictions/actuals emit no proposal (never coerced to 0).
 * - Approving a proposal mints a new immutable *_profile_version row for org-owned profiles,
 *   leaving existing active batch/cohort/herd assignments untouched until explicitly reassigned.
 * - Every proposal creation, approval, and dismissal appends an immutable audit row.
 */
@Service
@RequiredArgsConstructor
public class ProfileCalibrationService {

    public static final int DEFAULT_MIN_SAMPLES = 3;
    public static final BigDecimal DEFAULT_THRESHOLD_PCT = new BigDecimal("10.0");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final Set<String> VALID_DOMAINS = Set.of("crop", "soil", "species", "aqua");
    private static final Set<String> VALID_STATUSES = Set.of("pending", "approved", "dismissed");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<ParamDiffItem>> DIFF_LIST_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final OrgProfileService orgProfiles;
    private final ObjectMapper json;
    private final Clock clock;

    /** Pure evaluation result for deterministic divergence detection. */
    public record DivergenceEvaluation(
            int sampleCount,
            BigDecimal meanError,
            BigDecimal meanErrorPct,
            BigDecimal suggestedValue,
            ParamDiffItem diffItem,
            String confidenceNote
    ) {}

    /**
     * Pure deterministic evaluator comparing mean predicted vs mean actual values.
     * Returns empty when sample count is below minSamples, inputs are null/non-positive,
     * or divergence is below thresholdPct.
     */
    public static Optional<DivergenceEvaluation> evaluateDivergence(
            int sampleCount,
            int minSamples,
            BigDecimal meanPredicted,
            BigDecimal meanActual,
            BigDecimal thresholdPct,
            BigDecimal currentParamValue,
            String paramKey,
            String unit
    ) {
        if (sampleCount < minSamples || meanPredicted == null || meanActual == null || currentParamValue == null) {
            return Optional.empty();
        }
        if (meanPredicted.signum() <= 0 || currentParamValue.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal meanError = meanActual.subtract(meanPredicted).setScale(4, RoundingMode.HALF_UP);
        BigDecimal meanErrorPct = meanError.multiply(HUNDRED).divide(meanPredicted, 2, RoundingMode.HALF_UP);
        if (meanErrorPct.abs().compareTo(thresholdPct) < 0) {
            return Optional.empty();
        }
        // Damped 50% adjustment prevents overreacting to single-season variance while proposing measurable calibration.
        BigDecimal ratio = meanActual.divide(meanPredicted, 6, RoundingMode.HALF_UP);
        BigDecimal dampedRatio = BigDecimal.ONE.add(ratio.subtract(BigDecimal.ONE).multiply(new BigDecimal("0.5")));
        BigDecimal proposedValue = currentParamValue.multiply(dampedRatio).setScale(4, RoundingMode.HALF_UP);
        if (proposedValue.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal delta = proposedValue.subtract(currentParamValue).setScale(4, RoundingMode.HALF_UP);
        BigDecimal deltaPct = delta.multiply(HUNDRED).divide(currentParamValue, 2, RoundingMode.HALF_UP);
        String confidence = sampleCount >= 8 ? "high" : sampleCount >= 5 ? "medium" : "low";
        String note = "Based on " + sampleCount + " completed samples (confidence: " + confidence
                + "). Applies 50% damped adjustment from mean error " + meanErrorPct.toPlainString() + "%.";

        ParamDiffItem diff = new ParamDiffItem(paramKey, currentParamValue, proposedValue, delta, deltaPct, unit);
        return Optional.of(new DivergenceEvaluation(sampleCount, meanError, meanErrorPct, proposedValue, diff, note));
    }

    public List<CalibrationProposalDto> list(UUID userId, UUID orgId, String domain, String status) {
        requireOrgManager(userId, orgId);
        StringBuilder sql = new StringBuilder("""
                select p.id, p.organization_id, p.farm_id, p.domain, p.profile_id,
                       p.base_version_id, p.base_version_no, p.module_key, p.source_run_id,
                       p.sample_count, p.min_sample_threshold, p.mean_error, p.mean_error_pct,
                       p.divergence_threshold_pct,
                       p.current_params::text as current_json,
                       p.proposed_params::text as proposed_json,
                       p.diff_summary::text as diff_json,
                       p.confidence_note, p.is_placeholder, p.status,
                       p.minted_version_id, p.minted_version_no, p.decision_note,
                       p.decided_by, p.decided_at, p.created_at
                  from profile_calibration_proposals p
                 where p.organization_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(orgId);
        if (domain != null && !domain.isBlank()) {
            String d = domain.trim();
            if (!VALID_DOMAINS.contains(d)) throw new IllegalArgumentException("invalid domain: " + d);
            sql.append(" and p.domain = ?");
            args.add(d);
        }
        if (status != null && !status.isBlank()) {
            String s = status.trim();
            if (!VALID_STATUSES.contains(s)) throw new IllegalArgumentException("invalid status: " + s);
            sql.append(" and p.status = ?");
            args.add(s);
        }
        sql.append(" order by case p.status when 'pending' then 0 when 'approved' then 1 else 2 end, p.created_at desc");

        return jdbc.query(sql.toString(), (rs, i) -> mapProposal(rs), args.toArray());
    }

    public CalibrationProposalDto get(UUID userId, UUID orgId, UUID proposalId) {
        requireOrgManager(userId, orgId);
        return list(userId, orgId, null, null).stream()
                .filter(p -> proposalId.equals(p.id()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "calibration proposal not found"));
    }

    public List<CalibrationAuditDto> audit(UUID userId, UUID orgId, UUID proposalId) {
        requireOrgManager(userId, orgId);
        return jdbc.query("""
                select id, proposal_id, action, actor_id, note, minted_version_id, minted_version_no, created_at
                  from profile_calibration_audit
                 where organization_id = ? and proposal_id = ?
                 order by created_at desc
                """, (rs, i) -> new CalibrationAuditDto(
                rs.getObject("id", UUID.class),
                rs.getObject("proposal_id", UUID.class),
                rs.getString("action"),
                rs.getObject("actor_id", UUID.class),
                rs.getString("note"),
                rs.getObject("minted_version_id", UUID.class),
                (Integer) rs.getObject("minted_version_no"),
                toOffsetDateTime(rs.getObject("created_at"))), orgId, proposalId);
    }

    @Transactional
    public List<CalibrationProposalDto> scan(UUID userId, UUID orgId, ScanCalibrationRequest req, String idempotencyKey) {
        requireOrgManager(userId, orgId);
        String idemKey = normalizeKey(idempotencyKey);
        int minSamples = req != null && req.minSamples() != null ? req.minSamples() : DEFAULT_MIN_SAMPLES;
        BigDecimal threshold = req != null && req.thresholdPct() != null ? req.thresholdPct() : DEFAULT_THRESHOLD_PCT;
        UUID farmId = req != null ? req.farmId() : null;
        String filterDomain = req != null && req.domain() != null && !req.domain().isBlank() ? req.domain().trim() : null;
        if (filterDomain != null && !VALID_DOMAINS.contains(filterDomain)) {
            throw new IllegalArgumentException("invalid domain: " + filterDomain);
        }

        List<UUID> createdIds = new ArrayList<>();
        if (filterDomain == null || "aqua".equals(filterDomain)) {
            createdIds.addAll(scanAquaFcr(userId, orgId, farmId, minSamples, threshold, idemKey));
        }
        if (filterDomain == null || "crop".equals(filterDomain)) {
            createdIds.addAll(scanCropYield(userId, orgId, farmId, minSamples, threshold, idemKey));
        }
        if (createdIds.isEmpty()) {
            return List.of();
        }
        return list(userId, orgId, filterDomain, "pending").stream()
                .filter(p -> createdIds.contains(p.id()))
                .toList();
    }

    private List<UUID> scanAquaFcr(UUID userId, UUID orgId, UUID farmId, int minSamples, BigDecimal threshold, String idemKey) {
        List<UUID> created = new ArrayList<>();
        List<Map<String, Object>> profiles = jdbc.queryForList("""
                select distinct on (p.id)
                       p.id as profile_id, p.code, v.id as version_id, v.version_no,
                       v.target_fcr, v.notes, v.temp_min_c, v.temp_max_c, v.do_min_mg_l,
                       v.ph_min, v.ph_max, v.salinity_min_psu, v.salinity_max_psu,
                       v.nh3_max_mg_l, v.stocking_unit, v.max_stocking_density,
                       v.expected_moisture_loss_pct, v.target_harvest_weight_g
                  from aqua_profiles p
                  join aqua_profile_versions v on v.aqua_profile_id = p.id
                 where p.organization_id = ?
                   and v.target_fcr is not null
                   and v.target_fcr > 0
                 order by p.id, v.version_no desc
                """, orgId);

        for (Map<String, Object> prof : profiles) {
            UUID versionId = (UUID) prof.get("version_id");
            BigDecimal targetFcr = (BigDecimal) prof.get("target_fcr");
            List<Map<String, Object>> statsRows = farmId != null
                    ? jdbc.queryForList("""
                            select count(*) as n, avg(actual_fcr) as mean_actual
                              from (
                                  select (s.metrics::jsonb -> 'fcr' ->> 'actual')::numeric as actual_fcr
                                    from cycle_scorecards s
                                    join aqua_cohorts c on c.id = s.subject_id and c.farm_id = s.farm_id
                                   where s.farm_id = ?
                                     and s.subject_type = 'aqua_cohort'
                                     and c.aqua_profile_version_id = ?
                                     and (s.metrics::jsonb -> 'fcr' ->> 'actual') is not null
                              ) t
                            """, farmId, versionId)
                    : jdbc.queryForList("""
                            select count(*) as n, avg(actual_fcr) as mean_actual
                              from (
                                  select (s.metrics::jsonb -> 'fcr' ->> 'actual')::numeric as actual_fcr
                                    from cycle_scorecards s
                                    join aqua_cohorts c on c.id = s.subject_id and c.farm_id = s.farm_id
                                    join farms f on f.id = s.farm_id
                                   where f.organization_id = ?
                                     and s.subject_type = 'aqua_cohort'
                                     and c.aqua_profile_version_id = ?
                                     and (s.metrics::jsonb -> 'fcr' ->> 'actual') is not null
                              ) t
                            """, orgId, versionId);
            if (statsRows.isEmpty()) continue;
            int n = statsRows.get(0).get("n") instanceof Number num ? num.intValue() : 0;
            BigDecimal meanActual = toBigDecimal(statsRows.get(0).get("mean_actual"));

            Optional<DivergenceEvaluation> eval = evaluateDivergence(
                    n, minSamples, targetFcr, meanActual, threshold, targetFcr, "targetFcr", "ratio");
            if (eval.isEmpty()) continue;

            DivergenceEvaluation d = eval.get();
            Map<String, Object> curParams = aquaParamsMap(prof);
            Map<String, Object> propParams = new LinkedHashMap<>(curParams);
            propParams.put("targetFcr", d.suggestedValue());
            String notes = prof.get("notes") == null ? "" : String.valueOf(prof.get("notes"));
            boolean placeholder = notes.toLowerCase().contains("placeholder") || notes.toLowerCase().contains("pending");

            insertProposal(orgId, farmId, "aqua", (UUID) prof.get("profile_id"), versionId,
                    ((Number) prof.get("version_no")).intValue(), "aqua.growth", null,
                    n, minSamples, d.meanError(), d.meanErrorPct(), threshold,
                    curParams, propParams, List.of(d.diffItem()), d.confidenceNote(), placeholder, userId, idemKey)
                    .ifPresent(created::add);
        }
        return created;
    }

    private List<UUID> scanCropYield(UUID userId, UUID orgId, UUID farmId, int minSamples, BigDecimal threshold, String idemKey) {
        List<UUID> created = new ArrayList<>();
        List<Map<String, Object>> profiles = jdbc.queryForList("""
                select distinct on (p.id)
                       p.id as profile_id, p.code, v.id as version_id, v.version,
                       v.params::text as params_json, v.age_band_rules::text as age_json, v.notes
                  from crop_profiles p
                  join crop_profile_versions v on v.crop_profile_id = p.id
                 where p.organization_id = ?
                 order by p.id, v.version desc
                """, orgId);

        for (Map<String, Object> prof : profiles) {
            Map<String, Object> params = parseMap((String) prof.get("params_json"));
            BigDecimal ym = toBigDecimal(params.get("ym_kg_ha"));
            if (ym == null) ym = toBigDecimal(params.get("ymKgHa"));
            if (ym == null || ym.signum() <= 0) continue;

            UUID versionId = (UUID) prof.get("version_id");
            List<Map<String, Object>> statsRows = farmId != null
                    ? jdbc.queryForList("""
                            select count(*) as n,
                                   avg(pred_kg) as mean_pred,
                                   avg(act_kg) as mean_act,
                                   max(run_id::text)::uuid as source_run_id
                              from (
                                  select (cr.outputs ->> 'forecast_total_yield_kg')::numeric as pred_kg,
                                         cr.run_id,
                                         (select sum(t.weight_kg) from trace_lots t
                                           where t.farm_id = b.farm_id and t.source_batch_id = b.id
                                             and t.voided_at is null) as act_kg
                                    from batches b
                                    join calculation_results cr on cr.subject_type = 'batch'
                                         and cr.subject_id = b.id and cr.module_key = 'flora.yield'
                                         and cr.is_latest_accepted = true
                                   where b.farm_id = ?
                                     and b.crop_profile_version_id = ?
                                     and (cr.outputs ->> 'forecast_total_yield_kg') is not null
                              ) t
                             where act_kg is not null and pred_kg is not null and pred_kg > 0
                            """, farmId, versionId)
                    : jdbc.queryForList("""
                            select count(*) as n,
                                   avg(pred_kg) as mean_pred,
                                   avg(act_kg) as mean_act,
                                   max(run_id::text)::uuid as source_run_id
                              from (
                                  select (cr.outputs ->> 'forecast_total_yield_kg')::numeric as pred_kg,
                                         cr.run_id,
                                         (select sum(t.weight_kg) from trace_lots t
                                           where t.farm_id = b.farm_id and t.source_batch_id = b.id
                                             and t.voided_at is null) as act_kg
                                    from batches b
                                    join farms f on f.id = b.farm_id
                                    join calculation_results cr on cr.subject_type = 'batch'
                                         and cr.subject_id = b.id and cr.module_key = 'flora.yield'
                                         and cr.is_latest_accepted = true
                                   where f.organization_id = ?
                                     and b.crop_profile_version_id = ?
                                     and (cr.outputs ->> 'forecast_total_yield_kg') is not null
                              ) t
                             where act_kg is not null and pred_kg is not null and pred_kg > 0
                            """, orgId, versionId);
            if (statsRows.isEmpty()) continue;
            int n = statsRows.get(0).get("n") instanceof Number num ? num.intValue() : 0;
            BigDecimal meanPred = toBigDecimal(statsRows.get(0).get("mean_pred"));
            BigDecimal meanAct = toBigDecimal(statsRows.get(0).get("mean_act"));
            UUID sourceRunId = statsRows.get(0).get("source_run_id") instanceof UUID u ? u : null;

            String ymKey = params.containsKey("ym_kg_ha") ? "ym_kg_ha" : "ymKgHa";
            Optional<DivergenceEvaluation> eval = evaluateDivergence(
                    n, minSamples, meanPred, meanAct, threshold, ym, ymKey, "kg/ha");
            if (eval.isEmpty()) continue;

            DivergenceEvaluation d = eval.get();
            Map<String, Object> propInner = new LinkedHashMap<>(params);
            propInner.put(ymKey, d.suggestedValue());
            Map<String, Object> curWrap = new LinkedHashMap<>();
            curWrap.put("params", params);
            String ageJson = (String) prof.get("age_json");
            curWrap.put("ageBandRules", ageJson == null ? null : parseMap(ageJson));
            Map<String, Object> propWrap = new LinkedHashMap<>();
            propWrap.put("params", propInner);
            propWrap.put("ageBandRules", ageJson == null ? null : parseMap(ageJson));

            String notes = prof.get("notes") == null ? "" : String.valueOf(prof.get("notes"));
            boolean placeholder = notes.toLowerCase().contains("placeholder") || notes.toLowerCase().contains("pending");

            insertProposal(orgId, farmId, "crop", (UUID) prof.get("profile_id"), versionId,
                    ((Number) prof.get("version")).intValue(), "flora.yield", sourceRunId,
                    n, minSamples, d.meanError(), d.meanErrorPct(), threshold,
                    curWrap, propWrap, List.of(d.diffItem()), d.confidenceNote(), placeholder, userId, idemKey)
                    .ifPresent(created::add);
        }
        return created;
    }

    @Transactional
    public CalibrationProposalDto approveAndMint(UUID userId, UUID orgId, UUID proposalId,
                                                 CalibrationDecisionRequest req, String idempotencyKey) {
        requireOrgManager(userId, orgId);
        String idemKey = normalizeKey(idempotencyKey);
        if (idemKey != null) {
            Optional<UUID> replay = findByAuditKey(orgId, "approved", idemKey);
            if (replay.isPresent() && proposalId.equals(replay.get())) {
                return get(userId, orgId, proposalId);
            }
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, domain, profile_id, base_version_id, base_version_no,
                       module_key, proposed_params::text as proposed_json, status
                  from profile_calibration_proposals
                 where organization_id = ? and id = ?
                 for update
                """, orgId, proposalId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "calibration proposal not found");
        }
        Map<String, Object> r = rows.get(0);
        String status = String.valueOf(r.get("status"));
        if (!"pending".equals(status)) {
            throw new ConflictException("calibration proposal is already " + status);
        }

        String domain = String.valueOf(r.get("domain"));
        UUID profileId = (UUID) r.get("profile_id");
        String moduleKey = String.valueOf(r.get("module_key"));
        Map<String, Object> proposedParams = parseMap((String) r.get("proposed_json"));
        String decisionNote = req != null && req.note() != null && !req.note().isBlank() ? req.note().trim() : null;
        String versionNotes = "Calibrated from " + moduleKey + " proposal " + proposalId.toString().substring(0, 8)
                + (decisionNote != null ? " — " + decisionNote : "");

        UUID mintedVersionId;
        int mintedVersionNo;
        if ("aqua".equals(domain)) {
            List<UUID> owned = jdbc.queryForList(
                    "select id from aqua_profiles where id = ? and organization_id = ?", UUID.class, profileId, orgId);
            if (owned.isEmpty()) {
                throw new ConflictException("copy this global aquaculture profile to your organization before minting a version");
            }
            Integer maxVer = jdbc.queryForObject(
                    "select coalesce(max(version_no), 0) from aqua_profile_versions where aqua_profile_id = ?",
                    Integer.class, profileId);
            mintedVersionNo = (maxVer == null ? 0 : maxVer) + 1;
            mintedVersionId = jdbc.queryForObject("""
                    insert into aqua_profile_versions (
                        aqua_profile_id, version_no, effective_from,
                        temp_min_c, temp_max_c, do_min_mg_l, ph_min, ph_max,
                        salinity_min_psu, salinity_max_psu, nh3_max_mg_l,
                        stocking_unit, max_stocking_density, target_fcr,
                        expected_moisture_loss_pct, target_harvest_weight_g, notes)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    profileId, mintedVersionNo, Date.valueOf(LocalDate.now(clock)),
                    toBigDecimal(proposedParams.get("tempMinC")),
                    toBigDecimal(proposedParams.get("tempMaxC")),
                    toBigDecimal(proposedParams.get("doMinMgL")),
                    toBigDecimal(proposedParams.get("phMin")),
                    toBigDecimal(proposedParams.get("phMax")),
                    toBigDecimal(proposedParams.get("salinityMinPsu")),
                    toBigDecimal(proposedParams.get("salinityMaxPsu")),
                    toBigDecimal(proposedParams.get("nh3MaxMgL")),
                    optStr(proposedParams.get("stockingUnit")),
                    toBigDecimal(proposedParams.get("maxStockingDensity")),
                    toBigDecimal(proposedParams.get("targetFcr")),
                    toBigDecimal(proposedParams.get("expectedMoistureLossPct")),
                    toBigDecimal(proposedParams.get("targetHarvestWeightG")),
                    versionNotes);
        } else {
            OrgProfileVersionDto minted = orgProfiles.publishVersion(
                    userId, orgId, domain, profileId,
                    new PublishProfileVersionRequest(proposedParams, versionNotes));
            mintedVersionId = minted.versionId();
            mintedVersionNo = minted.versionNo();
        }

        jdbc.update("""
                update profile_calibration_proposals
                   set status = 'approved',
                       minted_version_id = ?,
                       minted_version_no = ?,
                       decision_note = ?,
                       decided_by = ?,
                       decided_at = now()
                 where organization_id = ? and id = ?
                """, mintedVersionId, mintedVersionNo, decisionNote, userId, orgId, proposalId);

        insertAudit(orgId, proposalId, "approved", idemKey, userId, decisionNote, mintedVersionId, mintedVersionNo);

        return list(userId, orgId, domain, "approved").stream()
                .filter(p -> proposalId.equals(p.id()))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public CalibrationProposalDto dismiss(UUID userId, UUID orgId, UUID proposalId,
                                          CalibrationDecisionRequest req, String idempotencyKey) {
        requireOrgManager(userId, orgId);
        String idemKey = normalizeKey(idempotencyKey);
        if (idemKey != null) {
            Optional<UUID> replay = findByAuditKey(orgId, "dismissed", idemKey);
            if (replay.isPresent() && proposalId.equals(replay.get())) {
                return get(userId, orgId, proposalId);
            }
        }
        List<String> statuses = jdbc.queryForList("""
                select status from profile_calibration_proposals
                 where organization_id = ? and id = ?
                 for update
                """, String.class, orgId, proposalId);
        if (statuses.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "calibration proposal not found");
        }
        if (!"pending".equals(statuses.get(0))) {
            throw new ConflictException("calibration proposal is already " + statuses.get(0));
        }
        String decisionNote = req != null && req.note() != null && !req.note().isBlank() ? req.note().trim() : null;
        jdbc.update("""
                update profile_calibration_proposals
                   set status = 'dismissed',
                       decision_note = ?,
                       decided_by = ?,
                       decided_at = now()
                 where organization_id = ? and id = ?
                """, decisionNote, userId, orgId, proposalId);

        insertAudit(orgId, proposalId, "dismissed", idemKey, userId, decisionNote, null, null);

        return list(userId, orgId, null, "dismissed").stream()
                .filter(p -> proposalId.equals(p.id()))
                .findFirst()
                .orElseThrow();
    }

    private Optional<UUID> insertProposal(UUID orgId, UUID farmId, String domain, UUID profileId,
                                          UUID baseVersionId, int baseVersionNo, String moduleKey, UUID sourceRunId,
                                          int sampleCount, int minSamples, BigDecimal meanError,
                                          BigDecimal meanErrorPct, BigDecimal thresholdPct,
                                          Map<String, Object> currentParams, Map<String, Object> proposedParams,
                                          List<ParamDiffItem> diffSummary, String confidenceNote,
                                          boolean isPlaceholder, UUID userId, String idemKey) {
        try {
            UUID id = jdbc.queryForObject("""
                    insert into profile_calibration_proposals (
                        organization_id, farm_id, domain, profile_id, base_version_id, base_version_no,
                        module_key, source_run_id, sample_count, min_sample_threshold, mean_error, mean_error_pct,
                        divergence_threshold_pct, current_params, proposed_params, diff_summary,
                        confidence_note, is_placeholder, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    orgId, farmId, domain, profileId, baseVersionId, baseVersionNo,
                    moduleKey, sourceRunId, sampleCount, minSamples, meanError, meanErrorPct, thresholdPct,
                    toJson(currentParams), toJson(proposedParams), toJson(diffSummary),
                    confidenceNote, isPlaceholder, userId);
            if (id != null) {
                insertAudit(orgId, id, "proposed", null, userId, confidenceNote, null, null);
            }
            return Optional.ofNullable(id);
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    private void insertAudit(UUID orgId, UUID proposalId, String action, String idemKey,
                             UUID actorId, String note, UUID mintedVersionId, Integer mintedVersionNo) {
        jdbc.update("""
                insert into profile_calibration_audit (
                    organization_id, proposal_id, action, idempotency_key,
                    actor_id, note, minted_version_id, minted_version_no)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, orgId, proposalId, action, idemKey, actorId, note, mintedVersionId, mintedVersionNo);
    }

    private Optional<UUID> findByAuditKey(UUID orgId, String action, String idemKey) {
        return jdbc.query(
                "select proposal_id from profile_calibration_audit"
                        + " where organization_id = ? and action = ? and idempotency_key = ? limit 1",
                (rs, i) -> rs.getObject(1, UUID.class), orgId, action, idemKey)
                .stream().findFirst();
    }

    private CalibrationProposalDto mapProposal(java.sql.ResultSet rs) throws java.sql.SQLException {
        String dom = rs.getString("domain");
        UUID profileId = rs.getObject("profile_id", UUID.class);
        String[] meta = lookupProfileMeta(dom, profileId);
        return new CalibrationProposalDto(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                dom, profileId, meta[0], meta[1],
                rs.getObject("base_version_id", UUID.class),
                rs.getInt("base_version_no"),
                rs.getString("module_key"),
                rs.getObject("source_run_id", UUID.class),
                rs.getInt("sample_count"),
                rs.getInt("min_sample_threshold"),
                rs.getBigDecimal("mean_error"),
                rs.getBigDecimal("mean_error_pct"),
                rs.getBigDecimal("divergence_threshold_pct"),
                parseMap(rs.getString("current_json")),
                parseMap(rs.getString("proposed_json")),
                parseDiffs(rs.getString("diff_json")),
                rs.getString("confidence_note"),
                rs.getBoolean("is_placeholder"),
                rs.getString("status"),
                rs.getObject("minted_version_id", UUID.class),
                (Integer) rs.getObject("minted_version_no"),
                rs.getString("decision_note"),
                rs.getObject("decided_by", UUID.class),
                toOffsetDateTime(rs.getObject("decided_at")),
                toOffsetDateTime(rs.getObject("created_at")));
    }

    private String[] lookupProfileMeta(String domain, UUID profileId) {
        String table = "aqua".equals(domain) ? "aqua_profiles" : domain + "_profiles";
        return jdbc.query("select code, name from " + table + " where id = ?",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2)}, profileId)
                .stream().findFirst().orElse(new String[]{"UNKNOWN", "Unknown Profile"});
    }

    private Map<String, Object> aquaParamsMap(Map<String, Object> row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tempMinC", row.get("temp_min_c"));
        m.put("tempMaxC", row.get("temp_max_c"));
        m.put("doMinMgL", row.get("do_min_mg_l"));
        m.put("phMin", row.get("ph_min"));
        m.put("phMax", row.get("ph_max"));
        m.put("salinityMinPsu", row.get("salinity_min_psu"));
        m.put("salinityMaxPsu", row.get("salinity_max_psu"));
        m.put("nh3MaxMgL", row.get("nh3_max_mg_l"));
        m.put("stockingUnit", row.get("stocking_unit"));
        m.put("maxStockingDensity", row.get("max_stocking_density"));
        m.put("targetFcr", row.get("target_fcr"));
        m.put("expectedMoistureLossPct", row.get("expected_moisture_loss_pct"));
        m.put("targetHarvestWeightG", row.get("target_harvest_weight_g"));
        return m;
    }

    private void requireOrgManager(UUID userId, UUID orgId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select 1 from organization_memberships where organization_id = ? and user_id = ?"
                        + " and revoked_at is null and role in ('owner', 'manager')",
                orgId, userId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("manager role required");
        }
    }

    private static String normalizeKey(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String k = raw.trim();
        if (k.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be 1..128 chars");
        }
        return k;
    }

    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<ParamDiffItem> parseDiffs(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            return json.readValue(raw, DIFF_LIST_TYPE);
        } catch (Exception e) {
            return List.of();
        }
    }

    private String toJson(Object obj) {
        try {
            return json.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalArgumentException("failed to serialize JSON", e);
        }
    }

    private static BigDecimal toBigDecimal(Object v) {
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n && Double.isFinite(n.doubleValue())) return BigDecimal.valueOf(n.doubleValue());
        return null;
    }

    private static String optStr(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }
}
