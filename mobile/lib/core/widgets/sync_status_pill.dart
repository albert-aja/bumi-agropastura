import 'package:flutter/material.dart';

import '../../l10n/app_localizations.dart';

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

    final Color bg;
    final Color fg;
    final IconData icon;
    final String label;

    if (authRequired) {
      bg = const Color(0xFF7C2D12);
      fg = Colors.white;
      icon = Icons.lock_clock;
      label = l10n.syncAuthRequired;
    } else if (conflictCount > 0) {
      bg = const Color(0xFFB91C1C);
      fg = Colors.white;
      icon = Icons.warning_amber_rounded;
      label = l10n.syncConflict(conflictCount);
    } else if (queuedCount > 0) {
      bg = const Color(0xFFB45309);
      fg = Colors.white;
      icon = Icons.cloud_upload_outlined;
      label = l10n.syncQueued(queuedCount);
    } else if (!isOnline) {
      bg = const Color(0xFF334155);
      fg = Colors.white;
      icon = Icons.cloud_off;
      label = l10n.syncOffline;
    } else {
      bg = const Color(0xFF166534);
      fg = Colors.white;
      icon = Icons.cloud_done_outlined;
      label = l10n.syncOnline;
    }

    return Semantics(
      button: onTap != null,
      label: label,
      child: InkWell(
        borderRadius: BorderRadius.circular(20),
        onTap: onTap,
        child: Container(
          constraints: const BoxConstraints(minHeight: 36),
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
          decoration: BoxDecoration(
            color: bg,
            borderRadius: BorderRadius.circular(20),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 16, color: fg),
              const SizedBox(width: 6),
              Text(
                label,
                style: TextStyle(
                  color: fg,
                  fontSize: 12,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
