import 'package:dio/dio.dart';

import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';
import '../ops/ops_forms.dart' show computeReentryAllowedAt;

const _cueKind = 'care_cue';
const _metaKind = 'care_cue_meta';

/// One care reminder for one subject, as sent by the server.
class CareCue {
  const CareCue({
    required this.id,
    required this.code,
    required this.subjectType,
    required this.subjectId,
    required this.subjectLabel,
    required this.showFrom,
    required this.showUntil,
    this.params = const {},
    this.placeholder = false,
  });

  factory CareCue.fromJson(Map<String, Object?> json) => CareCue(
    id: json['id']! as String,
    code: json['code']! as String,
    subjectType: json['subjectType']! as String,
    subjectId: json['subjectId']! as String,
    subjectLabel: json['subjectLabel'] as String? ?? '—',
    showFrom: DateTime.parse(json['showFrom']! as String),
    showUntil: DateTime.parse(json['showUntil']! as String),
    params: Map<String, Object?>.from(json['params'] as Map? ?? const {}),
    placeholder: json['placeholder'] == true,
  );

  final String id;
  final String code;

  /// `zone`, `block`, `herd`, `animal`, `water_unit` or `aqua_cohort`.
  final String subjectType;
  final String subjectId;
  final String subjectLabel;
  final DateTime showFrom;
  final DateTime showUntil;
  final Map<String, Object?> params;

  /// Rests on settings no expert has confirmed.
  final bool placeholder;
}

/// Whether this person's spray cues can be trusted: [unavailable] when the server could not compute them,
/// [hidden] when it does not send them to this person.
enum SprayInfo { shown, unavailable, hidden }

/// A phone clock differing from the server's time by more than this cannot be trusted to expire a re-entry cue.
const clockTolerance = Duration(minutes: 5);

/// Returns the reference time to compare a re-entry cue's `showUntil` against.
/// When [serverAsOf] and [fetchedAt] are present and the phone clock was skewed past [clockTolerance]
/// (or stepped backwards after fetch), anchors to server time plus elapsed time since fetch so a fast
/// local clock never drops a re-entry warning early.
DateTime effectiveCueNow({
  required DateTime localNow,
  DateTime? serverAsOf,
  DateTime? fetchedAt,
}) {
  if (serverAsOf == null || fetchedAt == null) return localNow;
  final elapsed = localNow.difference(fetchedAt);
  if (elapsed.isNegative) return serverAsOf;
  final skew = fetchedAt.difference(serverAsOf);
  if (skew.abs() > clockTolerance) {
    return serverAsOf.add(elapsed);
  }
  return localNow;
}

/// True when the phone clock disagrees with the server timestamp by more than [clockTolerance].
bool hasClockSkew({DateTime? serverAsOf, DateTime? fetchedAt, DateTime? localNow}) {
  if (serverAsOf == null) return false;
  final ref = fetchedAt ?? localNow;
  if (ref == null) return false;
  return ref.difference(serverAsOf).abs() > clockTolerance;
}

/// The cues whose window covers [now]: `showFrom` included, `showUntil` excluded. A re-entry cue ignores
/// `showFrom`, so a phone clock that is behind never hides a spray, and anchors `showUntil` to [serverAsOf]
/// when [fetchedAt] shows a skewed local clock so a fast clock never drops a spray early. A pond's [subjectId]
/// also matches the cues of its cohorts, and a herd's those of its animals.
List<CareCue> activeCues(
  List<CareCue> all,
  DateTime now, {
  String? subjectId,
  DateTime? serverAsOf,
  DateTime? fetchedAt,
}) {
  final sprayNow = effectiveCueNow(localNow: now, serverAsOf: serverAsOf, fetchedAt: fetchedAt);
  return [
    for (final c in all)
      if ((sprayCodes.contains(c.code)
              ? sprayNow.isBefore(c.showUntil)
              : (!now.isBefore(c.showFrom) && now.isBefore(c.showUntil))) &&
          (subjectId == null || c.subjectId == subjectId || c.params['waterUnitId'] == subjectId || c.params['groupId'] == subjectId)) c,
  ];
}

