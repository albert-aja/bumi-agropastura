package com.bumi.agropastura.sandbox;

import com.bumi.agropastura.iot.ingest.IngestResult;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs for the dev-only interactive IoT sandbox helper. */
public final class SandboxDtos {

    private SandboxDtos() {}

    public record CatalogResponse(
            UUID farmId,
            String farmName,
            String timezone,
            List<DomainGroup> domains,
            List<PaddockPolygon> paddocks,
            List<ScenarioPreset> presets
    ) {}

    public record DomainGroup(
            String key,
            String label,
            List<SandboxDeviceDto> devices
    ) {}

    public record SandboxDeviceDto(
            UUID id,
            String serial,
            String name,
            String status,
            boolean isSimulated,
            String deviceTypeCode,
            String deviceTypeName,
            int typeVersion,
            int sampleIntervalS,
            int staleAfterMin,
            List<ChannelSchema> channels,
            AttachmentInfo attachment
    ) {}

    public record ChannelSchema(
            String channel,
            String unit,
            BigDecimal min,
            BigDecimal max,
            List<String> agg,
            BigDecimal threshold,
            Integer intervalS
    ) {}

    public record AttachmentInfo(
            String targetType,
            UUID targetId,
            String targetName,
            String meterRole
    ) {}

    public record PaddockPolygon(
            UUID blockId,
            String code,
            String name,
            double centroidLat,
            double centroidLon,
            List<List<double[]>> rings
    ) {}

    public record ScenarioPreset(
            String id,
            String domain,
            String name,
            String description,
            String targetTypeCode,
            Map<String, Object> channels,
            String positionPreset
    ) {}

    public record InjectTelemetryRequest(
            UUID deviceId,
            OffsetDateTime timestamp,
            Map<String, BigDecimal> channels,
            Map<String, String> units,
            Integer repeatCount,
            Integer timeStepMinutes,
            Integer seq,
            boolean evaluateNow
    ) {}

    public record InjectPositionRequest(
            UUID deviceId,
            OffsetDateTime timestamp,
            Double lat,
            Double lon,
            Double accuracyM,
            String preset,
            boolean evaluateNow
    ) {}

    public record InjectResponse(
            IngestResult ingestResult,
            int samplesSent,
            List<String> notes,
            ImpactSummary impact
    ) {}

    public record ImpactSummary(
            int aggregatedFeatures,
            int jobsProcessed,
            int remainingPendingJobs,
            boolean jobDrainCapped,
            List<AlertSummary> openAlerts,
            List<AlertSummary> recentResolvedAlerts,
            List<IrrigationPlanSummary> suggestedIrrigationPlans,
            List<CalcResultSummary> latestCalcResults,
            List<PaddockAlarmState> paddockAlarms
    ) {}

    public record AlertSummary(
            UUID id,
            UUID zoneId,
            String code,
            String severity,
            String status,
            String message,
            OffsetDateTime createdAt,
            OffsetDateTime resolvedAt
    ) {}

    public record IrrigationPlanSummary(
            UUID id,
            UUID zoneId,
            UUID irrigationLineId,
            String planDate,
            BigDecimal plannedDepthMm,
            String status,
            String source,
            String note
    ) {}

    public record CalcResultSummary(
            UUID runId,
            String moduleKey,
            String subjectType,
            UUID subjectId,
            String acceptanceStatus,
            Map<String, Object> flags,
            OffsetDateTime createdAt
    ) {}

    public record PaddockAlarmState(
            UUID animalId,
            String animalTag,
            UUID blockId,
            String paddockName,
            String alertStatus
    ) {}
}

