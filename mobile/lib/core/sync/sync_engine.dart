import '../db/local_database.dart';

/// Entity-specific conflict resolution policy (NO blanket Last-Write-Wins).
enum ConflictPolicy {
  appendOnly,
  serverFsm,
  stockLedger,
  biosecurityGate,
}

ConflictPolicy policyForRecordType(String recordType) => switch (recordType) {
  'field_reading' ||
  'irrigation_event' ||
  'crop_observation' ||
  'livestock_observation' ||
  'equipment_log' ||
  'harvest_report' ||
  'palm_harvest' ||
  'truck_load' ||
  'mill_ticket' ||
  'crop_treatment' ||
  'livestock_head_event' ||
  'livestock_birth' ||
  'contractor_progress' ||
  'field_report' ||
  'fire_patrol' ||
  'fire_stop' ||
  'fire_finish' ||
  'work_order_create' ||
  'soil_test' ||
  'irrigation_line_attribute' ||
  'power_limit' ||
  'power_load' ||
  'internal_transfer' ||
  'field_drill_sharing' ||
  'field_drill_badges' ||
  'goods_receipt' ||
  'handover_receipt' ||
  'stock_count' ||
  'gate_check_in' ||
  'backup_power_drill' => ConflictPolicy.appendOnly,
  'task_completion' || 'alert_action' => ConflictPolicy.serverFsm,
  'consumption_intent' || 'inventory_reservation' => ConflictPolicy.stockLedger,
  'animal_movement' || 'harvest_release' => ConflictPolicy.biosecurityGate,
  _ => ConflictPolicy.serverFsm,
};

/// Queue type of a stock usage.
const consumptionType = 'consumption_intent';

/// Queue type of a delivery recorded against a purchase order.
const goodsReceiptType = 'goods_receipt';

/// Queue type of a buyer's handover receipt against a delivery note.
const handoverReceiptType = 'handover_receipt';

/// Queue type of a physical stock count.
const stockCountType = 'stock_count';

/// Queue type of an arrival at the farm gate.
const gateCheckInType = 'gate_check_in';

/// Queue types for Supervisor Field Tools & Material / Transfer requests.
const workOrderCreateType = 'work_order_create';
const soilTestType = 'soil_test';
const lineAttributeType = 'irrigation_line_attribute';
const powerLimitType = 'power_limit';
const powerLoadType = 'power_load';
const reservationType = 'inventory_reservation';
const internalTransferType = 'internal_transfer';
const fieldDrillSharingType = 'field_drill_sharing';
const fieldDrillBadgesType = 'field_drill_badges';
const backupPowerDrillType = 'backup_power_drill';

/// Conflict detail when the server may or may not have taken the stock; the app translates it.
const stockUnconfirmed = 'STOCK_UNCONFIRMED';

/// Records sharing a group (one work order, one report) must reach the server in order.
String? syncGroupOf(SyncRecord record) => record.payload['group'] as String?;

/// Whether a refused record holds back the rest of its group.
bool holdsOnRefusal(SyncRecord record) => record.payload['holdOnRefusal'] != false;

/// What a waiting photo cannot upload before: the group of an unsent report, or the own id of an
/// unsent patrol stop or mill ticket (stops share their patrol's group).
Set<String> unsentPhotoSubjects(List<SyncRecord> unsynced) => {
  for (final r in unsynced)
    if (r.recordType == 'field_report')
      ?syncGroupOf(r)
    else if (const {
      'fire_stop',
      'mill_ticket',
      goodsReceiptType,
      'contractor_progress',
      'livestock_event',
      'aqua_event',
    }.contains(r.recordType))
      r.localId,
};

/// Whether a sync could send anything now or later without a person acting: a refused record, what
/// it holds back and refused photos never can. [unsynced] is oldest first.
bool hasSendableWork(List<SyncRecord> unsynced, List<PendingAttachment> photos) {
  final blocked = <String>{};
  for (final r in unsynced) {
    final group = syncGroupOf(r);
    if (group != null && blocked.contains(group)) continue;
    if (r.syncStatus != 'conflict') return true;
    if (group != null && holdsOnRefusal(r)) blocked.add(group);
  }
  final waitingFor = unsentPhotoSubjects(unsynced);
  return photos.any((p) => p.status == 'pending' && !waitingFor.contains(p.subjectId));
}

/// Result returned by a transport sending one queued mutation.
class MutationOutcome {
  const MutationOutcome.success({this.serverId})
      : status = MutationStatus.success,
        message = null,
        stopQueue = false;

  const MutationOutcome.conflict(this.message)
      : status = MutationStatus.conflict,
        serverId = null,
        stopQueue = false;

  const MutationOutcome.rejected(this.message)
      : status = MutationStatus.rejected,
        serverId = null,
        stopQueue = false;

  const MutationOutcome.retryableError(this.message, {this.stopQueue = false})
      : status = MutationStatus.retryableError,
        serverId = null;