const reentryCaution = 'REENTRY_CAUTION';
const pondWaterCheck = 'POND_WATER_CHECK';
const recentSprayNoReentry = 'RECENT_SPRAY_NO_REENTRY';
/// Re-entry cues about sprayed zones.
const sprayCodes = {reentryCaution, recentSprayNoReentry};
const holdFeed = 'HOLD_FEED';
const gradeSizes = 'GRADE_SIZES';
const checkFeedTray = 'CHECK_FEED_TRAY';
const newArrivalWatch = 'NEW_ARRIVAL_WATCH';
const postWeaningWatch = 'POST_WEANING_WATCH';
const criticalStage = 'CRITICAL_STAGE';
const heatCheckDue = 'HEAT_CHECK_DUE';
const birthDue = 'BIRTH_DUE';
const dryOffDue = 'DRY_OFF_DUE';
const weaningDue = 'WEANING_DUE';
const rebreedDue = 'REBREED_DUE';
const sinceHarvestCode = 'SINCE_HARVEST';
const treeImmatureCare = 'TREE_IMMATURE_CARE';
const treeMatureCare = 'TREE_MATURE_CARE';

/// Time since the harvest in a cue's [params]: hours below 48 hours, otherwise days. A date-only source
/// (`harvestedOn`) always gives days. Null when the params hold neither.
({int value, bool days})? sinceHarvest(Map<String, Object?> params, DateTime now) {
  final on = DateTime.tryParse('${params['harvestedOn']}');
  if (on != null) {
    final today = now.toLocal();
    final days = DateTime.utc(today.year, today.month, today.day).difference(DateTime.utc(on.year, on.month, on.day));
    return (value: days.inDays < 0 ? 0 : days.inDays, days: true);
  }
  final at = DateTime.tryParse('${params['harvestedAt']}');
  if (at == null) return null;
  final hours = now.difference(at).inHours;
  if (hours >= 48) return (value: hours ~/ 24, days: true);
  return (value: hours < 0 ? 0 : hours, days: false);
}

/// The oldest palm harvest of a block that no truck load has taken yet, counting harvests and loads still queued
/// on this phone. [zoneIds] are the block's zones. Null when nothing is waiting.
({DateTime harvestedAt, int? targetHours, bool placeholder})? oldestUnloadedHarvest({
  required String blockId,
  required Set<String> zoneIds,
  required List<CareCue> cues,
  required List<SyncRecord> records,
  required DateTime now,
}) {
  final queued = [
    for (final r in records)
      if (r.syncStatus != 'synced' && r.syncStatus != 'conflict')
        if (r.payload['body'] case final Map body) (type: r.recordType, body: body),
  ];
  DateTime? lastLoad;
  for (final r in queued) {
    final lines = r.body['lines'];
    if (r.type != 'truck_load' || lines is! List) continue;
    if (!lines.any((l) => l is Map && zoneIds.contains(l['zoneId']))) continue;
    final at = DateTime.tryParse('${r.body['loadedAt']}');
    if (at != null && (lastLoad == null || at.isAfter(lastLoad))) lastLoad = at;
  }
  bool waiting(DateTime at) => lastLoad == null || at.isAfter(lastLoad);

  final palm = [
    for (final c in cues)
      if (c.code == sinceHarvestCode && c.params['commodity'] == 'palm_ffb') c,
  ];
  final times = <DateTime>[
    for (final c in activeCues(palm, now, subjectId: blockId))
      if (DateTime.tryParse('${c.params['harvestedAt']}') case final at? when waiting(at)) at,
    for (final r in queued)
      if (r.type == 'palm_harvest' && r.body['blockId'] == blockId)
        if (DateTime.tryParse('${r.body['observedAt']}') case final at? when waiting(at)) at,
  ]..sort();
  if (times.isEmpty) return null;
  // the target is a setting of the commodity, so any block's cue carries it
  final target = palm.where((c) => c.params['targetHours'] is num).firstOrNull;
  return (
    harvestedAt: times.first,
    targetHours: (target?.params['targetHours'] as num?)?.toInt(),
    placeholder: target?.placeholder ?? false,
  );
}

/// Tree cues last for years: they show on the block passport and in palm forms, not on Home.
const treeCareCodes = {treeImmatureCare, treeMatureCare};

