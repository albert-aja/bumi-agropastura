import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_engine.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_progress_store.dart';
import 'package:bumi_mobile/features/work/drill_sharing.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _FakeApiClient extends ApiClient {
  _FakeApiClient({this.mineResponse = const {'sharing': false, 'badges': []}})
    : super(baseUrl: 'http://localhost', tokenProvider: () async => null);

  Map<String, dynamic> mineResponse;
  int mineCalls = 0;

  @override
  Future<Map<String, dynamic>> getMyFieldDrills(String farmId) async {
    mineCalls++;
    return mineResponse;
  }
}

class _FakeSession extends SessionController {
  _FakeSession(
    super.ref, {
    required SessionState initial,
    required this._api,
  }) {
    state = initial;
  }

  final _FakeApiClient _api;

  @override
  ApiClient get apiClient => _api;
}

class _FakeWork extends FieldWorkController {
  _FakeWork(super.ref, this.db) {
    state = const FieldWorkState();
  }

  final LocalDatabase db;
  final List<(String type, Map<String, Object?> body)> queued = [];

  @override
  Future<void> queueDrillSharing(bool enabled) async {
    queued.add((fieldDrillSharingType, {'enabled': enabled}));
    final now = DateTime.now().toUtc();
    await db.enqueue(
      SyncRecord(
        localId: 'share-${queued.length}',
        tenantId: 'org-1',
        farmId: 'farm-1',
        recordType: fieldDrillSharingType,
        payload: {
          'group': 'field_drills',
          'path': '/farms/farm-1/field-drills/sharing',
          'body': {'enabled': enabled},
          'holdOnRefusal': false,
        },
        createdAt: now,
        updatedAt: now,
        syncStatus: 'pending',
        idempotencyKey: 'share-${queued.length}',
      ),
    );
  }

  @override
  Future<void> queueDrillBadges(List<Map<String, Object?>> badges) async {
    queued.add((fieldDrillBadgesType, {'badges': badges}));
    final now = DateTime.now().toUtc();
    await db.enqueue(
      SyncRecord(
        localId: 'badges-${queued.length}',
        tenantId: 'org-1',
        farmId: 'farm-1',
        recordType: fieldDrillBadgesType,
        payload: {
          'group': 'field_drills',
          'path': '/farms/farm-1/field-drills/badges',
          'body': {'badges': badges},
          'holdOnRefusal': false,
        },
        createdAt: now,
        updatedAt: now,
        syncStatus: 'pending',
        idempotencyKey: 'badges-${queued.length}',
      ),
    );
  }
}

class _FakeProgress extends DrillProgressController {
  _FakeProgress(super.ref, Map<String, DrillProgress> initial) {
    state = initial;
  }

  @override
  Future<void> refresh() async {}
}

BootstrapFarm _farm() => const BootstrapFarm(
  id: 'farm-1',
  organizationId: 'org-1',
  code: 'F1',
  name: 'Alpha Farm',
  timezone: 'Asia/Jakarta',
  role: 'field_operator',
  scopes: ['field_ops'],
  enabledModules: {'field_ops': true},
);

SessionState _session({
  String userId = 'user-1',
  bool online = true,
}) => SessionState(
  isAuthenticated: true,
  userId: userId,
  isOnline: online,
  farms: [_farm()],
  activeFarmId: 'farm-1',
);

