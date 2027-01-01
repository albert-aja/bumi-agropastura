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
import 'package:bumi_mobile/features/work/sync_sheet.dart';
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
    LocalDatabase? db,
  }) async {
    tester.view.physicalSize = const Size(800, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final store = db ?? (await tester.runAsync(openDb))!;
    if (draft != null) {
      await tester.runAsync(() => FormDraftStore(store, 'me').save(draftKey, draft));
    }
    if (photoPending) {
      await tester.runAsync(() => FormDraftStore(store, 'me').markPhotoPending(draftKey));
    }
    await tester.pumpWidget(ProviderScope(
      overrides: [
        localDatabaseProvider.overrideWith((ref) async => store),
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
        // a form that closes on save needs a page under it, where its message shows
        home: form is! OpsScreen
            ? form
            : Builder(
                builder: (context) => Scaffold(
                  body: TextButton(
                    onPressed: () =>
                        Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => form)),
                    child: const Text('Open'),
                  ),
                ),
              ),
      ),
    ));
    if (form is OpsScreen) await tester.tap(find.text('Open'));
    await settle(tester);
    return store;
  }

  Future<void> refuse(LocalDatabase db, String localId) => db.markConflict(
    localId: localId,
    conflictStatus: 'server_rejected',
    detail: 'no',
    now: DateTime.now().toUtc(),
  );

  const gone = CapturedPhoto('/no/such/photo.jpg', 'image/jpeg');

  test('a photo that cannot be saved leaves the death saved once', () async {
    final db = await openDb();
    var warned = 0;
    await controller(db).submitOp(
      OpsAction.birthDeath,
      {'groupId': 'g1', 'type': 'mortality', 'head': '1'},
      photos: [gone, shot],
      onPhotoFailed: () => warned++,
    );
    expect(warned, 1);
    expect(await db.unsyncedRecords(), hasLength(1));
    expect(await db.pendingAttachments(), hasLength(1));
  });

  test('a photo that cannot be saved leaves the pond event saved', () async {
    final db = await openDb();
    final saved = await controller(db).queueAquaEvent(
      'c1',
      {'eventType': 'mortality'},
      holdOnRefusal: true,
      photos: [gone],
    );
    expect(saved, isFalse);
    expect(await db.unsyncedRecords(), hasLength(1));
  });

  test('discarding an entry the server may hold keeps its photo', () async {
    final db = await openDb();
    final work = controller(db);
    await death(work);
    final id = (await db.unsyncedRecords()).single.localId;
    final now = DateTime.now().toUtc();
    await db.markRetry(localId: id, retryCount: 1, nextRetryAt: now, error: 'no reply', now: now);
    await work.discardRecord(id);
    expect(await db.unsyncedRecords(), isEmpty);
    expect(await db.pendingAttachments(), hasLength(1));
  });

  test('discarding an entry that synced meanwhile keeps its photo', () async {
    final db = await openDb();
    final work = controller(db);
    await death(work);
    final id = (await db.unsyncedRecords()).single.localId;
    await db.markSynced(localId: id, syncedAt: DateTime.now().toUtc());
    await work.discardRecord(id);
    expect(await db.pendingAttachments(), hasLength(1));
  });

  testWidgets('edit and resend of a refused death keeps its values and photo', (tester) async {
    final db = (await tester.runAsync(openDb))!;
    final work = controller(db);
    await tester.runAsync(() => work.submitOp(
      OpsAction.birthDeath,
      {'groupId': 'g1', 'type': 'mortality', 'head': '2', 'note': 'bloat'},
      photos: [shot],
    ));
    final old = (await tester.runAsync(db.unsyncedRecords))!.single;
    await tester.runAsync(() => refuse(db, old.localId));
    final target = resendTarget(old)!;
    expect(target.action, OpsAction.birthDeath);

    await openForm(
      tester,
      OpsScreen(action: target.action, initial: target.initial, replaceLocalId: old.localId),
      db: db,
    );
    await tester.tap(find.text(l10n.opsSave));
    await settle(tester);

    final record = (await tester.runAsync(db.unsyncedRecords))!.single;
    expect(record.localId, isNot(old.localId));
    expect(record.payload['group'], 'g1');
    final body = record.payload['body']! as Map;
    expect(body['type'], 'mortality');
    expect(body['head'], 2);
    expect(body['note'], 'bloat');
    final photo = (await tester.runAsync(db.pendingAttachments))!.single;
    expect(photo.subjectId, record.localId);
  });

  test('refused livestock events open their matching forms', () {
    SyncRecord event(String type, {String? path, Map<String, Object?> extra = const {}}) => SyncRecord(
      localId: 'r',
      tenantId: 'o',
      farmId: 'f',
      recordType: 'livestock_event',
      payload: {
        'group': 'g1',
        'path': ?path,
        'body': {'type': type, ...extra},
      },
      createdAt: DateTime.utc(2026),
      updatedAt: DateTime.utc(2026),
      syncStatus: 'conflict',
      idempotencyKey: 'r',
    );
    expect(resendTarget(event('birth'))!.action, OpsAction.birthDeath);
    expect(resendTarget(event('mortality'))!.action, OpsAction.birthDeath);
    expect(resendTarget(event('feeding'))!.action, OpsAction.feed);
    expect(resendTarget(event('weighing', extra: {'quantity': 42}))!.action, OpsAction.weight);
    expect(resendTarget(event('weighing', extra: {'quantity': 42}))!.initial['groupId'], 'g1');
    expect(resendTarget(event('weighing', extra: {'quantity': 42}))!.initial['quantity'], '42');
    expect(resendTarget(event('output', extra: {'product': 'milk'}))!.action, OpsAction.output);
    expect(resendTarget(event('output', extra: {'product': 'milk'}))!.initial['product'], 'milk');
    expect(resendTarget(event('movement', extra: {'toPenId': 'p2'}))!.action, OpsAction.movement);
    expect(resendTarget(event('movement', extra: {'toPenId': 'p2'}))!.initial['toPenId'], 'p2');
    expect(resendTarget(event('health'))!.action, OpsAction.health);
    expect(resendTarget(event('treatment', extra: {'withdrawalDays': 7}))!.action, OpsAction.health);
    final vax = resendTarget(event('vaccination', path: '/livestock/vaccinations', extra: {'disease': 'PMK', 'vaccine': 'Aftosa'}))!;
    expect(vax.action, OpsAction.health);
    expect(vax.initial['groupId'], 'g1');
    expect(vax.initial['type'], 'vaccination');
    expect(vax.initial['disease'], 'PMK');
    expect(vax.initial['item'], 'Aftosa');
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

  testWidgets('a death whose photo is lost is saved once, with a warning', (tester) async {
    final db = await openForm(tester, deathForm, draft: {...dying('g1'), 'head': '1'}, draftKey: deathKey);
    await tester.tap(find.text(l10n.photoAdd));
    await settle(tester);
    File(shot.path).deleteSync();
    await tester.tap(find.text(l10n.opsSave));
    await settle(tester);
    expect(find.text(l10n.lossPhotoNotSaved), findsOneWidget);
    expect((await tester.runAsync(db.unsyncedRecords))!, hasLength(1));
  });

  testWidgets('saving a birth warns that the photo was not saved', (tester) async {
    await openForm(tester, deathForm, draft: {
      'groupId': 'g1',
      'type': 'birth',
      'head': '1',
      'photos': [{'path': shot.path, 'mimeType': shot.mimeType}],
    }, draftKey: deathKey);
    await tester.tap(find.text(l10n.opsSave));
    await settle(tester);
    expect(find.text(l10n.lossPhotoNotSaved), findsOneWidget);
  });

  Future<void> pickType(WidgetTester tester, String label) async {
    await tester.tap(find.byKey(const ValueKey('type#0')));
    await tester.pumpAndSettle();
    await tester.tap(find.text(label).last);
    await settle(tester);
  }

  Future<void> pickMortality(WidgetTester tester) => pickType(tester, l10n.aquaEventMortality);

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

  testWidgets('a pond photo is kept when another type is saved', (tester) async {
    final db = await openForm(tester, pondForm);
    await pickMortality(tester);
    await tester.tap(find.text(l10n.photoAdd));
    await settle(tester);
    await pickType(tester, l10n.aquaEventStocking);
    await tester.tap(find.text(l10n.opsSave));
    await settle(tester);
    expect((await tester.runAsync(db.pendingAttachments))!, isEmpty);
    await pickMortality(tester);
    expect(find.text(l10n.photoQueued(1)), findsOneWidget);
  });

  testWidgets('no pond hint with the rule off', (tester) async {
    await openForm(tester, pondForm, rules: _rulesOff);
    await pickMortality(tester);
    expect(find.text(l10n.lossPhotoHint), findsNothing);
    expect(find.text(l10n.photoAdd), findsOneWidget);
  });
}
