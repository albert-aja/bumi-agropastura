import 'package:dio/dio.dart';

import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';

class ParasiteRotationHint {
  const ParasiteRotationHint({
    required this.lastModeOfActionGroup,
    required this.consecutiveCount,
    required this.warning,
    required this.alertCode,
  });

  final String? lastModeOfActionGroup;
  final int consecutiveCount;
  final bool warning;
  final String? alertCode;

  factory ParasiteRotationHint.fromJson(Map<String, dynamic> json) {
    return ParasiteRotationHint(
      lastModeOfActionGroup: json['lastModeOfActionGroup'] as String?,
      consecutiveCount: (json['consecutiveCount'] as num?)?.toInt() ?? 0,
      warning: json['warning'] as bool? ?? false,
      alertCode: json['alertCode'] as String?,
    );
  }
}

class ParasiteCueRow {
  const ParasiteCueRow({
    required this.cueKey,
    required this.cueType,
    required this.state,
    required this.groupId,
    this.triggerSource,
    this.groupCode,
    this.groupName,
    this.visitId,
    this.intervalDays,
    this.lastTreatmentDate,
    this.triggerDate,
    this.nextDueDate,
    this.daysUntilDue,
    this.paddockLabel,
    this.seasonLabel,
    this.seasonStartDate,
    this.seasonEndDate,
    this.deferred = false,
    this.deferredUntil,
    this.acknowledged = false,
    this.rotationHint,
    this.targetNote,
  });

  final String cueKey;
  final String cueType;
  final String? triggerSource;
  final String state;
  final String groupId;
  final String? groupCode;
  final String? groupName;
  final String? visitId;
  final int? intervalDays;
  final String? lastTreatmentDate;
  final String? triggerDate;
  final String? nextDueDate;
  final int? daysUntilDue;
  final String? paddockLabel;
  final String? seasonLabel;
  final String? seasonStartDate;
  final String? seasonEndDate;
  final bool deferred;
  final String? deferredUntil;
  final bool acknowledged;
  final ParasiteRotationHint? rotationHint;
  final String? targetNote;

  String get displayLabel => groupCode ?? groupName ?? groupId;
  String get effectiveTrigger => triggerSource ?? cueType;

  factory ParasiteCueRow.fromJson(Map<String, dynamic> json) {
    final hint = json['rotationHint'];
    return ParasiteCueRow(
      cueKey: json['cueKey'] as String,
      cueType: json['cueType'] as String,
      triggerSource: json['triggerSource'] as String?,
      state: json['state'] as String,
      groupId: json['groupId'] as String,
      groupCode: json['groupCode'] as String?,
      groupName: json['groupName'] as String?,
      visitId: json['visitId'] as String?,
      intervalDays: (json['intervalDays'] as num?)?.toInt(),
      lastTreatmentDate: json['lastTreatmentDate'] as String?,
      triggerDate: json['triggerDate'] as String?,
      nextDueDate: json['nextDueDate'] as String?,
      daysUntilDue: (json['daysUntilDue'] as num?)?.toInt(),
      paddockLabel: json['paddockLabel'] as String?,
      seasonLabel: json['seasonLabel'] as String?,
      seasonStartDate: json['seasonStartDate'] as String?,
      seasonEndDate: json['seasonEndDate'] as String?,
      deferred: json['deferred'] as bool? ?? false,
      deferredUntil: json['deferredUntil'] as String?,
      acknowledged: json['acknowledged'] as bool? ?? false,
      rotationHint: hint is Map<String, dynamic>
          ? ParasiteRotationHint.fromJson(hint)
          : null,
      targetNote: json['targetNote'] as String?,
    );
  }
}

/// Queue type of an acknowledged cue. It records that the advice was read; nothing else.
const parasiteAckType = 'parasite_cue_acknowledge';

const _cueKind = 'parasite_cue';
const _dueStates = {'OVERDUE', 'DUE_SOON', 'FOLLOW_UP_DUE'};

/// Downloads the farm's parasite cues. An older server answers 404, and the cached list stays.
Future<void> pullParasiteCues({required ApiClient api, required LocalDatabase db, required String farmId}) async {
  try {
    await db.cacheDocs(farmId, _cueKind, [
      for (final c in await api.parasiteCues(farmId)) {...c, 'id': '${c['groupId']}:${c['cueKey']}'},
    ]);
  } on DioException catch (e) {
    if (e.response?.statusCode != 404) rethrow;
  }
}

/// The cached cues that are due, overdue ones first. A herd without history is not due.
Future<List<ParasiteCueRow>> readDueParasiteCues(LocalDatabase db, String farmId) async {
  final due = [
    for (final c in await db.readDocs(farmId, _cueKind))
      if (_dueStates.contains(c['state'])) ParasiteCueRow.fromJson(Map<String, dynamic>.from(c)),
  ];
  return due..sort((a, b) => (a.daysUntilDue ?? 0).compareTo(b.daysUntilDue ?? 0));
}
