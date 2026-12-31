import 'package:dio/dio.dart';

import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';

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

/// The cues whose window covers [now]: `showFrom` included, `showUntil` excluded.
List<CareCue> activeCues(List<CareCue> all, DateTime now, {String? subjectId}) => [
  for (final c in all)
    if (!now.isBefore(c.showFrom) && now.isBefore(c.showUntil) && (subjectId == null || c.subjectId == subjectId)) c,
];

/// Downloads the farm's cues. An older server answers 404, and the cached list stays.
Future<void> pullCareCues({required ApiClient api, required LocalDatabase db, required String farmId}) async {
  final Map<String, Object?> answer;
  try {
    answer = await api.careCues(farmId);
  } on DioException catch (e) {
    if (e.response?.statusCode == 404) return;
    rethrow;
  }
  await db.cacheDocs(farmId, _cueKind, [
    for (final c in answer['cues']! as List) Map<String, Object?>.from(c as Map),
  ]);
  await db.cacheDocs(farmId, _metaKind, [
    {'id': 'meta', 'generatedAt': answer['generatedAt'], 'recentSprayHours': answer['recentSprayHours']},
  ]);
}

/// The cached cues, when the server computed them, and how long an untimed spray counts as recent.
Future<({List<CareCue> cues, DateTime? asOf, int? recentSprayHours})> readCareCues(
  LocalDatabase db,
  String farmId,
) async {
  final cues = (await db.readDocs(farmId, _cueKind)).map(CareCue.fromJson).toList()
    ..sort((a, b) => a.showFrom.compareTo(b.showFrom));
  final meta = (await db.readDocs(farmId, _metaKind)).firstOrNull;
  return (
    cues: cues,
    asOf: DateTime.tryParse(meta?['generatedAt'] as String? ?? ''),
    recentSprayHours: meta?['recentSprayHours'] as int?,
  );
}
