import '../../core/format.dart';
import '../../core/network/api_models.dart';
import '../../l10n/app_localizations.dart';

/// Alert wording comes from the code and the values in `details`. The server's
/// English sentence is the fallback for an unknown code or a missing value.
String? alertTitle(AppLocalizations l, String code) => switch (code) {
  'BATTERY_SERVICE_DUE' => l.alertTitleBatteryServiceDue,
  'BELOW_WILTING_POINT' => l.alertTitleBelowWiltingPoint,
  'CAPACITY_UNCHECKED' => l.alertTitleCapacityUnchecked,
  'CLOGGED_LINE' => l.alertTitleCloggedLine,
  'CONDENSATION_RISK' => l.alertTitleCondensationRisk,
  'CRITICAL_DEFICIT' => l.alertTitleCriticalDeficit,
  'DATA_INCOMPLETE' => l.alertTitleDataIncomplete,
  'ET0_HARGREAVES' => l.alertTitleEt0Hargreaves,
  'FERTILIZER_EXPIRY' => l.alertTitleFertilizerExpiry,
  'FERTILIZER_LEACH_LOSS' => l.alertTitleFertilizerLeachLoss,
  'HEAT_STRESS' => l.alertTitleHeatStress,
  'NUTRIENT_DEFICIT' => l.alertTitleNutrientDeficit,
  'NUTRIENT_PLAN_SHORT' => l.alertTitleNutrientPlanShort,
  'UNALLOCATED_FERTILIZER_CREDIT' => l.alertTitleUnallocatedFertilizerCredit,
  'IRRIGATION_AFTER_CUTOFF' => l.alertTitleIrrigationAfterCutoff,
  'IRRIGATION_DEVIATES_FROM_PLAN' => l.alertTitleIrrigationDeviatesFromPlan,
  'KE_SINGLE_KC_FALLBACK' => l.alertTitleKeSingleKcFallback,
  'LOW_MOISTURE_WARN' => l.alertTitleLowMoistureWarn,
  'MOISTURE_DROP_ANOMALY' => l.alertTitleMoistureDropAnomaly,
  'OPENING_STALE' => l.alertTitleOpeningStale,
  'PADDOCK_EXIT' => l.alertTitlePaddockExit,
  'PIPE_BURST_LEAK' => l.alertTitlePipeBurstLeak,
  'POWER_CAP_EXCEEDED' => l.alertTitlePowerCapExceeded,
  'PUMP_CAPACITY_EXCEEDED' => l.alertTitlePumpCapacityExceeded,
  'RECALC_WINDOW_EXCEEDED' => l.alertTitleRecalcWindowExceeded,
  'SALINITY_LEACHING_REQUIRED' => l.alertTitleSalinityLeachingRequired,
  'SATURATION_RISK' => l.alertTitleSaturationRisk,
  'SENSOR_BIAS_SUSPECT' => l.alertTitleSensorBiasSuspect,
  'SENSOR_DRIFT' => l.alertTitleSensorDrift,
  'SUSPECT_CLOG_OR_LEAK' => l.alertTitleSuspectClogOrLeak,
  'TELEMETRY_STALE' => l.alertTitleTelemetryStale,
  'VACCINATION_DUE' => l.alertTitleVaccinationDue,
  'VET_FOLLOW_UP_DUE' => l.alertTitleVetFollowUpDue,
  'WATERLOGGING_RISK' => l.alertTitleWaterloggingRisk,
  'WATER_STRESS' => l.alertTitleWaterStress,
  _ => null,
};

String _phrase(AppLocalizations l, String raw) => switch (raw) {
  'opening_storage' => l.alertPhrase0,
  'irrigation_actual' => l.alertPhrase1,
  'single_kc: the crop has no dual-Kc parameters for this stage' =>
    l.alertPhrase2,
  'De_open unknown' => l.alertPhrase3,
  _ => raw.replaceAll('_', ' '),
};

String _bearing(AppLocalizations l, String bearing) => switch (bearing) {
  'N' => l.fireDirN,
  'NE' => l.fireDirNE,
  'E' => l.fireDirE,
  'SE' => l.fireDirSE,
  'S' => l.fireDirS,
  'SW' => l.fireDirSW,
  'W' => l.fireDirW,
  _ => l.fireDirNW,
};

class _Missing implements Exception {}

