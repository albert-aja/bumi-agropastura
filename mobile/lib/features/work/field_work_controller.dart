import 'dart:async';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:geolocator/geolocator.dart';
import 'package:image_picker/image_picker.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite/sqflite.dart';
import 'package:uuid/uuid.dart';

import '../../core/db/local_database.dart';
import '../../core/sync/attachment_uploader.dart';
import '../../core/sync/sync_engine.dart';
export '../../core/sync/sync_engine.dart'
    show fieldDrillBadgesType, fieldDrillSharingType;
import '../../core/sync/sync_steps.dart';
import '../../core/utils/photo_recovery.dart';
import '../farm_context/farm_context_provider.dart';
import '../home/today_logic.dart';
import '../ops/ops_forms.dart';
import '../care/care_cue.dart';
import 'phone_cache.dart';
import 'work_models.dart';
import '../../core/network/fire_models.dart';

class GpsFix {
  const GpsFix(this.latitude, this.longitude, this.accuracyM);
  final double latitude;
  final double longitude;
  final double accuracyM;
}

class CapturedPhoto {
  const CapturedPhoto(this.path, this.mimeType);
  final String path;
  final String mimeType;
}

/// One position read, only when the user asks. Null if GPS or permission is unavailable.
final gpsReaderProvider = Provider<Future<GpsFix?> Function()>(
  (ref) => () async {
    try {
      if (!await Geolocator.isLocationServiceEnabled()) return null;
      var permission = await Geolocator.checkPermission();
      if (permission == LocationPermission.denied) {
        permission = await Geolocator.requestPermission();
      }
      if (permission == LocationPermission.denied ||
          permission == LocationPermission.deniedForever) {
        return null;
      }
      final pos = await Geolocator.getCurrentPosition(
        locationSettings: const LocationSettings(
          accuracy: LocationAccuracy.high,
          timeLimit: Duration(seconds: 30),
        ),
      );
      return GpsFix(pos.latitude, pos.longitude, pos.accuracy);
    } catch (_) {
      return null;
    }
  },
);

/// Camera capture, resized and re-encoded so uploads stay small. Null if cancelled.
final photoCaptureProvider = Provider<Future<CapturedPhoto?> Function()>(
  (ref) => () async {
    final shot = await ImagePicker().pickImage(
      source: ImageSource.camera,
      maxWidth: 1600,
      maxHeight: 1600,
      imageQuality: 70,
    );
    return shot == null ? null : _captured(shot.path);
  },
);

CapturedPhoto _captured(String path) =>
    CapturedPhoto(path, path.toLowerCase().endsWith('.png') ? 'image/png' : 'image/jpeg');

/// A shot taken while Android had killed the app. Null when there is none.
final lostPhotoProvider = Provider<Future<CapturedPhoto?> Function()>(
  (ref) => () async {
    final file = await recoverLostCameraPhoto();
    return file == null ? null : _captured(file.path);
  },
);

class FieldWorkState {
  const FieldWorkState({
    this.orders = const [],
    this.templates = const [],
    this.records = const [],
    this.attachments = const [],
    this.zones = const [],
    this.blocks = const [],
    this.openLoads = const [],
    this.mills = const [],
    this.lines = const [],
    this.pens = const [],
    this.groups = const [],
    this.animals = const [],
    this.digesters = const [],
    this.manureLots = const [],
    this.waterUnits = const [],
    this.aquaCohorts = const [],
    this.equipment = const [],
    this.backupPowerOverview,
    this.stock = const [],
    this.feedItems = const [],
    this.sprayItems = const [],
    this.stockOrders = const [],
    this.bins = const [],
    this.countSheet = const [],
    this.mapFeatures,
    this.vaccinationDue,
    this.trips = const [],
    this.fire,
    this.firePoints,
    this.activeFarmTimezone,
    this.activePatrol,
    this.waterAdvice = const [],
    this.herdFed = const [],
    this.careCases = const [],
    this.careCues = const [],
    this.careCuesAt,
    this.recentSprayHours,
    this.sprayInfo = SprayInfo.shown,
    this.pendingPlans,
    this.feedShortfalls,
    this.handovers,
    this.contractorJobs = const [],
    this.sent = const [],
  });

  /// Per zone: last downloaded moisture and irrigation advice (see [waterAdviceDoc]).
  final List<Map<String, Object?>> waterAdvice;

  /// Herds the server showed a feeding for on the day in `date`.
  final List<Map<String, Object?>> herdFed;

  /// Cached briefing sources: null means never downloaded (prints Unavailable).
  final List<Map<String, Object?>>? pendingPlans;
  final List<Map<String, Object?>>? feedShortfalls;
  final List<Map<String, Object?>>? handovers;

  /// Active/recovering sick animal care plans cached for offline Home & Passport access.
  final List<Map<String, Object?>> careCases;

  /// Care reminders of the next two weeks; see [activeCues] for those that apply now.
  final List<CareCue> careCues;

  /// When the server computed [careCues].
  final DateTime? careCuesAt;

  /// How long a spray with no recorded re-entry time counts as recent; null when not set.
  final int? recentSprayHours;

