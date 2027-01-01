import '../../features/alerts/alert_text.dart';
import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import '../widgets/status_chip.dart';

typedef HumanizedEnum = ({String label, IconData icon, Tone tone});

/// Converts raw backend enum codes (`TELEMETRY_STALE`, `FLOW_METER`, `OIL_PALM`, etc.)
/// into localized human labels paired with an outdoor-legible icon and tone.
HumanizedEnum describeEnum(AppLocalizations l10n, String? code) {
  if (code == null || code.trim().isEmpty) {
    return (label: '—', icon: Icons.help_outline, tone: Tone.neutral);
  }
  final upper = code.trim().toUpperCase();
  final known = _describe(l10n, code, upper);
  final title = alertTitle(l10n, upper);
  return title == null
      ? known
      : (label: title, icon: known.icon, tone: known.tone);
}

HumanizedEnum _describe(AppLocalizations l10n, String code, String upper) {
  return switch (upper) {
    // Alerts & calculation codes
    'TELEMETRY_STALE' => (
      label: l10n.enumTelemetryStale,
      icon: Icons.sensors_off_outlined,
      tone: Tone.warning,
    ),
    'DATA_INCOMPLETE' => (
      label: l10n.enumDataIncomplete,
      icon: Icons.edit_note_outlined,
      tone: Tone.warning,
    ),
    'WATER_STRESS' => (
      label: l10n.enumWaterStress,
      icon: Icons.water_drop_outlined,
      tone: Tone.warning,
    ),
    'HEAT_STRESS' => (
      label: l10n.enumHeatStress,
      icon: Icons.thermostat_outlined,
      tone: Tone.warning,
    ),
    'OPENING_STALE' => (
      label: l10n.enumOpeningStale,
      icon: Icons.history_outlined,
      tone: Tone.warning,
    ),
    'BELOW_WILTING_POINT' => (
      label: l10n.enumBelowWiltingPoint,
      icon: Icons.warning_amber_rounded,
      tone: Tone.critical,
    ),
    'WATERLOGGING_RISK' => (
      label: l10n.enumWaterloggingRisk,
      icon: Icons.flood_outlined,
      tone: Tone.info,
    ),
    'SENSOR_DRIFT' => (
      label: l10n.enumSensorDrift,
      icon: Icons.trending_up_outlined,
      tone: Tone.warning,
    ),
    'SENSOR_BIAS_SUSPECT' => (
      label: l10n.enumSensorBiasSuspect,
      icon: Icons.tune_outlined,
      tone: Tone.warning,
    ),
    'IRRIGATION_AFTER_CUTOFF' => (
      label: l10n.enumIrrigationAfterCutoff,
      icon: Icons.event_busy_outlined,
      tone: Tone.warning,
    ),
    'IRRIGATION_DEVIATES_FROM_PLAN' => (
      label: l10n.enumIrrigationDeviatesFromPlan,
      icon: Icons.compare_arrows_outlined,
      tone: Tone.warning,
    ),
    'RECALC_WINDOW_EXCEEDED' => (
      label: l10n.enumRecalcWindowExceeded,
      icon: Icons.update_disabled_outlined,
      tone: Tone.critical,
    ),
    'PADDOCK_EXIT' => (
      label: l10n.enumPaddockExit,
      icon: Icons.fence_outlined,
      tone: Tone.warning,
    ),
    'FIRE_HOTSPOT' => (
      label: l10n.enumFireHotspot,
      icon: Icons.local_fire_department_outlined,
      tone: Tone.critical,
    ),
    'FIRE_PATROL_SMOKE' => (
      label: l10n.enumFirePatrolSmoke,
      icon: Icons.local_fire_department_outlined,
      tone: Tone.critical,
    ),
    'FIRE_DRY_SPELL' => (
      label: l10n.enumFireDrySpell,
      icon: Icons.wb_sunny_outlined,
      tone: Tone.warning,
    ),
    'FERTILIZER_EXPIRY' => (
      label: l10n.enumFertilizerExpiry,
      icon: Icons.inventory_2_outlined,
      tone: Tone.warning,
    ),
    'FERTILIZER_LEACH_LOSS' => (
      label: l10n.enumFertilizerLeachLoss,
      icon: Icons.water_drop_outlined,
      tone: Tone.warning,
    ),
    'NUTRIENT_DEFICIT' => (
      label: l10n.enumNutrientDeficit,
      icon: Icons.science_outlined,
      tone: Tone.warning,
    ),
    'NUTRIENT_PLAN_SHORT' => (
      label: l10n.enumNutrientPlanShort,
      icon: Icons.inventory_2_outlined,
      tone: Tone.warning,
    ),
    'UNALLOCATED_FERTILIZER_CREDIT' => (
      label: l10n.enumUnallocatedFertilizerCredit,
      icon: Icons.inventory_2_outlined,
      tone: Tone.warning,
    ),
    'VACCINATION_DUE' => (
      label: l10n.alertTitleVaccinationDue,
      icon: Icons.vaccines_outlined,
      tone: Tone.warning,
    ),
    'VET_FOLLOW_UP_DUE' => (
      label: l10n.alertTitleVetFollowUpDue,
      icon: Icons.medical_services_outlined,
      tone: Tone.warning,
    ),
    'WATER_LOW' => (
      label: l10n.enumWaterLow,
      icon: Icons.water_drop_outlined,
      tone: Tone.critical,
    ),

    'PHI_HOLD_ACTIVE' => (
      label: l10n.alertPhiHoldActive,
      icon: Icons.block,
      tone: Tone.critical,
    ),
    'PHI_CONFLICT_ON_HARVEST' => (
      label: l10n.alertPhiConflictOnHarvest,
      icon: Icons.report_outlined,
      tone: Tone.critical,
    ),
    'RETROACTIVE_PHI_CONFLICT' => (
      label: l10n.alertRetroactivePhi,
      icon: Icons.history_outlined,
      tone: Tone.critical,
    ),
    'RETROACTIVE_WITHDRAWAL_CONFLICT' => (
      label: l10n.alertRetroactiveWithdrawal,
      icon: Icons.history_outlined,
      tone: Tone.critical,
    ),
    'RESISTANCE_ROTATION_WARNING' => (
      label: l10n.alertResistanceRotationWarning,
      icon: Icons.sync_problem_outlined,
      tone: Tone.warning,
    ),
    'PARASITE_CONTROL_DUE' => (
      label: l10n.alertParasiteControlDue,
      icon: Icons.medication_outlined,
      tone: Tone.warning,
    ),
    'FAUNA_HEAT_MILD' => (
      label: l10n.alertFaunaHeatMild,
      icon: Icons.thermostat_outlined,
      tone: Tone.warning,
    ),
    'FAUNA_HEAT_CRITICAL' => (
      label: l10n.alertFaunaHeatCritical,
      icon: Icons.thermostat_outlined,
      tone: Tone.critical,
    ),
    'APPETITE_DROP_ALERT' => (
      label: l10n.alertAppetiteDrop,
      icon: Icons.no_food_outlined,
      tone: Tone.warning,
    ),
    'FEED_INVENTORY_LOW' => (
      label: l10n.alertFeedLow,
      icon: Icons.inventory_2_outlined,
      tone: Tone.warning,
    ),
    'FCR_DEGRADED' => (
      label: l10n.alertFcrDegraded,
      icon: Icons.trending_down_outlined,
      tone: Tone.warning,
    ),
    'OVERCROWDING_WARN' => (
      label: l10n.alertOvercrowding,
      icon: Icons.groups_outlined,
      tone: Tone.warning,
    ),
    'BATCH_SPLIT_DUE' => (
      label: l10n.alertBatchSplitDue,
      icon: Icons.call_split_outlined,
      tone: Tone.critical,
    ),
    // Devices & sensors
    'FLOW_METER' => (
      label: l10n.enumFlowMeter,
      icon: Icons.speed_outlined,
      tone: Tone.info,
    ),
    'RAIN_GAUGE' => (
      label: l10n.enumRainGauge,
      icon: Icons.grain_outlined,
      tone: Tone.info,
    ),
    'SOIL_PROBE' => (
      label: l10n.enumSoilProbe,
      icon: Icons.grass_outlined,
      tone: Tone.brand,
    ),
    'WEATHER_STATION' => (
      label: l10n.enumWeatherStation,
      icon: Icons.wb_sunny_outlined,
      tone: Tone.info,
    ),

    // Crops & soil
    'OIL_PALM' => (
      label: l10n.enumOilPalm,
      icon: Icons.park_outlined,
      tone: Tone.ok,
    ),
    'CORN' => (
      label: l10n.enumCorn,
      icon: Icons.eco_outlined,
      tone: Tone.ok,
    ),
    'NAPIER_GRASS' => (
      label: l10n.enumNapierGrass,
      icon: Icons.grass_outlined,
      tone: Tone.ok,
    ),
    'CLAY' => (
      label: l10n.enumClay,
      icon: Icons.layers_outlined,
      tone: Tone.neutral,
    ),
    'LOAM' => (
      label: l10n.enumLoam,
      icon: Icons.layers_outlined,
      tone: Tone.neutral,
    ),
    'SANDY' => (
      label: l10n.enumSandy,
      icon: Icons.layers_outlined,
      tone: Tone.neutral,
    ),

    // Sources & qualities
    'MANUAL' => (
      label: l10n.enumManual,
      icon: Icons.edit_outlined,
      tone: Tone.brand,
    ),
    'WEATHER_API' => (
      label: l10n.enumWeatherApi,
      icon: Icons.cloud_outlined,
      tone: Tone.info,
    ),
    'SIMULATED' => (
      label: l10n.enumSimulated,
      icon: Icons.science_outlined,
      tone: Tone.neutral,
    ),
    'IOT_SENSOR' => (
      label: l10n.enumIotSensor,
      icon: Icons.sensors_outlined,
      tone: Tone.info,
    ),
    'MEASURED' => (
      label: l10n.triStateMeasured,
      icon: Icons.verified_outlined,
      tone: Tone.ok,
    ),
    'IMPORTED' => (
      label: l10n.enumImported,
      icon: Icons.file_download_outlined,
      tone: Tone.info,
    ),
    'ESTIMATED' => (
      label: l10n.triStateEstimated,
      icon: Icons.auto_awesome_outlined,
      tone: Tone.warning,
    ),
    'CARRIED_FORWARD' => (
      label: l10n.enumCarriedForward,
      icon: Icons.forward_outlined,
      tone: Tone.neutral,
    ),
    'MISSING' => (
      label: l10n.numericStatusMissing,
      icon: Icons.remove_circle_outline,
      tone: Tone.warning,
    ),

    // Statuses & severities
    'OK' => (
      label: l10n.enumOk,
      icon: Icons.check_circle_outline,
      tone: Tone.ok,
    ),
    'STRESS' => (
      label: l10n.enumStress,
      icon: Icons.error_outline,
      tone: Tone.warning,
    ),
    'CRITICAL' => (
      label: l10n.alertsSeverityCritical,
      icon: Icons.warning_amber_rounded,
      tone: Tone.critical,
    ),
    'WARNING' => (
      label: l10n.alertsSeverityWarning,
      icon: Icons.error_outline,
      tone: Tone.warning,
    ),
    'INFO' => (
      label: l10n.alertsSeverityInfo,
      icon: Icons.info_outline,
      tone: Tone.info,
    ),
    'OPEN' => (
      label: l10n.alertsStatusOpen,
      icon: Icons.radio_button_unchecked,
      tone: Tone.info,
    ),
    'ACKNOWLEDGED' => (
      label: l10n.alertsStatusAcknowledged,
      icon: Icons.visibility_outlined,
      tone: Tone.warning,
    ),
    'RESOLVED' => (
      label: l10n.alertsStatusResolved,
      icon: Icons.check_circle_outline,
      tone: Tone.ok,
    ),

    // Map subject types
    'ZONE' => (
      label: l10n.mapSubjectZone,
      icon: Icons.grid_view_outlined,
      tone: Tone.ok,
    ),
    'BLOCK' => (
      label: l10n.mapSubjectBlock,
      icon: Icons.crop_square_outlined,
      tone: Tone.warning,
    ),
    'FARM' => (
      label: l10n.mapSubjectFarm,
      icon: Icons.landscape_outlined,
      tone: Tone.brand,
    ),
    'ASSET' || 'SPATIAL_ASSET' => (
      label: l10n.mapSubjectAsset,
      icon: Icons.place_outlined,
      tone: Tone.info,
    ),

    _ => (
      label: _humanizeFallback(code),
      icon: Icons.label_outline,
      tone: Tone.neutral,
    ),
  };
}

/// Human-readable label for a backend enum code.
String formatEnumLabel(AppLocalizations l10n, String? code) =>
    describeEnum(l10n, code).label;

String _humanizeFallback(String code) {
  final spaced = code
      .trim()
      .replaceAllMapped(RegExp(r'([a-z])([A-Z])'), (m) => '${m[1]} ${m[2]}')
      .toLowerCase();
  final words = spaced.split(RegExp(r'[_\s\-]+')).where((w) => w.isNotEmpty);
  return words.map((w) => '${w[0].toUpperCase()}${w.substring(1)}').join(' ');
}
