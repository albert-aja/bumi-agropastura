import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/db/local_database.dart';
import '../../farm_context/farm_context_provider.dart';
import 'drill_engine.dart';

/// User-scoped encrypted SQLite store for offline Field Drill completions and
/// earned skill badges. Stored in `app_settings` under `field_drills:<userId>`
/// so switching workers never leaks badges across accounts.
abstract final class DrillProgressStore {
  static String _keyFor(String userId) => 'field_drills:$userId';

  static Future<Map<String, DrillProgress>> load(
    LocalDatabase db,
    String userId,
  ) async {
    if (userId.isEmpty) return const {};
    final raw = await db.getSetting(_keyFor(userId));
    if (raw == null || raw.isEmpty) return const {};
    try {
      final decoded = jsonDecode(raw) as Map<String, dynamic>;
      return {
        for (final entry in decoded.entries)
          if (entry.value is Map)
            entry.key: DrillProgress.fromJson(
              Map<String, Object?>.from(entry.value as Map),
            ),
      };
    } catch (_) {
      return const {};
    }
  }

  static Future<Map<String, DrillProgress>> recordAttempt(
    LocalDatabase db,
    String userId,
    DrillResult result, {
    DateTime? now,
  }) async {
    if (userId.isEmpty) return const {};
    final current = Map<String, DrillProgress>.of(await load(db, userId));
    final merged = mergeDrillProgress(
      previous: current[result.drillId],
      result: result,
      now: now,
    );
    current[result.drillId] = merged;
    final encoded = jsonEncode({
      for (final entry in current.entries) entry.key: entry.value.toJson(),
    });
    await db.setSetting(_keyFor(userId), encoded);
    return current;
  }

  /// Removes all saved drill progress for [userId] (called on sign-out/wipe).
  static Future<void> wipe(LocalDatabase db, String userId) async {
    if (userId.isEmpty) return;
    await db.deleteSetting(_keyFor(userId));
  }
}

class DrillProgressController
    extends StateNotifier<Map<String, DrillProgress>> {
  DrillProgressController(this._ref) : super(const {}) {
    refresh();
  }

  final Ref _ref;

  Future<String?> _activeUserId() async {
    final db = await _ref.read(localDatabaseProvider.future);
    if (db.owner.isNotEmpty) return db.owner;
    return _ref.read(offlineSessionManagerProvider).cachedUserId();
  }

  Future<void> refresh() async {
    final isAuth = _ref.read(sessionControllerProvider).isAuthenticated;
    if (!isAuth) {
      state = const {};
      return;
    }
    final db = await _ref.read(localDatabaseProvider.future);
    final userId = await _activeUserId();
    if (userId == null || userId.isEmpty) {
      state = const {};
      return;
    }
    state = await DrillProgressStore.load(db, userId);
  }

  Future<void> recordResult(DrillResult result) async {
    final db = await _ref.read(localDatabaseProvider.future);
    final userId = await _activeUserId();
    if (userId == null || userId.isEmpty) return;
    state = await DrillProgressStore.recordAttempt(db, userId, result);
  }

  Future<void> wipeCurrent() async {
    final db = await _ref.read(localDatabaseProvider.future);
    final userId = await _activeUserId();
    if (userId != null && userId.isNotEmpty) {
      await DrillProgressStore.wipe(db, userId);
    }
    state = const {};
  }
}

final drillProgressProvider =
    StateNotifierProvider<DrillProgressController, Map<String, DrillProgress>>(
      (ref) {
        // Rebuild when auth state changes so switching users refreshes badges.
        ref.watch(sessionControllerProvider.select((s) => s.isAuthenticated));
        return DrillProgressController(ref);
      },
    );
