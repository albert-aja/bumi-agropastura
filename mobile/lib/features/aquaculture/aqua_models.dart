import '../../core/widgets/tri_state_number_field.dart';

/// Cached aquaculture water unit from GET /farms/{farmId}/aquaculture/water-units.
class WaterUnit {
  const WaterUnit({
    required this.id,
    required this.code,
    required this.name,
    required this.unitType,
    required this.waterType,
    this.active = true,
  });

  factory WaterUnit.fromJson(Map<String, Object?> json) => WaterUnit(
        id: json['id'] as String,
        code: json['code'] as String,
        name: json['name'] as String,
        unitType: json['unitType'] as String,
        waterType: json['waterType'] as String,
        active: json['active'] as bool? ?? true,
      );

  final String id;
  final String code;
  final String name;
  final String unitType;
  final String waterType;
  final bool active;
}

/// Cached aquaculture cohort from GET /farms/{farmId}/aquaculture/cohorts.
class AquaCohort {
  const AquaCohort({
    required this.id,
    required this.code,
    required this.waterUnitId,
    required this.waterUnitCode,
    required this.profileCode,
    required this.commodityGroup,
    required this.usesFeed,
    required this.status,
    this.withdrawalUntilDate,
    this.withdrawalActive = false,
  });

  factory AquaCohort.fromJson(Map<String, Object?> json) => AquaCohort(
        id: json['id'] as String,
        code: json['code'] as String,
        waterUnitId: json['waterUnitId'] as String,
        waterUnitCode: json['waterUnitCode'] as String,
        profileCode: json['profileCode'] as String,
        commodityGroup: json['commodityGroup'] as String,
        usesFeed: json['usesFeed'] as bool? ?? true,
        status: json['status'] as String,
        withdrawalUntilDate: json['withdrawalUntilDate'] as String?,
        withdrawalActive: json['withdrawalActive'] as bool? ?? false,
      );

  final String id;
  final String code;
  final String waterUnitId;
  final String waterUnitCode;
  final String profileCode;
  final String commodityGroup;
  final bool usesFeed;
  final String status;
  final String? withdrawalUntilDate;
  final bool withdrawalActive;

  bool get isSeaweed => commodityGroup == 'macroalgae';
}

/// Advisory biomass estimate & daily feed advice from GET /aquaculture/cohorts/{id}/growth.
class AquaGrowth {
  const AquaGrowth({
    required this.cohortId,
    this.sampledOn,
    this.estimatedAvgWeightG,
    this.estimatedBiomassKg,
    this.feedAdviceKg,
    this.feedStockDays,
    this.placeholderConfig = false,
    this.missing = const [],
  });

  factory AquaGrowth.fromJson(Map<String, Object?> json) => AquaGrowth(
        cohortId: json['cohortId'] as String,
        sampledOn: json['sampledOn'] as String?,
        estimatedAvgWeightG: (json['estimatedAvgWeightG'] as num?)?.toDouble(),
        estimatedBiomassKg: (json['estimatedBiomassKg'] as num?)?.toDouble(),
        feedAdviceKg: (json['feedAdviceKg'] as num?)?.toDouble(),
        feedStockDays: (json['feedStockDays'] as num?)?.toDouble(),
        placeholderConfig: json['placeholderConfig'] as bool? ?? false,
        missing: (json['missing'] as List<dynamic>? ?? const [])
            .map((e) => e.toString())
            .toList(),
      );

  final String cohortId;
  final String? sampledOn;
  final double? estimatedAvgWeightG;
  final double? estimatedBiomassKg;
  final double? feedAdviceKg;
  final double? feedStockDays;
  final bool placeholderConfig;
  final List<String> missing;
}

const aquaEventTypes = <String>[
  'stocking',
  'sampling',
  'mortality',
  'feeding',
  'treatment',
  'cutting_harvest',
  'full_harvest',
  'drying_yield',
];

const aquaHarvestTypes = <String>{'cutting_harvest', 'full_harvest'};

const aquaPrepActivityTypes = <String>[
  'drying',
  'liming',
  'water_exchange',
  'fertilizing',
  'disinfection',
  'other',
];
const aquaHeldTypes = <String>{
  'treatment',
  'mortality',
  'cutting_harvest',
  'full_harvest',
};

