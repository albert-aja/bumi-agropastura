import 'dart:async';

import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

/// Answers the queue count only when the test says so.
class _SlowDb implements LocalDatabase {
  final waiting = <Completer<int>>[];

  @override
  String owner = '';

  @override
  Future<int> unsyncedCount() {
    final c = Completer<int>();
    waiting.add(c);
    return c.future;
  }

  @override
  dynamic noSuchMethod(Invocation i) => switch (i.memberName) {
    #conflictCount || #othersUnsyncedCount => Future<int>.value(0),
    #readCachedFarms => Future.value(<Map<String, Object?>>[
      {
        'id': 'f1',
        'organization_id': 'o1',
        'code': 'A',
        'name': 'Farm',
        'timezone': 'Asia/Jakarta',
        'role': 'field_operator',
        'scopes_json': '[]',
        'modules_json': '{}',
      },
    ]),
    #readCachedZones => Future.value(<Map<String, Object?>>[{}, {}]),
    #readCachedAlerts => Future.value(<Map<String, Object?>>[]),
    #getSetting => Future<String?>.value(),
    #setSetting => Future<void>.value(),
    #readForecast => Future.value(null),
    _ => super.noSuchMethod(i),
  };
}

class _Store implements SecureKeyValueStore {
  final values = <String, String>{};

  @override
  Future<String?> read(String key) async => values[key];

  @override
  Future<void> write(String key, String value) async => values[key] = value;

  @override
  Future<void> deleteAll() async => values.clear();
}

void main() {
  late _SlowDb db;
  late SessionController session;
  late ProviderContainer container;

  setUp(() async {
    db = _SlowDb();
    container = ProviderContainer(
      overrides: [
        secureStoreProvider.overrideWithValue(_Store()),
        localDatabaseProvider.overrideWith((ref) async => db),
      ],
    );
    session = container.read(sessionControllerProvider.notifier);
    await pumpEventQueue();
  });

  tearDown(() => container.dispose());

  SessionState state() => container.read(sessionControllerProvider);

  Future<void> answerNext() async {
    db.waiting.removeAt(0).complete(1);
    await pumpEventQueue();
  }

  test('a count refresh keeps what changed while it waited', () async {
    final before = state().locale;
    final done = session.refreshCounts();
    await pumpEventQueue();
    session.toggleLocale();
    await answerNext();
    await done;
    expect(state().locale, isNot(before));
    expect(state().queuedCount, 1);
  });

  test('an offline unlock keeps what changed while it waited', () async {
    final before = state().locale;
    final done = session.completeOfflineUnlock();
    await pumpEventQueue();
    session.toggleLocale(); // during the unlock's own count
    final changed = state().locale;
    await answerNext();
    expect(state().locale, changed, reason: 'first write');
    session.toggleLocale(); // during the cached farm load
    await answerNext();
    await done;
    expect(state().locale, before);
    expect(state().zonesCount, 2);
  });
}
