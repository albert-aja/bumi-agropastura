import 'package:material_ui/material_ui.dart';

import '../../widgets/ui/bumi_sync_banner.dart';

/// Persistent outdoor-readable sync status indicator.
class SyncStatusPill extends StatelessWidget {
  const SyncStatusPill({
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

  @override
  Widget build(BuildContext context) => BumiSyncBanner(
    isOnline: isOnline,
    queuedCount: queuedCount,
    conflictCount: conflictCount,
    authRequired: authRequired,
    syncFailed: syncFailed,
    lastSyncedAt: lastSyncedAt,
    compact: compact,
    onTap: onTap,
  );
}