/// Whether the Aquaculture launcher entry should be shown for the active farm.
bool canShowAquacultureMenu({
  required Map<String, bool> enabledModules,
  required List<String> scopes,
}) =>
    enabledModules['aquaculture'] == true &&
    (scopes.contains('aquaculture') || scopes.contains('all'));

/// Event types offered for a cohort:
/// - `feeding` is hidden when `usesFeed` is false (bivalves & seaweed).
/// - `drying_yield` is shown only for seaweed (`macroalgae`).
List<String> eventTypesForCohort(AquaCohort cohort) => [
      for (final type in aquaEventTypes)
        if ((type != 'feeding' || cohort.usesFeed) &&
            (type != 'drying_yield' || cohort.isSeaweed))
          type,
    ];

/// Whether a specific event type is currently disabled for the cohort.
bool isEventTypeDisabled(AquaCohort cohort, String eventType) =>
    aquaHarvestTypes.contains(eventType) && cohort.withdrawalActive;

/// Whether the offline queue should keep a refused record visible as held.
bool shouldHoldAquaEventOnRefusal(String eventType) =>
    aquaHeldTypes.contains(eventType);

/// Returns true when all five optional water-quality fields are unrecorded.
bool isAllWaterMeasurementsMissing({
  required TriStateReadingValue tempC,
  required TriStateReadingValue doMgL,
  required TriStateReadingValue ph,
  required TriStateReadingValue salinityPsu,
  required TriStateReadingValue nh3MgL,
}) =>
    tempC.isMissing &&
    doMgL.isMissing &&
    ph.isMissing &&
    salinityPsu.isMissing &&
    nh3MgL.isMissing;

/// Builds the POST /aquaculture/water-units/{id}/water-quality payload.
/// Empty fields are omitted completely (never coerced to 0).
/// A typed 0 is preserved as `0`.
Map<String, Object?> buildWaterReadingBody({
  required DateTime readingAt,
  required TriStateReadingValue tempC,
  required TriStateReadingValue doMgL,
  required TriStateReadingValue ph,
  required TriStateReadingValue salinityPsu,
  required TriStateReadingValue nh3MgL,
  String source = 'manual',
}) {
  final allMissing = isAllWaterMeasurementsMissing(
    tempC: tempC,
    doMgL: doMgL,
    ph: ph,
    salinityPsu: salinityPsu,
    nh3MgL: nh3MgL,
  );
  final body = <String, Object?>{
    'readingAt': readingAt.toUtc().toIso8601String(),
    'source': source,
    'quality': allMissing ? 'missing' : 'measured',
  };
  if (!tempC.isMissing && tempC.value != null) body['tempC'] = tempC.value;
  if (!doMgL.isMissing && doMgL.value != null) body['doMgL'] = doMgL.value;
  if (!ph.isMissing && ph.value != null) body['ph'] = ph.value;
  if (!salinityPsu.isMissing && salinityPsu.value != null) {
    body['salinityPsu'] = salinityPsu.value;
  }
  if (!nh3MgL.isMissing && nh3MgL.value != null) body['nh3MgL'] = nh3MgL.value;
  return body;
}

/// Builds the POST /aquaculture/cohorts/{id}/events payload.
Map<String, Object?> buildCohortEventBody({
  required DateTime eventAt,
  required String eventType,
  int? countQty,
  double? weightKg,
  double? avgWeightG,
  double? moisturePct,
  int? withdrawalDays,
  String? notes,
  String? itemId,
}) {
  final body = <String, Object?>{
    'eventAt': eventAt.toUtc().toIso8601String(),
    'eventType': eventType,
  };
  if (countQty != null) body['countQty'] = countQty;
  if (weightKg != null) body['weightKg'] = weightKg;
  if (avgWeightG != null) body['avgWeightG'] = avgWeightG;
  if (moisturePct != null) body['moisturePct'] = moisturePct;
  if (withdrawalDays != null) body['withdrawalDays'] = withdrawalDays;
  if (notes != null && notes.trim().isNotEmpty) body['notes'] = notes.trim();
  if (eventType == 'feeding' && itemId != null && itemId.isNotEmpty) {
    body['itemId'] = itemId;
  }
  return body;
}

const aquaHealthVisitTypes = <String>[
  'routine_check',
  'mortality_investigation',
  'water_incident',
  'treatment_followup',
  'biosecurity',
  'other',
];