  /// Whether the server's spray cues can be trusted for this person.
  final SprayInfo sprayInfo;

  /// This person's mutations the server accepted in the last two days.
  final List<SyncRecord> sent;

  /// Cached GeoJSON FeatureCollection of the farm; null until first download.
  final Map<String, Object?>? mapFeatures;

  final List<Map<String, Object?>> equipment;
  final Map<String, Object?>? backupPowerOverview;

  /// Warehouse balance per item, as last downloaded.
  final List<Map<String, Object?>> stock;

  /// Stock items with category `feed`, as last downloaded.
  final List<Map<String, Object?>> feedItems;
  final List<Map<String, Object?>> sprayItems;

  /// Purchase orders still expecting goods, and the bins they can go to.
  final List<Map<String, Object?>> stockOrders;
  final List<Map<String, Object?>> bins;
  final List<Map<String, Object?>> countSheet;

  final List<Map<String, Object?>> zones;
  final List<Map<String, Object?>> blocks;
  final List<Map<String, Object?>> openLoads;
  final List<Map<String, Object?>> mills;
  final List<Map<String, Object?>> lines;
  final List<Map<String, Object?>> pens;
  final List<Map<String, Object?>> groups;
  final List<Map<String, Object?>> animals;
  final List<Map<String, Object?>> digesters;
  final List<Map<String, Object?>> manureLots;
  final List<Map<String, Object?>> waterUnits;
  final List<Map<String, Object?>> aquaCohorts;

  /// Tagged animals of a herd still on the farm, leaving out those named in a report not yet sent.
  List<Map<String, Object?>> taggedAnimals(String? groupId) {
    final reported = {
      for (final r in records)
        if (r.syncStatus != 'conflict')
          (r.payload['body'] as Map?)?['animalId'],
    };
    return [
      for (final a in animals)
        if (a['groupId'] == groupId &&
            a['status'] == 'active' &&
            !reported.contains(a['id']))
          a,
    ];
  }

  /// Under quarantine or withdrawal, including a treatment still waiting to sync.
  /// A warning only: the server decides from the time the event happened.
  bool isHeld(String? groupId) {
    if (groupId == null) return false;
    final now = DateTime.now();
    final server = groups.any(
      (g) =>
          g['id'] == groupId &&
          (g['quarantined'] == true ||
              (DateTime.tryParse(
                    g['withdrawalUntil'] as String? ?? '',
                  )?.isAfter(now) ??
                  false)),
    );
    return server ||
        records.any((r) {
          final body = r.payload['body'] as Map?;
          return r.syncStatus != 'conflict' &&
              r.payload['group'] == groupId &&
              ((body?['withdrawalDays'] as num?) ?? 0) > 0;
        });
  }

  final List<WorkOrder> orders;
  final List<ReportTemplate> templates;

  /// Mutations not yet accepted by the server, all farms.
  final List<SyncRecord> records;
  final List<PendingAttachment> attachments;

  /// Last downloaded vaccination due list, with the time it was fetched in `syncedAt`.
  final Map<String, Object?>? vaccinationDue;
  final List<Map<String, Object?>> trips;
  final List<Map<String, Object?>> contractorJobs;

  /// Last synced fire watch summary.
  final FireSummary? fire;

  /// Last synced fixed patrol points and today's visit status.
  final FirePointsCache? firePoints;

  /// Timezone of the active farm for midnight rollover of patrol points.
  final String? activeFarmTimezone;

  /// The patrol being walked: id, startedAt, stops. Kept on the phone until finished.
  final Map<String, Object?>? activePatrol;

  /// Patrol point visits merged with stops still queued on the phone.
  List<PatrolPointVisit> patrolPointVisits({DateTime? now, GpsFix? gps}) {
    final cache = firePoints;
    if (cache == null) return const [];
    final pendingStops = [
      for (final r in records)
        if (r.recordType == 'fire_stop' && r.syncStatus != 'conflict' && r.payload['body'] is Map)
          Map<String, Object?>.from(r.payload['body']! as Map),
    ];
    return mergePointVisits(
      cache: cache,
      pendingStopBodies: pendingStops,
      now: now ?? DateTime.now(),
      timezone: activeFarmTimezone ?? 'UTC',
      gpsLat: gps?.latitude,
      gpsLon: gps?.longitude,
    );
  }

  WorkOrder? order(String id) => orders.where((o) => o.id == id).firstOrNull;

  int photosFor(String subjectId) =>
      attachments.where((a) => a.subjectId == subjectId).length;
}

/// Field work for the active farm. Every write is queued locally first, then synced.
class FieldWorkController extends StateNotifier<FieldWorkState> {
  FieldWorkController(this._ref) : super(const FieldWorkState());

  final Ref _ref;
  bool _syncing = false;
  bool _syncAgain = false;
  static const _uuid = Uuid();

  SessionController get _session =>
      _ref.read(sessionControllerProvider.notifier);
  SessionState get _sessionState => _ref.read(sessionControllerProvider);
  Future<LocalDatabase> get _db => _ref.read(localDatabaseProvider.future);
  String get _patrolKind => 'fire_patrol:${_sessionState.userId}';

