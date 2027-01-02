import 'dart:io';

import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/config/app_config.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/network/api_problem.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/sync/sync_schedule.dart';
import 'package:bumi_mobile/core/sync/sync_steps.dart';
import 'package:bumi_mobile/core/widgets/discard_dialog.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/alerts/alerts_screen.dart';
import 'package:bumi_mobile/features/auth/login_screen.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';
import 'support/ui_harness.dart';

final _now = DateTime.utc(2026, 4, 1, 6);

class _Fresh implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}

class _Transport implements MutationTransport {
  final sent = <String>[];
  void Function()? afterSend;

  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    sent.add(record.localId);
    afterSend?.call();
    return const MutationOutcome.success();
  }
}

class _Store implements SecureKeyValueStore {
  final data = <String, String>{};

  @override
  Future<void> deleteAll() async => data.clear();

  @override
  Future<String?> read(String key) async => data[key];

  @override
  Future<void> write(String key, String value) async => data[key] = value;
}

SyncRecord _record(String id) => SyncRecord(
  localId: id,
  tenantId: 'o',
  farmId: 'f',
  recordType: 'field_report',
  payload: const {'body': <String, Object?>{}},
  createdAt: _now,
  updatedAt: _now,
  syncStatus: 'pending',
  idempotencyKey: id,
);

PendingAttachment _photo(String id) => PendingAttachment(
  id: id,
  farmId: 'f',
  subjectType: 'field_report',
  subjectId: 'r',
  filePath: '/tmp/$id',
  mimeType: 'image/jpeg',
  byteSize: 1,
  sha256: 'x',
  createdAt: _now,
);

Future<LocalDatabase> _memory() => LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);

DioException _dio(int? status) => DioException(
  requestOptions: RequestOptions(),
  response: status == null ? null : Response<Object?>(requestOptions: RequestOptions(), statusCode: status),
);

class _FailingSession extends FakeSession {
  _FailingSession(super.ref, super.initial);

  @override
  Future<void> signInWithPassword({required String email, required String password}) async => throw _dio(null);

  @override
  Future<void> acknowledgeAlert(String alertId, {String? reason}) async => throw _dio(null);
}

Widget _screen(Widget child) => ProviderScope(
  overrides: [
    sessionControllerProvider.overrideWith((ref) => _FailingSession(ref, session(alerts: const [
      AlertItem(id: 'a', zoneId: 'z', code: 'WATER_STRESS', severity: 'WARNING', status: 'OPEN', message: 'm'),
    ]))),
    fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
  ],
  child: wrapUi(child),
);

