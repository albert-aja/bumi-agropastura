import 'dart:io';

import 'package:bumi_mobile/core/db/form_draft_store.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/attachment_uploader.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_forms.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_models.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';

final l10n = lookupAppLocalizations(const Locale('en'));

const _cohort = AquaCohort(
  id: 'c1',
  code: 'C-1',
  waterUnitId: 'u1',
  waterUnitCode: 'P-1',
  profileCode: 'tilapia',
  commodityGroup: 'fish',
  usesFeed: true,
  status: 'active',
);

const _herds = [
  {'id': 'g1', 'name': 'Herd', 'headCount': 10, 'species': 'cattle'},
  {'id': 'g2', 'name': 'Flock', 'headCount': 100, 'species': 'chicken'},
];

const _rules = [
  {'id': 'cattle_death', 'lossType': 'cattle_death', 'enabled': true, 'minQuantity': 1},
  {'id': 'pond_mortality', 'lossType': 'pond_mortality', 'enabled': true, 'minKg': 5},
];

const _rulesOff = [
  {'id': 'cattle_death', 'lossType': 'cattle_death', 'enabled': false},
  {'id': 'pond_mortality', 'lossType': 'pond_mortality', 'enabled': false},
];

class _Transport implements UploadTransport {
  final started = <String>[];

  @override
  Future<UploadState> initUpload(PendingAttachment a) async {
    started.add(a.subjectType);
    return const UploadState(id: 'up', receivedBytes: 0, complete: true, chunkSize: 100);
  }

  @override
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes) async {}

  @override
  Future<void> completeUpload(String farmId, String uploadId) async {}
}

