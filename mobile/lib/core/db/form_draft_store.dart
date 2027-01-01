import 'dart:convert';

import 'local_database.dart';

/// Half-typed form input, kept in the encrypted database per person so a camera
/// launch or a killed process never loses it.
class FormDraftStore {
  const FormDraftStore(this._db, this.userId);

  final LocalDatabase _db;
  final String userId;

  static const _prefix = 'draft:';
  static const _pendingPhoto = 'pending_photo';

  String _key(String formKey) => '$_prefix$userId:$formKey';

  Future<void> save(String formKey, Map<String, Object?> data) =>
      _db.setSetting(_key(formKey), jsonEncode(data));

  Future<Map<String, Object?>?> read(String formKey) async {
    final raw = await _db.getSetting(_key(formKey));
    if (raw == null) return null;
    try {
      return Map<String, Object?>.from(jsonDecode(raw) as Map);
    } catch (_) {
      return null;
    }
  }

  Future<void> clear(String formKey) => _db.deleteSetting(_key(formKey));

  /// Android hands a photo back after killing the app without saying who asked for it.
  Future<void> markPhotoPending(String formKey) => _db.setSetting(_key(_pendingPhoto), formKey);

  /// True, once, if [formKey] is the form that opened the camera.
  Future<bool> takePendingPhoto(String formKey) async {
    if (await _db.getSetting(_key(_pendingPhoto)) != formKey) return false;
    await clearPendingPhoto();
    return true;
  }

  Future<void> clearPendingPhoto() => _db.deleteSetting(_key(_pendingPhoto));

  /// Everyone's drafts: nothing typed survives a sign-out or a change of person.
  static Future<void> wipeAll(LocalDatabase db) => db.deleteSettingsWithPrefix(_prefix);
}

/// Remembers the last submitted entry per user & form so field workers can
/// pre-fill yesterday's values with one tap.
///
/// Strips volatile/unique keys (timestamps, idempotency keys, photo paths)
/// and preserves `null` for blank numeric inputs (never coerced to `0`).
class LastEntryStore {
  const LastEntryStore(this._db, this.userId);

  final LocalDatabase _db;
  final String userId;

  static const _prefix = 'last_entry:';
  static const _strippedKeys = {
    'idempotencyKey',
    'idempotency_key',
    'recordedAt',
    'recorded_at',
    'occurredAt',
    'occurred_at',
    'createdAt',
    'created_at',
    'photo',
    'photos',
    'photoPath',
    'attachments',
  };

  String _key(String formKey) => '$_prefix$userId:$formKey';

  Future<void> save(String formKey, Map<String, Object?> data) {
    final cleaned = <String, Object?>{};
    for (final entry in data.entries) {
      if (_strippedKeys.contains(entry.key)) continue;
      cleaned[entry.key] = entry.value;
    }
    return _db.setSetting(_key(formKey), jsonEncode(cleaned));
  }

  Future<Map<String, Object?>?> read(String formKey) async {
    final raw = await _db.getSetting(_key(formKey));
    if (raw == null) return null;
    try {
      return Map<String, Object?>.from(jsonDecode(raw) as Map);
    } catch (_) {
      return null;
    }
  }

  Future<void> clear(String formKey) => _db.deleteSetting(_key(formKey));

  /// Clear all remembered entries on sign-out or user switch.
  static Future<void> wipeAll(LocalDatabase db) =>
      db.deleteSettingsWithPrefix(_prefix);
}
