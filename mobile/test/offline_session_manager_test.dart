import 'dart:convert';

import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:crypto/crypto.dart';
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
    await mgr.setPin('123456');

    expect(await mgr.verifyPin('123456'), isTrue);
    expect(await mgr.verifyPin('9999'), isFalse);
    expect(await mgr.canUnlockOffline(authAt.add(const Duration(hours: 11))), isTrue);
    expect(await mgr.canUnlockOffline(authAt.add(const Duration(hours: 13))), isFalse);
  });

  test('PIN is stored with a slow salted hash, not plain SHA-256', () async {
    final store = _MemStore();
    final mgr = OfflineSessionManager(store: store, pinIterations: 2000);
    await mgr.setPin('123456');

    final stored = store._data['bumi.pin_hash']!;
    expect(stored, startsWith('pbkdf2-sha256\$2000\$'));
    expect(stored, isNot(contains('123456')));
    expect(await mgr.verifyPin('123456'), isTrue);
    expect(await mgr.verifyPin('1235'), isFalse);

    // Same PIN, new salt, different hash.
    final other = _MemStore();
    await OfflineSessionManager(store: other, pinIterations: 2000).setPin('123456');
    expect(other._data['bumi.pin_hash'], isNot(stored));
  });

  test('an old single-pass PIN still opens once and is upgraded', () async {
    final store = _MemStore();
    const salt = 'old-salt';
    store._data['bumi.pin_salt'] = salt;
    store._data['bumi.pin_hash'] =
        sha256.convert(utf8.encode('$salt::4321')).toString();
    final mgr = OfflineSessionManager(store: store, pinIterations: 2000);

    expect(await mgr.hasPin(), isTrue);
    expect(await mgr.verifyPin('0000'), isFalse);
    expect(await mgr.verifyPin('4321'), isTrue);
    expect(store._data['bumi.pin_hash'], startsWith('pbkdf2-sha256\$2000\$'));
    expect(await mgr.verifyPin('4321'), isTrue);
    expect(await mgr.verifyPin('0000'), isFalse);
  });

  test('a new PIN needs exactly six digits', () async {
    final mgr = OfflineSessionManager(store: _MemStore(), pinIterations: 1000);
    for (final bad in ['1234', '12345', '1234567', '12345a']) {
      await expectLater(mgr.setPin(bad), throwsArgumentError, reason: bad);
    }
    expect(await mgr.hasPin(), isFalse);
    await mgr.setPin('123456');
    expect(await mgr.verifyPin('123456'), isTrue);
  });

  test('biometric flag needs a PIN and dies with the PIN', () async {
    final mgr = OfflineSessionManager(store: _MemStore(), graceHours: 12);
    await mgr.recordOnlineAuth(userId: 'u-1', now: DateTime.utc(2026, 4, 1, 6));

    expect(await mgr.biometricEnabled(), isFalse);
    expect(() => mgr.setBiometricEnabled(true), throwsStateError);

    await mgr.setPin('123456');
    await mgr.setBiometricEnabled(true);
    expect(await mgr.biometricEnabled(), isTrue);

    // Changing the PIN keeps the choice.
    await mgr.setPin('654321');
    expect(await mgr.biometricEnabled(), isTrue);

    await mgr.setBiometricEnabled(false);
    expect(await mgr.biometricEnabled(), isFalse);

    // Five wrong tries remove the PIN and with it the shortcut.
    await mgr.setBiometricEnabled(true);
    for (var i = 0; i < OfflineSessionManager.maxPinAttempts; i++) {
      await mgr.verifyPin('0000');
    }
    expect(await mgr.hasPin(), isFalse);
    expect(await mgr.biometricEnabled(), isFalse);
    await mgr.setPin('123456');
    expect(await mgr.biometricEnabled(), isFalse);
  });

  test('sign-out wipe keeps only the database key', () async {
    final store = _MemStore();
    final mgr = OfflineSessionManager(store: store, pinIterations: 1000);
    await mgr.recordOnlineAuth(userId: 'u-1', now: DateTime.utc(2026, 4, 1, 6));
    await mgr.setPin('123456');
    await mgr.saveRefreshToken('ref-secret');
    await store.write(OfflineSessionManager.dbKeyName, 'abc123');

    await mgr.wipeSession();

    expect(store._data.keys, [OfflineSessionManager.dbKeyName]);
    expect(store._data[OfflineSessionManager.dbKeyName], 'abc123');
    expect(await mgr.hasPin(), isFalse);
    expect(await mgr.readRefreshToken(), isNull);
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
