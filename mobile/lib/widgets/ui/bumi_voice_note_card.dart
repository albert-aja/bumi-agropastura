import 'package:material_ui/material_ui.dart';

import '../../core/db/voice_note_store.dart';
import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';

/// Compact voice-note attachment slot for field drafts (>= 48dp touch targets).
class BumiVoiceNoteCard extends StatelessWidget {
  const BumiVoiceNoteCard({
    super.key,
    required this.note,
    required this.recorderSupported,
    required this.onRecord,
    required this.onDelete,
  });

  final VoiceNoteMeta? note;
  final bool recorderSupported;
  final VoidCallback onRecord;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(Icons.mic_none, color: context.colors.brand),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    l10n.voiceNoteHeading,
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ),
                Text(
                  '${VoiceNoteMeta.maxDurationSec}s · 2 MB',
                  style: Theme.of(context)
                      .textTheme
                      .bodySmall
                      ?.copyWith(color: context.colors.muted),
                ),
              ],
            ),
            const SizedBox(height: 8),
            if (note != null)
              Row(
                children: [
                  Expanded(
                    child: Text(
                      '${note!.label} (${note!.durationSec}s)',
                      style: Theme.of(context).textTheme.bodyMedium,
                    ),
                  ),
                  IconButton(
                    constraints: const BoxConstraints(minWidth: 48, minHeight: 48),
                    onPressed: onDelete,
                    icon: Icon(Icons.delete_outline, color: context.colors.critical),
                    tooltip: l10n.voiceNoteDelete,
                  ),
                ],
              )
            else if (!recorderSupported)
              Text(
                l10n.voiceNoteUnavailable,
                style: Theme.of(context)
                    .textTheme
                    .bodySmall
                    ?.copyWith(color: context.colors.muted),
              ),
            const SizedBox(height: 8),
            ConstrainedBox(
              constraints: const BoxConstraints(minHeight: 48),
              child: OutlinedButton.icon(
                onPressed: recorderSupported ? onRecord : null,
                icon: const Icon(Icons.mic),
                label: Text(
                  note == null ? l10n.voiceNoteRecord : l10n.voiceNoteReplace,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