String alertText(AppLocalizations l, AlertItem alert) {
  final d = Map<String, Object?>.of(alert.details);
  var key = alert.code;
  final windows = d['windows'];
  if (windows is List) {
    final worst = windows
        .whereType<Map>()
        .where((w) => w['code'] == alert.code)
        .firstOrNull;
    if (worst != null) {
      key = 'LINE_FAULT';
      d['flow'] = _percent(l, worst['qRatio']);
      d['pressure'] = _percent(l, worst['pRatio']) ?? '—';
    }
  } else if (key == 'SUSPECT_CLOG_OR_LEAK' && d['qRatio'] is num) {
    key = (d['qRatio']! as num) < 1 ? 'ZONE_CLOG' : 'ZONE_LEAK';
    d['flow'] = _percent(l, d['qRatio']);
  }
  final exceeded = d['exceeded'];
  if (exceeded is List && exceeded.isNotEmpty) {
    final rows = exceeded.whereType<Map>().toList()
      ..sort((a, b) => (b['ratio'] as num).compareTo(a['ratio'] as num));
    d.addAll(rows.first.cast<String, Object?>());
  }
  if (key == 'LOW_MOISTURE_WARN' || key == 'WATER_STRESS') key = 'LOW_MOISTURE';
  if (key == 'FERTILIZER_EXPIRY') {
    final past = '${d['expiresOn']}'.compareTo(alert.lastSeenDate ?? '') <= 0;
    key = past ? 'FERTILIZER_PAST' : 'FERTILIZER_SOON';
  }
  if (key == 'TELEMETRY_STALE' && d['minutesSinceLastSeen'] == null) {
    key = 'TELEMETRY_NEVER';
  }

  if (key == 'FIRE_PATROL_SMOKE' && d['note'] != null) {
    key = 'FIRE_PATROL_SMOKE_NOTE';
  }

  if (key == 'VET_FOLLOW_UP_DUE' && d['target'] == null) {
    key = 'VET_FOLLOW_UP_DUE_NO_TARGET';
  }

  if (key == 'NUTRIENT_PLAN_SHORT') {
    final short = [
      for (final x in const ['N', 'P', 'K']) (x, d['short$x']),
    ];
    if (short.every((e) => e.$2 is num)) {
      d['amounts'] = [
        for (final (x, kg) in short)
          if ((kg! as num) > 0)
            '$x ${formatNumber(l.localeName, kg as num)} kg',
      ].join(', ');
    }
  }
  if (key == 'NUTRIENT_DEFICIT') {
    final set = <String>{
      if (d['belowMinimum'] is List)
        ...(d['belowMinimum'] as List).map((e) => '$e'),
      if (d['unmetDemand'] is List)
        ...(d['unmetDemand'] as List).map((e) => '$e'),
    };
    if (set.isNotEmpty) d['nutrients'] = set.join(', ');
  }

  String v(String name) {
    final value = d[name];
    if (value == null) throw _Missing();
    if (value is num) return formatNumber(l.localeName, value);
    if (value is List) {
      return value.map((e) => _phrase(l, '$e')).join(', ');
    }
    final text = '$value';
    if (name == 'bearing') return _bearing(l, text);
    if (RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(text)) {
      return formatDay(l.localeName, text);
    }
    return name == 'reason' || name == 'stage' ? _phrase(l, text) : text;
  }

  try {
    final text = switch (key) {
      'BATTERY_SERVICE_DUE' => l.alertMsgBatteryServiceDue(v('runwayDays')),
      'BELOW_WILTING_POINT' => l.alertMsgBelowWiltingPoint(
        v('closingMm'),
        v('wiltingPointMm'),
      ),
      'CAPACITY_UNCHECKED' => l.alertMsgCapacityUnchecked(v('reasons')),
      'NUTRIENT_PLAN_SHORT' => l.alertMsgNutrientPlanShort(
        v('blockCode'),
        v('season'),
        v('amounts'),
      ),
      'LINE_FAULT' => l.alertMsgLineFault(
        v('lineCode'),
        v('flow'),
        v('pressure'),
      ),
      'CONDENSATION_RISK' => l.alertMsgCondensationRisk(
        v('riskHours'),
        v('marginC'),
      ),
      'CRITICAL_DEFICIT' => l.alertMsgCriticalDeficit(
        v('closingMm'),
        v('wiltingPointMm'),
        v('ks'),
      ),
      'DATA_INCOMPLETE' => l.alertMsgDataIncomplete(v('missing')),
      'ET0_HARGREAVES' => l.alertMsgEt0Hargreaves(v('et0Mm')),
      'FERTILIZER_SOON' => l.alertMsgFertilizerSoon(
        v('batchCode'),
        v('expiresOn'),
      ),
      'FERTILIZER_PAST' => l.alertMsgFertilizerPast(
        v('batchCode'),
        v('expiresOn'),
      ),
      'FERTILIZER_LEACH_LOSS' => l.alertMsgFertilizerLeachLoss(
        v('nLeachedKgHa'),
        v('leachWarnKgHa'),
        v('drainageMm'),
      ),
      'NUTRIENT_DEFICIT' => l.alertMsgNutrientDeficit(
        v('nutrients'),
        v('nCloseKgHa'),
        v('pCloseKgHa'),
        v('kCloseKgHa'),
      ),
      'UNALLOCATED_FERTILIZER_CREDIT' => l.alertMsgUnallocatedFertilizerCredit(
        v('nKg'),
        v('pKg'),
        v('kKg'),
      ),
      'FIRE_DRY_SPELL' => l.alertMsgFireDrySpell(v('days')),
      'FIRE_HOTSPOT' => l.alertMsgFireHotspot(v('nearestKm'), v('bearing')),
      'FIRE_PATROL_SMOKE' => l.alertMsgFirePatrolSmoke,
      'FIRE_PATROL_SMOKE_NOTE' => l.alertMsgFirePatrolSmokeNote(v('note')),
      'HEAT_STRESS' => l.alertMsgHeatStress(v('tempMaxC'), v('thresholdC')),
      'IRRIGATION_AFTER_CUTOFF' => l.alertMsgIrrigationAfterCutoff(
        v('stage'),
        v('ignoredMm'),
      ),
      'IRRIGATION_DEVIATES_FROM_PLAN' => l.alertMsgIrrigationDeviatesFromPlan(
        v('actualMm'),
        v('plannedMm'),
      ),
      'KE_SINGLE_KC_FALLBACK' => l.alertMsgKeSingleKcFallback(v('reason')),
      'LOW_MOISTURE' => l.alertMsgLowMoisture(v('closingMm'), v('thresholdMm')),
      'MOISTURE_DROP_ANOMALY' => l.alertMsgMoistureDropAnomaly(v('excessMm')),
      'OPENING_STALE' => l.alertMsgOpeningStale(v('gapDays'), v('limitDays')),
      'PADDOCK_EXIT' => l.alertMsgPaddockExit(
        v('animalTag'),
        v('paddockName'),
      ),
      'POWER_CAP_EXCEEDED' => l.alertMsgPowerCapExceeded(
        v('need'),
        v('supply'),
        v('window'),
        v('max'),
      ),
      'PUMP_CAPACITY_EXCEEDED' => l.alertMsgPumpCapacityExceeded(
        v('need'),
        v('pumps'),
        v('window'),
        v('max'),
      ),
      'RECALC_WINDOW_EXCEEDED' => l.alertMsgRecalcWindowExceeded(
        v('originDate'),
        v('maxCascadeDays'),
        v('staleFrom'),
      ),
      'SALINITY_LEACHING_REQUIRED' => l.alertMsgSalinityLeachingRequired(
        v('soilEcDsM'),
        v('ecThresholdDsM'),
      ),
      'SATURATION_RISK' => l.alertMsgSaturationRisk(v('surfaceExcessMm')),
      'SENSOR_BIAS_SUSPECT' => l.alertMsgSensorBiasSuspect(
        v('biasMm'),
        v('pairedDays'),
      ),
      'SENSOR_DRIFT' => l.alertMsgSensorDrift(v('measuredMm'), v('modelMm')),
      'ZONE_CLOG' => l.alertMsgZoneClog(v('flow')),
      'ZONE_LEAK' => l.alertMsgZoneLeak(v('flow')),
      'TELEMETRY_STALE' => l.alertMsgTelemetryStale(
        v('minutesSinceLastSeen'),
        v('staleAfterMin'),
      ),
      'TELEMETRY_NEVER' => l.alertMsgTelemetryNever,
      'VACCINATION_DUE' => l.alertMsgVaccinationDue(
        v('disease'),
        v('groupName'),
        v('overdue'),
        v('dueSoon'),
        v('partlyDone'),
      ),
      'VET_FOLLOW_UP_DUE' => l.alertMsgVetFollowUpDue(
        v('target'),
        v('followUpDate'),
        v('reason'),
      ),
      'VET_FOLLOW_UP_DUE_NO_TARGET' => l.alertMsgVetFollowUpDueNoTarget(
        v('followUpDate'),
        v('reason'),
      ),
      'WATERLOGGING_RISK' => l.alertMsgWaterloggingRisk(v('surplusMm')),
      _ => null,
    };
    if (text == null) return alert.message;
    final device = d['deviceName'];
    return device == null ? text : '$device: $text';
  } on _Missing {
    return alert.message;
  }
}

String? _percent(AppLocalizations l, Object? ratio) => ratio is num
    ? '${formatNumber(l.localeName, ratio * 100, digits: 0)}%'
    : null;
