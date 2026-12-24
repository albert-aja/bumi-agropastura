import 'package:flutter/material.dart';

import '../../l10n/app_localizations.dart';
import 'status_chip.dart';

/// Persistent outdoor-readable sync status indicator.
class SyncStatusPill extends StatelessWidget {
  const SyncStatusPill({
    super.key,
    required this.isOnline,
    required this.queuedCount,
    required this.conflictCount,
    this.authRequired = false,
    this.onTap,
  });

  final bool isOnline;
  final int queuedCount;
  final int conflictCount;
  final bool authRequired;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    final (Tone tone, IconData icon, String label) = authRequired
        ? (Tone.critical, Icons.lock_clock, l10n.syncAuthRequired)
        : conflictCount > 0
        ? (
            Tone.critical,
            Icons.warning_amber_rounded,
            l10n.syncConflict(conflictCount),
          )
        : queuedCount > 0
        ? (
            Tone.warning,
            Icons.cloud_upload_outlined,
            l10n.syncQueued(queuedCount),
          )
        : !isOnline
        ? (Tone.neutral, Icons.cloud_off, l10n.syncOffline)
        : (Tone.ok, Icons.cloud_done_outlined, l10n.syncOnline);

    return Semantics(
      button: onTap != null,
      label: label,
      child: InkWell(
        customBorder: const StadiumBorder(),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 2),
          child: StatusChip(label: label, tone: tone, icon: icon),
        ),
      ),
    );
  }
}
