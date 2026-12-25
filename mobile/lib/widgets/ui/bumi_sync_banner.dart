import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';

/// Persistent outdoor-legible sync status pill:
/// - Green dot: Synced 2m ago / Online
/// - Amber pill: Offline · 3 queued / 3 queued
/// - Red pill: Sync failed · Tap to retry / N conflict / Sign in to sync
class BumiSyncBanner extends StatelessWidget {
  const BumiSyncBanner({
    super.key,
    required this.isOnline,
    required this.queuedCount,
    required this.conflictCount,
    this.authRequired = false,
    this.syncFailed = false,
    this.lastSyncedAt,
    this.compact = false,
    this.onTap,
  });

  final bool isOnline;
  final int queuedCount;
  final int conflictCount;
  final bool authRequired;
  final bool syncFailed;
  final DateTime? lastSyncedAt;
  final bool compact;
  final VoidCallback? onTap;

  String _syncedLabel(AppLocalizations l10n) {
    final ts = lastSyncedAt;
    if (compact || ts == null) return l10n.syncOnline;
    final diff = DateTime.now().difference(ts);
    if (diff.inMinutes < 1) return l10n.syncSyncedJustNow;
    if (diff.inHours < 1) return l10n.syncSyncedMinutes(diff.inMinutes);
    return l10n.syncSyncedHours(diff.inHours);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    final (Tone tone, IconData? icon, bool dot, String label) = authRequired
        ? (Tone.critical, Icons.lock_clock, false, l10n.syncAuthRequired)
        : conflictCount > 0
        ? (
            Tone.critical,
            Icons.warning_amber_rounded,
            false,
            l10n.syncConflict(conflictCount),
          )
        : syncFailed
        ? (
            Tone.critical,
            Icons.sync_problem,
            false,
            compact ? l10n.syncOffline : l10n.syncFailedTapRetry,
          )
        : !isOnline && queuedCount > 0
        ? (
            Tone.warning,
            Icons.cloud_off,
            false,
            compact
                ? l10n.syncQueued(queuedCount)
                : l10n.syncOfflineQueued(queuedCount),
          )
        : queuedCount > 0
        ? (
            Tone.warning,
            Icons.cloud_upload_outlined,
            false,
            l10n.syncQueued(queuedCount),
          )
        : !isOnline
        ? (Tone.neutral, Icons.cloud_off, false, l10n.syncOffline)
        : (Tone.ok, null, true, _syncedLabel(l10n));

    final pill = StatusChip(
      label: label,
      tone: tone,
      icon: icon,
      showDot: dot,
    );

    if (onTap == null) return pill;

    return Semantics(
      button: true,
      label: label,
      child: Material(
        color: AppColors.transparent,
        child: InkWell(
          customBorder: const StadiumBorder(),
          onTap: onTap,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: 40),
            child: Center(widthFactor: 1, child: pill),
          ),
        ),
      ),
    );
  }
}