void main() {
  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfi;
  });

  group('D1 queue ownership', () {
    test('another person never sends, sees or deletes your work', () async {
      final db = await _memory();
      db.owner = 'a';
      await db.enqueue(_record('a1'));
      await db.enqueueAttachment(_photo('pa'));

      db.owner = 'b';
      final transport = _Transport();
      await SyncEngine(db: db, tokenRefresher: _Fresh(), transport: transport, userId: 'b').flushQueue();
      expect(transport.sent, isEmpty);
      expect(await db.pendingAttachments(), isEmpty);
      expect(await db.unsyncedCount(), 0);
      expect(await db.othersUnsyncedCount(), 2);

      await db.deleteOwnQueue();
      await db.clearCaches();
      db.owner = 'a';
      expect((await db.unsyncedRecords()).single.localId, 'a1');
      expect((await db.pendingAttachments()).single.id, 'pa');
      await db.close();
    });

    test('a running sync stops when the person changes', () async {
      final db = await _memory();
      db.owner = 'a';
      for (final id in ['1', '2', '3']) {
        await db.enqueue(_record(id));
      }
      var current = true;
      final transport = _Transport()..afterSend = () => current = false;
      await SyncEngine(
        db: db,
        tokenRefresher: _Fresh(),
        transport: transport,
        userId: 'a',
        stillCurrent: () => current,
      ).flushQueue();
      expect(transport.sent, ['1']);
      expect(await db.unsyncedCount(), 2);
      await db.close();
    });

    test('signing out closes the sync client before it can send again', () async {
      final container = ProviderContainer(overrides: [
        sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
      ]);
      addTearDown(container.dispose);
      final controller = container.read(sessionControllerProvider.notifier);
      final client = controller.syncClient('me');
      controller.abortSync();
      await expectLater(client.workOrders('f'), throwsA(isA<DioException>()));
      expect(controller.isSyncCurrent('somebody else'), isFalse);
    });

    test('upgrading gives old rows to the last person', () async {
      final dir = await Directory.systemTemp.createTemp('bumi_v5');
      addTearDown(() => dir.delete(recursive: true));
      final path = '${dir.path}/v4.db';
      final first = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: path);
      await first.close();
      final raw = await databaseFactoryFfi.openDatabase(path);
      await raw.execute('DROP INDEX ix_sync_owner');
      await raw.execute('ALTER TABLE sync_records DROP COLUMN user_id');
      await raw.execute('ALTER TABLE attachment_queue DROP COLUMN user_id');
      await raw.insert('sync_records', _record('old').toRow()..remove('user_id'));
      await raw.setVersion(4);
      await raw.close();

      final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: path, legacyOwner: 'a');
      expect((await db.unsyncedRecords(userId: 'a')).single.localId, 'old');
      expect(await db.unsyncedRecords(userId: 'b'), isEmpty);
      await db.close();
    });
  });

  group('D4 and D7', () {
    test('a partial reading leaves blanks out and keeps a typed zero', () {
      final body = buildRequest(
        OpsAction.reading,
        {
          'zoneId': 'z',
          'date': '2026-04-01',
          'rainfallMm': const TriStateReadingValue.recorded(0),
          'tempMaxC': const TriStateReadingValue.missing(),
        },
        id: 'i',
        now: _now,
      ).body;
      expect(body['rainfallMm'], 0);
      expect(body.containsKey('tempMaxC'), isFalse);
      expect(body.containsKey('et0Mm'), isFalse);

      final merged = mergeReading(body, {
        'rainfallMm': 7,
        'rainfallSource': 'manual',
        'rainfallQuality': 'measured',
        'tempMaxC': 31,
        'tempMaxSource': 'manual',
        'tempMaxQuality': 'measured',
        'et0Mm': null,
      });
      expect(merged['rainfallMm'], 0);
      expect(merged['tempMaxC'], 31);
      expect(merged['tempMaxQuality'], 'measured');
      expect(merged.containsKey('et0Mm'), isFalse);
    });

    test('a report is queued before its photos', () async {
      final db = await _memory();
      db.owner = 'me';
      final dir = await Directory.systemTemp.createTemp('bumi_d7');
      addTearDown(() => dir.delete(recursive: true));
      await databaseFactory.setDatabasesPath(dir.path);
      final shot = File('${dir.path}/shot.jpg')..writeAsBytesSync([1, 2, 3]);
      final container = ProviderContainer(overrides: [
        localDatabaseProvider.overrideWith((ref) async => db),
        sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
        fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
      ]);
      addTearDown(container.dispose);
      await container.read(fieldWorkProvider.notifier).submitReport(
        templateId: 't',
        answers: const {},
        photos: [CapturedPhoto(shot.path, 'image/jpeg')],
      );
      final record = (await db.unsyncedRecords()).single;
      final photo = (await db.pendingAttachments()).single;
      expect(photo.subjectId, record.payload['group']);
      expect(record.createdAt.isAfter(photo.createdAt), isFalse);
      await db.close();
    });
  });

  group('M2 and M3', () {
    test('alerts are replaced per farm', () async {
      final db = await _memory();
      Map<String, Object?> alert(String id) => {'id': id, 'status': 'OPEN'};
      await db.replaceAlerts('f1', [alert('1'), alert('2')], _now);
      await db.replaceAlerts('f2', [alert('3')], _now);
      await db.replaceAlerts('f1', [alert('2')], _now);
      expect((await db.readCachedAlerts('f1')).map((a) => a['id']), ['2']);
      expect((await db.readCachedAlerts('f2')).map((a) => a['id']), ['3']);
      await db.close();
    });

    test('one refused download does not stop the others; no reply does', () async {
      final ran = <String>[];
      SyncStep step(String name, [Object? error]) => SyncStep(name, () async {
        ran.add(name);
        if (error != null) throw error;
      });
      var report = await runSteps([step('a'), step('b', _dio(403)), step('c')]);
      expect(ran, ['a', 'b', 'c']);
      expect(report.failed, {'b'});
      expect(report.stop, isNull);

      ran.clear();
      report = await runSteps([step('a', _dio(null)), step('b')]);
      expect(ran, ['a']);
      expect(report.stop, SyncStop.serverUnreachable);
      expect((await runSteps([step('x', _dio(401))])).stop, SyncStop.signInNeeded);

      // connected but slow to answer: only that download is lost
      ran.clear();
      report = await runSteps([
        step('slow', DioException(requestOptions: RequestOptions(), type: DioExceptionType.receiveTimeout)),
        step('next'),
      ]);
      expect(ran, ['slow', 'next']);
      expect(report.failed, {'slow'});
      expect(report.stop, isNull);
    });

    testWidgets('syncs on return to the app and on the timer while work waits', (tester) async {
      var runs = 0;
      var waiting = false;
      var now = _now;
      final schedule = SyncSchedule(sync: () => runs++, waiting: () => waiting, clock: () => now)..start();
      addTearDown(schedule.dispose);

      await tester.pump(SyncSchedule.tick);
      expect(runs, 0);
      waiting = true;
      await tester.pump(SyncSchedule.tick);
      expect(runs, 1);
      waiting = false;
      now = now.add(SyncSchedule.idle);
      await tester.pump(SyncSchedule.tick);
      expect(runs, 2);

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
      await tester.pump(SyncSchedule.tick);
      expect(runs, 2);
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      expect(runs, 3);
      schedule.dispose();
    });
  });

  group('M4 offline window', () {
    test('a successful sync restarts the window; nothing does when signed out', () async {
      final store = _Store();
      final mgr = OfflineSessionManager(store: store, pinIterations: 10);
      OfflineSessionManager.hashInline = true;
      addTearDown(() => OfflineSessionManager.hashInline = false);

      await mgr.recordServerContact(_now);
      expect(store.data, isEmpty);

      await mgr.recordOnlineAuth(userId: 'a', now: _now);
      await mgr.setPin('123456');
      final later = _now.add(const Duration(hours: 73));
      expect(await mgr.canUnlockOffline(_now.add(const Duration(hours: 71))), isTrue);
      expect(await mgr.canUnlockOffline(later), isFalse);
      await mgr.recordServerContact(_now.add(const Duration(hours: 70)));
      expect(await mgr.canUnlockOffline(later), isTrue);
      expect(AppConfig.offlineShiftGraceHours, 72);
    });

    test('a release needs an https server', () {
      expect(AppConfig.releaseUrlOk('https://api.example.com/api/v1'), isTrue);
      expect(AppConfig.releaseUrlOk('http://10.0.2.2:8080/api/v1'), isFalse);
      expect(AppConfig.releaseUrlOk(''), isFalse);
    });
  });

  group('M5 and M6', () {
    test('an unreachable server is not a wrong password', () {
      expect(problemOf(_dio(null), signingIn: true), ApiProblem.serverUnreachable);
      expect(problemOf(_dio(503), signingIn: true), ApiProblem.serverUnreachable);
      expect(problemOf(_dio(401), signingIn: true), ApiProblem.wrongSignIn);
      expect(problemOf(_dio(403)), ApiProblem.noPermission);
    });

    testWidgets('discarding asks first and cancel keeps the record', (tester) async {
      bool? answer;
      await tester.pumpWidget(wrapUi(Builder(
        builder: (context) => TextButton(
          onPressed: () async => answer = await confirmDiscard(context, kind: 'Photo', at: _now),
          child: const Text('go'),
        ),
      )));
      await tester.tap(find.text('go'));
      await tester.pumpAndSettle();
      expect(find.textContaining('cannot be undone'), findsOneWidget);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
      expect(answer, isFalse);
    });

    testWidgets('sign-in says the server is not reachable', (tester) async {
      // the screen reads the route to know whether somebody is being added
      final router = GoRouter(initialLocation: '/login', routes: [
        GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
      ]);
      addTearDown(router.dispose);
      await tester.pumpWidget(_screen(Router.withConfig(config: router)));
      await tester.pumpAndSettle();
      final button = find.widgetWithText(FilledButton, 'Sign In');
      await tester.ensureVisible(button);
      await tester.tap(button);
      await tester.pumpAndSettle();
      expect(find.textContaining('Server not reachable'), findsOneWidget);
    });

    testWidgets('a failed alert action says so', (tester) async {
      await tester.pumpWidget(_screen(const AlertsScreen()));
      await tester.pumpAndSettle();
      final ack = find.text('Acknowledge').first;
      await tester.ensureVisible(ack);
      await tester.tap(ack);
      await tester.pumpAndSettle();
      await tester.tap(find.text('Confirm'));
      await tester.pumpAndSettle();
      expect(find.textContaining('Server not reachable'), findsOneWidget);
    });
  });
}
