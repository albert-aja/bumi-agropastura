import 'dart:async';

import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../widgets/ui/bumi_glove_mode_tile.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/floating_nav_bar.dart';
import '../../core/widgets/sync_status_pill.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../../core/sync/sync_engine.dart';
import '../../core/sync/sync_schedule.dart';
import '../work/field_work_controller.dart';
import '../work/sync_sheet.dart';
import '../auth/shift_pin_nudge.dart';
import '../onboarding/permission_gateway.dart';

/// Sign-out keeps unsent work for its owner; deleting it is asked twice.
Future<void> confirmAndSignOut(BuildContext context, WidgetRef ref) async {
  final l10n = AppLocalizations.of(context)!;
  final ctrl = ref.read(sessionControllerProvider.notifier);
  final unsynced = await ctrl.unsyncedCount();

  if (!context.mounted) return;
  final choice = await showDialog<String>(
    context: context,
    builder: (ctx) => AppDialog(
      title: unsynced == 0 ? l10n.logoutSafeTitle : l10n.logoutUnsyncedTitle,
      content: Text(unsynced == 0 ? l10n.logoutSafeBody : l10n.logoutKeepBody(unsynced)),
      actions: [
        TextButton(onPressed: () => Navigator.of(ctx).pop(), child: Text(l10n.logoutCancel)),
        if (unsynced > 0)
          TextButton(
            style: TextButton.styleFrom(foregroundColor: context.colors.criticalDark),
            onPressed: () => Navigator.of(ctx).pop('delete'),
            child: Text(l10n.logoutDelete),
          ),
        FilledButton(
          onPressed: () => Navigator.of(ctx).pop('keep'),
          child: Text(unsynced == 0 ? l10n.logoutConfirm : l10n.logoutKeep),
        ),
      ],
    ),
  );
  if (choice == null || !context.mounted) return;
  if (choice == 'delete') {
    final sure = await showDialog<bool>(
      context: context,
      builder: (ctx) => AppDialog(
        title: l10n.logoutDelete,
        content: Text(l10n.logoutDeleteConfirm(unsynced)),
        actions: [
          TextButton(onPressed: () => Navigator.of(ctx).pop(false), child: Text(l10n.logoutCancel)),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: context.colors.critical),
            onPressed: () => Navigator.of(ctx).pop(true),
            child: Text(l10n.logoutDelete),
          ),
        ],
      ),
    );
    if (sure != true) return;
  }
  await ctrl.signOut(deleteUnsent: choice == 'delete');
  if (context.mounted) context.go('/login');
}

/// Workflow-first 4-tab mobile shell: My Work, Map, Alerts, Profile.
class MobileShell extends ConsumerStatefulWidget {
  const MobileShell({super.key, required this.child});

  final Widget child;

  @override
  ConsumerState<MobileShell> createState() => _MobileShellState();
}

class _MobileShellState extends ConsumerState<MobileShell> {
  StreamSubscription<List<ConnectivityResult>>? _network;
  late final SyncSchedule _schedule = SyncSchedule(
    sync: () => ref.read(fieldWorkProvider.notifier).sync(),
    // only work a sync could send: a refused record must not sync every two minutes
    waiting: () {
      final work = ref.read(fieldWorkProvider);
      return hasSendableWork(work.records, work.attachments);
    },
  );

  @override
  void initState() {
    super.initState();
    unawaited(_offerPermissions());
    _schedule.start();
    // Coming back into coverage flushes the queue without the user doing anything.
    _network = Connectivity().onConnectivityChanged.listen((results) {
      final online = results.any((r) => r != ConnectivityResult.none);
      ref.read(sessionControllerProvider.notifier).setOnline(online);
      if (online) ref.read(fieldWorkProvider.notifier).sync();
    }, onError: (_) {});
  }

  @override
  void dispose() {
    _network?.cancel();
    _schedule.dispose();
    super.dispose();
  }

  /// Once per phone, after the first sign-in.
  Future<void> _offerPermissions() async {
    try {
      if (await ref.read(primerStoreProvider).isDone()) return;
      if (mounted) unawaited(context.push('/permissions'));
    } catch (_) {
      // an unreadable phone database must not block the app
    }
  }

  int _indexForLocation(String location) {
    if (location.startsWith('/map')) return 1;
    if (location.startsWith('/alerts')) return 2;
    if (location.startsWith('/profile')) return 3;
    return 0;
  }

