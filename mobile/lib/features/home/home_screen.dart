import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/kpi_card.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/status_chip.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/app_card.dart';
import '../../l10n/app_localizations.dart';
import '../alerts/alert_summary_card.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/work_list.dart';
import '../work/work_models.dart';

class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  String _roleLabel(AppLocalizations l10n, String role) => switch (role) {
    'owner' => l10n.roleOwner,
    'manager' => l10n.roleManager,
    'supervisor' => l10n.roleSupervisor,
    _ => l10n.roleFieldOperator,
  };

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final farm = state.activeFarm;

    if (farm == null) {
      return EmptyState(icon: Icons.lock_outline, message: l10n.farmNoAccess);
    }

    final mine = myWork(
      ref.watch(fieldWorkProvider).orders,
      state.userId,
      DateTime.now(),
    );
    const side = EdgeInsets.symmetric(horizontal: AppSpace.screen);

    return ListView(
      padding: const EdgeInsets.only(bottom: AppSpace.screen),
      physics: const ClampingScrollPhysics(),
      children: [
        Stack(
          children: [
            // The photo stops part way down the number card.
            Positioned(
              top: 0,
              left: 0,
              right: 0,
              bottom: 62,
              child: PhotoBanner(
                photo: Photos.paddy,
                alignment: Alignment.bottomCenter,
                radius: const BorderRadius.vertical(
                  bottom: Radius.circular(32),
                ),
                child: const SizedBox.expand(),
              ),
            ),
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SizedBox(height: MediaQuery.paddingOf(context).top + 12),
                if (state.authRefreshRequired)
                  Padding(
                    padding: side,
                    child: ErrorBanner(
                      message: l10n.homeAuthPauseBanner,
                      tone: Tone.warning,
                      icon: Icons.lock_clock,
                    ),
                  ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(
                    AppSpace.screen,
                    12,
                    AppSpace.screen,
                    22,
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        MaterialLocalizations.of(
                          context,
                        ).formatFullDate(DateTime.now()),
                        style: const TextStyle(
                          color: AppColors.track,
                          fontSize: 13,
                        ),
                      ),
                      const SizedBox(height: 4),
                      Text(
                        l10n.homeGreeting,
                        style: Theme.of(context).textTheme.headlineMedium
                            ?.copyWith(
                              color: AppColors.card,
                              fontWeight: FontWeight.w700,
                            ),
                      ),
                      const SizedBox(height: 8),
                      StatusChip(
                        label: _roleLabel(l10n, farm.role),
                        tone: Tone.ok,
                        icon: Icons.verified_user_outlined,
                      ),
                    ],
                  ),
                ),
                Padding(
                  padding: side,
                  child: KpiCard(
                    items: [
                      (
                        label: l10n.homePendingQueue,
                        value: state.queuedCount,
                        tone: state.queuedCount > 0 ? Tone.warning : Tone.ok,
                        icon: Icons.cloud_upload_outlined,
                      ),
                      (
                        label: l10n.homeConflicts,
                        value: state.conflictCount,
                        tone: state.conflictCount > 0 ? Tone.critical : Tone.ok,
                        icon: Icons.sync_problem,
                      ),
                      (
                        label: l10n.homeOpenAlerts,
                        value: state.alerts.length,
                        tone: state.alerts.isNotEmpty ? Tone.warning : Tone.ok,
                        icon: Icons.notifications_none,
                      ),
                      (
                        label: l10n.homeZonesCount,
                        value: state.zonesCount,
                        tone: Tone.info,
                        icon: Icons.grid_view,
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ],
        ),
        Padding(
          padding: side,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              SectionHeader(
                l10n.myWorkTitle,
                actionLabel: l10n.seeAll,
                onAction: () => context.go('/tasks'),
              ),
              if (mine.isEmpty) AppCard(child: Text(l10n.myWorkEmpty)),
              ...mine.map(WorkOrderTile.new),
              SectionHeader(
                l10n.homeRecentAlerts,
                actionLabel: l10n.seeAll,
                onAction: () => context.go('/alerts'),
              ),
              if (state.alerts.isEmpty)
                AppCard(child: Text(l10n.homeNoAlerts))
              else
                ...state.alerts
                    .take(3)
                    .map(
                      (a) => AlertSummaryCard(
                        a,
                        onTap: () => context.go('/alerts'),
                      ),
                    ),
            ],
          ),
        ),
      ],
    );
  }
}