  final MutationStatus status;
  final String? serverId;
  final String? message;
  final bool stopQueue;
}

enum MutationStatus { success, conflict, rejected, retryableError }

abstract class TokenRefresher {
  /// Must return true ONLY when a valid fresh JWT is ready for outbound HTTP calls.
  Future<bool> ensureFreshToken();
}

abstract class MutationTransport {
  Future<MutationOutcome> send(SyncRecord record);
}

class SyncFlushResult {
  const SyncFlushResult({
    this.authRequired = false,
    this.synced = 0,
    this.conflicts = 0,
    this.rejected = 0,
    this.retried = 0,
  });

  final bool authRequired;
  final int synced;
  final int conflicts;
  final int rejected;
  final int retried;
}

/// Reusable offline-first sync engine with mandatory JWT refresh gate,
/// exponential backoff, idempotency keys, and per-entity conflict handling.
class SyncEngine {
  SyncEngine({
    required this._db,
    required this._tokenRefresher,
    required this._transport,
    DateTime Function()? clock,
    this.userId,
    bool Function()? stillCurrent,
  }) : _clock = clock ?? DateTime.now,
       _stillCurrent = stillCurrent ?? _always;

  static bool _always() => true;

  /// Whose rows to send; null means the database owner.
  final String? userId;

  /// Checked before every send: false once the person signed out or changed.
  final bool Function() _stillCurrent;

  final LocalDatabase _db;
  final TokenRefresher _tokenRefresher;
  final MutationTransport _transport;
  final DateTime Function() _clock;

  static const List<int> backoffSeconds = [5, 15, 60, 300, 900];

  static Duration computeBackoff(int retryCount) {
    final idx = (retryCount - 1).clamp(0, backoffSeconds.length - 1);
    return Duration(seconds: backoffSeconds[idx]);
  }

  /// Flushes due outbound mutations in FIFO order.
  /// Pauses immediately with `authRequired: true` if JWT refresh fails —
  /// preserving EVERY queued record intact until the user re-authenticates.
  /// When [forceImmediate] is true (manual "Sync now"), resets retry backoff timers
  /// so waiting entries are attempted immediately.
  Future<SyncFlushResult> flushQueue({bool forceImmediate = false}) async {
    final fresh = await _tokenRefresher.ensureFreshToken();
    if (!fresh) {
      return const SyncFlushResult(authRequired: true);
    }

    if (forceImmediate) {
      await _db.resetRetryBackoff(userId: userId);
    }

    final now = _clock().toUtc();
    final queue = await _db.pendingRecords(now: now, userId: userId);

    var synced = 0;
    var conflicts = 0;
    var rejected = 0;
    var retried = 0;

    // A backed-off or refused record holds back everything after it in its group.
    final due = {for (final r in queue) r.localId};
    final blocked = <String>{};
    final ordered = await _db.unsyncedRecords(userId: userId);

    for (final record in ordered) {
      if (!_stillCurrent()) break;
      final group = syncGroupOf(record);
      if (group != null && blocked.contains(group)) continue;
      if (!due.contains(record.localId)) {
        if (group != null && (record.syncStatus != 'conflict' || holdsOnRefusal(record))) {
          blocked.add(group);
        }
        continue;
      }
      final outcome = await _transport.send(record);
      final ts = _clock().toUtc();
      switch (outcome.status) {
        case MutationStatus.success:
          await _db.markSynced(
            localId: record.localId,
            serverId: outcome.serverId,
            syncedAt: ts,
          );
          synced++;
          continue;
        case MutationStatus.conflict:
          // Never apply blanket LWW: mark for review with policy context.
          final policy = policyForRecordType(record.recordType);
          await _db.markConflict(
            localId: record.localId,
            conflictStatus: 'needs_review',
            detail: '[${policy.name}] ${outcome.message ?? 'conflict'}',
            now: ts,
          );
          conflicts++;
        case MutationStatus.rejected:
          await _db.markConflict(
            localId: record.localId,
            conflictStatus: 'server_rejected',
            detail: outcome.message ?? 'rejected by server',
            now: ts,
          );
          rejected++;
        case MutationStatus.retryableError:
          final nextAttempt = record.retryCount + 1;
          await _db.markRetry(
            localId: record.localId,
            retryCount: nextAttempt,
            nextRetryAt: ts.add(computeBackoff(nextAttempt)),
            error: outcome.message ?? 'network error',
            now: ts,
          );
          retried++;
          if (outcome.stopQueue) {
            return SyncFlushResult(
              synced: synced,
              conflicts: conflicts,
              rejected: rejected,
              retried: retried,
            );
          }
      }
      if (group != null &&
          (outcome.status == MutationStatus.retryableError || holdsOnRefusal(record))) {
        blocked.add(group);
      }
    }

    return SyncFlushResult(
      synced: synced,
      conflicts: conflicts,
      rejected: rejected,
      retried: retried,
    );
  }
}
