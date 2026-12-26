import 'dart:io';

import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/fire_models.dart';
import 'package:bumi_mobile/core/push/push_service.dart';
import 'package:bumi_mobile/core/sync/attachment_uploader.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/fire/fire_card.dart';
import 'package:bumi_mobile/features/fire/fire_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';

class _Uploads implements UploadTransport {
  final offsets = <int>[];

  @override
  Future<UploadState> initUpload(PendingAttachment a) async =>
      const UploadState(id: 'u1', receivedBytes: 0, complete: false, chunkSize: 1024);

  @override
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes) async =>
      offsets.add(offset);

  @override
  Future<void> completeUpload(String farmId, String uploadId) async {}
}

class _NoopPushPlatform implements PushPlatform {
  @override
  Future<bool> init() async => false;
  @override
  String get platformName => 'android';
  @override
  Future<PushPermission> permission() async => PushPermission.unknown;
  @override
  Future<PushPermission> requestPermission() async => PushPermission.denied;
  @override
  Future<String?> token() async => null;
  @override
  Stream<String> get tokenRefresh => const Stream.empty();
  @override
  Future<void> deleteToken() async {}
  @override
  Stream<PushMessage> get foreground => const Stream.empty();
  @override
  Stream<PushMessage> get opened => const Stream.empty();
  @override
  Future<PushMessage?> initialMessage() async => null;
}

