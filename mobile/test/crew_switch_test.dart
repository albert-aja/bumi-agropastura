import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _Store implements SecureKeyValueStore {
  final values = <String, String>{};

  @override
  Future<String?> read(String key) async => values[key];

  @override
  Future<void> write(String key, String value) async => values[key] = value;

  @override
  Future<void> deleteAll() async => values.clear();
}

Map<String, Object?> _farm(String role) => {
  'id': 'f1',
  'organization_id': 'o1',
  'code': 'A',
  'name': 'Farm',
  'timezone': 'Asia/Jakarta',
  'role': role,
  'scopes_json': '["all"]',
  'modules_json': '{}',
  'updated_at': '2027-01-01T00:00:00Z',
};

/// A signed in, set a PIN and holds a token; then B did the same on the same phone.
Future<OfflineSessionManager> _twoPeople(_Store store, DateTime now) async {
  final mgr = OfflineSessionManager(store: store, pinIterations: 1000);
  for (final (id, pin, role) in [('a', '111111', 'supervisor'), ('b', '222222', 'field_operator')]) {
    await mgr.recordOnlineAuth(userId: id, now: now);
    await mgr.saveRefreshToken('token-$id');
    await mgr.setPin(pin);
    await mgr.syncCrewProfile(userId: id, displayName: 'Person $id', farms: [_farm(role)]);
  }
  return mgr;
}

void main() {
  final now = DateTime.now().toUtc();

  test('each person keeps their own refresh token and PIN', () async {
    final store = _Store();
    final mgr = await _twoPeople(store, now);

    expect(await mgr.switchCrewWithPin('a', '111111', now), isTrue);
    expect(await mgr.readRefreshToken(), 'token-a');

    // the server replaces A's token while A works
    await mgr.saveRefreshToken('token-a2', userId: 'a');
    expect(await mgr.switchCrewWithPin('b', '222222', now), isTrue);
    expect(await mgr.readRefreshToken(), 'token-b');

    // a late answer for A must not land on B
    await mgr.saveRefreshToken('token-a3', userId: 'a');
    expect(await mgr.readRefreshToken(), 'token-b');
    expect(await mgr.switchCrewWithPin('a', '111111', now), isTrue);
    expect(await mgr.readRefreshToken(), 'token-a3');
    expect(await mgr.verifyPin('111111'), isTrue);
  });

  test('a person who never got a token leaves none behind', () async {
    final store = _Store();
    final mgr = await _twoPeople(store, now);
    await mgr.registerCrewProfile(userId: 'c', displayName: 'C', pin: '333333', now: now);

    expect(await mgr.switchCrewWithPin('c', '333333', now), isTrue);
    expect(await mgr.readRefreshToken(), isNull);
  });

  test('five wrong PINs remove that person only', () async {
    final store = _Store();
    final mgr = await _twoPeople(store, now);

    for (var i = 0; i < OfflineSessionManager.maxPinAttempts; i++) {
      expect(await mgr.switchCrewWithPin('a', '999999', now), isFalse);
    }
    expect(await mgr.switchCrewWithPin('a', '111111', now), isFalse);
    expect([for (final p in await mgr.listCrewProfiles()) p.userId], ['b']);
    expect(await mgr.cachedUserId(), 'b');
  });

  test('the grace window counts from each person\'s own sign-in', () async {
    final store = _Store();
    final mgr = await _twoPeople(store, now.subtract(const Duration(days: 30)));
    await mgr.recordOnlineAuth(userId: 'b', now: now);

    expect(await mgr.switchCrewWithPin('a', '111111', now), isFalse);
    expect(await mgr.switchCrewWithPin('b', '222222', now), isTrue);
  });

  test('signing out removes only the person who signs out', () async {
    final store = _Store();
    final mgr = await _twoPeople(store, now);

    await mgr.wipeSession();

    expect([for (final p in await mgr.listCrewProfiles()) p.userId], ['a']);
    expect(await mgr.cachedUserId(), isNull);
    expect(await mgr.readRefreshToken(), isNull);
    expect(await mgr.switchCrewWithPin('a', '111111', now), isTrue);
    expect(await mgr.readRefreshToken(), 'token-a');
  });

  test('switching changes who is signed in and hides the other person\'s queue', () async {
    sqfliteFfiInit();
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    final store = _Store();
    await _twoPeople(store, now);
    final container = ProviderContainer(
      overrides: [
        secureStoreProvider.overrideWithValue(store),
        localDatabaseProvider.overrideWith((ref) async => db),
      ],
    );
    addTearDown(container.dispose);
    final session = container.read(sessionControllerProvider.notifier);
    await pumpEventQueue();

    expect(await session.switchCrew('a', '111111'), isTrue);
    await db.enqueue(
      SyncRecord(
        localId: 'r1',
        tenantId: 'o1',
        farmId: 'f1',
        recordType: 'work_order_start',
        payload: const {'path': '/x', 'body': <String, Object?>{}},
        createdAt: now,
        updatedAt: now,
        syncStatus: 'pending',
        idempotencyKey: 'r1',
      ),
    );

    expect(await session.switchCrew('b', '999999'), isFalse);
    expect(container.read(sessionControllerProvider).userId, 'a');

    expect(await session.switchCrew('b', '222222'), isTrue);
    final b = container.read(sessionControllerProvider);
    expect((b.userId, b.displayName, b.activeFarm!.role), ('b', 'Person b', 'field_operator'));
    expect((b.queuedCount, b.othersCount), (0, 1));
    expect(await db.unsyncedRecords(), isEmpty);

    expect(await session.switchCrew('a', '111111'), isTrue);
    expect(container.read(sessionControllerProvider).activeFarm!.role, 'supervisor');
    expect([for (final r in await db.unsyncedRecords()) r.localId], ['r1']);
  });
}
