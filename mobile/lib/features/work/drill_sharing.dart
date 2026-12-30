import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/db/local_database.dart';
import '../farm_context/farm_context_provider.dart';
import '../field_coach/drills/drill_engine.dart';
import '../field_coach/drills/drill_progress_store.dart';
import 'field_work_controller.dart';

/// Persists per-user, per-farm opt-in badge sharing preference in `app_settings`.
class DrillSharingStore {
  static String keyFor(String userId, String farmId) =>
      'drill_share:$userId:$farmId';

  static Future<bool> load(
    LocalDatabase db,
    String userId,
    String farmId,
  ) async {
    final raw = await db.getSetting(keyFor(userId, farmId));
    return raw == 'true';
  }

  static Future<void> save(
    LocalDatabase db,
    String userId,
    String farmId,
    bool enabled,
  ) async {
    await db.setSetting(keyFor(userId, farmId), enabled ? 'true' : 'false');
  }

  static Future<void> wipeForUser(LocalDatabase db, String userId) async {
    if (userId.isEmpty) return;
    await db.deleteSettingsWithPrefix('drill_share:$userId:');
  }
}

/// Manages opt-in Field Drill badge sharing outside `field_coach/`.
class DrillSharingController extends StateNotifier<bool> {
  DrillSharingController(this._ref) : super(false) {
    unawaited(refresh());
  }

  final Ref _ref;

  ({String userId, String farmId})? _scope() {
    final session = _ref.read(sessionControllerProvider);
    final farm = session.activeFarm;
    final userId = session.userId;
    if (!session.isAuthenticated ||
        farm == null ||
        userId == null ||
        userId.isEmpty) {
      return null;
    }
    return (userId: userId, farmId: farm.id);
  }

  List<Map<String, Object?>> _earnedPayload(
    Map<String, DrillProgress> progress,
  ) {
    final badges = <Map<String, Object?>>[];
    for (final p in progress.values) {
      if (!p.passed) continue;
      final at = p.completedAt;
      if (at == null) continue;
      badges.add({
        'drillId': p.drillId,
        'lastPractisedAt': at.toUtc().toIso8601String(),
      });
    }
    return badges;
  }

  Future<void> refresh() async {
    final scope = _scope();
    if (scope == null) {
      state = false;
      return;
    }
    final db = await _ref.read(localDatabaseProvider.future);
    final saved = await DrillSharingStore.load(db, scope.userId, scope.farmId);
    if (mounted) state = saved;
  }

  /// Fetches `/mine` when online, unless a sharing toggle is still queued locally.
  Future<void> syncFromServer() async {
    final scope = _scope();
    if (scope == null) return;
    final session = _ref.read(sessionControllerProvider);
    if (!session.isOnline) return;
    final db = await _ref.read(localDatabaseProvider.future);
    final queued = await db.pendingRecords(now: DateTime.now().toUtc());
    final hasQueuedToggle = queued.any(
      (r) =>
          r.farmId == scope.farmId && r.recordType == fieldDrillSharingType,
    );
    if (hasQueuedToggle) {
      state = await DrillSharingStore.load(db, scope.userId, scope.farmId);
      return;
    }
    try {
      final api = _ref.read(sessionControllerProvider.notifier).apiClient;
      final data = await api.getMyFieldDrills(scope.farmId);
      final serverSharing = data['sharing'] == true;
      await DrillSharingStore.save(
        db,
        scope.userId,
        scope.farmId,
        serverSharing,
      );
      if (mounted) state = serverSharing;
    } catch (_) {
      // Offline or refused: keep the local preference.
    }
  }

  Future<void> setSharing(bool on) async {
    final scope = _scope();
    if (scope == null) return;
    final db = await _ref.read(localDatabaseProvider.future);
    await DrillSharingStore.save(db, scope.userId, scope.farmId, on);
    if (mounted) state = on;

    final work = _ref.read(fieldWorkProvider.notifier);
    await work.queueDrillSharing(on);
    if (on) {
      final progress = _ref.read(drillProgressProvider);
      final badges = _earnedPayload(progress);
      if (badges.isNotEmpty) {
        await work.queueDrillBadges(badges);
      }
    }
  }

  Future<void> onBadgesChanged(Map<String, DrillProgress> progress) async {
    if (!state) return;
    final scope = _scope();
    if (scope == null) return;
    final badges = _earnedPayload(progress);
    if (badges.isEmpty) return;
    await _ref.read(fieldWorkProvider.notifier).queueDrillBadges(badges);
  }
}

final drillSharingProvider =
    StateNotifierProvider<DrillSharingController, bool>((ref) {
      ref.watch(
        sessionControllerProvider.select(
          (s) => (s.isAuthenticated, s.userId, s.activeFarm?.id),
        ),
      );
      return DrillSharingController(ref);
    });