void main() {
  late Directory dir;
  late CapturedPhoto shot;

  setUpAll(() {
    sqfliteFfiInit();
    databaseFactory = databaseFactoryFfiNoIsolate;
  });

  setUp(() {
    dir = Directory.systemTemp.createTempSync('loss_photo');
    addTearDown(() {
      try {
        dir.deleteSync(recursive: true);
      } on FileSystemException {
        // Windows: a thumbnail may still hold the file
      }
    });
    final file = File('${dir.path}/dead.jpg')..writeAsBytesSync(List.filled(10, 7));
    shot = CapturedPhoto(file.path, 'image/jpeg');
  });

  Future<LocalDatabase> openDb() async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfiNoIsolate,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);
    return db;
  }

  /// A real controller whose sync does nothing, so the queue can be inspected.
  FieldWorkController controller(LocalDatabase db) {
    final container = ProviderContainer(overrides: [
      localDatabaseProvider.overrideWith((ref) async => db),
      sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
      fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
    ]);
    addTearDown(container.dispose);
    return container.read(fieldWorkProvider.notifier);
  }

  Future<void> death(FieldWorkController work) => work.submitOp(
    OpsAction.birthDeath,
    {'groupId': 'g1', 'type': 'mortality', 'head': '1'},
    photos: [shot],
  );

  test('a death queues its photo under the event id', () async {
    final db = await openDb();
    await death(controller(db));
    final record = (await db.unsyncedRecords()).single;
    final photo = (await db.pendingAttachments()).single;
    expect((record.payload['body']! as Map)['id'], record.localId);
    expect(photo.subjectType, 'livestock_event');
    expect(photo.subjectId, record.localId);
  });

  test('pond mortality sends its own id and queues aqua_event', () async {
    final db = await openDb();
    await controller(db).queueAquaEvent(
      'c1',
      {'eventType': 'mortality', 'countQty': 3},
      holdOnRefusal: true,
      photos: [shot],
    );
    final record = (await db.unsyncedRecords()).single;
    final photo = (await db.pendingAttachments()).single;
    expect((record.payload['body']! as Map)['id'], record.localId);
    expect(photo.subjectType, 'aqua_event');
    expect(photo.subjectId, record.localId);
  });

  test('discarding a refused loss drops its photo', () async {
    final db = await openDb();
    final work = controller(db);
    await death(work);
    final record = (await db.unsyncedRecords()).single;
    await db.markConflict(
      localId: record.localId,
      conflictStatus: 'rejected',
      detail: 'no',
      now: DateTime.now().toUtc(),
    );
    await work.discardRecord(record.localId);
    expect(await db.pendingAttachments(), isEmpty);
  });

  test('the uploader does not send while the loss record is unsent', () async {
    final db = await openDb();
    final work = controller(db);
    await death(work);
    await work.queueAquaEvent('c1', {'eventType': 'mortality'}, holdOnRefusal: true, photos: [shot]);
    final transport = _Transport();
    final uploader = AttachmentUploader(db: db, transport: transport);

    await uploader.flush();
    expect(transport.started, isEmpty);

    for (final r in await db.unsyncedRecords()) {
      await db.markSynced(localId: r.localId, syncedAt: DateTime.now().toUtc());
    }
    await uploader.flush();
    expect(transport.started, unorderedEquals(['livestock_event', 'aqua_event']));
  });

  test('loss rules come from the phone cache', () async {
    final db = await openDb();
    await db.cacheDocs('f', 'loss_rule', _rules);
    final work = controller(db);
    await work.load();
    expect(work.state.lossRuleOn('cattle_death'), isTrue);
    expect(work.state.lossRuleOn('harvest_writeoff'), isFalse);
  });

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 12; i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 50)));
      await tester.pumpAndSettle();
    }
  }

  Future<LocalDatabase> openForm(
    WidgetTester tester,
    Widget form, {
    List<Map<String, Object?>> rules = _rules,
    Map<String, Object?>? draft,
    String draftKey = '',
    CapturedPhoto? lost,
    bool photoPending = false,
  }) async {
    tester.view.physicalSize = const Size(800, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final db = (await tester.runAsync(openDb))!;
    if (draft != null) {
      await tester.runAsync(() => FormDraftStore(db, 'me').save(draftKey, draft));
    }
    if (photoPending) {
      await tester.runAsync(() => FormDraftStore(db, 'me').markPhotoPending(draftKey));
    }
    await tester.pumpWidget(ProviderScope(
      overrides: [
        localDatabaseProvider.overrideWith((ref) async => db),
        sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
        fieldWorkProvider.overrideWith(
          (ref) => FakeWork(ref, FieldWorkState(groups: _herds, lossRules: rules)),
        ),
        photoCaptureProvider.overrideWithValue(() async => shot),
        lostPhotoProvider.overrideWithValue(() async => lost),
      ],
      child: MaterialApp(
        locale: const Locale('en'),
        localizationsDelegates: bumiLocalizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: form,
      ),
    ));
    await settle(tester);
    return db;
  }

  const deathForm = OpsScreen(action: OpsAction.birthDeath);
  const deathKey = 'ops:f:birthDeath::f';
  Map<String, Object?> dying(String herd) => {'groupId': herd, 'type': 'mortality'};

  testWidgets('death form shows the hint only when the cattle rule is on', (tester) async {
    await openForm(tester, deathForm, draft: dying('g1'), draftKey: deathKey);
    expect(find.text(l10n.lossPhotoHint), findsOneWidget);
    expect(find.text(l10n.photoAdd), findsOneWidget);
  });

  testWidgets('no hint with the rule off', (tester) async {
    await openForm(tester, deathForm, rules: _rulesOff, draft: dying('g1'), draftKey: deathKey);
    expect(find.text(l10n.lossPhotoHint), findsNothing);
    expect(find.text(l10n.photoAdd), findsOneWidget);
  });

  testWidgets('no hint for a herd the cattle rule does not cover', (tester) async {
    await openForm(tester, deathForm, draft: dying('g2'), draftKey: deathKey);
    expect(find.text(l10n.lossPhotoHint), findsNothing);
  });

  testWidgets('a birth has no photo button', (tester) async {
    await openForm(tester, deathForm, draft: {'groupId': 'g1', 'type': 'birth'}, draftKey: deathKey);
    expect(find.text(l10n.photoAdd), findsNothing);
  });

  testWidgets('a photo taken on the death form is saved with the death', (tester) async {
    final db = await openForm(tester, deathForm, draft: {...dying('g1'), 'head': '1'}, draftKey: deathKey);
    await tester.tap(find.text(l10n.photoAdd));
    await settle(tester);
    expect(find.text(l10n.photoQueued(1)), findsOneWidget);
    await tester.tap(find.text(l10n.opsSave));
    await settle(tester);
    final photo = (await tester.runAsync(db.pendingAttachments))!.single;
    final record = (await tester.runAsync(db.unsyncedRecords))!.single;
    expect(photo.subjectId, record.localId);
  });

  testWidgets('a photo recovered after the app was killed returns to the death form', (tester) async {
    await openForm(tester, deathForm,
        draft: dying('g1'), draftKey: deathKey, lost: shot, photoPending: true);
    expect(find.text(l10n.photoQueued(1)), findsOneWidget);
  });

  Future<void> pickMortality(WidgetTester tester) async {
    await tester.tap(find.byKey(const ValueKey('type#0')));
    await tester.pumpAndSettle();
    await tester.tap(find.text(l10n.aquaEventMortality).last);
    await settle(tester);
  }

  const pondForm = Scaffold(body: AquaEventForm(cohorts: [_cohort]));

  testWidgets('pond mortality shows the hint and saves the photo', (tester) async {
    final db = await openForm(tester, pondForm);
    expect(find.text(l10n.photoAdd), findsNothing);
    await pickMortality(tester);
    expect(find.text(l10n.lossPhotoHint), findsOneWidget);
    await tester.tap(find.text(l10n.photoAdd));
    await settle(tester);
    await tester.tap(find.text(l10n.opsSave));
    await settle(tester);
    final photo = (await tester.runAsync(db.pendingAttachments))!.single;
    expect(photo.subjectType, 'aqua_event');
    // the saved photo does not stay on the emptied form
    expect(find.text(l10n.photoQueued(1)), findsNothing);
  });

  testWidgets('no pond hint with the rule off', (tester) async {
    await openForm(tester, pondForm, rules: _rulesOff);
    await pickMortality(tester);
    expect(find.text(l10n.lossPhotoHint), findsNothing);
    expect(find.text(l10n.photoAdd), findsOneWidget);
  });
}
