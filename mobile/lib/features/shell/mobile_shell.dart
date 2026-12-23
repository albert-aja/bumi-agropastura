import 'dart:async';

import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/widgets/sync_status_pill.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/sync_sheet.dart';

/// Workflow-first 4-tab mobile shell: My Work, Tasks, Field Ops, Alerts.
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
    if (location.startsWith('/tasks')) return 1;
    if (location.startsWith('/field-ops')) return 2;
    if (location.startsWith('/alerts')) return 3;
    return 0;
  }

  Future<void> _handleSignOut(BuildContext context, WidgetRef ref) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = ref.read(sessionControllerProvider.notifier);
    final unsynced = await ctrl.unsyncedCount();
    final mgr = ref.read(offlineSessionManagerProvider);
    final safe = mgr.canLogoutSafely(unsynced);

    if (!context.mounted) return;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(safe ? l10n.logoutSafeTitle : l10n.logoutUnsyncedTitle),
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
                    backgroundColor: const Color(0xFFB91C1C),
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

  @override
  Widget build(BuildContext context) {
    // Keeps field work loaded while any tab is open.
    ref.watch(fieldWorkProvider);
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final activeFarm = state.activeFarm;
    final location = GoRouterState.of(context).matchedLocation;
    final currentIndex = _indexForLocation(location);

    return Scaffold(
      appBar: AppBar(
        title: activeFarm == null
            ? Text(l10n.appTitle)
            : DropdownButtonHideUnderline(
                child: DropdownButton<String>(
                  value: activeFarm.id,
                  isDense: true,
                  items: state.farms
                      .map(
                        (f) => DropdownMenuItem<String>(
                          value: f.id,
                          child: Text(
                            f.name,
                            style: const TextStyle(fontWeight: FontWeight.w700),
                          ),
                        ),
                      )
                      .toList(),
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
          Padding(
            padding: const EdgeInsets.only(right: 4),
            child: Center(
              child: SyncStatusPill(
                isOnline: state.isOnline,
                queuedCount: state.queuedCount,
                conflictCount: state.conflictCount,
                authRequired: state.authRefreshRequired,
                onTap: () => showModalBottomSheet<void>(
                  context: context,
                  builder: (_) => const SyncSheet(),
                ),
              ),
            ),
          ),
          IconButton(
            tooltip: l10n.languageToggleLabel,
            icon: const Icon(Icons.language),
            onPressed: () =>
                ref.read(sessionControllerProvider.notifier).toggleLocale(),
          ),
          IconButton(
            tooltip: l10n.logoutMenu,
            icon: const Icon(Icons.logout),
            onPressed: () => _handleSignOut(context, ref),
          ),
        ],
      ),
      body: SafeArea(child: widget.child),
      bottomNavigationBar: NavigationBar(
        selectedIndex: currentIndex,
        onDestinationSelected: (idx) {
          switch (idx) {
            case 0:
              context.go('/home');
            case 1:
              context.go('/tasks');
            case 2:
              context.go('/field-ops');
            case 3:
              context.go('/alerts');
          }
        },
        destinations: [
          NavigationDestination(
            icon: const Icon(Icons.today_outlined),
            selectedIcon: const Icon(Icons.today),
            label: l10n.navMyWork,
          ),
          NavigationDestination(
            icon: const Icon(Icons.checklist_outlined),
            selectedIcon: const Icon(Icons.checklist),
            label: l10n.navTasks,
          ),
          NavigationDestination(
            icon: const Icon(Icons.agriculture_outlined),
            selectedIcon: const Icon(Icons.agriculture),
            label: l10n.navFieldOps,
          ),
          NavigationDestination(
            icon: Badge(
              isLabelVisible: state.alerts.isNotEmpty,
              label: Text('${state.alerts.length}'),
              child: const Icon(Icons.notifications_outlined),
            ),
            selectedIcon: Badge(
              isLabelVisible: state.alerts.isNotEmpty,
              label: Text('${state.alerts.length}'),
              child: const Icon(Icons.notifications),
            ),
            label: l10n.navAlerts,
          ),
        ],
      ),
    );
  }
}
