import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:flutter_test/flutter_test.dart';

class _MemStore implements SecureKeyValueStore {
  final Map<String, String> _data = {};

  @override
  Future<void> deleteAll() async => _data.clear();

  @override
  Future<String?> read(String key) async => _data[key];

  @override
  Future<void> write(String key, String value) async => _data[key] = value;
}

void main() {
  test('PIN unlock allowed within 12h grace window and blocked after expiry', () async {
    final store = _MemStore();
    final mgr = OfflineSessionManager(store: store, graceHours: 12);
    final authAt = DateTime.utc(2026, 4, 1, 6, 0);

    await mgr.recordOnlineAuth(userId: 'u-1', now: authAt);
    await mgr.setPin('1234');

    expect(await mgr.verifyPin('1234'), isTrue);
    expect(await mgr.verifyPin('9999'), isFalse);
    expect(await mgr.canUnlockOffline(authAt.add(const Duration(hours: 11))), isTrue);
    expect(await mgr.canUnlockOffline(authAt.add(const Duration(hours: 13))), isFalse);
  });

  test('logout guard blocks silent discard when unsynced records exist and wipes cleanly', () async {
    final store = _MemStore();
    final mgr = OfflineSessionManager(store: store, graceHours: 12);
    await mgr.recordOnlineAuth(userId: 'u-1', now: DateTime.utc(2026, 4, 1, 6, 0));

    expect(mgr.canLogoutSafely(2), isFalse);
    expect(mgr.canLogoutSafely(0), isTrue);

    await mgr.wipeSession();
    expect(await mgr.cachedUserId(), isNull);
  });
}
