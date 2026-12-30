import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite/sqflite.dart' show getDatabasesPath;

import '../../features/farm_context/farm_context_provider.dart';

/// Server photos kept on this phone once opened, so they work without a connection.
/// [LocalDatabase.clearCaches] removes the folder at sign-out.
class AttachmentCache {
  AttachmentCache({required this.directory, required this.download, this.epoch = _sameSession});

  static const folder = 'attachment_cache';
  static int _sameSession() => 0;

  /// Changes when what this phone saved is wiped, so a late download cannot write it back.
  final int Function() epoch;

  final Future<Directory> Function() directory;
  final Future<List<int>> Function(String farmId, String id) download;

  /// One download per photo, however many widgets ask at once.
  final _running = <String, Future<File>>{};

  /// The saved photo, fetched first when needed. Throws when it cannot be fetched.
  Future<File> get(String farmId, String id) =>
      _running[id] ??= _fetch(farmId, id).whenComplete(() {
        _running.remove(id);
      });

  /// The saved photo, or null. Never goes to the server.
  Future<File?> peek(String id) async {
    final file = File(p.join((await directory()).path, id));
    // an interrupted write can leave an empty file behind: that is not a photo
    return await file.exists() && await file.length() > 0 ? file : null;
  }

  /// Forgets a saved photo that turned out to be unreadable.
  Future<void> evict(String id) async {
    final file = File(p.join((await directory()).path, id));
    if (await file.exists()) await file.delete();
  }

  Future<File> _fetch(String farmId, String id) async {
    final saved = await peek(id);
    if (saved != null) return saved;
    final asked = epoch();
    final bytes = await download(farmId, id);
    if (bytes.isEmpty) throw const FileSystemException('empty photo');
    _checkSession(asked);
    final dir = await directory();
    await dir.create(recursive: true);
    final part = File(p.join(dir.path, '$id.part'));
    await part.writeAsBytes(bytes, flush: true);
    final file = await part.rename(p.join(dir.path, id));
    if (epoch() != asked) await file.delete(); // wiped while being written
    _checkSession(asked);
    return file;
  }

  void _checkSession(int asked) {
    if (epoch() != asked) throw StateError('signed out while downloading');
  }
}

final attachmentCacheProvider = Provider<AttachmentCache>((ref) {
  return AttachmentCache(
    directory: () async => Directory(p.join(await getDatabasesPath(), AttachmentCache.folder)),
    epoch: () => ref.read(sessionControllerProvider.notifier).wipeCount,
    download: (farmId, id) async {
      final controller = ref.read(sessionControllerProvider.notifier);
      await controller.ensureFreshToken();
      return controller.apiClient.downloadAttachment(farmId, id);
    },
  );
});
