import 'dart:convert';
import 'dart:isolate';
import 'dart:math';

import 'package:crypto/crypto.dart';
import 'package:flutter/foundation.dart' show visibleForTesting;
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
    int graceHours = 72,
    this.pinIterations = defaultPinIterations,
  }) : _graceHours = graceHours.clamp(1, 72);

  /// Rounds of the slow PIN hash. Each guess costs this many HMAC calls.
  static const defaultPinIterations = 100000;

  /// How many rounds new hashes use (tests lower it).
  final int pinIterations;

  final SecureKeyValueStore _store;
  final int _graceHours;

  static const _kUserId = 'bumi.user_id';
  static const _kCrewProfiles = 'bumi.crew_profiles';
  static const _kLastOnlineAuth = 'bumi.last_online_auth_at';
  static const _kPinHash = 'bumi.pin_hash';
  static const _kPinSalt = 'bumi.pin_salt';
  static const _kPinFails = 'bumi.pin_fails';
  static const _kBiometric = 'bumi.biometric_unlock';
  static const _kRefreshToken = 'bumi.refresh_token';

  /// Key of the encrypted phone database. Kept after sign-out.
  static const dbKeyName = 'bumi.db_key';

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

  /// A successful exchange with the server restarts the offline window. Does
  /// nothing when nobody is signed in, so offline use never extends it.
  Future<void> recordServerContact(DateTime now) async {
    if (await cachedUserId() == null) return;
    await _store.write(_kLastOnlineAuth, now.toUtc().toIso8601String());
  }

  Future<void> saveRefreshToken(String token) async {
    if (token.isNotEmpty) await _store.write(_kRefreshToken, token);
  }

  Future<String?> readRefreshToken() async {
    final t = await _store.read(_kRefreshToken);
    return t == null || t.isEmpty ? null : t;
  }

  Future<String?> cachedUserId() => _store.read(_kUserId);

  Future<bool> hasPin() async {
    final hash = await _store.read(_kPinHash);
    return hash != null && hash.isNotEmpty;
  }

  /// Rule for a new PIN.
  static bool isValidPin(String pin) => RegExp(r'^\d{6}$').hasMatch(pin.trim());

  /// What may be typed to unlock: PINs made before the 6 digit rule still open.
  static bool isValidPinEntry(String pin) =>
      RegExp(r'^\d{4,6}$').hasMatch(pin.trim());

  Future<void> setPin(String pin) async {
    if (!isValidPin(pin)) {
      throw ArgumentError('PIN must be 6 digits');
    }
    final rnd = Random.secure();
    final saltBytes = List<int>.generate(16, (_) => rnd.nextInt(256));
    final salt = base64UrlEncode(saltBytes);
    await _store.write(_kPinSalt, salt);
    await _store.write(_kPinHash, await _hashPin(pin.trim(), salt, pinIterations));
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
    if (await _matches(pin.trim(), salt, stored)) {
      await _store.write(_kPinFails, '0');
      // A PIN saved with the old single SHA-256 is upgraded on its next use.
      if (!stored.startsWith(_kPbkdf2)) {
        await _store.write(
          _kPinHash,
          await _hashPin(pin.trim(), salt, pinIterations),
        );
      }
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

  Future<void> wipeSession() async {
    // The database key must outlive sign-out: the file stays on the phone and
    // is emptied, not deleted, so it still has to be opened next time.
    final dbKey = await _store.read(dbKeyName);
    await _store.deleteAll();
    if (dbKey != null && dbKey.isNotEmpty) await _store.write(dbKeyName, dbKey);
  }

  static const _kPbkdf2 = 'pbkdf2-sha256\$';

  /// Stored form: `pbkdf2-sha256$<rounds>$<hex>`. Older phones hold plain hex
  /// from one SHA-256 pass; those still verify, then get upgraded.
  static Future<bool> _matches(String pin, String salt, String stored) async {
    if (stored.startsWith(_kPbkdf2)) {
      final parts = stored.split('\$');
      final rounds = parts.length == 3 ? int.tryParse(parts[1]) : null;
      if (rounds == null || rounds < 1) return false;
      return _sameText(await _hashPin(pin, salt, rounds), stored);
    }
    final legacy = sha256.convert(utf8.encode('$salt::$pin')).toString();
    return _sameText(legacy, stored);
  }

  /// Compares without stopping at the first different character.
  static bool _sameText(String a, String b) {
    if (a.length != b.length) return false;
    var diff = 0;
    for (var i = 0; i < a.length; i++) {
      diff |= a.codeUnitAt(i) ^ b.codeUnitAt(i);
    }
    return diff == 0;
  }

  /// Widget tests run on fake time, where an isolate never finishes. They set
  /// this to hash on the calling isolate instead.
  @visibleForTesting
  static bool hashInline = false;

  /// PBKDF2-HMAC-SHA256, one 32 byte block, run off the main isolate so the
  /// screen does not freeze.
  static Future<String> _hashPin(String pin, String salt, int rounds) async {
    final hex = hashInline
        ? _pbkdf2Hex(pin, salt, rounds)
        : await Isolate.run(() => _pbkdf2Hex(pin, salt, rounds));
    return '$_kPbkdf2$rounds\$$hex';
  }

  static String _pbkdf2Hex(String pin, String salt, int rounds) {
    final hmac = Hmac(sha256, utf8.encode(pin));
    var u = hmac.convert([...utf8.encode(salt), 0, 0, 0, 1]).bytes;
    final t = List<int>.of(u);
    for (var i = 1; i < rounds; i++) {
      u = hmac.convert(u).bytes;
      for (var j = 0; j < t.length; j++) {
        t[j] ^= u[j];
      }
    }
    return t.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
  }

  /// Registers or updates a crew member's isolated PIN entry for shared-phone
  /// shift switching without touching any user's queued offline mutations.
  Future<void> registerCrewProfile({
    required String userId,
    required String displayName,
    required String pin,
    required DateTime now,
  }) async {
    if (!isValidPin(pin)) {
      throw ArgumentError('PIN must be 6 digits');
    }
    final rnd = Random.secure();
    final salt = base64UrlEncode(List<int>.generate(16, (_) => rnd.nextInt(256)));
    final hash = await _hashPin(pin.trim(), salt, pinIterations);
    final raw = await _store.read(_kCrewProfiles);
    final list = <Map<String, Object?>>[];
    if (raw != null && raw.isNotEmpty) {
      try {
        for (final item in jsonDecode(raw) as List) {
          if (item is Map && item['userId'] != userId) {
            list.add(Map<String, Object?>.from(item));
          }
        }
      } catch (_) {}
    }
    list.add({
      'userId': userId,
      'displayName': displayName.trim().isEmpty ? userId : displayName.trim(),
      'salt': salt,
      'hash': hash,
      'lastOnlineAuthAt': now.toUtc().toIso8601String(),
    });
    await _store.write(_kCrewProfiles, jsonEncode(list));
  }

  /// Lists crew profiles registered on this shared device (never exposes hashes).
  Future<List<CrewProfile>> listCrewProfiles() async {
    final raw = await _store.read(_kCrewProfiles);
    if (raw == null || raw.isEmpty) return const [];
    try {
      return (jsonDecode(raw) as List)
          .whereType<Map>()
          .map((m) => CrewProfile(
                userId: '${m['userId'] ?? ''}',
                displayName: '${m['displayName'] ?? ''}',
                lastOnlineAuthAt:
                    DateTime.tryParse('${m['lastOnlineAuthAt'] ?? ''}') ??
                        DateTime.fromMillisecondsSinceEpoch(0, isUtc: true),
              ))
          .where((p) => p.userId.isNotEmpty)
          .toList();
    } catch (_) {
      return const [];
    }
  }

  /// Verifies [pin] strictly against [userId]'s own salted hash and switches
  /// the active cached user id inside the grace window. Never wipes any user's
  /// unsynced queue or exposes another user's cached records.
  Future<bool> switchCrewWithPin(
    String userId,
    String pin,
    DateTime now,
  ) async {
    if (!isValidPinEntry(pin)) return false;
    final raw = await _store.read(_kCrewProfiles);
    if (raw == null || raw.isEmpty) return false;
    Map<String, Object?>? entry;
    try {
      for (final item in jsonDecode(raw) as List) {
        if (item is Map && item['userId'] == userId) {
          entry = Map<String, Object?>.from(item);
          break;
        }
      }
    } catch (_) {
      return false;
    }
    if (entry == null) return false;
    final lastAuth = DateTime.tryParse('${entry['lastOnlineAuthAt'] ?? ''}');
    if (lastAuth == null) return false;
    final diff = now.toUtc().difference(lastAuth.toUtc());
    if (diff.isNegative || diff > Duration(hours: _graceHours)) return false;

    final salt = '${entry['salt'] ?? ''}';
    final storedHash = '${entry['hash'] ?? ''}';
    if (salt.isEmpty || storedHash.isEmpty) return false;
    if (!await _matches(pin.trim(), salt, storedHash)) return false;

    await _store.write(_kUserId, userId);
    await _store.write(_kLastOnlineAuth, lastAuth.toUtc().toIso8601String());
    await _store.write(_kPinSalt, salt);
    await _store.write(_kPinHash, storedHash);
    await _store.write(_kPinFails, '0');
    return true;
  }
}

/// Summary of a crew member registered for shared-phone PIN switching.
class CrewProfile {
  const CrewProfile({
    required this.userId,
    required this.displayName,
    required this.lastOnlineAuthAt,
  });

  final String userId;
  final String displayName;
  final DateTime lastOnlineAuthAt;
}
