/// Pure, offline-first calculation helpers for the Field Coach mixing and
/// ration split sheets. Zero UI, DB, or network dependencies.
library;

/// Result of a knapsack sprayer dilution calculation.
class SprayerDilutionResult {
  const SprayerDilutionResult({
    required this.tankVolumeL,
    required this.dosePerLiterMl,
    required this.tankCount,
    required this.mlPerTank,
    required this.totalMixMl,
    required this.totalMixL,
  });

  final double tankVolumeL;
  final double dosePerLiterMl;
  final int tankCount;
  final double mlPerTank;
  final double totalMixMl;
  final double totalMixL;
}

/// Result of a livestock ration split calculation.
class RationSplitResult {
  const RationSplitResult({
    required this.totalKg,
    required this.foragePct,
    required this.forageKg,
    required this.concentrateKg,
  });

  final double totalKg;
  final double foragePct;
  final double forageKg;
  final double concentrateKg;
}

bool _isPositiveFinite(double? v) => v != null && v.isFinite && v > 0;

bool _isValidPct(double? v) => v != null && v.isFinite && v >= 0 && v <= 100;

/// Computes sprayer product volume per tank and total spray mix for [tankCount]
/// tanks. Returns `null` when any input is missing, non-finite, or `<= 0`.
SprayerDilutionResult? calculateSprayerDilution({
  required double? tankVolumeL,
  required double? dosePerLiterMl,
  int? tankCount = 1,
}) {
  if (!_isPositiveFinite(tankVolumeL) ||
      !_isPositiveFinite(dosePerLiterMl) ||
      tankCount == null ||
      tankCount < 1) {
    return null;
  }
  final mlPerTank = tankVolumeL! * dosePerLiterMl!;
  final totalMixMl = mlPerTank * tankCount;
  final totalMixL = tankVolumeL * tankCount;
  if (!mlPerTank.isFinite || !totalMixMl.isFinite || !totalMixL.isFinite) {
    return null;
  }
  return SprayerDilutionResult(
    tankVolumeL: tankVolumeL,
    dosePerLiterMl: dosePerLiterMl,
    tankCount: tankCount,
    mlPerTank: mlPerTank,
    totalMixMl: totalMixMl,
    totalMixL: totalMixL,
  );
}

/// Computes total feed and forage/concentrate split from [headCount],
/// [kgPerHead], and [foragePct] (0–100). Returns `null` for invalid inputs.
RationSplitResult? calculateRationByHead({
  required int? headCount,
  required double? kgPerHead,
  required double? foragePct,
}) {
  if (headCount == null ||
      headCount < 1 ||
      !_isPositiveFinite(kgPerHead) ||
      !_isValidPct(foragePct)) {
    return null;
  }
  final totalKg = headCount * kgPerHead!;
  return calculateRationFromTotal(totalKg: totalKg, foragePct: foragePct);
}

/// Computes forage/concentrate split from a known [totalKg] and [foragePct]
/// (0–100). Returns `null` for invalid inputs.
RationSplitResult? calculateRationFromTotal({
  required double? totalKg,
  required double? foragePct,
}) {
  if (!_isPositiveFinite(totalKg) || !_isValidPct(foragePct)) {
    return null;
  }
  final forageKg = totalKg! * (foragePct! / 100.0);
  final concentrateKg = totalKg - forageKg;
  if (!forageKg.isFinite || !concentrateKg.isFinite) {
    return null;
  }
  return RationSplitResult(
    totalKg: totalKg,
    foragePct: foragePct,
    forageKg: forageKg,
    concentrateKg: concentrateKg,
  );
}

/// Formats a decimal cleanly for display or copying into a form field
/// (e.g., `40` instead of `40.0`, `12.5` for `12.50`).
String formatCoachNumber(double value, {int maxDecimals = 2}) {
  if (!value.isFinite) return '—';
  final fixed = value.toStringAsFixed(maxDecimals);
  if (!fixed.contains('.')) return fixed;
  return fixed.replaceFirst(RegExp(r'\.?0+$'), '');
}
