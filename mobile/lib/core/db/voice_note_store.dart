import 'dart:convert';

import 'local_database.dart';

/// Metadata for a short offline voice note attached to a field draft.
/// Actual native microphone capture is abstracted via [VoiceRecorder] so the
/// app builds cleanly until a native audio plugin is approved and bundled.
class VoiceNoteMeta {
  const VoiceNoteMeta({
    required this.id,
    required this.label,
    required this.durationSec,
    required this.byteSize,
    this.filePath,
    this.transcript,
    required this.createdAt,
  });

  static const int maxDurationSec = 60;
  static const int maxByteSize = 2 * 1024 * 1024; // 2 MB

  final String id;
  final String label;
  final int durationSec;
  final int byteSize;
  final String? filePath;
  final String? transcript;
  final DateTime createdAt;

  bool get withinLimits =>
      durationSec >= 0 &&
      durationSec <= maxDurationSec &&
      byteSize >= 0 &&
      byteSize <= maxByteSize;

  Map<String, Object?> toJson() => {
        'id': id,
        'label': label,
        'durationSec': durationSec,
        'byteSize': byteSize,
        'filePath': filePath,
        'transcript': transcript,
        'createdAt': createdAt.toUtc().toIso8601String(),
      };

  factory VoiceNoteMeta.fromJson(Map<String, Object?> json) => VoiceNoteMeta(
        id: json['id']! as String,
        label: json['label'] as String? ?? '',
        durationSec: (json['durationSec'] as num?)?.toInt() ?? 0,
        byteSize: (json['byteSize'] as num?)?.toInt() ?? 0,
        filePath: json['filePath'] as String?,
        transcript: json['transcript'] as String?,
        createdAt: DateTime.tryParse(json['createdAt'] as String? ?? '') ??
            DateTime.fromMillisecondsSinceEpoch(0, isUtc: true),
      );
}

abstract class VoiceRecorder {
  Future<bool> isSupported();
  Future<VoiceNoteMeta?> recordOnce({required String label});
}

class UnavailableVoiceRecorder implements VoiceRecorder {
  const UnavailableVoiceRecorder();

  @override
  Future<bool> isSupported() async => false;

  @override
  Future<VoiceNoteMeta?> recordOnce({required String label}) async => null;
}

/// Per-user local draft voice note metadata stored inside encrypted SQLite.
class VoiceNoteStore {
  const VoiceNoteStore(this._db, this.userId);

  final LocalDatabase _db;
  final String userId;

  static const _prefix = 'voice_note:';

  String _key(String formKey) => '$_prefix$userId:$formKey';

  Future<void> save(String formKey, VoiceNoteMeta note) {
    if (!note.withinLimits) {
      throw ArgumentError('Voice note exceeds max duration or size limit');
    }
    return _db.setSetting(_key(formKey), jsonEncode(note.toJson()));
  }

  Future<VoiceNoteMeta?> read(String formKey) async {
    final raw = await _db.getSetting(_key(formKey));
    if (raw == null) return null;
    try {
      return VoiceNoteMeta.fromJson(
        Map<String, Object?>.from(jsonDecode(raw) as Map),
      );
    } catch (_) {
      return null;
    }
  }

  Future<void> delete(String formKey) => _db.deleteSetting(_key(formKey));

  static Future<void> wipeAll(LocalDatabase db) =>
      db.deleteSettingsWithPrefix(_prefix);
}
