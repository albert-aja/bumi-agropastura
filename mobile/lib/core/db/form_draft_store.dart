import 'dart:convert';

import 'local_database.dart';

/// Half-typed form input, kept in the encrypted database per person so a camera
/// launch or a killed process never loses it.
class FormDraftStore {
  const FormDraftStore(this._db, this.userId);

  final LocalDatabase _db;
  final String userId;

  static const _prefix = 'draft:';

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

  /// Everyone's drafts: nothing typed survives a sign-out or a change of person.
  static Future<void> wipeAll(LocalDatabase db) => db.deleteSettingsWithPrefix(_prefix);
}