void main() {
  setUpAll(() {
    sqfliteFfiInit();
  });

  Future<LocalDatabase> openTestDb(String owner) async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    db.owner = owner;
    return db;
  }

  test(
    'sharing is off for a new user and nothing is queued when a badge is earned',
    () async {
      final db = await openTestDb('user-1');
      final api = _FakeApiClient();
      final c = ProviderContainer(
        overrides: [
          localDatabaseProvider.overrideWith((ref) async => db),
          sessionControllerProvider.overrideWith(
            (ref) => _FakeSession(ref, initial: _session(), api: api),
          ),
          fieldWorkProvider.overrideWith((ref) => _FakeWork(ref, db)),
          drillProgressProvider.overrideWith(
            (ref) => _FakeProgress(ref, const {}),
          ),
        ],
      );
      addTearDown(c.dispose);
      addTearDown(db.close);

      expect(c.read(drillSharingProvider), isFalse);
      await c.read(drillSharingProvider.notifier).refresh();
      await c.read(drillSharingProvider.notifier).onBadgesChanged({
        'safe_spraying': DrillProgress(
          drillId: 'safe_spraying',
          bestScore: 3,
          totalQuestions: 3,
          passed: true,
          completedAt: DateTime.utc(2026, 4, 1, 8),
        ),
      });
      expect(await db.pendingRecords(now: DateTime.now().toUtc()), isEmpty);
    },
  );

  test('turning on queues sharing then earned badges only', () async {
    final db = await openTestDb('user-1');
    final api = _FakeApiClient();
    final c = ProviderContainer(
      overrides: [
        localDatabaseProvider.overrideWith((ref) async => db),
        sessionControllerProvider.overrideWith(
          (ref) => _FakeSession(ref, initial: _session(), api: api),
        ),
        fieldWorkProvider.overrideWith((ref) => _FakeWork(ref, db)),
        drillProgressProvider.overrideWith(
          (ref) => _FakeProgress(ref, {
            'safe_spraying': DrillProgress(
              drillId: 'safe_spraying',
              bestScore: 3,
              totalQuestions: 3,
              passed: true,
              completedAt: DateTime.utc(2026, 4, 1, 8),
            ),
            'paddy_drying': DrillProgress(
              drillId: 'paddy_drying',
              bestScore: 2,
              totalQuestions: 3,
              passed: false,
              completedAt: DateTime.utc(2026, 4, 1, 9),
            ),
          }),
        ),
      ],
    );
    addTearDown(c.dispose);
    addTearDown(db.close);

    await c.read(drillSharingProvider.notifier).setSharing(true);
    expect(c.read(drillSharingProvider), isTrue);

    final pending = await db.pendingRecords(now: DateTime.now().toUtc());
    expect(pending.map((r) => r.recordType).toList(), [
      fieldDrillSharingType,
      fieldDrillBadgesType,
    ]);
    final body = pending[1].payload['body']! as Map<String, Object?>;
    final badges = body['badges']! as List<Object?>;
    expect(badges.length, 1);
    expect(
      (badges.first! as Map<String, Object?>)['drillId'],
      'safe_spraying',
    );
  });

  test('earning a badge while sharing queues one badge upload', () async {
    final db = await openTestDb('user-1');
    final api = _FakeApiClient();
    final c = ProviderContainer(
      overrides: [
        localDatabaseProvider.overrideWith((ref) async => db),
        sessionControllerProvider.overrideWith(
          (ref) => _FakeSession(ref, initial: _session(), api: api),
        ),
        fieldWorkProvider.overrideWith((ref) => _FakeWork(ref, db)),
        drillProgressProvider.overrideWith(
          (ref) => _FakeProgress(ref, const {}),
        ),
      ],
    );
    addTearDown(c.dispose);
    addTearDown(db.close);

    await c.read(drillSharingProvider.notifier).setSharing(true);
    await c.read(drillSharingProvider.notifier).onBadgesChanged({
      'paddy_drying': DrillProgress(
        drillId: 'paddy_drying',
        bestScore: 3,
        totalQuestions: 3,
        passed: true,
        completedAt: DateTime.utc(2026, 4, 2, 8),
      ),
    });

    final pending = await db.pendingRecords(now: DateTime.now().toUtc());
    expect(pending.map((r) => r.recordType).toList(), [
      fieldDrillSharingType,
      fieldDrillBadgesType,
    ]);
  });

  test('turning off queues sharing false after earlier uploads', () async {
    final db = await openTestDb('user-1');
    final api = _FakeApiClient();
    final c = ProviderContainer(
      overrides: [
        localDatabaseProvider.overrideWith((ref) async => db),
        sessionControllerProvider.overrideWith(
          (ref) => _FakeSession(ref, initial: _session(), api: api),
        ),
        fieldWorkProvider.overrideWith((ref) => _FakeWork(ref, db)),
        drillProgressProvider.overrideWith(
          (ref) => _FakeProgress(ref, {
            'safe_spraying': DrillProgress(
              drillId: 'safe_spraying',
              bestScore: 3,
              totalQuestions: 3,
              passed: true,
              completedAt: DateTime.utc(2026, 4, 1, 8),
            ),
          }),
        ),
      ],
    );
    addTearDown(c.dispose);
    addTearDown(db.close);

    await c.read(drillSharingProvider.notifier).setSharing(true);
    await c.read(drillSharingProvider.notifier).setSharing(false);
    expect(c.read(drillSharingProvider), isFalse);

    final pending = await db.pendingRecords(now: DateTime.now().toUtc());
    expect(pending.map((r) => r.recordType).toList(), [
      fieldDrillSharingType,
      fieldDrillBadgesType,
      fieldDrillSharingType,
    ]);
    final lastBody = pending.last.payload['body']! as Map<String, Object?>;
    expect(lastBody['enabled'], isFalse);
  });

  test('wipe removes the setting, and the next user starts off', () async {
    final db = await openTestDb('user-1');
    await DrillSharingStore.save(db, 'user-1', 'farm-1', true);
    expect(await DrillSharingStore.load(db, 'user-1', 'farm-1'), isTrue);

    await DrillSharingStore.wipeForUser(db, 'user-1');
    expect(await DrillSharingStore.load(db, 'user-1', 'farm-1'), isFalse);
    expect(await DrillSharingStore.load(db, 'user-2', 'farm-1'), isFalse);
    await db.close();
  });

  test(
    'syncFromServer takes /mine unless a field_drill_sharing record is still queued',
    () async {
      final db = await openTestDb('user-1');
      final api = _FakeApiClient(
        mineResponse: const {'sharing': true, 'badges': []},
      );
      final c = ProviderContainer(
        overrides: [
          localDatabaseProvider.overrideWith((ref) async => db),
          sessionControllerProvider.overrideWith(
            (ref) => _FakeSession(ref, initial: _session(), api: api),
          ),
          fieldWorkProvider.overrideWith((ref) => _FakeWork(ref, db)),
          drillProgressProvider.overrideWith(
            (ref) => _FakeProgress(ref, const {}),
          ),
        ],
      );
      addTearDown(c.dispose);
      addTearDown(db.close);

      await c.read(drillSharingProvider.notifier).syncFromServer();
      expect(api.mineCalls, 1);
      expect(c.read(drillSharingProvider), isTrue);

      // Now user turns sharing off locally (queued); server still says true.
      await c.read(drillSharingProvider.notifier).setSharing(false);
      await c.read(drillSharingProvider.notifier).syncFromServer();
      expect(c.read(drillSharingProvider), isFalse);
    },
  );
}
