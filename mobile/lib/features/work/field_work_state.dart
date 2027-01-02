import '../../core/db/local_database.dart';
import '../../core/network/fire_models.dart';
import '../care/care_cue.dart';
import '../livestock/parasite_control_cue.dart';
import 'field_capture.dart';
import 'work_models.dart';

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
    this.deliveryNotes = const [],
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
    this.parasiteCues = const [],
    this.careCuesAt,
    this.careCuesFetchedAt,
    this.recentSprayHours,
    this.sprayInfo = SprayInfo.shown,
    this.pendingPlans,
    this.feedShortfalls,
    this.handovers,
    this.contractorJobs = const [],
    this.sent = const [],
    this.lossRules = const [],
  });

  /// Per zone: last downloaded moisture and irrigation advice (see [waterAdviceDoc]).
  final List<Map<String, Object?>> waterAdvice;

  /// Herds the server showed a feeding for on the day in `date`.
  final List<Map<String, Object?>> herdFed;

  /// Cached briefing sources: null means never downloaded (prints Unavailable).
  final List<Map<String, Object?>>? pendingPlans;
  final List<Map<String, Object?>>? feedShortfalls;
  final List<Map<String, Object?>>? handovers;

  /// Loss rules of the farm, as last downloaded.
  final List<Map<String, Object?>> lossRules;

  bool lossRuleOn(String lossType) =>
      lossRules.any((r) => r['lossType'] == lossType && r['enabled'] == true);

  /// Active/recovering sick animal care plans cached for offline Home & Passport access.
  final List<Map<String, Object?>> careCases;

  /// Care reminders of the next two weeks; see [activeCues] for those that apply now.
  final List<CareCue> careCues;

  /// Due parasite control cues, as last downloaded.
  final List<ParasiteCueRow> parasiteCues;

  /// When the server computed [careCues].
  final DateTime? careCuesAt;

  /// Local device time when [careCues] were fetched from the server.
  final DateTime? careCuesFetchedAt;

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

  /// Delivery notes still waiting for the buyer's receipt.
  final List<Map<String, Object?>> deliveryNotes;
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