/// Spray cues from treatments recorded on this phone, built like the server builds them. A sent record counts
/// too: the downloaded list may not hold it yet. A refused (conflict) record gives none. [recentSprayHours] null means an untimed spray gives no cue.
List<CareCue> localSprayCues(
  List<SyncRecord> records, {
  int? recentSprayHours,
  List<Map<String, Object?>> zones = const [],
}) {
  var cues = <CareCue>[];
  for (final r in records) {
    if (r.recordType != 'crop_treatment' || r.syncStatus == 'conflict') continue;
    final zoneId = r.payload['group'];
    final body = r.payload['body'];
    if (zoneId is! String || body is! Map) continue;
    final appliedAt = DateTime.tryParse('${body['appliedAt']}');
    if (appliedAt == null) continue;
    final rei = body['reiHours'];
    final timed = rei != null && '$rei'.isNotEmpty;
    final until = timed
        ? computeReentryAllowedAt(appliedAt, rei)
        : recentSprayHours == null
        ? null
        : appliedAt.add(Duration(hours: recentSprayHours));
    if (until == null) continue;
    final code = timed ? reentryCaution : recentSprayNoReentry;
    final zone = zones.where((z) => z['id'] == zoneId).firstOrNull;
    cues = withLocalSprayCues(cues, [
      CareCue(
        id: '$code:$zoneId:${appliedAt.toUtc().toIso8601String()}',
        code: code,
        subjectType: 'zone',
        subjectId: zoneId,
        subjectLabel: zone?['name'] as String? ?? '—',
        showFrom: appliedAt,
        showUntil: until,
        params: {
          'product': body['productName'],
          if (timed) 'reentryAllowedAt': until.toUtc().toIso8601String(),
          if (!timed) 'appliedAt': appliedAt.toUtc().toIso8601String(),
        },
      ),
    ]);
  }
  return cues;
}

/// Adds [local] spray cues to [cues], keeping one per zone and code: the one that ends later, starting at the
/// earlier of the two starts.
List<CareCue> withLocalSprayCues(List<CareCue> cues, List<CareCue> local) {
  final out = [...cues];
  for (final c in local) {
    final i = out.indexWhere((o) => o.code == c.code && o.subjectId == c.subjectId);
    if (i < 0) {
      out.add(c);
      continue;
    }
    final old = out[i];
    final last = c.showUntil.isAfter(old.showUntil) ? c : old;
    out[i] = CareCue(
      id: last.id,
      code: last.code,
      subjectType: last.subjectType,
      subjectId: last.subjectId,
      subjectLabel: old.subjectLabel,
      showFrom: c.showFrom.isBefore(old.showFrom) ? c.showFrom : old.showFrom,
      showUntil: last.showUntil,
      params: last.params,
      placeholder: last.placeholder,
    );
  }
  return out..sort((a, b) => a.showFrom.compareTo(b.showFrom));
}

/// Downloads the farm's cues. An older server answers 404, and the cached list stays.
Future<void> pullCareCues({required ApiClient api, required LocalDatabase db, required String farmId}) async {
  final Map<String, Object?> answer;
  try {
    answer = await api.careCues(farmId);
  } on DioException catch (e) {
    if (e.response?.statusCode == 404) return;
    rethrow;
  }
  final visible = answer['sprayVisible'] != false;
  final failed = (answer['failedFamilies'] as List? ?? const []).contains('spray');
  // the server could not compute the spray cues, so their absence means nothing: keep the ones already here
  final kept = [
    if (failed && visible)
      for (final c in await db.readDocs(farmId, _cueKind))
        if (sprayCodes.contains(c['code'])) c,
  ];
  await db.cacheDocs(farmId, _cueKind, [
    for (final c in answer['cues']! as List) Map<String, Object?>.from(c as Map),
    ...kept,
  ]);
  await db.cacheDocs(farmId, _metaKind, [
    {
      'id': 'meta',
      'generatedAt': answer['generatedAt'],
      'fetchedAt': DateTime.now().toUtc().toIso8601String(),
      'recentSprayHours': answer['recentSprayHours'],
      'sprayUnavailable': failed,
      'sprayVisible': visible,
    },
  ]);
}

/// The cached cues, when the server computed them, when the phone fetched them, how long an untimed spray
/// counts as recent, and whether the spray cues can be trusted.
Future<({List<CareCue> cues, DateTime? asOf, DateTime? fetchedAt, int? recentSprayHours, SprayInfo spray})> readCareCues(
  LocalDatabase db,
  String farmId,
) async {
  final cues = (await db.readDocs(farmId, _cueKind)).map(CareCue.fromJson).toList()
    ..sort((a, b) => a.showFrom.compareTo(b.showFrom));
  final meta = (await db.readDocs(farmId, _metaKind)).firstOrNull;
  return (
    cues: cues,
    asOf: DateTime.tryParse(meta?['generatedAt'] as String? ?? ''),
    fetchedAt: DateTime.tryParse(meta?['fetchedAt'] as String? ?? ''),
    recentSprayHours: meta?['recentSprayHours'] as int?,
    spray: meta?['sprayVisible'] == false
        ? SprayInfo.hidden
        : meta?['sprayUnavailable'] == true
        ? SprayInfo.unavailable
        : SprayInfo.shown,
  );
}