class _MemStore implements SecureKeyValueStore {
  final _data = <String, String>{};
  @override
  Future<String?> read(String key) async => _data[key];
  @override
  Future<void> write(String key, String value) async => _data[key] = value;
  @override
  Future<void> deleteAll() async => _data.clear();
}

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  Future<LocalDatabase> openDb() async {
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    return db;
  }

  /// A controller whose sync does nothing, so the queue can be inspected.
  FieldWorkController controller(LocalDatabase db) {
    final container = ProviderContainer(overrides: [
      localDatabaseProvider.overrideWith((ref) async => db),
      sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
      fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
    ]);
    addTearDown(container.dispose);
    return container.read(fieldWorkProvider.notifier);
  }

  Future<List<SyncRecord>> fireRecords(LocalDatabase db) async =>
      (await db.unsyncedRecords()).where((r) => r.recordType.startsWith('fire_')).toList();

  test('a double tap starts one patrol', () async {
    final db = await openDb();
    final work = controller(db);
    await Future.wait([work.startPatrol(), work.startPatrol()]);
    expect((await fireRecords(db)).map((r) => r.recordType), ['fire_patrol']);
  });

  test('an open patrol survives a new controller', () async {
    final db = await openDb();
    await controller(db).startPatrol();
    final again = controller(db);
    await again.load();
    expect(again.state.activePatrol, isNotNull);
    expect(again.state.activePatrol!['id'], (await fireRecords(db)).single.localId);
  });

  test('stop and finish are queued after the start, on the same patrol', () async {
    final db = await openDb();
    final work = controller(db);
    await work.startPatrol();
    await work.addPatrolStop(answers: {'dry_fuel': true});
    await work.finishPatrol();
    final records = await fireRecords(db);
    expect(records.map((r) => r.recordType), ['fire_patrol', 'fire_stop', 'fire_finish']);
    expect(records.map((r) => r.payload['group']).toSet(), hasLength(1));
    await work.load();
    expect(work.state.activePatrol, isNull);
  });

  test('a stop without GPS is saved without a location', () async {
    final db = await openDb();
    final work = controller(db);
    await work.startPatrol();
    await work.addPatrolStop(answers: {'dry_fuel': false}, gps: null);
    final body = (await fireRecords(db)).last.payload['body']! as Map;
    expect(body.containsKey('lat'), isFalse);
    expect(body.containsKey('lon'), isFalse);
    expect(body['answers'], {'dry_fuel': false});
  });

  test('a stop photo waits until its stop has synced', () async {
    final db = await openDb();
    final work = controller(db);
    final dir = await Directory.systemTemp.createTemp('fire_test');
    addTearDown(() => dir.delete(recursive: true));
    final file = File('${dir.path}/smoke.jpg')..writeAsBytesSync(List.filled(10, 7));
    await work.startPatrol();
    await work.addPatrolStop(
      answers: {'smoke_or_fire': true},
      photos: [CapturedPhoto(file.path, 'image/jpeg')],
    );
    final stop = (await fireRecords(db)).firstWhere((r) => r.recordType == 'fire_stop');
    final uploads = _Uploads();
    final uploader = AttachmentUploader(db: db, transport: uploads);

    await uploader.flush();
    expect(uploads.offsets, isEmpty);

    await db.markSynced(localId: stop.localId, syncedAt: DateTime.now().toUtc());
    await uploader.flush();
    expect(uploads.offsets, [0]);
  });

  test('offline stop with a point removes it from the unvisited list at once', () async {
    final db = await openDb();
    final farmId = session().activeFarm!.id;
    await db.cacheDocs(farmId, 'fire_points', [
      {
        'id': 'points',
        'date': farmLocalDate(DateTime.now(), session().activeFarm!.timezone),
        'visits': [
          {
            'pointId': 'pt-1',
            'name': 'North Tower',
            'lat': 1.5,
            'lon': 102.1,
            'radiusM': 50,
            'visitedAt': null,
            'proven': false,
            'lastVisitedAt': null,
          },
        ],
      },
    ]);
    final work = controller(db);
    await work.load();
    expect(work.state.patrolPointVisits().single.visitedAt, isNull);

    await work.startPatrol();
    await work.addPatrolStop(
      answers: {'dry_fuel': false},
      gps: const GpsFix(1.5001, 102.1, 5),
      pointId: 'pt-1',
    );
    await work.load();
    final body = (await fireRecords(db)).last.payload['body']! as Map;
    expect(body['pointId'], 'pt-1');
    final merged = work.state.patrolPointVisits();
    expect(merged.single.visitedAt, isNotNull);
    expect(merged.single.proven, isTrue);
  });

  test('cached patrol points roll over at farm midnight', () {
    final cache = FirePointsCache(
      date: '2026-09-09',
      visits: [
        PatrolPointVisit(
          pointId: 'pt-1',
          name: 'Gate A',
          lat: 1.5,
          lon: 102.1,
          radiusM: 50,
          visitedAt: DateTime.parse('2026-09-09T10:00:00Z'),
          proven: true,
        ),
      ],
    );
    // 23:55 WIB on Sep 9 = 16:55 UTC on Sep 9 -> still Sep 9
    final beforeMidnight = mergePointVisits(
      cache: cache,
      pendingStopBodies: const [],
      now: DateTime.parse('2026-09-09T16:55:00Z'),
      timezone: 'Asia/Jakarta',
    );
    expect(beforeMidnight.single.visitedAt, isNotNull);
    expect(beforeMidnight.single.proven, isTrue);

    // 00:05 WIB on Sep 10 = 17:05 UTC on Sep 9 -> rolled over!
    final afterMidnight = mergePointVisits(
      cache: cache,
      pendingStopBodies: const [],
      now: DateTime.parse('2026-09-09T17:05:00Z'),
      timezone: 'Asia/Jakarta',
    );
    expect(afterMidnight.single.visitedAt, isNull);
    expect(afterMidnight.single.proven, isFalse);
    expect(afterMidnight.single.lastVisitedAt, DateTime.parse('2026-09-09T10:00:00Z'));
  });

  test('nearestPointWithinRadius picks nearest point inside radius only', () {
    const points = [
      PatrolPointVisit(pointId: 'a', name: 'A', lat: 1.5002, lon: 102.1, radiusM: 50),
      PatrolPointVisit(pointId: 'b', name: 'B', lat: 1.5001, lon: 102.1, radiusM: 50),
    ];
    expect(nearestPointWithinRadius(points, 1.5, 102.1), 'b');
    expect(nearestPointWithinRadius(points, 1.51, 102.1), isNull);
  });

  testWidgets('FireScreen renders cleanly when older server provides no patrol points', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
          fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
          pushPlatformProvider.overrideWithValue(_NoopPushPlatform()),
          secureStoreProvider.overrideWithValue(_MemStore()),
          gpsReaderProvider.overrideWithValue(() async => null),
        ],
        child: const MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: FireScreen(),
        ),
      ),
    );
    await tester.pump();
    await tester.pump();
    expect(find.byType(FireScreen), findsOneWidget);
    expect(find.text('Not visited today (0)'), findsNothing);
  });

  testWidgets('FireCard shows dash when FWI missing and flags settling and old data', (tester) async {
    Widget wrap(FireSummary s) => MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(body: FireCard(summary: s, now: DateTime.utc(2026, 9, 10))),
    );

    await tester.pumpWidget(wrap(const FireSummary(
      dryDays: 2,
      atLeast: false,
      level: 'normal',
      hasCoordinates: true,
      hotspotsConfigured: true,
      hotspots: [],
    )));
    expect(find.text('Fire weather index: –'), findsOneWidget);

    await tester.pumpWidget(wrap(const FireSummary(
      dryDays: 2,
      atLeast: false,
      level: 'normal',
      hasCoordinates: true,
      hotspotsConfigured: true,
      hotspots: [],
      fireWeather: FireWeather(
        date: '2026-09-05',
        fwi: 12.3,
        ffmc: 88,
        dmc: 15,
        dc: 45,
        isi: 8,
        bui: 16,
        tempC: 32,
        rhPct: 55,
        windKmh: 14,
        rain24Mm: 0,
        settling: true,
      ),
    )));
    expect(find.textContaining('FWI 12.3 (2026-09-05)'), findsOneWidget);
    expect(find.textContaining('still settling'), findsOneWidget);
    expect(find.textContaining('old data'), findsOneWidget);
  });
}
