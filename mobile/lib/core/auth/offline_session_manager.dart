import 'dart:convert';
import 'dart:math';

import 'package:crypto/crypto.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

/// Abstraction over OS keystore (Android Keystore / iOS Keychain) for testability.
abstract class SecureKeyValueStore {
  Future<String?> read(String key);
  Future<void> write(String key, String value);
  Future<void> deleteAll();
}

class FlutterSecureKeyValueStore implements SecureKeyValueStore {
  FlutterSecureKeyValueStore([FlutterSecureStorage? storage])
      : _storage = storage ?? const FlutterSecureStorage();

  final FlutterSecureStorage _storage;

  @override
  Future<String?> read(String key) => _storage.read(key: key);

  @override
  Future<void> write(String key, String value) =>
      _storage.write(key: key, value: value);

  @override
  Future<void> deleteAll() => _storage.deleteAll();
}

/// Offline shift unlock & safe logout policy.
/// - Allows local PIN unlock of cached SQLite session only within [graceHours]
///   since the last verified online sign-in (default 12h, clamped max 24h).
/// - Never bypasses backend JWT authentication when flushing queued mutations.
class OfflineSessionManager {
  OfflineSessionManager({
    required this._store,
    int graceHours = 12,
  }) : _graceHours = graceHours.clamp(1, 24);

  final SecureKeyValueStore _store;
  final int _graceHours;

  static const _kUserId = 'bumi.user_id';
  static const _kLastOnlineAuth = 'bumi.last_online_auth_at';
  static const _kPinHash = 'bumi.pin_hash';
  static const _kPinSalt = 'bumi.pin_salt';
  static const _kPinFails = 'bumi.pin_fails';
  static const _kBiometric = 'bumi.biometric_unlock';

  /// Wrong tries in a row before the PIN is removed.
  static const maxPinAttempts = 5;

  Future<void> recordOnlineAuth({
    required String userId,
    required DateTime now,
  }) async {
    final previous = await cachedUserId();
    // A PIN belongs to the person who made it.
    if (previous != null && previous != userId) await clearPin();
    await _store.write(_kUserId, userId);
    await _store.write(_kLastOnlineAuth, now.toUtc().toIso8601String());
  }

  Future<String?> cachedUserId() => _store.read(_kUserId);

  Future<bool> hasPin() async {
    final hash = await _store.read(_kPinHash);
    return hash != null && hash.isNotEmpty;
  }

  static bool isValidPin(String pin) =>
      RegExp(r'^\d{4,6}$').hasMatch(pin.trim());

  Future<void> setPin(String pin) async {
    if (!isValidPin(pin)) {
      throw ArgumentError('PIN must be 4 to 6 digits');
    }
    final rnd = Random.secure();
    final saltBytes = List<int>.generate(16, (_) => rnd.nextInt(256));
    final salt = base64UrlEncode(saltBytes);
    await _store.write(_kPinSalt, salt);
    await _store.write(_kPinHash, _hashPin(pin.trim(), salt));
    await _store.write(_kPinFails, '0');
  }

  Future<void> clearPin() async {
    await _store.write(_kPinHash, '');
    await _store.write(_kPinSalt, '');
    await _store.write(_kPinFails, '0');
    await _store.write(_kBiometric, '');
  }

  /// Fingerprint or face as a shortcut for the PIN. Needs a PIN to exist.
  Future<bool> biometricEnabled() async =>
      await hasPin() && await _store.read(_kBiometric) == '1';

  Future<void> setBiometricEnabled(bool on) async {
    if (on && !await hasPin()) {
      throw StateError('Set a PIN before turning on biometric unlock');
    }
    await _store.write(_kBiometric, on ? '1' : '');
  }

  Future<bool> verifyPin(String pin) async {
    final salt = await _store.read(_kPinSalt);
    final stored = await _store.read(_kPinHash);
    if (salt == null || stored == null || stored.isEmpty) return false;
    if (_hashPin(pin.trim(), salt) == stored) {
      await _store.write(_kPinFails, '0');
      return true;
    }
    final fails = (int.tryParse(await _store.read(_kPinFails) ?? '') ?? 0) + 1;
    if (fails >= maxPinAttempts) {
      await clearPin();
    } else {
      await _store.write(_kPinFails, '$fails');
    }
    return false;
  }

  Future<bool> canUnlockOffline(DateTime now) async {
    final userId = await cachedUserId();
    final lastAuthRaw = await _store.read(_kLastOnlineAuth);
    final pinConfigured = await hasPin();
    if (userId == null || lastAuthRaw == null || !pinConfigured) return false;

    final lastAuth = DateTime.tryParse(lastAuthRaw);
    if (lastAuth == null) return false;
    final age = now.toUtc().difference(lastAuth.toUtc());
    return !age.isNegative && age <= Duration(hours: _graceHours);
  }

  /// Logout safety gate: blocks silent discard when outbound records remain unsynced.
  bool canLogoutSafely(int unsyncedCount) => unsyncedCount == 0;

  Future<void> wipeSession() => _store.deleteAll();

  static String _hashPin(String pin, String salt) {
    final digest = sha256.convert(utf8.encode('$salt::$pin'));
    return digest.toString();
  }
}