  @override
  Widget build(BuildContext context) {
    // Keeps field work loaded while any tab is open.
    ref.watch(fieldWorkProvider);
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final activeFarm = state.activeFarm;
    final location = GoRouterState.of(context).matchedLocation;
    final currentIndex = _indexForLocation(location);

    final alerts = state.alerts.length;
    final onMap = currentIndex == 1;
    final barColor = context.colors.side;

    return Scaffold(
      extendBodyBehindAppBar: false,
      appBar: onMap
          ? null
          : AppBar(
              backgroundColor: barColor,
              foregroundColor: context.colors.onDark,
              surfaceTintColor: barColor,
              elevation: 0,
              scrolledUnderElevation: 2,
              titleSpacing: AppSpace.screen,
              title: activeFarm == null
                  ? Text(
                      l10n.appTitle,
                      style: TextStyle(color: context.colors.onDark),
                    )
                  : DropdownButtonHideUnderline(
                      child: DropdownButton<String>(
                        value: activeFarm.id,
                        isExpanded: true,
                        // Wider than the button, >= 48dp touch target.
                        menuWidth: 300,
                        itemHeight: 48,
                        iconEnabledColor: context.colors.onDark,
                        dropdownColor: context.colors.card,
                        selectedItemBuilder: (_) => [
                          for (final f in state.farms)
                            Align(
                              alignment: AlignmentDirectional.centerStart,
                              child: Text(
                                f.name,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(
                                  color: context.colors.onDark,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                        ],
                        items: [
                          for (final f in state.farms)
                            DropdownMenuItem<String>(
                              value: f.id,
                              child: Padding(
                                padding: const EdgeInsets.symmetric(
                                  vertical: 8,
                                ),
                                child: Text(f.name),
                              ),
                            ),
                        ],
                        onChanged: (id) {
                          if (id != null) {
                            ref
                                .read(sessionControllerProvider.notifier)
                                .selectFarm(id);
                          }
                        },
                      ),
                    ),
              actions: [
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 140),
                  child: Center(
                    widthFactor: 1,
                    child: SyncStatusPill(
                      isOnline: state.isOnline,
                      queuedCount: state.queuedCount,
                      conflictCount: state.conflictCount,
                      authRequired: state.authRefreshRequired,
                      syncFailed: state.syncFailed,
                      lastSyncedAt: state.lastSyncedAt,
                      compact: true,
                      onTap: () => showAppSheet<void>(
                        context,
                        builder: (_) => const SyncSheet(),
                      ),
                    ),
                  ),
                ),
                IconButton(
                  tooltip: l10n.actionScan,
                  icon: const Icon(Icons.qr_code_scanner),
                  onPressed: () => context.push('/scan'),
                ),
                PopupMenuButton<VoidCallback>(
                  tooltip: l10n.menuTooltip,
                  onSelected: (run) => run(),
                  itemBuilder: (_) => [
                    PopupMenuItem(
                      value: () => ref
                          .read(sessionControllerProvider.notifier)
                          .toggleLocale(),
                      child: Text(l10n.languageToggleLabel),
                    ),
                    PopupMenuItem(
                      value: () => confirmAndSignOut(context, ref),
                      child: Text(l10n.logoutMenu),
                    ),
                  ],
                ),
              ],
            ),
      body: SafeArea(
        top: !onMap,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const GloveModeBanner(),
            if (!onMap) const ShiftPinNudge(),
            Expanded(child: widget.child),
          ],
        ),
      ),
      bottomNavigationBar: FloatingNavBar(
        index: currentIndex,
        onSelected: (idx) =>
            context.go(const ['/home', '/map', '/alerts', '/profile'][idx]),
        items: [
          (
            icon: Icons.today_outlined,
            selectedIcon: Icons.today,
            label: l10n.navMyWork,
            badge: 0,
          ),
          (
            icon: Icons.map_outlined,
            selectedIcon: Icons.map,
            label: l10n.navMap,
            badge: 0,
          ),
          (
            icon: Icons.notifications_outlined,
            selectedIcon: Icons.notifications,
            label: l10n.navAlerts,
            badge: alerts,
          ),
          (
            icon: Icons.person_outline,
            selectedIcon: Icons.person,
            label: l10n.navProfile,
            badge: state.conflictCount,
          ),
        ],
      ),
    );
  }
}
