import 'dart:async';

import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/floating_nav_bar.dart';
import '../../core/widgets/sync_status_pill.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/sync_sheet.dart';

/// Shared safe sign-out dialog warning explicitly if unsynced outbound records exist.
Future<void> confirmAndSignOut(BuildContext context, WidgetRef ref) async {
  final l10n = AppLocalizations.of(context)!;
  final ctrl = ref.read(sessionControllerProvider.notifier);
  final unsynced = await ctrl.unsyncedCount();
  final mgr = ref.read(offlineSessionManagerProvider);
  final safe = mgr.canLogoutSafely(unsynced);

  if (!context.mounted) return;
  final confirmed = await showDialog<bool>(
    context: context,
    builder: (ctx) => AppDialog(
      title: safe ? l10n.logoutSafeTitle : l10n.logoutUnsyncedTitle,
      content: Text(
        safe ? l10n.logoutSafeBody : l10n.logoutUnsyncedBody(unsynced),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(ctx).pop(false),
          child: Text(l10n.logoutCancel),
        ),
        FilledButton(
          style: safe
              ? null
              : FilledButton.styleFrom(
                  backgroundColor: context.colors.critical,
                ),
          onPressed: () => Navigator.of(ctx).pop(true),
          child: Text(safe ? l10n.logoutConfirm : l10n.logoutForceDiscard),
        ),
      ],
    ),
  );
  if (confirmed == true) {
    await ctrl.confirmSignOutAndWipe();
    if (context.mounted) context.go('/login');
  }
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

  @override
  void initState() {
    super.initState();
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
    super.dispose();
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
    final onHome = currentIndex == 0 && activeFarm != null;
    final onMap = currentIndex == 1;
    final barColor = onHome
        ? context.colors.side.withValues(alpha: 0)
        : context.colors.side;

    return Scaffold(
      extendBodyBehindAppBar: onHome,
      appBar: onMap
          ? null
          : AppBar(
              backgroundColor: barColor,
              foregroundColor: context.colors.onDark,
              surfaceTintColor: barColor,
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
                        // Wider than the button, rows as tall as their names.
                        menuWidth: 300,
                        itemHeight: null,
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
      body: SafeArea(top: !onHome && !onMap, child: widget.child),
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
