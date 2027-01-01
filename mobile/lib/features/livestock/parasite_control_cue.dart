import '../../core/db/local_database.dart';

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

/// Builds a `user_id`-bound offline queue record for an advisory parasite cue action.
/// Uses the action UUID as both `localId` and `idempotencyKey` so retries never duplicate.
SyncRecord buildParasiteCueActionRecord({
  required String actionId,
  required String userId,
  required String tenantId,
  required String farmId,
  required String groupId,
  required String cueKey,
  required String action,
  required String reason,
  String? deferUntil,
  DateTime? now,
}) {
  final ts = (now ?? DateTime.now()).toUtc();
  return SyncRecord(
    localId: actionId,
    tenantId: tenantId,
    farmId: farmId,
    recordType: 'parasite_cue_$action',
    payload: {
      'id': actionId,
      'groupId': groupId,
      'cueKey': cueKey,
      'reason': reason.trim(),
      'deferUntil': ?deferUntil,
    },
    createdAt: ts,
    updatedAt: ts,
    syncStatus: 'pending',
    idempotencyKey: actionId,
    userId: userId,
  );
}
