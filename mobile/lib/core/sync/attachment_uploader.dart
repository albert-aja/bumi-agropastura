import 'dart:io';
import 'dart:math';

import 'package:dio/dio.dart';

import '../db/local_database.dart';
import 'sync_engine.dart';

class UploadState {
  const UploadState({
    required this.id,
    required this.receivedBytes,
    required this.complete,
    required this.chunkSize,
  });

  final String id;
  final int receivedBytes;
  final bool complete;
  final int chunkSize;

  factory UploadState.fromJson(Map<String, dynamic> json) => UploadState(
    id: json['id'] as String,
    receivedBytes: (json['receivedBytes'] as num).toInt(),
    complete: json['status'] == 'complete',
    chunkSize: (json['chunkSize'] as num).toInt(),
  );
}

abstract class UploadTransport {
  Future<UploadState> initUpload(PendingAttachment a);
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes);
  Future<void> completeUpload(String farmId, String uploadId);
}

/// Uploads queued photos after data has synced. A broken connection resumes from the
/// offset the server reports; a refused file is kept and shown to the user.
class AttachmentUploader {
  AttachmentUploader({required this._db, required this._transport, this.userId, this.stillCurrent});

  final String? userId;
  final bool Function()? stillCurrent;

  final LocalDatabase _db;
  final UploadTransport _transport;

  Future<void> flush() async {
    // A photo of a report or patrol stop that has not reached the server yet has nothing to attach to.
    // photos are read first: a photo in this list was queued after its stop record, so the record is seen
    final pending = await _db.pendingAttachments(userId: userId);
    final waitingFor = unsentPhotoSubjects(await _db.unsyncedRecords(userId: userId));
    for (final a in pending) {
      if (stillCurrent?.call() == false) return;
      if (a.status == 'rejected' || waitingFor.contains(a.subjectId)) continue;
      final file = File(a.filePath);
      if (!file.existsSync()) {
        await _db.markAttachment(a.id, 'rejected', error: 'file missing on device');
        continue;
      }
      try {
        await _upload(a, file);
        await _db.markAttachment(a.id, 'uploaded');
        await file.delete();
      } on DioException catch (e) {
        final code = e.response?.statusCode;
        // 400/403/409/413 are terminal once the parent record is no longer waiting locally — stop retrying.
        final refused = code == 400 || code == 403 || code == 409 || code == 413;
        final error = _errorLabel(e, code);
        await _db.markAttachment(a.id, refused ? 'rejected' : 'pending', error: error);
        if (e.response == null || code == 429) return; // offline or throttled: stop, try again later
      }
    }
  }

  static String? _errorLabel(DioException e, int? statusCode) {
    final data = e.response?.data;
    if (data is Map && data['code'] is String && (data['code'] as String).isNotEmpty) {
      return data['code'] as String;
    }
    if (statusCode == 403) return 'ACCESS_DENIED';
    return e.message;
  }

  Future<void> _upload(PendingAttachment a, File file) async {
    final state = await _transport.initUpload(a);
    if (state.complete) return;
    final bytes = await file.readAsBytes();
    for (var offset = state.receivedBytes; offset < bytes.length; offset += state.chunkSize) {
      final end = min(offset + state.chunkSize, bytes.length);
      await _transport.uploadChunk(a.farmId, state.id, offset, bytes.sublist(offset, end));
    }
    await _transport.completeUpload(a.farmId, state.id);
  }
}
