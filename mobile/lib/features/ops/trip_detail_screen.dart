import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite/sqflite.dart' show getDatabasesPath;

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

/// Offline-first trip detail with cached paper photos and queued photo upload.
class TripDetailScreen extends ConsumerWidget {
  const TripDetailScreen({super.key, required this.tripId});

  final String tripId;

  Future<File> _cachedPhotoFile(String attachmentId) async {
    final base = await getDatabasesPath();
    final dir = Directory(p.join(base, 'trip_photos'));
    if (!await dir.exists()) await dir.create(recursive: true);
    return File(p.join(dir.path, attachmentId));
  }

  Future<void> _openPhoto(BuildContext context, WidgetRef ref, String attachmentId) async {
    final l10n = AppLocalizations.of(context)!;
    final file = await _cachedPhotoFile(attachmentId);
    if (!await file.exists()) {
      final session = ref.read(sessionControllerProvider);
      final farmId = session.activeFarm?.id;
      if (farmId != null) {
        try {
          final api = ref.read(sessionControllerProvider.notifier).apiClient;
          final bytes = await api.downloadAttachment(farmId, attachmentId);
          await file.writeAsBytes(bytes, flush: true);
        } catch (_) {
          if (context.mounted) {
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(content: Text(l10n.tripPhotoOfflineMissing)),
            );
          }
          return;
        }
      }
    }
    if (!context.mounted) return;
    await showDialog<void>(
      context: context,
      builder: (_) => Dialog(
        child: InteractiveViewer(child: Image.file(file)),
      ),
    );
  }

  Future<void> _addPhoto(BuildContext context, WidgetRef ref, String paperId) async {
    final photo = await ref.read(photoCaptureProvider)();
    if (photo == null) return;
    await ref.read(fieldWorkProvider.notifier).queuePhoto('trip_paper', paperId, photo);
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final trip = work.trips.cast<Map<String, Object?>?>().firstWhere(
      (t) => t?['id'] == tripId,
      orElse: () => null,
    );
    if (trip == null) {
      return Scaffold(
        appBar: AppBar(title: Text(l10n.tripsTitle)),
        body: Center(child: Text(l10n.tripsEmpty)),
      );
    }
    final code = trip['code'] as String? ?? tripId;
    final status = trip['status'] as String? ?? '';
    final synced = trip['syncedAt'] as String?;
    final animals = (trip['animals'] as List?)?.cast<Map<String, Object?>>() ?? const [];
    final untagged = (trip['untagged'] as List?)?.cast<Map<String, Object?>>() ?? const [];
    final papers = (trip['papers'] as List?)?.cast<Map<String, Object?>>() ?? const [];
    final queuedByPaper = <String, int>{};
    for (final att in work.attachments) {
      if (att.subjectType == 'trip_paper' && att.status != 'complete') {
        queuedByPaper[att.subjectId] = (queuedByPaper[att.subjectId] ?? 0) + 1;
      }
    }

    return Scaffold(
      appBar: AppBar(title: Text('$code · $status')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (synced != null)
            Text('${l10n.tripSyncedAt}: $synced', style: Theme.of(context).textTheme.bodySmall),
          const SizedBox(height: 8),
          Text(l10n.tripsWebOnlyNote, style: Theme.of(context).textTheme.bodySmall),
          const Divider(height: 24),
          Text('${l10n.tripAnimals} (${animals.length})', style: Theme.of(context).textTheme.titleMedium),
          for (final a in animals)
            ListTile(
              dense: true,
              title: Text(a['tag'] as String? ?? '—'),
              subtitle: Text('${a['groupName'] ?? ''} · ${a['sex'] ?? ''}'),
            ),
          if (untagged.isNotEmpty) ...[
            const SizedBox(height: 8),
            Text(
              '${l10n.tripUntagged}: ${untagged.map((h) => '${h['groupName']}: ${h['heads']}').join(', ')}',
            ),
          ],
          const Divider(height: 24),
          Text(l10n.tripPapers, style: Theme.of(context).textTheme.titleMedium),
          for (final paper in papers) ...[
            Card(
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      (paper['name'] as String?) ?? (paper['type'] as String? ?? ''),
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                    Text(
                      '${paper['number'] ?? '—'} · ${paper['issuedOn'] ?? '—'} → ${paper['validUntil'] ?? l10n.tripNoEndDate}',
                    ),
                    if (queuedByPaper[paper['id']] case final count? when count > 0)
                      Padding(
                        padding: const EdgeInsets.only(top: 4),
                        child: Text(
                          '${l10n.tripPhotoWaiting} ($count)',
                          style: TextStyle(color: context.colors.warningDark),
                        ),
                      ),
                    Wrap(
                      spacing: 8,
                      children: [
                        for (final ph in ((paper['photos'] as List?)?.cast<Map<String, Object?>>() ?? const []))
                          ActionChip(
                            avatar: const Icon(Icons.photo, size: 16),
                            label: Text(ph['fileName'] as String? ?? 'photo'),
                            onPressed: () {
                              final attId = ph['id'] as String?;
                              if (attId != null) _openPhoto(context, ref, attId);
                            },
                          ),
                        if (paper['id'] case final pid?)
                          TextButton.icon(
                            onPressed: () => _addPhoto(context, ref, pid as String),
                            icon: const Icon(Icons.add_a_photo, size: 16),
                            label: Text(l10n.tripAddPhoto),
                          ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }
}
