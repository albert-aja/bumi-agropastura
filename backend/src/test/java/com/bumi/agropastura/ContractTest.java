package com.bumi.agropastura;

import com.bumi.agropastura.dto.ApiDtos;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.TraceEntry;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Static audit of the three contracts that must agree: Java DTOs, TypeScript types/client, SQL CHECK constraints.
 * Needs no database. Reads ../frontend and ../supabase relative to backend/.
 */
class ContractTest {

    private static final Path ROOT = Path.of("..");
    private static final Path TS_TYPES = ROOT.resolve("frontend/src/types/api.ts");
    private static final Path TS_CLIENT = ROOT.resolve("frontend/src/api/client.ts");
    private static final Path SQL = ROOT.resolve("supabase/migrations/001_v1_schema.sql");

    private static String read(Path p) throws IOException {
        assumeTrue(Files.exists(p), p + " not found (run from backend/)");
        return Files.readString(p);
    }

    // ------------------------------------------------------------ DTO field names vs TS interfaces

    private static Set<String> tsFields(String ts, String iface) {
        Matcher m = Pattern.compile("export interface " + iface + "(?:<[^>]+>)? \\{(.*?)\\n\\}", Pattern.DOTALL).matcher(ts);
        assertTrue(m.find(), "TS interface missing: " + iface);
        Set<String> out = new TreeSet<>();
        for (String line : m.group(1).split("\\n")) {
            Matcher f = Pattern.compile("^\\s{2}(\\w+)\\??:").matcher(line);
            if (f.find()) out.add(f.group(1));
        }
        return out;
    }

