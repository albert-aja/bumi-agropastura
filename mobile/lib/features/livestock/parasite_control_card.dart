import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import 'parasite_control_cue.dart';

class ParasiteControlCard extends StatelessWidget {
  const ParasiteControlCard({
    super.key,
    required this.cue,
    this.onAcknowledge,
  });

  final ParasiteCueRow cue;
  final VoidCallback? onAcknowledge;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colors = context.colors;
    final hint = cue.rotationHint;
    final stateLabel = switch (cue.state) {
      'OVERDUE' => l10n.parasiteStateOverdue,
      'DUE_SOON' => l10n.parasiteStateDueSoon,
      'FOLLOW_UP_DUE' => l10n.parasiteStateFollowUpDue,
      'ON_TRACK' => l10n.parasiteStateOnTrack,
      'DEFERRED' => l10n.parasiteStateDeferred,
      _ => l10n.parasiteStateUnscheduled,
    };
    final triggerLabel = switch (cue.effectiveTrigger) {
      'PADDOCK_MOVE' => l10n.parasiteTriggerPaddockMove,
      'SEASONAL' => l10n.parasiteTriggerSeasonal,
      'FOLLOW_UP' => l10n.parasiteTriggerFollowUp,
      _ => l10n.parasiteTriggerInterval,
    };
    final stateColor = switch (cue.state) {
      'OVERDUE' => colors.criticalDark,
      'DUE_SOON' || 'FOLLOW_UP_DUE' => colors.warningDark,
      'ON_TRACK' => colors.okDark,
      _ => colors.muted,
    };

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    cue.displayLabel,
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ),
                Text(
                  stateLabel,
                  style: Theme.of(context)
                      .textTheme
                      .labelMedium
                      ?.copyWith(color: stateColor),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              triggerLabel,
              style: Theme.of(context)
                  .textTheme
                  .labelSmall
                  ?.copyWith(color: colors.muted),
            ),
            if (cue.paddockLabel != null) ...[
              const SizedBox(height: 2),
              Text(
                l10n.parasitePaddockDetail(cue.paddockLabel!),
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
            if (cue.seasonLabel != null) ...[
              const SizedBox(height: 2),
              Text(
                l10n.parasiteSeasonDetail(cue.seasonLabel!),
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
            const SizedBox(height: 6),
            Text(
              l10n.parasiteNextDue(cue.nextDueDate ?? '—'),
              style: Theme.of(context).textTheme.bodySmall,
            ),
            if (hint != null && hint.lastModeOfActionGroup != null) ...[
              const SizedBox(height: 4),
              Text(
                hint.warning
                    ? l10n.parasiteRotationWarning(
                        hint.lastModeOfActionGroup!,
                        hint.consecutiveCount,
                      )
                    : l10n.parasiteRotationOk(
                        hint.lastModeOfActionGroup!,
                        hint.consecutiveCount,
                      ),
                style: Theme.of(context).textTheme.bodySmall?.copyWith(
                      color: hint.warning ? colors.warningDark : colors.muted,
                    ),
              ),
            ],
            if (onAcknowledge != null) ...[
              const SizedBox(height: 8),
              Align(
                alignment: Alignment.centerRight,
                child: TextButton(
                  onPressed: onAcknowledge,
                  child: Text(l10n.parasiteAcknowledge),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
