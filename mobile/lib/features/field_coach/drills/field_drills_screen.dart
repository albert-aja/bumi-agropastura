import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_theme.dart';
import '../../../l10n/app_localizations.dart';
import '../../../widgets/ui/bumi_card.dart';
import '../../../widgets/ui/bumi_status_badge.dart';
import '../../farm_context/farm_context_provider.dart';
import '../../work/drill_sharing.dart';
import 'drill_data.dart';
import 'drill_engine.dart';
import 'drill_progress_store.dart';
import 'drill_runner_screen.dart';

/// Hub screen for 60-Second Offline Field Drills & Local Skill Badges.
class FieldDrillsScreen extends ConsumerStatefulWidget {
  const FieldDrillsScreen({super.key});

  @override
  ConsumerState<FieldDrillsScreen> createState() => _FieldDrillsScreenState();
}

class _FieldDrillsScreenState extends ConsumerState<FieldDrillsScreen> {
  @override
  void initState() {
    super.initState();
    Future.microtask(() {
      if (!mounted) return;
      ref.read(drillSharingProvider.notifier).syncFromServer();
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final canShare =
        farm != null &&
        farm.isModuleEnabled('field_ops') &&
        farm.hasScope('field_ops');
    final sharing = canShare ? ref.watch(drillSharingProvider) : false;
    final allDrills = getFieldDrills(l10n);
    final coreDrills = allDrills
        .where((d) => d.pack == DrillPack.core)
        .toList();
    final postHarvestDrills = allDrills
        .where((d) => d.pack == DrillPack.postHarvest)
        .toList();
    final progress = ref.watch(drillProgressProvider);
    final earned = countEarnedBadges(progress, coreDrills.map((d) => d.id));
    final total = coreDrills.length;
    final postEarned = countEarnedBadges(
      progress,
      postHarvestDrills.map((d) => d.id),
    );
    final postTotal = postHarvestDrills.length;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.fdHubTitle)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          BumiCard(
            tone: earned == total ? Tone.ok : Tone.brand,
            accentColor: earned == total
                ? context.colors.ok
                : context.colors.brand,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Icon(
                      Icons.workspace_premium_outlined,
                      color: earned == total
                          ? context.colors.okDark
                          : context.colors.brand,
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        l10n.fdBadgesEarnedCount(earned, total),
                        style: TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w700,
                          color: context.colors.text,
                          fontFeatures: BumiTheme.tabularFigures,
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 6),
                Text(
                  l10n.fdHubSubtitle,
                  style: TextStyle(
                    fontSize: 12,
                    color: context.colors.secondary,
                  ),
                ),
                if (earned > 0) ...[
                  const SizedBox(height: 10),
                  Wrap(
                    spacing: 8,
                    runSpacing: 6,
                    children: [
                      for (final d in coreDrills)
                        if (progress[d.id]?.passed == true)
                          BumiStatusBadge(
                            label: d.badgeLabel,
                            tone: Tone.ok,
                            icon: Icons.verified_outlined,
                          ),
                    ],
                  ),
                ],
              ],
            ),
          ),
          if (canShare)
            BumiCard(
              padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 4),
              child: SwitchListTile(
                contentPadding: const EdgeInsets.symmetric(horizontal: 12),
                title: Text(
                  l10n.fdShareTitle,
                  style: TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                    color: context.colors.text,
                  ),
                ),
                subtitle: Text(
                  l10n.fdShareBody,
                  style: TextStyle(
                    fontSize: 12,
                    color: context.colors.secondary,
                  ),
                ),
                value: sharing,
                onChanged: (on) {
                  ref.read(drillSharingProvider.notifier).setSharing(on);
                },
              ),
            ),
          for (final drill in coreDrills)
            _DrillCard(
              drill: drill,
              progress: progress[drill.id],
              onStart: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => DrillRunnerScreen(drill: drill),
                ),
              ),
            ),
          if (postHarvestDrills.isNotEmpty) ...[
            const SizedBox(height: 16),
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      l10n.fdPostHarvestSection,
                      style: Theme.of(context).textTheme.titleMedium,
                    ),
                  ),
                  Text(
                    l10n.fdProfileBadgeCount(postEarned, postTotal),
                    style: TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w700,
                      color: postEarned == postTotal
                          ? context.colors.okDark
                          : context.colors.brand,
                      fontFeatures: BumiTheme.tabularFigures,
                    ),
                  ),
                ],
              ),
            ),
            for (final drill in postHarvestDrills)
              _DrillCard(
                drill: drill,
                progress: progress[drill.id],
                onStart: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => DrillRunnerScreen(drill: drill),
                  ),
                ),
              ),
          ],
        ],
      ),
    );
  }
}

class _DrillCard extends StatelessWidget {
  const _DrillCard({
    required this.drill,
    required this.progress,
    required this.onStart,
  });

  final FieldDrill drill;
  final DrillProgress? progress;
  final VoidCallback onStart;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final passed = progress?.passed == true;
    final best = progress?.bestScore;
    final qCount = drill.questions.length;

    return BumiCard(
      tone: passed ? Tone.ok : Tone.neutral,
      accentColor: passed ? context.colors.ok : context.colors.sage,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: 8,
            runSpacing: 6,
            children: [
              BumiStatusBadge(
                label: drill.domainLabel,
                tone: Tone.brand,
              ),
              BumiStatusBadge(
                label: l10n.fdDurationTag,
                tone: Tone.neutral,
                icon: Icons.schedule,
              ),
              if (passed)
                BumiStatusBadge(
                  label: l10n.fdBadgeEarned,
                  tone: Tone.ok,
                  icon: Icons.workspace_premium_outlined,
                )
              else if (best != null)
                BumiStatusBadge(
                  label: l10n.fdBestScore(best, qCount),
                  tone: Tone.warning,
                )
              else
                BumiStatusBadge(
                  label: l10n.fdNotStarted,
                  tone: Tone.neutral,
                ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            drill.title,
            style: TextStyle(
              fontSize: 15,
              fontWeight: FontWeight.w700,
              color: context.colors.text,
            ),
          ),
          const SizedBox(height: 10),
          Align(
            alignment: AlignmentDirectional.centerEnd,
            child: OutlinedButton.icon(
              style: OutlinedButton.styleFrom(
                minimumSize: const Size(48, 48),
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 10,
                ),
                side: BorderSide(color: context.colors.brand),
                foregroundColor: context.colors.brand,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(AppRadius.button),
                ),
              ),
              onPressed: onStart,
              icon: Icon(
                passed ? Icons.replay_outlined : Icons.play_arrow_outlined,
                size: 18,
              ),
              label: Text(
                passed ? l10n.fdPracticeAgainButton : l10n.fdStartButton,
                style: const TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