    private static Set<String> javaFields(Class<?> record) {
        return Arrays.stream(record.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Fields the API already has and api.ts does not declare yet (water_balance@2, nothing on the web reads them).
     * Every other difference still fails. Once the web declares them, delete the entry; it is harmless until then.
     */
    private static final Map<String, Set<String>> PENDING_IN_WEB = Map.of(
            "Snapshot", Set.of("moduleVersion", "surfaceDepletionCloseMm"),
            "PlanCoverage", Set.of("pkUnit"),
            "ReadingRequest", Set.of("tempMinC", "tempMinSource", "tempMinQuality", "rhMeanPct", "rhMeanSource",
                    "rhMeanQuality", "et0ForecastMm", "et0ForecastSource", "et0ForecastQuality"));

    /** Fields the web adds itself after loading, which the API never sends (see the comment on the field in api.ts). */
    private static final Map<String, Set<String>> SET_BY_WEB_CLIENT = Map.of("Alert", Set.of("farmId"));

    @Test
    void dtoFieldNames_matchTypescriptInterfaces() throws IOException {
        String ts = read(TS_TYPES);
        Map<String, Class<?>> pairs = new LinkedHashMap<>();
        pairs.put("AssetPassport", com.bumi.agropastura.passport.PassportDtos.AssetPassportDto.class);
        pairs.put("MilestoneEstimate", com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto.class);
        pairs.put("PassportLineageNode", com.bumi.agropastura.passport.PassportDtos.PassportLineageNodeDto.class);
        pairs.put("PassportEvent", com.bumi.agropastura.passport.PassportDtos.PassportEventDto.class);
        pairs.put("PassportCurvePoint", com.bumi.agropastura.passport.PassportDtos.PassportCurvePointDto.class);
        pairs.put("PassportHold", com.bumi.agropastura.passport.PassportDtos.PassportHoldDto.class);
        pairs.put("PassportCostRollup", com.bumi.agropastura.passport.PassportDtos.PassportCostRollupDto.class);
        pairs.put("PassportLot", com.bumi.agropastura.passport.PassportDtos.PassportLotDto.class);
        pairs.put("Farm", ApiDtos.FarmDto.class);
        pairs.put("GateLog", com.bumi.agropastura.health.GateLogDtos.GateLogDto.class);
        pairs.put("FarmBenchmarkRow", com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkRowDto.class);
        pairs.put("FarmBenchmark", com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkDto.class);
        pairs.put("FarmTrendBucket", com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmTrendBucketDto.class);
        pairs.put("FarmBenchmarkTrends", com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkTrendsDto.class);
        pairs.put("FarmOverview", ApiDtos.FarmOverviewDto.class);
        pairs.put("FarmOverviewSummary", ApiDtos.FarmOverviewSummaryDto.class);
        pairs.put("AquaProfile", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaProfileDto.class);
        pairs.put("WaterUnit", com.bumi.agropastura.aquaculture.AquacultureDtos.WaterUnitDto.class);
        pairs.put("PartnershipSummary", com.bumi.agropastura.commerce.partnership.PartnershipDtos.PartnershipSummaryDto.class);
        pairs.put("PartnerAssetOption", com.bumi.agropastura.commerce.partnership.PartnershipDtos.PartnerAssetOptionDto.class);
        pairs.put("Partnership", com.bumi.agropastura.commerce.partnership.PartnershipDtos.PartnershipDto.class);
        pairs.put("PartnershipAdvance", com.bumi.agropastura.commerce.partnership.PartnershipDtos.PartnershipAdvanceDto.class);
        pairs.put("PartnershipReturn", com.bumi.agropastura.commerce.partnership.PartnershipDtos.PartnershipReturnDto.class);
        pairs.put("PartnershipSettlement", com.bumi.agropastura.commerce.partnership.PartnershipDtos.PartnershipSettlementDto.class);
        pairs.put("AquaCohort", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortDto.class);
        pairs.put("WaterReading", com.bumi.agropastura.aquaculture.AquacultureDtos.WaterReadingDto.class);
        pairs.put("WaterQualityAnalysis", com.bumi.agropastura.aquaculture.AquacultureDtos.WaterQualityAnalysisDto.class);
        pairs.put("CohortEvent", com.bumi.agropastura.aquaculture.AquacultureDtos.CohortEventDto.class);
        pairs.put("HarvestGrade", com.bumi.agropastura.aquaculture.AquacultureDtos.HarvestGrade.class);
        pairs.put("AquaLedgerLine", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaLedgerLineDto.class);
        pairs.put("AquaUnsettledFeeding", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaUnsettledFeedingDto.class);
        pairs.put("AquaUnsettledFeedingsResponse", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaUnsettledFeedingsResponse.class);
        pairs.put("AquaSettleResult", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaSettleResultDto.class);
        pairs.put("CohortPerformance", com.bumi.agropastura.aquaculture.AquacultureDtos.CohortPerformanceDto.class);
        pairs.put("AquaGrowth", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaGrowthDto.class);
        pairs.put("AquaHealthVisit", com.bumi.agropastura.aquaculture.AquacultureDtos.AquaHealthVisitDto.class);
        pairs.put("LineageNode", com.bumi.agropastura.lineage.LineageDtos.LineageNodeDto.class);
        pairs.put("CohortLineage", com.bumi.agropastura.lineage.LineageDtos.CohortLineageDto.class);
        pairs.put("SubstrateProfile", com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.SubstrateProfileDto.class);
        pairs.put("SubstrateUnit", com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.SubstrateUnitDto.class);
        pairs.put("BioconversionBatch", com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.BioconversionBatchDto.class);
        pairs.put("BioconversionEvent", com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.BioconversionEventDto.class);
        pairs.put("SubstrateClimateReading", com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.SubstrateClimateReadingDto.class);
        pairs.put("BlockHold", com.bumi.agropastura.fertilizer.FertilizerDtos.BlockHoldDto.class);
        pairs.put("NutrientCredit", com.bumi.agropastura.fertilizer.FertilizerDtos.NutrientCreditDto.class);
        pairs.put("SoilTest", ApiDtos.SoilTestDto.class);
        pairs.put("ZoneNutrientBalance", com.bumi.agropastura.dto.NutrientDtos.NutrientBalanceDto.class);
        pairs.put("ZoneAgronomy", com.bumi.agropastura.dto.FloraAgronomyDtos.ZoneAgronomyDto.class);
        pairs.put("GddSummary", com.bumi.agropastura.dto.FloraAgronomyDtos.GddSummaryDto.class);
        pairs.put("VpdSummary", com.bumi.agropastura.dto.FloraAgronomyDtos.VpdSummaryDto.class);
        pairs.put("DiseaseSummary", com.bumi.agropastura.dto.FloraAgronomyDtos.DiseaseSummaryDto.class);
        pairs.put("YieldSummary", com.bumi.agropastura.dto.FloraAgronomyDtos.YieldSummaryDto.class);
        pairs.put("Npk", com.bumi.agropastura.fertilizer.FertilizerDtos.Npk.class);
        pairs.put("BlockBalance", com.bumi.agropastura.fertilizer.FertilizerDtos.BlockBalanceDto.class);
        pairs.put("NutrientEntry", com.bumi.agropastura.fertilizer.FertilizerDtos.NutrientEntryDto.class);
        pairs.put("NpkFeedReconcileResult", com.bumi.agropastura.fertilizer.FertilizerDtos.NpkFeedReconcileDto.class);
        pairs.put("PlanCoverage", com.bumi.agropastura.fertilizer.FertilizerDtos.PlanCoverageDto.class);
        pairs.put("FertPolicy", com.bumi.agropastura.fertilizer.FertilizerDtos.PolicyDto.class);
        pairs.put("FertPolicyOverview", com.bumi.agropastura.fertilizer.FertilizerDtos.PolicyOverview.class);
        pairs.put("WeatherForecastDayDto", com.bumi.agropastura.weather.WeatherDtos.WeatherForecastDayDto.class);
        pairs.put("WeatherForecastHourDto", com.bumi.agropastura.weather.WeatherDtos.WeatherForecastHourDto.class);
        pairs.put("WeatherForecastResponseDto", com.bumi.agropastura.weather.WeatherDtos.WeatherForecastResponseDto.class);
        pairs.put("Pen", com.bumi.agropastura.dto.CoreOpsDtos.PenDto.class);
        pairs.put("PenAnalytics", com.bumi.agropastura.dto.CoreOpsDtos.PenAnalyticsDto.class);
        pairs.put("FeedNutrientSpec", com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecDto.class);
        pairs.put("FeedNutrientSpecRequest", com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecRequest.class);
        pairs.put("FeedMillInputLine", com.bumi.agropastura.livestock.FeedDtos.FeedMillInputLine.class);
        pairs.put("FeedMillMixRequest", com.bumi.agropastura.livestock.FeedDtos.FeedMillMixRequest.class);
        pairs.put("FeedMillInput", com.bumi.agropastura.livestock.FeedDtos.FeedMillInputDto.class);
        pairs.put("FeedMillRun", com.bumi.agropastura.livestock.FeedDtos.FeedMillRunDto.class);
        pairs.put("GroupAnalytics", com.bumi.agropastura.dto.CoreOpsDtos.GroupAnalyticsDto.class);
        pairs.put("PenHeatForecastWarning", com.bumi.agropastura.dto.CoreOpsDtos.PenHeatForecastWarningDto.class);
        pairs.put("FaunaThiSummary", com.bumi.agropastura.dto.CoreOpsDtos.FaunaThiSummary.class);
        pairs.put("FaunaStockingSummary", com.bumi.agropastura.dto.CoreOpsDtos.FaunaStockingSummary.class);
        pairs.put("ZoneAttribute", ApiDtos.ZoneAttributeDto.class);
        pairs.put("ZoneSummary", ApiDtos.ZoneSummaryDto.class);
        pairs.put("Snapshot", ApiDtos.SnapshotDto.class);
        pairs.put("Alert", ApiDtos.AnomalyAlertDto.class);
        pairs.put("PageResponse", com.bumi.agropastura.dto.PageResponse.class);
        pairs.put("RunResult", ApiDtos.RunResultDto.class);
        pairs.put("ReadingRequest", ApiDtos.ReadingRequest.class);
        pairs.put("IrrigationPlanCancelRequest", ApiDtos.IrrigationPlanCancelRequest.class);
        pairs.put("IrrigationPlanRejectRequest", ApiDtos.IrrigationPlanRejectRequest.class);
        pairs.put("IrrigationPlanReplaceRequest", ApiDtos.IrrigationPlanReplaceRequest.class);
        pairs.put("CandidateLine", ApiDtos.CandidateLineDto.class);
        pairs.put("IrrigationPlan", ApiDtos.IrrigationPlanDto.class);
        pairs.put("TraceEntry", TraceEntry.class);
        pairs.put("TraceStepV2", com.bumi.agropastura.engine.trace.TraceStep.class);
        pairs.put("Device", com.bumi.agropastura.dto.IotDtos.DeviceDto.class);
        pairs.put("Attachment", com.bumi.agropastura.dto.IotDtos.AttachmentDto.class);
        pairs.put("AttachmentHistory", com.bumi.agropastura.dto.IotDtos.AttachmentHistoryDto.class);
        pairs.put("DeviceHealth", com.bumi.agropastura.dto.IotDtos.DeviceHealthDto.class);
        pairs.put("PaddockAlert", com.bumi.agropastura.dto.PositionDtos.PaddockAlertDto.class);
        pairs.put("BatteryHour", com.bumi.agropastura.dto.IotDtos.BatteryHourDto.class);
        pairs.put("TraceValue", com.bumi.agropastura.engine.trace.TraceValue.class);
        pairs.put("GisSummary", com.bumi.agropastura.gis.dto.GisDtos.GisSummaryDto.class);
        pairs.put("HierarchyNode", com.bumi.agropastura.gis.dto.GisDtos.HierarchyNodeDto.class);
        pairs.put("SpatialAsset", com.bumi.agropastura.gis.dto.GisDtos.SpatialAssetDto.class);
        pairs.put("FeatureVersion", com.bumi.agropastura.gis.dto.GisDtos.FeatureVersionDto.class);
        pairs.put("ZoneAreaSyncResult", com.bumi.agropastura.gis.dto.GisDtos.ZoneAreaSyncResultDto.class);
        pairs.put("SpatialLayer", com.bumi.agropastura.gis.dto.GisDtos.SpatialLayerDto.class);
        pairs.put("MeasureResult", com.bumi.agropastura.gis.dto.GisDtos.MeasureResultDto.class);
        pairs.put("SpatialSearchResult", com.bumi.agropastura.gis.dto.GisDtos.SpatialSearchResultDto.class);
        pairs.put("ImportValidationIssue", com.bumi.agropastura.gis.dto.GisDtos.ImportValidationIssueDto.class);
        pairs.put("Tank", com.bumi.agropastura.dto.PlaceDtos.TankDto.class);
        pairs.put("ColdRoom", com.bumi.agropastura.dto.PlaceDtos.ColdRoomDto.class);
        pairs.put("Pump", com.bumi.agropastura.dto.PlaceDtos.PumpDto.class);
        pairs.put("SensorReading", com.bumi.agropastura.dto.SensorDtos.SensorReadingDto.class);
        pairs.put("SensorPlace", com.bumi.agropastura.dto.SensorDtos.SensorPlaceDto.class);
        pairs.put("SensorPoint", com.bumi.agropastura.dto.SensorDtos.SensorPointDto.class);
        pairs.put("SensorHistory", com.bumi.agropastura.dto.SensorDtos.SensorHistoryDto.class);
        pairs.put("DewPointHour", com.bumi.agropastura.dto.SensorDtos.DewPointHourDto.class);
        pairs.put("DewPointDiagnostic", com.bumi.agropastura.dto.SensorDtos.DewPointDiagnosticDto.class);
        pairs.put("ResidualDay", com.bumi.agropastura.dto.SensorDtos.ResidualDayDto.class);
        pairs.put("ResidualDiagnostic", com.bumi.agropastura.dto.SensorDtos.ResidualDiagnosticDto.class);
        pairs.put("ZoneTelemetryDiagnostics", com.bumi.agropastura.dto.SensorDtos.ZoneTelemetryDiagnosticsDto.class);
        pairs.put("ImportSummary", com.bumi.agropastura.gis.dto.GisDtos.ImportSummaryDto.class);
        pairs.put("WaterSource", com.bumi.agropastura.gis.dto.GisDtos.WaterSourceDto.class);
        pairs.put("HydraulicNode", com.bumi.agropastura.gis.dto.GisDtos.HydraulicNodeDto.class);
        pairs.put("HydraulicEdge", com.bumi.agropastura.gis.dto.GisDtos.HydraulicEdgeDto.class);
        pairs.put("HydraulicNetwork", com.bumi.agropastura.gis.dto.GisDtos.HydraulicNetworkDto.class);
        pairs.put("HydraulicTrace", com.bumi.agropastura.gis.dto.GisDtos.HydraulicTraceDto.class);
        pairs.put("FloraZoneSpatial", com.bumi.agropastura.gis.dto.GisDtos.FloraZoneSpatialDto.class);
        pairs.put("FloraSpatialSummary", com.bumi.agropastura.gis.dto.GisDtos.FloraSpatialSummaryDto.class);
        pairs.put("TerrainDataset", com.bumi.agropastura.gis.dto.GisDtos.TerrainDatasetDto.class);
        pairs.put("SpatialProcessingRun", com.bumi.agropastura.gis.dto.GisDtos.SpatialProcessingRunDto.class);
        pairs.put("ZoneTerrainStat", com.bumi.agropastura.gis.dto.GisDtos.ZoneTerrainStatDto.class);
        pairs.put("FarmTerrainSummary", com.bumi.agropastura.gis.dto.GisDtos.FarmTerrainSummaryDto.class);
        pairs.put("SatelliteObservation", com.bumi.agropastura.gis.dto.GisDtos.SatelliteObservationDto.class);
        pairs.put("VegetationIndexResult", com.bumi.agropastura.gis.dto.GisDtos.VegetationIndexResultDto.class);
        pairs.put("FarmSatelliteSummary", com.bumi.agropastura.gis.dto.GisDtos.FarmSatelliteSummaryDto.class);
        pairs.put("SatelliteZoneDelta", com.bumi.agropastura.gis.dto.GisDtos.SatelliteZoneDeltaDto.class);
        pairs.put("SatelliteComparison", com.bumi.agropastura.gis.dto.GisDtos.SatelliteComparisonDto.class);
        pairs.put("DigitalTwinInsight", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinInsightDto.class);
        pairs.put("DigitalTwinZone", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinZoneDto.class);
        pairs.put("DigitalTwinState", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinStateDto.class);
        pairs.put("DigitalTwinTimelineEvent", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinTimelineEventDto.class);
        pairs.put("DigitalTwinTimeline", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinTimelineDto.class);
        pairs.put("DigitalTwinZoneDelta", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinZoneDeltaDto.class);
        pairs.put("DigitalTwinComparison", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinComparisonDto.class);
        pairs.put("DigitalTwinBenchmarkFarm", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinBenchmarkFarmDto.class);
        pairs.put("DigitalTwinBenchmark", com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinBenchmarkDto.class);
        pairs.put("WorkOrder", com.bumi.agropastura.dto.FieldOpsDtos.WorkOrderDto.class);
        pairs.put("ChecklistItem", com.bumi.agropastura.dto.FieldOpsDtos.ChecklistItemDto.class);
        pairs.put("AttachmentRef", com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto.class);
        pairs.put("FieldReport", com.bumi.agropastura.dto.FieldOpsDtos.FieldReportDto.class);
        pairs.put("ReportTemplate", com.bumi.agropastura.dto.FieldOpsDtos.TemplateDto.class);
        pairs.put("TemplateField", com.bumi.agropastura.dto.FieldOpsDtos.TemplateFieldDto.class);
        pairs.put("OptionLabel", com.bumi.agropastura.dto.FieldOpsDtos.OptionLabelDto.class);
        pairs.put("Member", com.bumi.agropastura.dto.MemberDtos.MemberDto.class);
        pairs.put("Pen", com.bumi.agropastura.dto.CoreOpsDtos.PenDto.class);
        pairs.put("AnimalGroup", com.bumi.agropastura.dto.CoreOpsDtos.GroupDto.class);
        pairs.put("LivestockEvent", com.bumi.agropastura.dto.CoreOpsDtos.LivestockEventDto.class);
        pairs.put("QuarantineHold", com.bumi.agropastura.dto.CoreOpsDtos.QuarantineHoldDto.class);
        pairs.put("Equipment", com.bumi.agropastura.dto.EquipmentDtos.EquipmentDto.class);
        pairs.put("EquipmentLog", com.bumi.agropastura.dto.EquipmentDtos.LogDto.class);
        pairs.put("EquipmentUnitCost", com.bumi.agropastura.dto.EquipmentDtos.EquipmentUnitCostDto.class);
        pairs.put("EquipmentCostSummary", com.bumi.agropastura.dto.EquipmentDtos.EquipmentCostSummaryDto.class);
        pairs.put("GeneratorSpec", com.bumi.agropastura.backuppower.BackupPowerDtos.GeneratorSpecDto.class);
        pairs.put("GeneratorAssetLink", com.bumi.agropastura.backuppower.BackupPowerDtos.GeneratorAssetLinkDto.class);
        pairs.put("TestedAssetRef", com.bumi.agropastura.backuppower.BackupPowerDtos.TestedAssetRef.class);
        pairs.put("TransferDrill", com.bumi.agropastura.backuppower.BackupPowerDtos.TransferDrillDto.class);
        pairs.put("FuelItemOption", com.bumi.agropastura.backuppower.BackupPowerDtos.FuelItemOptionDto.class);
        pairs.put("FuelTankOption", com.bumi.agropastura.backuppower.BackupPowerDtos.FuelTankOptionDto.class);
        pairs.put("CriticalAssetOption", com.bumi.agropastura.backuppower.BackupPowerDtos.CriticalAssetOptionDto.class);
        pairs.put("GeneratorReadiness", com.bumi.agropastura.backuppower.BackupPowerDtos.GeneratorReadinessDto.class);
        pairs.put("BackupPowerOverview", com.bumi.agropastura.backuppower.BackupPowerDtos.BackupPowerOverviewDto.class);
        pairs.put("InvLot", com.bumi.agropastura.inventory.InventoryDtos.LotDto.class);
        pairs.put("InvMovement", com.bumi.agropastura.inventory.InventoryDtos.MovementDto.class);
        pairs.put("InvAllocation", com.bumi.agropastura.inventory.InventoryDtos.AllocationDto.class);
        pairs.put("InvIssueResult", com.bumi.agropastura.inventory.InventoryDtos.IssueResultDto.class);
        pairs.put("InvItemCost", com.bumi.agropastura.inventory.InventoryDtos.ItemCostValuationDto.class);
        pairs.put("StockOrder", com.bumi.agropastura.procurement.ProcurementDtos.StockOrderDto.class);
        pairs.put("StockOrderLine", com.bumi.agropastura.procurement.ProcurementDtos.StockOrderLineDto.class);
        pairs.put("GoodsReceipt", com.bumi.agropastura.procurement.ProcurementDtos.GoodsReceiptDto.class);
        pairs.put("GoodsReceiptLine", com.bumi.agropastura.procurement.ProcurementDtos.GoodsReceiptLineDto.class);
        pairs.put("PurchaseSuggestion", com.bumi.agropastura.procurement.ProcurementDtos.SuggestionDto.class);
        pairs.put("PurchaseSuggestions", com.bumi.agropastura.procurement.ProcurementDtos.SuggestionsDto.class);
        pairs.put("PurchaseRequest", com.bumi.agropastura.procurement.ProcurementDtos.PurchaseRequestDto.class);
        pairs.put("PurchaseRequestLine", com.bumi.agropastura.procurement.ProcurementDtos.PurchaseRequestLineDto.class);
        pairs.put("Scorecard", com.bumi.agropastura.procurement.ProcurementDtos.ScorecardDto.class);
        pairs.put("Supplier", com.bumi.agropastura.commerce.CommerceDtos.CounterpartyDto.class);
        pairs.put("StockCount", com.bumi.agropastura.inventory.StockCountDtos.StockCountDto.class);
        pairs.put("StockCountLine", com.bumi.agropastura.inventory.StockCountDtos.StockCountLineDto.class);
        pairs.put("InvConsumerCost", com.bumi.agropastura.inventory.InventoryDtos.IssueCostByConsumerDto.class);
        pairs.put("InvCostSummary", com.bumi.agropastura.inventory.InventoryDtos.InventoryCostSummaryDto.class);
        pairs.put("MrpForecast", com.bumi.agropastura.inventory.MrpForecastDtos.MrpForecastDto.class);
        pairs.put("MrpDemandLine", com.bumi.agropastura.inventory.MrpForecastDtos.MrpDemandLineDto.class);
        pairs.put("NutrientItemMapping", com.bumi.agropastura.inventory.MrpForecastDtos.NutrientItemMappingDto.class);
        pairs.put("EligibleNutrientItem", com.bumi.agropastura.inventory.MrpForecastDtos.EligibleNutrientItemDto.class);
        pairs.put("NutrientItemMappingsResponse", com.bumi.agropastura.inventory.MrpForecastDtos.NutrientItemMappingsResponseDto.class);
        pairs.put("CareCue", com.bumi.agropastura.care.CareCueDto.class);
        pairs.put("CareCueList", com.bumi.agropastura.care.CareCueDtos.CareCueListDto.class);
        pairs.put("InternalTransfer", com.bumi.agropastura.transfers.TransferDtos.TransferDto.class);
        pairs.put("TransferKindSummary", com.bumi.agropastura.transfers.TransferDtos.TransferKindSummaryDto.class);
        pairs.put("TransferSummary", com.bumi.agropastura.transfers.TransferDtos.TransferSummaryDto.class);
        pairs.put("Treatment", com.bumi.agropastura.dto.CoreOpsDtos.TreatmentDto.class);
        pairs.put("PestScoutingRecord", com.bumi.agropastura.health.HealthDtos.PestScoutingDto.class);
        pairs.put("VetVisit", com.bumi.agropastura.health.HealthDtos.VetVisitDto.class);
        pairs.put("AuditTreatmentItem", com.bumi.agropastura.health.HealthDtos.AuditTreatmentItemDto.class);
        pairs.put("AuditConflictItem", com.bumi.agropastura.health.HealthDtos.AuditConflictItemDto.class);
        pairs.put("AuditQuarantineItem", com.bumi.agropastura.health.HealthDtos.AuditQuarantineItemDto.class);
        pairs.put("AuditEvidencePack", com.bumi.agropastura.health.HealthDtos.AuditEvidencePackDto.class);
        pairs.put("PlantationStand", com.bumi.agropastura.plantation.PlantationDtos.PlantationStandDto.class);
        pairs.put("NurseryBatch", com.bumi.agropastura.plantation.PlantationDtos.NurseryBatchDto.class);
        pairs.put("ReplantingPlan", com.bumi.agropastura.plantation.PlantationDtos.ReplantingPlanDto.class);
        pairs.put("AgeGroupBucket", com.bumi.agropastura.plantation.PlantationDtos.AgeGroupBucketDto.class);
        pairs.put("PlantationSummary", com.bumi.agropastura.plantation.PlantationDtos.PlantationSummaryDto.class);
        pairs.put("HarvestPlan", com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanDto.class);
        pairs.put("HarvestPlanTotals", com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanTotalsDto.class);
        pairs.put("HarvestPlanBlock", com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanBlockDto.class);
        pairs.put("Bootstrap", com.bumi.agropastura.dto.ApiDtos.BootstrapDto.class);
        pairs.put("Profile", com.bumi.agropastura.dto.ApiDtos.ProfileDto.class);
        pairs.put("UpdateProfileRequest", com.bumi.agropastura.dto.ApiDtos.UpdateProfileRequest.class);
        pairs.put("AuthSessionResponse", com.bumi.agropastura.security.AuthController.AuthSessionResponse.class);
        pairs.put("OtpRequest", com.bumi.agropastura.security.AuthController.OtpRequest.class);
        pairs.put("OtpVerifyRequest", com.bumi.agropastura.security.AuthController.OtpVerifyRequest.class);
        pairs.put("OtpAccepted", com.bumi.agropastura.security.AuthController.OtpAccepted.class);
        pairs.put("BootstrapFarm", com.bumi.agropastura.dto.ApiDtos.BootstrapFarmDto.class);
        pairs.put("OrganizationInfo", com.bumi.agropastura.dto.ApiDtos.OrganizationDto.class);
        pairs.put("OrgModuleConfig", com.bumi.agropastura.service.ModuleConfigService.OrgModuleConfigDto.class);
        pairs.put("OrgFarmRef", com.bumi.agropastura.team.OrgTeamDtos.OrgFarmRefDto.class);
        pairs.put("MemberFarmAssignment", com.bumi.agropastura.team.OrgTeamDtos.MemberFarmAssignmentDto.class);
        pairs.put("OrgMember", com.bumi.agropastura.team.OrgTeamDtos.OrgMemberDto.class);
        pairs.put("PendingInvite", com.bumi.agropastura.team.OrgTeamDtos.PendingInviteDto.class);
        pairs.put("OrgTeam", com.bumi.agropastura.team.OrgTeamDtos.OrgTeamDto.class);
        pairs.put("InviteOutcome", com.bumi.agropastura.team.OrgTeamDtos.InviteOutcomeDto.class);
        pairs.put("UomDefinition", com.bumi.agropastura.reference.ReferenceDtos.UomDefinitionDto.class);
        pairs.put("DeviceTypeRef", com.bumi.agropastura.reference.ReferenceDtos.DeviceTypeDto.class);
        pairs.put("ReferenceLists", com.bumi.agropastura.reference.ReferenceDtos.ReferenceListsDto.class);
        pairs.put("SpeciesProfileOption", com.bumi.agropastura.livestock.HerdProfileService.ProfileOptionDto.class);
        pairs.put("CalcConfigSummary", com.bumi.agropastura.settings.CalcConfigDtos.CalcConfigSummaryDto.class);
        pairs.put("OrgSettings", com.bumi.agropastura.settings.CalcConfigDtos.OrgSettingsDto.class);
        pairs.put("OrgProfileSummary", com.bumi.agropastura.profiles.OrgProfileDtos.OrgProfileSummaryDto.class);
        pairs.put("OrgProfileVersion", com.bumi.agropastura.profiles.OrgProfileDtos.OrgProfileVersionDto.class);
        pairs.put("ShiftHandover", com.bumi.agropastura.handover.ShiftHandoverDtos.ShiftHandoverDto.class);
        pairs.put("SetupProgress", com.bumi.agropastura.setup.SetupDtos.SetupProgressDto.class);
        pairs.put("SetupBlock", com.bumi.agropastura.setup.SetupDtos.BlockDto.class);
        pairs.put("SoilOption", com.bumi.agropastura.setup.SetupDtos.SoilOption.class);
        pairs.put("CropOption", com.bumi.agropastura.setup.SetupDtos.CropOption.class);
        pairs.put("SetupOptions", com.bumi.agropastura.setup.SetupDtos.SetupOptionsDto.class);
        pairs.put("Manifold", com.bumi.agropastura.setup.SetupDtos.ManifoldDto.class);
        pairs.put("WaterNetwork", com.bumi.agropastura.setup.SetupDtos.WaterNetworkDto.class);
        pairs.put("WaterNetworkNode", com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkNodeDto.class);
        pairs.put("WaterNetworkEdge", com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkEdgeDto.class);
        pairs.put("WaterNetworkZoneLink", com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkZoneLinkDto.class);
        pairs.put("WaterNetworkValidationIssue", com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkValidationIssueDto.class);
        pairs.put("WaterNetworkValidation", com.bumi.agropastura.water.WaterNetworkDtos.WaterNetworkValidationDto.class);
        pairs.put("WaterDeleteResult", com.bumi.agropastura.water.WaterNetworkDtos.WaterDeleteResultDto.class);
        pairs.put("ProductionLot", com.bumi.agropastura.lots.LotDtos.ProductionLotDto.class);
        pairs.put("LotEdge", com.bumi.agropastura.lots.LotDtos.LotEdgeDto.class);
        pairs.put("LotDetail", com.bumi.agropastura.lots.LotDtos.LotDetailDto.class);
        pairs.put("LotBackfillResult", com.bumi.agropastura.lots.LotDtos.LotBackfillResultDto.class);
        pairs.put("HarvestWriteResult", com.bumi.agropastura.lots.LotDtos.HarvestWriteDto.class);
        pairs.put("Crew", com.bumi.agropastura.crews.CrewDtos.CrewDto.class);
        pairs.put("CrewWorker", com.bumi.agropastura.crews.CrewDtos.WorkerDto.class);
        pairs.put("AuditLogEntry", com.bumi.agropastura.audit.AuditLogDtos.AuditLogEntryDto.class);
        pairs.put("AuditLogPage", com.bumi.agropastura.audit.AuditLogDtos.AuditLogPageDto.class);
        pairs.put("ComplianceConflictItem", com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictDto.class);
        pairs.put("ComplianceConflictsResponse", com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictsResponseDto.class);
        pairs.put("OutboxEvent", com.bumi.agropastura.events.OutboxAdminDtos.OutboxEventDto.class);
        pairs.put("OutboxPage", com.bumi.agropastura.events.OutboxAdminDtos.OutboxPageDto.class);
        pairs.put("DiagnosticRun", com.bumi.agropastura.audit.AuditLogDtos.DiagnosticRunDto.class);
        pairs.put("ZoneDiagnostics", com.bumi.agropastura.audit.AuditLogDtos.ZoneDiagnosticsDto.class);
        pairs.put("FertDispatch", com.bumi.agropastura.fertilizer.FertilizerDtos.DispatchDto.class);
        pairs.put("PieceRate", com.bumi.agropastura.crews.CrewDtos.PieceRateDto.class);
        pairs.put("CrewAttendance", com.bumi.agropastura.crews.CrewDtos.AttendanceDto.class);
        pairs.put("CrewPieceEntry", com.bumi.agropastura.crews.CrewDtos.PieceEntryDto.class);
        pairs.put("WorkerEarnings", com.bumi.agropastura.crews.CrewDtos.WorkerEarningsDto.class);
        pairs.put("EarningsSummary", com.bumi.agropastura.crews.CrewDtos.EarningsSummaryDto.class);
        pairs.put("Ration", com.bumi.agropastura.livestock.LivestockDtos.RationDto.class);
        pairs.put("HerdPerformance", com.bumi.agropastura.livestock.LivestockDtos.PerformanceDto.class);
        pairs.put("LivestockGrazing", com.bumi.agropastura.livestock.LivestockDtos.GrazingDto.class);
        pairs.put("ProductionCurvePoint", com.bumi.agropastura.livestock.LivestockDtos.ProductionCurvePointDto.class);
        pairs.put("ProductionCurve", com.bumi.agropastura.livestock.LivestockDtos.ProductionCurveDto.class);
        pairs.put("TargetWeightPlan", com.bumi.agropastura.livestock.LivestockDtos.TargetWeightPlanDto.class);
        pairs.put("PaddockRest", com.bumi.agropastura.livestock.LivestockDtos.PaddockRestDto.class);
        pairs.put("PalmBlock", com.bumi.agropastura.palm.PalmHarvestDtos.PalmBlockDto.class);
        pairs.put("PalmHarvestEntry", com.bumi.agropastura.palm.PalmHarvestDtos.PalmHarvestEntryDto.class);
        pairs.put("PalmBlockSummary", com.bumi.agropastura.palm.PalmHarvestDtos.PalmBlockSummaryDto.class);
        pairs.put("PalmPlantingYearSummary", com.bumi.agropastura.palm.PalmHarvestDtos.PalmPlantingYearSummaryDto.class);
        pairs.put("PalmHarvestSummary", com.bumi.agropastura.palm.PalmHarvestDtos.PalmHarvestSummaryDto.class);
        pairs.put("ManureLot", com.bumi.agropastura.manure.ManureDtos.LotDto.class);
        pairs.put("Digester", com.bumi.agropastura.manure.ManureDtos.DigesterDto.class);
        pairs.put("GasLog", com.bumi.agropastura.manure.ManureDtos.GasLogDto.class);
        pairs.put("BiogasSummary", com.bumi.agropastura.manure.ManureDtos.BiogasSummaryDto.class);
        pairs.put("ManureSpread", com.bumi.agropastura.manure.ManureDtos.SpreadDto.class);
        pairs.put("BiogasRate", com.bumi.agropastura.manure.ManureDtos.RateDto.class);
        pairs.put("BiogasValuation", com.bumi.agropastura.manure.ManureDtos.ValuationDto.class);
        pairs.put("BiogasValuationDay", com.bumi.agropastura.manure.ManureDtos.ValuationDayDto.class);
        pairs.put("OutputDrop", com.bumi.agropastura.manure.ManureDtos.OutputDropDto.class);
        pairs.put("GrowingMedium", com.bumi.agropastura.horticulture.HorticultureDtos.GrowingMediumDto.class);
        pairs.put("HortCycle", com.bumi.agropastura.horticulture.HorticultureDtos.HortCycleDto.class);
        pairs.put("NutrientReading", com.bumi.agropastura.horticulture.HorticultureDtos.NutrientReadingDto.class);
        pairs.put("HortSummary", com.bumi.agropastura.horticulture.HorticultureDtos.HortSummaryDto.class);
        pairs.put("HydroSolutionAdvice", com.bumi.agropastura.horticulture.HorticultureDtos.HydroSolutionAdviceDto.class);
        pairs.put("ColdProductProfile", com.bumi.agropastura.coldchain.ColdChainDtos.ProductProfileDto.class);
        pairs.put("ColdChainLot", com.bumi.agropastura.coldchain.ColdChainDtos.ColdChainLotDto.class);
        pairs.put("ColdLotMovement", com.bumi.agropastura.coldchain.ColdChainDtos.ColdLotMovementDto.class);
        pairs.put("CarcassAnalysis", com.bumi.agropastura.coldchain.ColdChainDtos.CarcassAnalysisDto.class);
        pairs.put("ColdRoomSummary", com.bumi.agropastura.coldchain.ColdStorageDtos.ColdRoomSummaryDto.class);
        pairs.put("ColdRoomSpec", com.bumi.agropastura.coldchain.ColdStorageDtos.ColdRoomSpecDto.class);
        pairs.put("ColdRoomRate", com.bumi.agropastura.coldchain.ColdStorageDtos.ColdRoomRateDto.class);
        pairs.put("ColdRoomEnergyLog", com.bumi.agropastura.coldchain.ColdStorageDtos.ColdRoomEnergyLogDto.class);
        pairs.put("ColdHeatLoadAnalysis", com.bumi.agropastura.coldchain.ColdStorageDtos.HeatLoadAnalysisDto.class);
        pairs.put("ColdStorageAnalysis", com.bumi.agropastura.coldchain.ColdStorageDtos.ColdStorageAnalysisDto.class);
        pairs.put("ColdUnitCostAnalysis", com.bumi.agropastura.coldchain.ColdStorageDtos.ColdUnitCostAnalysisDto.class);
        pairs.put("CircularCompostAnalysis", com.bumi.agropastura.fertilizer.CircularCompostDtos.CircularCompostAnalysisDto.class);
        pairs.put("CostingBatchAnalysis", com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto.class);
        pairs.put("AllocationPolicy", com.bumi.agropastura.finance.FinanceDtos.AllocationPolicyDto.class);
        pairs.put("FarmExpense", com.bumi.agropastura.finance.FinanceDtos.FarmExpenseDto.class);
        pairs.put("FarmIncome", com.bumi.agropastura.finance.FinanceDtos.FarmIncomeDto.class);
        pairs.put("FarmBudget", com.bumi.agropastura.finance.FinanceDtos.FarmBudgetDto.class);
        pairs.put("BudgetVariance", com.bumi.agropastura.finance.FinanceDtos.BudgetVarianceDto.class);
        pairs.put("UnitMargin", com.bumi.agropastura.finance.FinanceDtos.UnitMarginDto.class);
        pairs.put("FinanceMarginSummary", com.bumi.agropastura.finance.FinanceDtos.FinanceMarginSummaryDto.class);
        pairs.put("PenHeatCard", com.bumi.agropastura.dashboard.RoleDashboardDtos.PenHeatCardDto.class);
        pairs.put("WorkOrderBrief", com.bumi.agropastura.dashboard.RoleDashboardDtos.WorkOrderBriefDto.class);
        pairs.put("SupervisorDashboard", com.bumi.agropastura.dashboard.RoleDashboardDtos.SupervisorDashboardDto.class);
        pairs.put("ManagerFinanceBlock", com.bumi.agropastura.dashboard.RoleDashboardDtos.ManagerFinanceBlockDto.class);
        pairs.put("ManagerDashboard", com.bumi.agropastura.dashboard.RoleDashboardDtos.ManagerDashboardDto.class);
        pairs.put("OwnerFarmRow", com.bumi.agropastura.dashboard.RoleDashboardDtos.OwnerFarmRowDto.class);
        pairs.put("OwnerDashboard", com.bumi.agropastura.dashboard.RoleDashboardDtos.OwnerDashboardDto.class);
        pairs.put("StreamForecast", com.bumi.agropastura.forecast.ForecastDtos.StreamForecastDto.class);
        pairs.put("UnusualValueFlag", com.bumi.agropastura.forecast.ForecastDtos.UnusualValueFlagDto.class);
        pairs.put("ForecastRiskSummary", com.bumi.agropastura.forecast.ForecastDtos.ForecastRiskSummaryDto.class);
        pairs.put("StorageUnit", com.bumi.agropastura.postproduction.PostProductionDtos.StorageUnitDto.class);
        pairs.put("StorageSensorPoint", com.bumi.agropastura.postproduction.PostProductionDtos.StorageSensorPointDto.class);
        pairs.put("GradingRun", com.bumi.agropastura.postproduction.PostProductionDtos.GradingRunDto.class);
        pairs.put("ProcessingRun", com.bumi.agropastura.postproduction.PostProductionDtos.ProcessingRunDto.class);
        pairs.put("CoaRecord", com.bumi.agropastura.postproduction.PostProductionDtos.CoaRecordDto.class);
        pairs.put("RecallLotNode", com.bumi.agropastura.postproduction.PostProductionDtos.RecallLotNodeDto.class);
        pairs.put("RecallTrace", com.bumi.agropastura.postproduction.PostProductionDtos.RecallTraceDto.class);
        pairs.put("BulkHandoff", com.bumi.agropastura.postproduction.PostProductionDtos.BulkHandoffDto.class);
        pairs.put("PostProdSummary", com.bumi.agropastura.postproduction.PostProductionDtos.PostProdSummaryDto.class);
        pairs.put("CommerceSummary", com.bumi.agropastura.commerce.CommerceDtos.CommerceSummaryDto.class);
        pairs.put("Counterparty", com.bumi.agropastura.commerce.CommerceDtos.CounterpartyDto.class);
        pairs.put("Contract", com.bumi.agropastura.commerce.CommerceDtos.ContractDto.class);
        pairs.put("Quote", com.bumi.agropastura.commerce.CommerceDtos.QuoteDto.class);
        pairs.put("OrderLine", com.bumi.agropastura.commerce.CommerceDtos.OrderLineDto.class);
        pairs.put("Order", com.bumi.agropastura.commerce.CommerceDtos.OrderDto.class);
        pairs.put("WeighbridgeTicket", com.bumi.agropastura.commerce.CommerceDtos.WeighbridgeTicketDto.class);
        pairs.put("LotDispatch", com.bumi.agropastura.commerce.CommerceDtos.LotDispatchDto.class);
        pairs.put("Invoice", com.bumi.agropastura.commerce.CommerceDtos.InvoiceDto.class);
        pairs.put("ExportBatchItem", com.bumi.agropastura.commerce.CommerceDtos.ExportBatchItemDto.class);
        pairs.put("ExportBatch", com.bumi.agropastura.commerce.CommerceDtos.ExportBatchDto.class);
        pairs.put("LaborItem", com.bumi.agropastura.commerce.CommerceDtos.LaborItemDto.class);
        pairs.put("DispatchableLot", com.bumi.agropastura.commerce.dispatch.DispatchDtos.DispatchableLotDto.class);
        pairs.put("TripHeads", com.bumi.agropastura.commerce.dispatch.DispatchDtos.TripHeadsDto.class);
        pairs.put("DispatchableTrip", com.bumi.agropastura.commerce.dispatch.DispatchDtos.DispatchableTripDto.class);
        pairs.put("LoadingSheetLine", com.bumi.agropastura.commerce.dispatch.DispatchDtos.LoadingSheetLineDto.class);
        pairs.put("LoadingSheet", com.bumi.agropastura.commerce.dispatch.DispatchDtos.LoadingSheetDto.class);
        pairs.put("DeliveryNote", com.bumi.agropastura.commerce.dispatch.DispatchDtos.DeliveryNoteDto.class);
        pairs.put("HandoverLine", com.bumi.agropastura.commerce.dispatch.DispatchDtos.HandoverLineDto.class);
        pairs.put("HandoverReceipt", com.bumi.agropastura.commerce.dispatch.DispatchDtos.HandoverReceiptDto.class);
        pairs.put("SeasonMetrics", com.bumi.agropastura.company.CompanyAnalyticsDtos.SeasonMetricsDto.class);
        pairs.put("FarmSeasonComparison", com.bumi.agropastura.company.CompanyAnalyticsDtos.FarmSeasonComparisonDto.class);
        pairs.put("SeasonComparison", com.bumi.agropastura.company.CompanyAnalyticsDtos.SeasonComparisonDto.class);
        pairs.put("WhatIfResult", com.bumi.agropastura.company.CompanyAnalyticsDtos.WhatIfResultDto.class);
        pairs.put("MachineRiskItem", com.bumi.agropastura.company.CompanyAnalyticsDtos.MachineRiskItemDto.class);
        pairs.put("MachineRiskReport", com.bumi.agropastura.company.CompanyAnalyticsDtos.MachineRiskReportDto.class);
        pairs.put("FarmSustainability", com.bumi.agropastura.company.CompanyAnalyticsDtos.FarmSustainabilityDto.class);
        pairs.put("SustainabilityReport", com.bumi.agropastura.company.CompanyAnalyticsDtos.SustainabilityReportDto.class);
        pairs.put("WhatIfParams", com.bumi.agropastura.company.WhatIfPresetDtos.WhatIfParamsDto.class);
        pairs.put("WhatIfPreset", com.bumi.agropastura.company.WhatIfPresetDtos.WhatIfPresetDto.class);
        pairs.put("DigestSchedule", com.bumi.agropastura.company.DigestDtos.DigestScheduleDto.class);
        pairs.put("DigestDelivery", com.bumi.agropastura.company.DigestDtos.DigestDeliveryDto.class);
        pairs.put("MachineMaintenancePrompt", com.bumi.agropastura.dashboard.RoleDashboardDtos.MachineMaintenancePromptDto.class);
        pairs.put("LowStockItem", com.bumi.agropastura.dashboard.RoleDashboardDtos.LowStockItemDto.class);
        pairs.put("MillComparison", com.bumi.agropastura.harvest.HarvestDtos.MillComparisonDto.class);
        pairs.put("SettlementMatch", com.bumi.agropastura.harvest.HarvestDtos.SettlementMatchDto.class);
        pairs.put("PeatWaterTableLog", com.bumi.agropastura.harvest.HarvestDtos.PeatWaterTableDto.class);
        pairs.put("StaleBunchWeightAlert", com.bumi.agropastura.harvest.HarvestDtos.StaleBunchWeightAlertDto.class);
        pairs.put("OverdueHarvestRoundAlert", com.bumi.agropastura.harvest.HarvestDtos.OverdueHarvestRoundAlertDto.class);
        pairs.put("HarvestAdvisories", com.bumi.agropastura.harvest.HarvestDtos.HarvestAdvisoriesDto.class);
        pairs.put("CropProtectionProduct", com.bumi.agropastura.cropprotection.CropProtectionDtos.CropProtectionProductDto.class);
        pairs.put("RotationWarning", com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationWarningDto.class);
        pairs.put("RotationCheck", com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationCheckDto.class);
        pairs.put("CommodityBenchmark", com.bumi.agropastura.marketprice.MarketPriceDtos.CommodityBenchmarkDto.class);
        pairs.put("CommoditySyncHealth", com.bumi.agropastura.marketprice.MarketPriceDtos.CommoditySyncHealthDto.class);
        pairs.put("CommodityBenchmarks", com.bumi.agropastura.marketprice.MarketPriceDtos.CommodityBenchmarksDto.class);
        pairs.forEach((name, cls) -> {
            Set<String> web = tsFields(ts, name);
            web.removeAll(SET_BY_WEB_CLIENT.getOrDefault(name, Set.of()));
            web.addAll(PENDING_IN_WEB.getOrDefault(name, Set.of()));
            assertEquals(javaFields(cls), web, "field mismatch: " + name + " vs " + cls.getSimpleName());
        });
    }

    // ------------------------------------------------------------ enums: TS union == SQL CHECK == Java

    private static Set<String> tsUnion(String ts, String type) {
        Matcher m = Pattern.compile("export type " + type + " = ([^\\n]+)").matcher(ts);
        assertTrue(m.find(), "TS type missing: " + type);
        Set<String> out = new TreeSet<>();
        Matcher q = Pattern.compile("'([^']+)'").matcher(m.group(1));
        while (q.find()) out.add(q.group(1));
        return out;
    }

    private static Set<String> sqlIn(String sql, String regexBeforeList) {
        Matcher m = Pattern.compile(regexBeforeList + "\\s*in\\s*\\(([^)]*)\\)").matcher(sql);
        assertTrue(m.find(), "SQL check not found: " + regexBeforeList);
        Set<String> out = new TreeSet<>();
        Matcher q = Pattern.compile("'([^']+)'").matcher(m.group(1));
        while (q.find()) out.add(q.group(1));
        return out;
    }

    private static Set<String> regexAlternatives(String re) {
        return new TreeSet<>(Arrays.asList(re.split("\\|")));
    }

    @Test
    void enums_agreeAcrossSqlTypescriptAndJava() throws IOException {
        String ts = read(TS_TYPES), sql = read(SQL);
        assertEquals(sqlIn(sql, "rainfall_source\\s+text not null check \\(rainfall_source"), tsUnion(ts, "Source"));
        assertEquals(sqlIn(sql, "rainfall_quality\\s+text not null check \\(rainfall_quality"), tsUnion(ts, "Quality"));
        assertEquals(sqlIn(sql, "water_status\\s+text check \\(water_status"), tsUnion(ts, "WaterStatus"));
        assertEquals(sqlIn(sql, "severity\\s+text not null check \\(severity"), tsUnion(ts, "Severity"));
        assertEquals(sqlIn(sql, "status\\s+text not null default 'OPEN' check \\(status"), tsUnion(ts, "AlertStatus"));
        // Java side
        assertEquals(tsUnion(ts, "Source"), regexAlternatives(ApiDtos.SOURCE_RE));
        assertEquals(tsUnion(ts, "Quality"), regexAlternatives(ApiDtos.QUALITY_RE));
        assertEquals(tsUnion(ts, "Severity"), new TreeSet<>(List.of(AlertDraft.INFO, AlertDraft.WARNING, AlertDraft.CRITICAL)));
        // snapshot / run statuses used inline in the TS interfaces
        assertEquals(sqlIn(sql, "acceptance_status\\s+text not null check \\(acceptance_status"), Set.of("accepted", "incomplete"));
        assertEquals(sqlIn(sql, "idempotency_key\\s+text not null,\\s+status\\s+text not null check \\(status"), Set.of("completed", "incomplete", "failed"));
        assertTrue(ts.contains("'accepted' | 'incomplete'") && ts.contains("'completed' | 'incomplete' | 'failed'"));
    }

    // ------------------------------------------------------------ every URL the frontend calls exists on the backend

    private static String norm(String path) {
        // an interpolation glued to a word is an optional query string, as in `entries${suffix}`
        return path.replaceAll("(?<=[A-Za-z])\\$\\{[^}]+}", "").replaceAll("\\$\\{[^}]+}", "{}").replaceAll("\\{[^}/]+}", "{}").replaceAll("\\?.*$", "");
    }

    @Test
    void frontendRoutes_existInTheController() throws IOException, ClassNotFoundException {
        String client = read(TS_CLIENT);
        Set<String> backend = new TreeSet<>();
        for (Class<?> cls : restControllers()) {
            for (Method m : cls.getDeclaredMethods()) {
                String prefix = "/api/v1" + classPrefix(cls);
                if (m.getAnnotation(GetMapping.class) != null) backend.add("GET " + norm(prefix + first(m.getAnnotation(GetMapping.class).value())));
                if (m.getAnnotation(PostMapping.class) != null) backend.add("POST " + norm(prefix + first(m.getAnnotation(PostMapping.class).value())));
                if (m.getAnnotation(PutMapping.class) != null) backend.add("PUT " + norm(prefix + first(m.getAnnotation(PutMapping.class).value())));
                if (m.getAnnotation(PatchMapping.class) != null) backend.add("PATCH " + norm(prefix + first(m.getAnnotation(PatchMapping.class).value())));
                if (m.getAnnotation(DeleteMapping.class) != null) backend.add("DELETE " + norm(prefix + first(m.getAnnotation(DeleteMapping.class).value())));
            }
        }
        // request<T>(`/path`)  => GET ; post<T>(`/path`...) => POST ; request<T>(..., { method: 'POST' })
        Set<String> used = new TreeSet<>();
        Matcher g = Pattern.compile("request<[^>]+>\\(\\s*(?:`([^`]+)`|'([^']+)'|\"([^\"]+)\")(?:\\s*,\\s*\\{\\s*method:\\s*'(\\w+)')?").matcher(client);
        while (g.find()) {
            String path = g.group(1) != null ? g.group(1) : g.group(2) != null ? g.group(2) : g.group(3);
            used.add((g.group(4) == null ? "GET" : g.group(4)) + " " + norm("/api/v1" + path));
        }
        Matcher p = Pattern.compile("post<[^>]+>\\(\\s*(?:`([^`]+)`|'([^']+)'|\"([^\"]+)\")").matcher(client);
        while (p.find()) {
            String path = p.group(1) != null ? p.group(1) : p.group(2) != null ? p.group(2) : p.group(3);
            used.add("POST " + norm("/api/v1" + path));
        }
        assertFalse(used.isEmpty());
        for (String u : used) assertTrue(backend.contains(u), "frontend calls " + u + " but backend has " + backend);
        assertTrue(client.contains("'Idempotency-Key'"), "run() must send the Idempotency-Key header");
        assertTrue(client.contains("VITE_API_BASE_URL"), "base URL must come from VITE_API_BASE_URL");
    }

    /** Every @RestController in the backend package, except the device-key ingest endpoint (Task 11), found by classpath scan. */
    private static List<Class<?>> restControllers() throws ClassNotFoundException {
        var scanner = new org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new org.springframework.core.type.filter.AnnotationTypeFilter(org.springframework.web.bind.annotation.RestController.class));
        List<Class<?>> out = new ArrayList<>();
        for (var bd : scanner.findCandidateComponents("com.bumi.agropastura")) {
            Class<?> c = Class.forName(bd.getBeanClassName());
            if (!c.getSimpleName().equals("IngestController")) out.add(c);
        }
        return out;
    }

    @Test
    void everyControllerRoute_isFarmScoped_andThereAreNoActuatorRoutes() throws ClassNotFoundException {
        List<Class<?>> controllers = restControllers();
        assertTrue(controllers.contains(com.bumi.agropastura.controller.ApiController.class));
        assertTrue(controllers.stream().anyMatch(c -> c.getSimpleName().equals("DeviceController")), "scan must cover DeviceController");
        for (Class<?> cls : controllers) {
            for (Method m : cls.getDeclaredMethods()) {
                String path = null;
                if (m.getAnnotation(GetMapping.class) != null) path = classPrefix(cls) + first(m.getAnnotation(GetMapping.class).value());
                if (m.getAnnotation(PostMapping.class) != null) path = classPrefix(cls) + first(m.getAnnotation(PostMapping.class).value());
                if (path == null) continue;
                assertTrue(path.equals("/farms") || path.equals("/me/bootstrap")
                                || path.equals("/farms/benchmark")
                                || path.equals("/farms/benchmark/trends")
                                || path.equals("/me/notification-prefs")
                                || path.equals("/setup-codes/redeem")
                                || path.equals("/admin/bootstrap/setup-codes")
                                || path.equals("/admin/bootstrap/organizations")
                                || path.equals("/organizations/{organizationId}/farms")
                                || path.equals("/organizations/{organizationId}/demo-farm")
                                || path.equals("/organizations/{organizationId}/modules")
                                || path.equals("/organizations/{organizationId}/team")
                                || path.equals("/organizations/{organizationId}/team/invites")
                                || path.equals("/organizations/{organizationId}/team/invites/{inviteId}/revoke")
                                || path.equals("/organizations/{organizationId}/calc-configs")
                                || path.equals("/organizations/{organizationId}/calc-configs/{moduleKey}")
                                || path.equals("/organizations/{organizationId}/loss-rules")
                                || path.equals("/organizations/{organizationId}/settings")
                                || path.equals("/organizations/{organizationId}/profiles/{domain}")
                                || path.equals("/organizations/{organizationId}/profiles/{domain}/{profileId}/versions")
                                || path.equals("/organizations/{organizationId}/profiles/{domain}/{profileId}/copy")
                                || path.equals("/organizations/{organizationId}/profiles/calibration-proposals")
                                || path.equals("/organizations/{organizationId}/profiles/calibration-proposals/{proposalId}")
                                || path.equals("/organizations/{organizationId}/profiles/calibration-proposals/{proposalId}/audit")
                                || path.equals("/organizations/{organizationId}/profiles/calibration-proposals/scan")
                                || path.equals("/organizations/{organizationId}/profiles/calibration-proposals/{proposalId}/approve")
                                || path.equals("/organizations/{organizationId}/profiles/calibration-proposals/{proposalId}/dismiss")
                                || path.equals("/organizations/{organizationId}/analytics/whatif-presets")
                                || path.equals("/organizations/{organizationId}/digest-schedules")
                                || path.equals("/organizations/{organizationId}/digest-schedules/{scheduleId}/deliveries")
                                || path.equals("/organizations/{organizationId}/digest-schedules/{scheduleId}/run-now")
                                || path.equals("/organizations/{organizationId}/crop-protection-products")
                                || path.equals("/auth/login")
                                || path.equals("/auth/refresh")
                                || path.equals("/auth/logout")
                                || path.equals("/auth/otp/request")
                                || path.equals("/auth/otp/verify")
                                || path.startsWith("/farms/{farmId}/"),
                        "not farm-scoped: " + cls.getSimpleName() + " " + path);
                // the one exception is a read-only list, so a sensor can be attached to a pump; nothing can command one
                boolean pumpList = path.equals("/farms/{farmId}/pumps") && m.getAnnotation(GetMapping.class) != null;
                // a fire patrol "stop" is a checkpoint the patrol walked past, not something that switches equipment
                boolean patrolStop = path.matches("/farms/\\{farmId}/fire/patrols/\\{id}/stops");
                // closing a there_and_back movement trip records its return, not an actuator command
                boolean tripClose = path.equals("/farms/{farmId}/livestock/trips/{id}/close")
                        && m.getAnnotation(PostMapping.class) != null;
                // closing a crop records its last day in the ground, not an actuator command
                boolean cropClose = path.equals("/farms/{farmId}/crop-batches/{batchId}/close")
                        && m.getAnnotation(PostMapping.class) != null;
                // closing a flock records its last day, not an actuator command
                boolean flockClose = path.equals("/farms/{farmId}/animal-groups/{groupId}/close")
                        && m.getAnnotation(PostMapping.class) != null;
                // opt-in iot_actuation module (default false): explicit emergency stop on ActuationController only
                boolean optInEmergencyStop = cls.getSimpleName().equals("ActuationController")
                        && path.equals("/farms/{farmId}/actuation/emergency-stop")
                        && m.getAnnotation(PostMapping.class) != null;
                assertFalse(!pumpList && !flockClose && !patrolStop && !tripClose && !cropClose && !optInEmergencyStop
                        && path.matches(".*(pump|valve|actuator|relay|switch|start|stop|open|close).*"), "actuator-like route: " + path);
            }
        }
    }

    /** Class-level @RequestMapping without the /api/v1 prefix, so a method path can be read on its own. */
    private static String classPrefix(Class<?> cls) {
        var mapping = cls.getAnnotation(org.springframework.web.bind.annotation.RequestMapping.class);
        String base = mapping == null ? "" : first(mapping.value());
        return base.startsWith("/api/v1") ? base.substring("/api/v1".length()) : base;
    }

    private static String first(String[] paths) {
        return paths.length == 0 ? "" : paths[0];
    }
}
