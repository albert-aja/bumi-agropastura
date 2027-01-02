import 'dart:async';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter/foundation.dart' show protected;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite/sqflite.dart';
import 'package:uuid/uuid.dart';

import '../../core/db/local_database.dart';
import '../../core/sync/sync_engine.dart';
import '../ops/handover_screen.dart' show handoverUploads;
import '../farm_context/farm_context_provider.dart';
import '../ops/ops_forms.dart';
import 'field_capture.dart';
import '../livestock/parasite_control_cue.dart';
import 'field_work_state.dart';

/// Everything a screen can queue. A mixin, not an extension, so a test fake can still replace a method.
mixin FieldWorkActions on StateNotifier<FieldWorkState> {
  @protected
  SessionController get session;
  @protected
  SessionState get sessionState;
  @protected
  Future<LocalDatabase> get database;
  @protected
  String get patrolKind;
  @protected
  Uuid get uuid;
  @protected
  String nowIso();
  @protected
  Future<void> enqueue(
    String type,
    String group,
    String path,
    Map<String, Object?> body, {
    Map<String, Object?> extra = const {},
    String? recordId,
  });
  Future<void> load();
  Future<void> sync();

  Future<void> start(String orderId) => enqueue(
    'work_order_start',
    orderId,
    '/work-orders/$orderId/begin',
    {'at': nowIso()},
  );

  Future<void> setItem(String orderId, String itemId, bool done) => enqueue(
    'work_order_checklist',
    orderId,
    '/work-orders/$orderId/checklist/$itemId',
    {'done': done, 'at': nowIso()},
    extra: {'itemId': itemId},
  );

  Future<void> complete(String orderId, String? note) => enqueue(
    'work_order_complete',
    orderId,
    '/work-orders/$orderId/complete',
    {
      'at': nowIso(),
      if (note != null && note.trim().isNotEmpty) 'note': note.trim(),
    },
  );

  Future<void> queueAquaReading(
    String waterUnitId,
    Map<String, Object?> body,
  ) => enqueue(
    'aqua_reading',
    waterUnitId,
    '/aquaculture/water-units/$waterUnitId/water-quality',
    body,
    extra: {'holdOnRefusal': false},
  );

  Future<void> queueAquaPrepLog(
    String waterUnitId,
    Map<String, Object?> body,
  ) => enqueue(
    'aqua_prep_log',
    waterUnitId,
    '/aquaculture/water-units/$waterUnitId/prep-logs',
    body,
    extra: {'holdOnRefusal': false},
  );

  Future<void> queueAquaHealthVisit(
    String waterUnitId,
    Map<String, Object?> body,
  ) => enqueue(
    'aqua_health_visit',
    waterUnitId,
    '/aquaculture/water-units/$waterUnitId/health-visits',
    body,
    extra: {'holdOnRefusal': false},
  );

  /// False when a photo could not be saved; the event itself is queued either way.
  Future<bool> queueAquaEvent(
    String cohortId,
    Map<String, Object?> body, {
    required bool holdOnRefusal,
    List<CapturedPhoto> photos = const [],
  }) async {
    // the phone names the event, so a photo can point at it before it is sent
    final id = uuid.v4();
    await enqueue(
      'aqua_event',
      cohortId,
      '/aquaculture/cohorts/$cohortId/events',
      {...body, 'id': id},
      extra: {'holdOnRefusal': holdOnRefusal},
      recordId: id,
    );
    return _queueLossPhotos('aqua_event', id, photos);
  }

  /// Runs after the record is queued, so a failure here must not look like the record was not
  /// saved: saving the form again would record the loss twice.
  Future<bool> _queueLossPhotos(
    String subjectType,
    String subjectId,
    List<CapturedPhoto> photos,
  ) async {
    var saved = true;
    for (final photo in photos) {
      try {
        await queuePhoto(subjectType, subjectId, photo);
      } catch (_) {
        saved = false;
      }
    }
    return saved;
  }

  /// [photos] belong to a herd event, such as a death. [replaceLocalId] is the refused entry this
  /// one is sent instead of; its waiting photos move here. [onPhotoFailed] is called when a photo
  /// could not be saved although the entry was.
  Future<String?> submitOp(
    OpsAction action,
    Map<String, Object?> values, {
    List<CapturedPhoto> photos = const [],
    String? replaceLocalId,
    void Function()? onPhotoFailed,
  }) async {
    final id = uuid.v4();
    final r = buildRequest(action, values, id: id, now: DateTime.now());
    await enqueue(
      r.recordType,
      r.group,
      r.path,
      r.body,
      extra: {'holdOnRefusal': r.holdOnRefusal},
      recordId: id,
    );
    var photosKept = true;
    if (replaceLocalId != null) {
      try {
        await (await database).moveAttachments(replaceLocalId, id);
        await load();
      } catch (_) {
        photosKept = false;
      }
    }
    // after the record, so the uploader always knows the photo still waits for it
    if (!await _queueLossPhotos('livestock_event', id, photos) || !photosKept) {
      onPhotoFailed?.call();
    }
    return deterministicLotCode(action, r.body);
  }

  Future<void> setEquipmentServiceInterval(
    String equipmentId, {
    num? intervalHours,
    int? intervalDays,
  }) async {
    final farm = sessionState.activeFarm!;
    final db = await database;
    final units = await db.readDocs(farm.id, 'equipment');
    final unit = units.where((e) => e['id'] == equipmentId).firstOrNull;
    if (unit == null) throw StateError('equipment is not cached');
    await enqueue(
      'equipment_service_interval',
      equipmentId,
      '/equipment/$equipmentId/service-interval',
      {
        'intervalHours': intervalHours,
        'intervalDays': intervalDays,
        'observedAt': nowIso(),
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
    final id = (body['id'] as String?) ?? uuid.v4();
    final generatorId = body['generatorEquipmentId']! as String;
    await enqueue(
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
    await enqueue(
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
    await enqueue(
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
    await enqueue(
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
    await enqueue(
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

  /// Queues a handover receipt; its signature and photo upload under the ids it promised.
  Future<void> submitHandoverReceipt(
    Map<String, Object?> body,
    CapturedPhoto signature,
    CapturedPhoto? photo,
  ) async {
    final id = body['id']! as String;
    // copy every file first: a receipt without its signature could never be completed
    final files = [
      for (final (clientId, file) in handoverUploads(body, signature, photo))
        await _copyPhoto(handoverReceiptType, id, file, clientId: clientId),
    ];
    await enqueue(
      handoverReceiptType,
      'handover:$id',
      '/commerce/handover-receipts',
      body,
      recordId: id,
    );
    for (final attachment in files) {
      await (await database).enqueueAttachment(attachment);
    }
    await session.refreshCounts();
    await load();
  }

  /// Queues a count. Stock changes only when a supervisor posts it.
  Future<void> submitStockCount(Map<String, Object?> body) => enqueue(
    stockCountType,
    'count:${body['id']}',
    '/inventory/counts',
    body,
    recordId: body['id']! as String,
  );

  /// Queues an arrival at the farm gate.
  Future<void> submitGateCheckIn(Map<String, Object?> body) => enqueue(
    gateCheckInType,
    'gate:${body['id']}',
    '/health/gate-logs',
    body,
    recordId: body['id']! as String,
  );

  /// Queues a stock usage. The local balance is never changed; the server ledger decides.
  Future<void> consume({
    required String itemId,
    required num quantity,
    required String referenceType,
    required String referenceId,
  }) => enqueue(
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
  /// Notes that a parasite cue was read. The server creates no treatment and moves no stock.
  Future<void> acknowledgeParasiteCue(ParasiteCueRow cue, String reason) {
    final id = uuid.v4();
    return enqueue(
      parasiteAckType,
      '${cue.groupId}:${cue.cueKey}',
      '/livestock/parasite-control/cues/acknowledge',
      {'id': id, 'groupId': cue.groupId, 'cueKey': cue.cueKey, 'reason': reason},
      recordId: id,
    );
  }

  Future<void> createWorkOrder(Map<String, Object?> body) => enqueue(
    workOrderCreateType,
    'work_order:new',
    '/work-orders',
    body,
    extra: {'holdOnRefusal': false},
  );

  /// Queues an opt-in Field Drill badge sharing toggle for the active farm.
  Future<void> queueDrillSharing(bool enabled) => enqueue(
    fieldDrillSharingType,
    'field_drills',
    '/field-drills/sharing',
    {'enabled': enabled},
    extra: {'holdOnRefusal': false},
  );

  /// Queues earned Field Drill badges for upload (only stored if sharing is on).
  Future<void> queueDrillBadges(List<Map<String, Object?>> badges) => enqueue(
    fieldDrillBadgesType,
    'field_drills',
    '/field-drills/badges',
    {'badges': badges},
    extra: {'holdOnRefusal': false},
  );

  /// Queues a laboratory soil test record (blank numeric values stay null).
  Future<void> submitSoilTest(String zoneId, Map<String, Object?> body) =>
      enqueue(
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
  ) => enqueue(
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
  ) => enqueue(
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
  ) => enqueue(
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
  }) => enqueue(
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
  Future<void> submitInternalTransfer(Map<String, Object?> body) => enqueue(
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
    final farm = sessionState.activeFarm!;
    final db = await database;
    if ((await db.readDocs(farm.id, patrolKind)).isNotEmpty) return;
    final id = uuid.v4();
    final at = nowIso();
    await enqueue('fire_patrol', id, '/fire/patrols', {
      'id': id,
      'startedAt': at,
    }, recordId: id);
    await db.cacheDocs(farm.id, patrolKind, [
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
    final farm = sessionState.activeFarm!;
    final db = await database;
    final patrol = (await db.readDocs(farm.id, patrolKind)).firstOrNull;
    if (patrol == null) return;
    final patrolId = patrol['id']! as String;
    final id = uuid.v4();
    await enqueue(
      'fire_stop',
      patrolId,
      '/fire/patrols/$patrolId/stops',
      {
        'id': id,
        'at': at?.toUtc().toIso8601String() ?? nowIso(),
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
    await db.cacheDocs(farm.id, patrolKind, [
      {
        ...patrol,
        'stops': [...patrol['stops'] as List<Object?>, id],
      },
    ]);
    await load();
    unawaited(sync());
  }

  Future<void> finishPatrol() async {
    final farm = sessionState.activeFarm!;
    final db = await database;
    final patrol = (await db.readDocs(farm.id, patrolKind)).firstOrNull;
    if (patrol == null) return;
    final patrolId = patrol['id']! as String;
    await enqueue('fire_finish', patrolId, '/fire/patrols/$patrolId/finish', {
      'at': nowIso(),
    });
    await db.cacheDocs(farm.id, patrolKind, const []);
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
    final id = uuid.v4();
    await enqueue('field_report', id, '/field-reports', {
      'id': id,
      'templateId': templateId,
      'answers': answers,
      'workOrderId': ?workOrderId,
      if (gps != null) ...{
        'latitude': gps.latitude,
        'longitude': gps.longitude,
        'accuracyM': gps.accuracyM,
      },
      'observedAt': nowIso(),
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
    CapturedPhoto photo, {
    String? clientId,
  }) async {
    await (await database).enqueueAttachment(
      await _copyPhoto(subjectType, subjectId, photo, clientId: clientId),
    );
    await session.refreshCounts();
    await load();
  }

  /// Copies the file into the app's own folder and describes the upload still to queue.
  Future<PendingAttachment> _copyPhoto(
    String subjectType,
    String subjectId,
    CapturedPhoto photo, {
    String? clientId,
  }) async {
    final farm = sessionState.activeFarm!;
    final id = clientId ?? uuid.v4();
    final dir = Directory(p.join(await getDatabasesPath(), 'photos'));
    await dir.create(recursive: true);
    final copy = await File(photo.path).copy(p.join(dir.path, id));
    final bytes = await copy.readAsBytes();
    return PendingAttachment(
        id: id,
        farmId: farm.id,
        subjectType: subjectType,
        subjectId: subjectId,
        filePath: copy.path,
        mimeType: photo.mimeType,
        byteSize: bytes.length,
        sha256: sha256.convert(bytes).toString(),
        createdAt: DateTime.now().toUtc(),
    );
  }

  /// [keepPhotos] is set when the entry is sent again and its photos have moved on.
  Future<void> discardRecord(String localId, {bool keepPhotos = false}) async {
    final db = await database;
    Future<SyncRecord?> find() async =>
        (await db.unsyncedRecords()).where((r) => r.localId == localId).firstOrNull;
    // Only a refused entry is known not to be on the server: after a lost reply it may be there,
    // and then its photo still has a record to go to.
    final refused = (await find())?.syncStatus == 'conflict';
    await db.discardRecord(localId);
    // a photo of a refused loss has no record to wait for and would be retried for ever
    if (!keepPhotos && refused && await find() == null) {
      for (final a in await db.pendingAttachments()) {
        if (a.subjectId == localId && const {'livestock_event', 'aqua_event', handoverReceiptType}.contains(a.subjectType)) {
          await discardAttachment(a);
        }
      }
    }
    await session.refreshCounts();
    await load();
  }

  Future<void> discardAttachment(PendingAttachment a) async {
    await (await database).discardAttachment(a.id);
    final file = File(a.filePath);
    if (file.existsSync()) await file.delete();
    await session.refreshCounts();
    await load();
  }
}
