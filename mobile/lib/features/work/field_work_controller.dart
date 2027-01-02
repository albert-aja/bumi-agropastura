import 'dart:async';

import 'package:flutter/foundation.dart' show protected;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

import '../../core/db/local_database.dart';
export '../../core/sync/sync_engine.dart'
    show fieldDrillBadgesType, fieldDrillSharingType;
import '../../core/network/fire_models.dart';
import '../care/care_cue.dart';
import '../farm_context/farm_context_provider.dart';
import 'field_work_actions.dart';
import 'field_work_state.dart';
import '../livestock/parasite_control_cue.dart';
import 'field_work_sync.dart';
import 'work_models.dart';

export 'field_capture.dart';
export 'field_work_actions.dart';
export 'field_work_state.dart';
export 'field_work_sync.dart';

/// Field work for the active farm. Every write is queued locally first, then synced.
class FieldWorkController extends StateNotifier<FieldWorkState>
    with FieldWorkSync, FieldWorkActions {
  FieldWorkController(this._ref) : super(const FieldWorkState());

  final Ref _ref;
  bool _syncing = false;
  bool _syncAgain = false;
  @override
  @protected
  final Uuid uuid = const Uuid();

  @override
  @protected
  SessionController get session =>
      _ref.read(sessionControllerProvider.notifier);
  @override
  @protected
  SessionState get sessionState => _ref.read(sessionControllerProvider);
  @override
  @protected
  Future<LocalDatabase> get database => _ref.read(localDatabaseProvider.future);
  @override
  @protected
  String get patrolKind => 'fire_patrol:${sessionState.userId}';

  @override
  /// Cached data plus queued actions.
  Future<void> load() async {
    final farm = sessionState.activeFarm;
    if (farm == null) return;
    final db = await database;
    final records = await db.unsyncedRecords();
    final orders = (await db.readDocs(
      farm.id,
      'work_order',
    )).map(WorkOrder.fromJson).toList();
    final templates = (await db.readDocs(
      farm.id,
      'report_template',
    )).map(ReportTemplate.fromJson).toList();
    final attachments = await db.pendingAttachments();
    final zones = await db.readCachedZones(farm.id);
    final blocks = await db.readDocs(farm.id, 'palm_block');
    final openLoads = await db.readDocs(farm.id, 'open_load');
    final mills = await db.readDocs(farm.id, 'mill');
    final lines = await db.readDocs(farm.id, 'irrigation_line');
    final pens = await db.readDocs(farm.id, 'pen');
    final groups = await db.readDocs(farm.id, 'animal_group');
    final animals = await db.readDocs(farm.id, 'animal');
    final digesters = await db.readDocs(farm.id, 'digester');
    final manureLots = await db.readDocs(farm.id, 'manure_lot');
    final waterUnits = await db.readDocs(farm.id, 'water_unit');
    final aquaCohorts = await db.readDocs(farm.id, 'aqua_cohort');
    final equipment = await db.readDocs(farm.id, 'equipment');
    final backupPowerDocs = await db.readDocs(farm.id, 'backup_power_overview');
    final map = await db.readDocs(farm.id, 'map');
    final stock = await db.readDocs(farm.id, 'stock');
    final feedItems = await db.readDocs(farm.id, 'feed_item');
    final sprayItems = await db.readDocs(farm.id, 'spray_item');
    final stockOrders = await db.readDocs(farm.id, 'stock_order');
    final bins = await db.readDocs(farm.id, 'inv_bin');
    final deliveryNotes = await db.readDocs(farm.id, 'delivery_note');
    final countSheet = await db.readDocs(farm.id, 'count_sheet');
    final vaccinationDue = await db.readDocs(farm.id, 'vaccination_due');
    final trips = await db.readDocs(farm.id, 'trip');
    final contractorJobs = await db.readDocs(farm.id, 'contractor_job');
    final fire = await db.readDocs(farm.id, 'fire_summary');
    final firePoints = await db.readDocs(farm.id, 'fire_points');
    final patrol = await db.readDocs(farm.id, patrolKind);
    final waterAdvice = await db.readDocs(farm.id, 'water_advice');
    final herdFed = await db.readDocs(farm.id, 'herd_fed');
    final careCases = await db.readDocs(farm.id, 'care_case');
    final lossRules = await db.readDocs(farm.id, 'loss_rule');
    final care = await readCareCues(db, farm.id);
    final parasiteCues = await readDueParasiteCues(db, farm.id);
    final briefingMeta = await db.readDocs(farm.id, 'briefing_cache');
    final hasBriefingPlans = briefingMeta.any((d) => d['id'] == 'plans');
    final hasBriefingFeed = briefingMeta.any((d) => d['id'] == 'feed_shortfalls');
    final hasBriefingHandovers = briefingMeta.any((d) => d['id'] == 'handovers');
    final pendingPlans = hasBriefingPlans ? await db.readDocs(farm.id, 'briefing_plan') : null;
    final feedShortfalls = hasBriefingFeed ? await db.readDocs(farm.id, 'briefing_feed_shortfall') : null;
    final handovers = hasBriefingHandovers ? await db.readDocs(farm.id, 'briefing_handover') : null;
    final treated = await db.syncedTreatments();
    final sent = await db.syncedRecords(
      since: DateTime.now().subtract(const Duration(days: 2)),
    );
    if (!mounted) return;
    state = FieldWorkState(
      orders: applyPending(orders, records),
      templates: templates,
      records: records,
      attachments: attachments,
      zones: zones,
      blocks: blocks,
      openLoads: openLoads,
      mills: mills,
      lines: lines,
      pens: pens,
      groups: groups,
      animals: animals,
      digesters: digesters,
      manureLots: manureLots,
      waterUnits: waterUnits,
      aquaCohorts: aquaCohorts,
      equipment: equipment,
      backupPowerOverview: backupPowerDocs.firstOrNull,
      stock: stock,
      feedItems: feedItems,
      sprayItems: sprayItems,
      stockOrders: stockOrders,
      deliveryNotes: deliveryNotes,
      bins: bins,
      countSheet: countSheet,
      mapFeatures: map.firstOrNull,
      vaccinationDue: vaccinationDue.firstOrNull,
      trips: trips,
      contractorJobs: contractorJobs,
      fire: fire.isEmpty ? null : FireSummary.fromJson(fire.first),
      firePoints: firePoints.isEmpty ? null : FirePointsCache.fromJson(firePoints.first),
      activeFarmTimezone: farm.timezone,
      activePatrol: patrol.firstOrNull,
      waterAdvice: waterAdvice,
      herdFed: herdFed,
      careCases: careCases,
      lossRules: lossRules,
      parasiteCues: parasiteCues,
      careCues: withLocalSprayCues(
        care.cues,
        localSprayCues(
          [for (final r in [...records, ...treated]) if (r.farmId == farm.id) r],
          recentSprayHours: care.recentSprayHours,
          zones: zones,
        ),
      ),
      careCuesAt: care.asOf,
      careCuesFetchedAt: care.fetchedAt,
      recentSprayHours: care.recentSprayHours,
      sprayInfo: care.spray,
      pendingPlans: pendingPlans,
      feedShortfalls: feedShortfalls,
      handovers: handovers,
      sent: sent,
    );
  }

  @override
  /// Sends the queue, uploads photos, then pulls fresh server state. Safe to call often.
  Future<void> sync() => _runSync(forceImmediate: false);

  /// Manual "Sync now" action: resets retry backoff timers so waiting entries run immediately.
  Future<void> syncNow() => _runSync(forceImmediate: true);

  Future<void> _runSync({required bool forceImmediate}) async {
    if (_syncing) {
      _syncAgain = true;
      return;
    }
    _syncing = true;
    try {
      do {
        _syncAgain = false;
        await syncOnce(forceImmediate: forceImmediate);
      } while (_syncAgain);
    } finally {
      _syncing = false;
    }
  }

  @override
  @protected
  Future<void> enqueue(
    String type,
    String group,
    String path,
    Map<String, Object?> body, {
    Map<String, Object?> extra = const {},
    String? recordId,
  }) async {
    final farm = sessionState.activeFarm!;
    final now = DateTime.now().toUtc();
    final id = recordId ?? uuid.v4();
    await (await database).enqueue(
      SyncRecord(
        localId: id,
        tenantId: farm.organizationId,
        farmId: farm.id,
        recordType: type,
        payload: {
          'group': group,
          'path': '/farms/${farm.id}$path',
          'body': body,
          ...extra,
        },
        createdAt: now,
        updatedAt: now,
        syncStatus: 'pending',
        idempotencyKey: id,
      ),
    );
    await session.refreshCounts();
    await load();
  }

  @override
  @protected
  String nowIso() => DateTime.now().toUtc().toIso8601String();
}

/// Rebuilt when the user or farm changes, so one farm never shows another's work.
final fieldWorkProvider =
    StateNotifierProvider<FieldWorkController, FieldWorkState>((ref) {
      ref.watch(
        sessionControllerProvider.select((s) => (s.userId, s.activeFarm?.id)),
      );
      final controller = FieldWorkController(ref);
      Future.microtask(() async {
        await controller.load();
        await controller.sync();
      });
      return controller;
    });
