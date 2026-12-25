import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';

/// Words for the codes the sensor endpoints send.
String channelLabel(AppLocalizations l, String channel) => switch (channel) {
  'co2_ppm' => l.sensorCo2,
  'door_open' => l.sensorDoor,
  'egg_count' => l.sensorEggs,
  'fill_pct' => l.sensorFill,
  'flow_l_min' => l.sensorFlow,
  'fuel_level_pct' => l.sensorFuelLevel,
  'gauge_rain_mm' => l.sensorRainGauge,
  'last_weight_kg' => l.sensorLastWeight,
  'leaf_wetness_pct' => l.sensorLeafWetness,
  'level_pct' => l.sensorWaterLevel,
  'motor_temp_c' => l.sensorMotorTemp,
  'nh3_ppm' => l.sensorAmmonia,
  'power_kw' => l.sensorPower,
  'pressure_kpa' => l.sensorPressure,
  'rain_mm' => l.sensorRain,
  'rh_pct' => l.sensorHumidity,
  'running' => l.sensorPumpRunning,
  'soil_ec_ds_m' => l.sensorSoilEc,
  'soil_moisture_mm' => l.sensorSoilMoisture,
  'solar_w_m2' => l.sensorSunlight,
  'temp_c' => l.sensorTemperature,
  'vibration_mm_s' => l.sensorVibration,
  'volume_l' => l.sensorWaterUsed,
  'water_ec_ds_m' => l.sensorWaterEc,
  'water_ph' => l.sensorWaterPh,
  'water_temp_c' => l.sensorWaterTemp,
  'wind_dir_deg' => l.sensorWindDirection,
  'wind_speed_m_s' => l.sensorWindSpeed,
  _ => describeEnum(l, channel).label,
};

/// Card groups, in the order they are listed.
const placeGroups = ['tank', 'cold_room', 'herd_pen', 'warehouse', 'pump', 'zone', 'irrigation_line'];

String placeGroupLabel(AppLocalizations l, String type) => switch (type) {
  'tank' => l.sensorGroupTanks,
  'cold_room' => l.sensorGroupColdRooms,
  'herd_pen' => l.sensorGroupPens,
  'warehouse' => l.sensorGroupWarehouses,
  'pump' => l.sensorGroupPumps,
  'zone' => l.sensorGroupFields,
  'irrigation_line' => l.sensorGroupWaterLines,
  _ => describeEnum(l, type).label,
};

String levelLabel(AppLocalizations l, String level) => switch (level) {
  'ok' => l.sensorLevelOk,
  'warning' => l.sensorLevelWarning,
  'critical' => l.sensorLevelCritical,
  _ => level,
};

Tone levelTone(String level) => switch (level) {
  'ok' => Tone.ok,
  'warning' => Tone.warning,
  'critical' => Tone.critical,
  _ => Tone.neutral,
};

String unitLabel(AppLocalizations l, String unit) => switch (unit) {
  'eggs' => l.sensorUnitEggs,
  'deg' => '°',
  _ => unit,
};

String sensorNumber(num value) {
  final rounded = (value * 100).round() / 100;
  return rounded == rounded.roundToDouble() ? '${rounded.round()}' : '$rounded';
}

String readingText(AppLocalizations l, Map<String, Object?> r) {
  final value = r['value']! as num;
  if (r['kind'] == 'flag') {
    if (r['channel'] == 'door_open') return value >= .5 ? l.sensorOpen : l.sensorClosed;
    return value >= .5 ? l.sensorOn : l.sensorOff;
  }
  final text = '${sensorNumber(value)} ${unitLabel(l, r['unit']! as String)}';
  // an old total may be yesterday's: its age is shown beside it instead
  return r['kind'] == 'total' && r['stale'] != true ? l.sensorToday(text) : text;
}

String ageText(AppLocalizations l, DateTime at, DateTime now) {
  final minutes = now.difference(at).inMinutes.clamp(0, 1 << 31);
  if (minutes < 60) return l.sensorMinutesAgo(minutes);
  if (minutes < 48 * 60) return l.sensorHoursAgo(minutes ~/ 60);
  return l.sensorDaysAgo(minutes ~/ 1440);
}