  /// Cached data plus queued actions.
  Future<void> load() async {
    final farm = _sessionState.activeFarm;
    if (farm == null) return;
    final db = await _db;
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
    final countSheet = await db.readDocs(farm.id, 'count_sheet');
    final vaccinationDue = await db.readDocs(farm.id, 'vaccination_due');
    final trips = await db.readDocs(farm.id, 'trip');
    final contractorJobs = await db.readDocs(farm.id, 'contractor_job');
    final fire = await db.readDocs(farm.id, 'fire_summary');
    final firePoints = await db.readDocs(farm.id, 'fire_points');
    final patrol = await db.readDocs(farm.id, _patrolKind);
    final waterAdvice = await db.readDocs(farm.id, 'water_advice');
    final herdFed = await db.readDocs(farm.id, 'herd_fed');
    final careCases = await db.readDocs(farm.id, 'care_case');
    final care = await readCareCues(db, farm.id);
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
      careCues: withLocalSprayCues(
        care.cues,
        localSprayCues(
          [for (final r in [...records, ...treated]) if (r.farmId == farm.id) r],
          recentSprayHours: care.recentSprayHours,
          zones: zones,
        ),
      ),
      careCuesAt: care.asOf,
      recentSprayHours: care.recentSprayHours,
      sprayInfo: care.spray,
      pendingPlans: pendingPlans,
      feedShortfalls: feedShortfalls,
      handovers: handovers,
      sent: sent,
    );
  }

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
        await _syncOnce(forceImmediate: forceImmediate);
      } while (_syncAgain);
    } finally {
      _syncing = false;
    }
  }

  Future<void> _syncOnce({bool forceImmediate = false}) async {
    final farm = _sessionState.activeFarm;
    final userId = _sessionState.userId;
    if (farm == null || userId == null) return;
    final session = _session;
    final db = await _db;
    bool current() => mounted && session.isSyncCurrent(userId);
    if (!await session.ensureFreshToken() || !current()) {
      await session.refreshCounts();
      if (mounted) await load();
      return;
    }
    final api = session.syncClient(userId);
    final farms = _sessionState.farms;

    Future<void> send() async {
      final queued = await db.unsyncedRecords(userId: userId);
      await SyncEngine(
        db: db,
        tokenRefresher: _Ready(),
        transport: api,
        userId: userId,
        stillCurrent: current,
      ).flushQueue(forceImmediate: forceImmediate);
      await keepSent(db, queued);
      await AttachmentUploader(db: db, transport: api, userId: userId, stillCurrent: current).flush();
    }

    final steps = <SyncStep>[
      SyncStep('send', send),
      for (final f in farms)
        SyncStep('alerts:${f.id}', () async {
          final alerts = await api.openAlerts(f.id);
          if (current()) {
            await db.replaceAlerts(f.id, [for (final a in alerts) a.toJson()], DateTime.now());
          }
        }),
      SyncStep('field_ops', () async {
        if (farm.isModuleEnabled('field_ops')) {
          await db.cacheDocs(
            farm.id,
            'work_order',
            await api.workOrders(farm.id),
          );
          await db.cacheDocs(
            farm.id,
            'report_template',
            await api.reportTemplates(farm.id),
          );
          if (farm.hasScope('field_ops')) {
            try {
              await db.cacheDocs(
                farm.id,
                'contractor_job',
                await api.listContractorJobs(farm.id),
              );
            } catch (_) {
              // an older server has no contractor-jobs endpoint yet
            }
          }
        }
      }),
      SyncStep('crop', () async {
        if (farm.hasScope('crop') &&
            (farm.isModuleEnabled('crop_plantation') ||
                farm.isModuleEnabled('horticulture_hydroponics'))) {
          await db.cacheDocs(
            farm.id,
            'irrigation_line',
            await api.irrigationLines(farm.id),
          );
          // zones carry the pre-harvest hold date, which a just-sent treatment changes
          await db.cacheZones(farm.id, await api.zones(farm.id), DateTime.now());
        }
      }),
      SyncStep('phone_cache', () async {
        final water = farm.hasScope('crop') &&
            farm.hasScope('water') &&
            (farm.isModuleEnabled('crop_plantation') ||
                farm.isModuleEnabled('horticulture_hydroponics'));
        final livestock = farm.hasScope('livestock') && farm.isModuleEnabled('livestock');
        if (water || livestock) {
          await pullPhoneCache(api: api, db: db, farmId: farm.id, syncedAt: _now());
        }
      }),
      // every module's reminders, already limited by the server to this person's scope
      SyncStep('care_cues', () => pullCareCues(api: api, db: db, farmId: farm.id)),
      SyncStep('palm', () async {
        if (farm.hasScope('crop') && farm.isModuleEnabled('crop_plantation')) {
          await db.cacheDocs(
            farm.id,
            'palm_block',
            await api.palmBlocks(farm.id),
          );
          try {
            await db.cacheDocs(
              farm.id,
              'open_load',
              await api.truckLoads(farm.id, open: true),
            );
            await db.cacheDocs(
              farm.id,
              'mill',
              await api.mills(farm.id),
            );
          } catch (_) {
            // an older server has no harvest reconciliation endpoints yet
          }
        }
      }),
      SyncStep('livestock', () async {
        if (farm.hasScope('livestock') && farm.isModuleEnabled('livestock')) {
          await db.cacheDocs(farm.id, 'pen', await api.pens(farm.id));
          await db.cacheDocs(
            farm.id,
            'animal_group',
            await api.animalGroups(farm.id),
          );
          await db.cacheDocs(farm.id, 'animal', await api.animals(farm.id));
          try {
            await db.cacheDocs(
              farm.id,
              'care_case',
              await api.fetchCareCases(farm.id),
            );
          } catch (_) {
            // an older server has no care-cases endpoint: keep cached list
          }
          try {
            final dueList = await api.vaccinationDue(farm.id);
            num? requiredDoses;
            num? shortfallDoses;
            try {
              final forecast = await api.vaccinationDemandForecast(farm.id);
              // Missing stock links stay null, never 0.
              for (final item in (forecast['items'] as List? ?? const [])) {
                if (item is! Map) continue;
                requiredDoses =
                    (requiredDoses ?? 0) + ((item['requiredDoses'] as num?) ?? 0);
                if (item['shortfallDoses'] case final num short) {
                  shortfallDoses = (shortfallDoses ?? 0) + short;
                }
              }
            } catch (_) {
              // an older server has no forecast: the due list still caches
            }
            await db.cacheDocs(farm.id, 'vaccination_due', [
              {
                ...dueList,
                'requiredDoses': requiredDoses,
                'shortfallDoses': shortfallDoses,
                'id': 'due',
                'syncedAt': _now(),
              },
            ]);
          } catch (_) {
            // an older server has no due list: that must not fail the sync
          }
          try {
            await db.cacheDocs(farm.id, 'digester', await api.digesters(farm.id));
            final lots = await api.manureLots(farm.id, available: true);
            final syncedAt = _now();
            await db.cacheDocs(farm.id, 'manure_lot', [
              for (final l in lots) {...l, 'syncedAt': syncedAt},
            ]);
          } catch (_) {
            // an older server has no manure/biogas endpoints yet
          }
        }
      }),
      SyncStep('equipment', () async {
        if (farm.hasScope('equipment') && farm.isModuleEnabled('field_ops')) {
          await db.cacheDocs(
            farm.id,
            'equipment',
            await api.equipment(farm.id),
          );
          try {
            final overview = await api.backupPowerOverview(farm.id);
            await db.cacheDocs(
              farm.id,
              'backup_power_overview',
              [{...overview, 'id': 'overview'}],
            );
          } catch (_) {
            // an older server has no backup-power endpoint yet
          }
        }
      }),
      SyncStep('aquaculture', () async {
        if (farm.isModuleEnabled('aquaculture') &&
            farm.hasScope('aquaculture')) {
          try {
            await db.cacheDocs(
              farm.id,
              'water_unit',
              await api.waterUnits(farm.id),
            );
            await db.cacheDocs(
              farm.id,
              'aqua_cohort',
              await api.aquaCohorts(farm.id),
            );
          } catch (_) {
            // an older server has no aquaculture routes: must not fail the sync
          }
        }
      }),
      SyncStep('inventory', () async {
        if (farm.isModuleEnabled('inventory')) {
          await db.cacheDocs(farm.id, 'stock', await api.stock(farm.id));
          try {
            final items = await api.invItems(farm.id);
            await db.cacheDocs(
              farm.id,
              'feed_item',
              items.where((i) => i['category'] == 'feed').toList(),
            );
            await db.cacheDocs(
              farm.id,
              'spray_item',
              items
                  .where((i) =>
                      i['cropProtectionProductId'] != null ||
                      i['category'] == 'crop_protection')
                  .toList(),
            );
          } catch (_) {
            // older server or failure: feeding form falls back to typed name
          }
          try {
            await db.cacheDocs(farm.id, 'stock_order', await api.stockOrders(farm.id));
            await db.cacheDocs(farm.id, 'inv_bin', await api.invBins(farm.id));
          } catch (_) {
            // older server: receiving stays hidden
          }
          try {
            await db.cacheDocs(farm.id, 'count_sheet', await api.countSheet(farm.id));
          } catch (_) {
            // older server: counting stays hidden
          }
        }
      }),
      SyncStep('briefing', () async {
        final existing = await db.readDocs(farm.id, 'briefing_cache');
        final markers = <String, Map<String, Object?>>{
          for (final d in existing)
            if (d['id'] is String) d['id'] as String: Map<String, Object?>.from(d),
        };
        final crop = farm.isModuleEnabled('crop_plantation') || farm.isModuleEnabled('horticulture_hydroponics');
        if (crop && farm.hasScope('water')) {
          try {
            final plans = await api.irrigationPlans(farm.id, upcoming: false);
            await db.cacheDocs(
              farm.id,
              'briefing_plan',
              plans
                  .where((p) => p['status'] == 'suggested' || p['status'] == 'pending_approval')
                  .toList(),
            );
            markers['plans'] = {'id': 'plans', 'ok': true};
          } catch (_) {
            // keep prior marker or Unavailable on failure
          }
        } else {
          markers.remove('plans');
        }
        final needLivestock = farm.isModuleEnabled('livestock');
        final needAqua = farm.isModuleEnabled('aquaculture');
        if (needLivestock || needAqua) {
          final allowed = farm.isSupervisorOrAbove &&
              (!needLivestock || farm.hasScope('livestock')) &&
              (!needAqua || farm.hasScope('aquaculture'));
          if (!allowed) {
            markers.remove('feed_shortfalls');
          } else {
            try {
              final shortfalls = <Map<String, Object?>>[];
              if (needLivestock) {
                final res = await api.livestockUnsettledFeedings(farm.id);
                final list = (res['feedings'] as List?) ?? const [];
                for (var i = 0; i < list.length; i++) {
                  final item = list[i];
                  if (item is Map) {
                    shortfalls.add({
                      'id': 'lvs:${item['eventId'] ?? i}',
                      'name': item['groupName'],
                      'code': item['groupCode'],
                      'requestedKg': item['requestedKg'],
                      'issuedKg': item['issuedKg'],
                    });
                  }
                }
              }
              if (needAqua) {
                final res = await api.aquaUnsettledFeedings(farm.id);
                final list = (res['feedings'] as List?) ?? const [];
                for (var i = 0; i < list.length; i++) {
                  final item = list[i];
                  if (item is Map) {
                    shortfalls.add({
                      'id': 'aqua:${item['eventId'] ?? i}',
                      'name': item['cohortCode'],
                      'code': item['cohortCode'],
                      'requestedKg': item['requestedKg'],
                      'issuedKg': item['issuedKg'],
                    });
                  }
                }
              }
              await db.cacheDocs(farm.id, 'briefing_feed_shortfall', shortfalls);
              markers['feed_shortfalls'] = {'id': 'feed_shortfalls', 'ok': true};
            } catch (_) {
              // never cache a partial shortfall list when any enabled domain fails
            }
          }
        } else {
          markers.remove('feed_shortfalls');
        }
        try {
          final list = await api.shiftHandovers(farm.id, limit: 1);
          await db.cacheDocs(
            farm.id,
            'briefing_handover',
            list.take(1).toList(),
          );
          markers['handovers'] = {'id': 'handovers', 'ok': true};
        } catch (_) {
          // keep prior marker or Unavailable on failure
        }
        await db.cacheDocs(farm.id, 'briefing_cache', markers.values.toList());
      }),
      SyncStep('map', () async {
        await db.cacheDocs(farm.id, 'map', [
          {...await api.mapFeatures(farm.id), 'id': 'features'},
        ]);
      }),
      SyncStep('fire', () async {
        if (farm.isModuleEnabled('field_ops')) {
          try {
            await db.cacheDocs(farm.id, 'fire_summary', [
              {...await api.fireSummary(farm.id), 'id': 'summary'},
            ]);
          } catch (_) {
            // fire watch is extra: an older server or a failure must not fail the sync
          }
          try {
            final visits = await api.firePointVisits(farm.id);
            await db.cacheDocs(farm.id, 'fire_points', [
              {
                'id': 'points',
                'date': farmLocalDate(DateTime.now(), farm.timezone),
                'visits': visits,
              },
            ]);
          } catch (_) {
            // older server without patrol points
          }
        }
      }),
    ];

    try {
      final report = await runSteps(steps, stillCurrent: current);
      if (!current()) return;
      final reached = report.stop == null;
      if (reached) await session.recordServerContact();
      if (report.complete) {
        final now = DateTime.now().toUtc().toIso8601String();
        await db.setSetting('synced:${farm.id}', now);
      }
      // One refused download is not "offline": only a missing reply is.
      if (report.stop == SyncStop.serverUnreachable) session.setOnline(false);
      session.recordSyncResult(success: reached);
      if (reached) {
        await session.refreshWeather(farm.id);
        await session.refreshUnconfirmedModules(farm.id);
      }
    } finally {
      session.releaseSyncClient(api);
      api.close();
    }
    if (!current()) return;
    await session.reloadFarmData();
    await load();
  }

  Future<void> _enqueue(
    String type,
    String group,
    String path,
    Map<String, Object?> body, {
    Map<String, Object?> extra = const {},
    String? recordId,
  }) async {
    final farm = _sessionState.activeFarm!;
    final now = DateTime.now().toUtc();
    final id = recordId ?? _uuid.v4();
    await (await _db).enqueue(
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
    await _session.refreshCounts();
    await load();
  }

  String _now() => DateTime.now().toUtc().toIso8601String();

  Future<void> start(String orderId) => _enqueue(
    'work_order_start',
    orderId,
    '/work-orders/$orderId/begin',
    {'at': _now()},
  );

  Future<void> setItem(String orderId, String itemId, bool done) => _enqueue(
    'work_order_checklist',
    orderId,
    '/work-orders/$orderId/checklist/$itemId',
    {'done': done, 'at': _now()},
    extra: {'itemId': itemId},
  );

  Future<void> complete(String orderId, String? note) => _enqueue(
    'work_order_complete',
    orderId,
    '/work-orders/$orderId/complete',
    {
      'at': _now(),
      if (note != null && note.trim().isNotEmpty) 'note': note.trim(),
    },
  );

  Future<void> queueAquaReading(
    String waterUnitId,
    Map<String, Object?> body,
  ) => _enqueue(
    'aqua_reading',
    waterUnitId,
    '/aquaculture/water-units/$waterUnitId/water-quality',
    body,
    extra: {'holdOnRefusal': false},
  );

  Future<void> queueAquaPrepLog(
    String waterUnitId,
    Map<String, Object?> body,
  ) => _enqueue(
    'aqua_prep_log',
    waterUnitId,
    '/aquaculture/water-units/$waterUnitId/prep-logs',
    body,
    extra: {'holdOnRefusal': false},
  );

  Future<void> queueAquaHealthVisit(
    String waterUnitId,
    Map<String, Object?> body,
  ) => _enqueue(
    'aqua_health_visit',
    waterUnitId,
    '/aquaculture/water-units/$waterUnitId/health-visits',
    body,
    extra: {'holdOnRefusal': false},
  );

  Future<void> queueAquaEvent(
    String cohortId,
    Map<String, Object?> body, {
    required bool holdOnRefusal,
  }) => _enqueue(
    'aqua_event',
    cohortId,
    '/aquaculture/cohorts/$cohortId/events',
    body,
    extra: {'holdOnRefusal': holdOnRefusal},
  );

  Future<String?> submitOp(OpsAction action, Map<String, Object?> values) async {
    final id = _uuid.v4();
    final r = buildRequest(action, values, id: id, now: DateTime.now());
    await _enqueue(
      r.recordType,
      r.group,
      r.path,
      r.body,
      extra: {'holdOnRefusal': r.holdOnRefusal},
      recordId: id,
    );
    return deterministicLotCode(action, r.body);
  }

  Future<void> setEquipmentServiceInterval(
    String equipmentId, {
    num? intervalHours,
    int? intervalDays,
  }) async {
    final farm = _sessionState.activeFarm!;
    final db = await _db;
    final units = await db.readDocs(farm.id, 'equipment');
    final unit = units.where((e) => e['id'] == equipmentId).firstOrNull;
    if (unit == null) throw StateError('equipment is not cached');
    await _enqueue(
      'equipment_service_interval',
      equipmentId,
      '/equipment/$equipmentId/service-interval',
      {
        'intervalHours': intervalHours,
        'intervalDays': intervalDays,
        'observedAt': _now(),
      },
      extra: {'holdOnRefusal': false},
    );
    await db.cacheDocs(farm.id, 'equipment', [
      for (final e in units)
        if (e['id'] == equipmentId)
          {
            ...e,
            'serviceIntervalHours': intervalHours,
            'serviceIntervalDays': intervalDays,
            'serviceBaselineAt': DateTime.now().toUtc().toIso8601String(),
            'serviceBaselineHours': e['engineHours'],
          }
        else
          e,
    ]);
    await load();
    unawaited(sync());
  }

  /// Queues an append-only backup-power load-transfer drill offline.
  Future<void> queueBackupPowerDrill(Map<String, Object?> body) async {
    final id = (body['id'] as String?) ?? _uuid.v4();
    final generatorId = body['generatorEquipmentId']! as String;
    await _enqueue(
      backupPowerDrillType,
      'backup_power:$generatorId',
      '/backup-power/drills',
      {...body, 'id': id},
      recordId: id,
      extra: {'holdOnRefusal': false},
    );
    await load();
    unawaited(sync());
  }

  /// Queues a truck load; holds its ticket if refused.
  Future<void> submitTruckLoad(Map<String, Object?> body) async {
    final id = body['id']! as String;
    await _enqueue(
      'truck_load',
      'load:$id',
      '/truck-loads',
      body,
      recordId: id,
      extra: {'holdOnRefusal': true},
    );
  }

  /// Queues a mill ticket (and optional photo held until the ticket syncs).
  Future<void> submitMillTicket(Map<String, Object?> body, CapturedPhoto? photo) async {
    final id = body['id']! as String;
    final loadId = body['loadId']! as String;
    await _enqueue(
      'mill_ticket',
      'load:$loadId',
      '/mill-tickets',
      body,
      recordId: id,
    );
    if (photo != null) {
      await queuePhoto('mill_ticket', id, photo);
    }
    await load();
  }

  /// Queues a contractor (borongan) progress log and optional photos held until the entry syncs.
  Future<void> submitContractorProgress(
    String jobId,
    Map<String, Object?> body,
    List<CapturedPhoto> photos,
  ) async {
    final id = body['id']! as String;
    await _enqueue(
      'contractor_progress',
      'contractor_job:$jobId',
      '/crews/contractor-jobs/$jobId/progress',
      body,
      recordId: id,
    );
    for (final photo in photos) {
      await queuePhoto('contractor_progress', id, photo);
    }
    await load();
  }

  /// Queues a delivery; its photos wait until the server has the record.
  Future<void> submitGoodsReceipt(
    Map<String, Object?> body,
    List<CapturedPhoto> photos,
  ) async {
    final id = body['id']! as String;
    await _enqueue(
      goodsReceiptType,
      'receipt:$id',
      '/procurement/receipts',
      body,
      recordId: id,
    );
    for (final photo in photos.take(5)) {
      await queuePhoto(goodsReceiptType, id, photo);
    }
    await load();
  }

  /// Queues a count. Stock changes only when a supervisor posts it.
  Future<void> submitStockCount(Map<String, Object?> body) => _enqueue(
    stockCountType,
    'count:${body['id']}',
    '/inventory/counts',
    body,
    recordId: body['id']! as String,
  );

  /// Queues a stock usage. The local balance is never changed; the server ledger decides.
  Future<void> consume({
    required String itemId,
    required num quantity,
    required String referenceType,
    required String referenceId,
  }) => _enqueue(
    consumptionType,
    'stock:$itemId',
    '/inventory/issues',
    {
      'itemId': itemId,
      'quantity': quantity,
      'referenceType': referenceType,
      'referenceId': referenceId,
    },
    extra: {'holdOnRefusal': false},
  );

  /// Queues a new work order created by a supervisor+.
  Future<void> createWorkOrder(Map<String, Object?> body) => _enqueue(
    workOrderCreateType,
    'work_order:new',
    '/work-orders',
    body,
    extra: {'holdOnRefusal': false},
  );

  /// Queues an opt-in Field Drill badge sharing toggle for the active farm.
  Future<void> queueDrillSharing(bool enabled) => _enqueue(
    fieldDrillSharingType,
    'field_drills',
    '/field-drills/sharing',
    {'enabled': enabled},
    extra: {'holdOnRefusal': false},
  );

  /// Queues earned Field Drill badges for upload (only stored if sharing is on).
  Future<void> queueDrillBadges(List<Map<String, Object?>> badges) => _enqueue(
    fieldDrillBadgesType,
    'field_drills',
    '/field-drills/badges',
    {'badges': badges},
    extra: {'holdOnRefusal': false},
  );

  /// Queues a laboratory soil test record (blank numeric values stay null).
  Future<void> submitSoilTest(String zoneId, Map<String, Object?> body) =>
      _enqueue(
        soilTestType,
        zoneId,
        '/soil-tests',
        body,
        extra: {'holdOnRefusal': false},
      );

  /// Queues a versioned effective-dated irrigation line attribute record (manager+).
  Future<void> submitLineAttribute(
    String lineId,
    Map<String, Object?> body,
  ) => _enqueue(
    lineAttributeType,
    'line:$lineId',
    '/irrigation-line-attributes',
    body,
    extra: {'holdOnRefusal': false},
  );

  /// Queues a versioned power supply max kW limit record (manager+).
  Future<void> submitPowerLimit(
    String supplyId,
    Map<String, Object?> body,
  ) => _enqueue(
    powerLimitType,
    'power_supply:$supplyId',
    '/power-supplies/$supplyId/limits',
    body,
    extra: {'holdOnRefusal': false},
  );

  /// Queues a versioned pump rated power load record (manager+).
  Future<void> submitPowerLoad(
    String supplyId,
    Map<String, Object?> body,
  ) => _enqueue(
    powerLoadType,
    'power_supply:$supplyId',
    '/power-supplies/$supplyId/loads',
    body,
    extra: {'holdOnRefusal': false},
  );

  /// Queues a material / stock reservation request (supervisor+).
  Future<void> requestReservation({
    required String itemId,
    required num quantity,
    required String referenceType,
    required String referenceId,
    String? neededBy,
  }) => _enqueue(
    reservationType,
    'stock:$itemId',
    '/inventory/reservations',
    {
      'itemId': itemId,
      'quantity': quantity,
      'referenceType': referenceType,
      'referenceId': referenceId,
      if (neededBy != null && neededBy.isNotEmpty) 'neededBy': neededBy,
    },
    extra: {'holdOnRefusal': false},
  );

  /// Queues a circular internal transfer record (supervisor+).
  Future<void> submitInternalTransfer(Map<String, Object?> body) => _enqueue(
    internalTransferType,
    'transfer:${body['originDomain']}',
    '/transfers',
    body,
    extra: {'holdOnRefusal': false},
  );

  bool _startingPatrol = false;

  /// A second tap while the first is still saving must not open a second patrol.
  Future<void> startPatrol() async {
    if (_startingPatrol) return;
    _startingPatrol = true;
    try {
      await _startPatrol();
    } finally {
      _startingPatrol = false;
    }
  }

  Future<void> _startPatrol() async {
    final farm = _sessionState.activeFarm!;
    final db = await _db;
    if ((await db.readDocs(farm.id, _patrolKind)).isNotEmpty) return;
    final id = _uuid.v4();
    final at = _now();
    await _enqueue('fire_patrol', id, '/fire/patrols', {
      'id': id,
      'startedAt': at,
    }, recordId: id);
    await db.cacheDocs(farm.id, _patrolKind, [
      {'id': id, 'startedAt': at, 'stops': <Object?>[]},
    ]);
    await load();
    unawaited(sync());
  }

  Future<void> addPatrolStop({
    required Map<String, bool> answers,
    String note = '',
    GpsFix? gps,
    List<CapturedPhoto> photos = const [],
    String? pointId,
    DateTime? at,
  }) async {
    final farm = _sessionState.activeFarm!;
    final db = await _db;
    final patrol = (await db.readDocs(farm.id, _patrolKind)).firstOrNull;
    if (patrol == null) return;
    final patrolId = patrol['id']! as String;
    final id = _uuid.v4();
    await _enqueue(
      'fire_stop',
      patrolId,
      '/fire/patrols/$patrolId/stops',
      {
        'id': id,
        'at': at?.toUtc().toIso8601String() ?? _now(),
        if (gps != null) ...{
          'lat': gps.latitude,
          'lon': gps.longitude,
          'accuracyM': gps.accuracyM,
        },
        'answers': answers,
        if (note.trim().isNotEmpty) 'note': note.trim(),
        'photoCount': photos.take(3).length,
        'pointId': ?pointId,
      },
      extra: {'holdOnRefusal': false},
      recordId: id,
    );
    // after the stop record, so the uploader always knows the photo still waits for it
    for (final photo in photos.take(3)) {
      await queuePhoto('fire_stop', id, photo);
    }
    await db.cacheDocs(farm.id, _patrolKind, [
      {
        ...patrol,
        'stops': [...patrol['stops'] as List<Object?>, id],
      },
    ]);
    await load();
    unawaited(sync());
  }

  Future<void> finishPatrol() async {
    final farm = _sessionState.activeFarm!;
    final db = await _db;
    final patrol = (await db.readDocs(farm.id, _patrolKind)).firstOrNull;
    if (patrol == null) return;
    final patrolId = patrol['id']! as String;
    await _enqueue('fire_finish', patrolId, '/fire/patrols/$patrolId/finish', {
      'at': _now(),
    });
    await db.cacheDocs(farm.id, _patrolKind, const []);
    await load();
    unawaited(sync());
  }

  /// Returns the report id, so photos can be attached to it.
  Future<String> submitReport({
    required String templateId,
    required Map<String, Object?> answers,
    String? workOrderId,
    GpsFix? gps,
    List<CapturedPhoto> photos = const [],
  }) async {
    final id = _uuid.v4();
    await _enqueue('field_report', id, '/field-reports', {
      'id': id,
      'templateId': templateId,
      'answers': answers,
      'workOrderId': ?workOrderId,
      if (gps != null) ...{
        'latitude': gps.latitude,
        'longitude': gps.longitude,
        'accuracyM': gps.accuracyM,
      },
      'observedAt': _now(),
    });
    // after the report, so the uploader always knows the photo still waits for it
    for (final photo in photos) {
      await queuePhoto('field_report', id, photo);
    }
    return id;
  }

  /// Copies the photo out of the camera cache (the OS may purge it) and queues it.
  Future<void> queuePhoto(
    String subjectType,
    String subjectId,
    CapturedPhoto photo,
  ) async {
    final farm = _sessionState.activeFarm!;
    final id = _uuid.v4();
    final dir = Directory(p.join(await getDatabasesPath(), 'photos'));
    await dir.create(recursive: true);
    final copy = await File(photo.path).copy(p.join(dir.path, id));
    final bytes = await copy.readAsBytes();
    await (await _db).enqueueAttachment(
      PendingAttachment(
        id: id,
        farmId: farm.id,
        subjectType: subjectType,
        subjectId: subjectId,
        filePath: copy.path,
        mimeType: photo.mimeType,
        byteSize: bytes.length,
        sha256: sha256.convert(bytes).toString(),
        createdAt: DateTime.now().toUtc(),
      ),
    );
    await _session.refreshCounts();
    await load();
  }

  Future<void> discardRecord(String localId) async {
    await (await _db).discardRecord(localId);
    await _session.refreshCounts();
    await load();
  }

  Future<void> discardAttachment(PendingAttachment a) async {
    await (await _db).discardAttachment(a.id);
    final file = File(a.filePath);
    if (file.existsSync()) await file.delete();
    await _session.refreshCounts();
    await load();
  }
}

/// Writes accepted actions into the cached orders, so they stay visible even when
/// the refresh after sending fails on a weak connection.
Future<void> keepSent(LocalDatabase db, List<SyncRecord> queued) async {
  final waiting = {for (final r in await db.unsyncedRecords()) r.localId};
  final sent = queued.where((r) => !waiting.contains(r.localId)).toList();
  for (final farmId in {for (final r in sent) r.farmId}) {
    final orders = (await db.readDocs(
      farmId,
      'work_order',
    )).map(WorkOrder.fromJson).toList();
    final updated = applyPending(
      orders,
      sent.where((r) => r.farmId == farmId).toList(),
    );
    await db.cacheDocs(farmId, 'work_order', [
      for (final o in updated) o.toJson(),
    ]);
  }
}

/// The token was already refreshed by the caller.
class _Ready implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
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
