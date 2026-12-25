import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_models.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import 'alert_labels.dart';

class AlertsScreen extends ConsumerWidget {
  const AlertsScreen({super.key});

  String _severityLabel(AppLocalizations l10n, String severity) =>
      switch (severity) {
        'CRITICAL' => l10n.alertsSeverityCritical,
        'WARNING' => l10n.alertsSeverityWarning,
        _ => l10n.alertsSeverityInfo,
      };

  String _statusLabel(AppLocalizations l10n, String status) => switch (status) {
    'ACKNOWLEDGED' => l10n.alertsStatusAcknowledged,
    'RESOLVED' => l10n.alertsStatusResolved,
    _ => l10n.alertsStatusOpen,
  };

  /// Side by side; one under the other with large text, so words stay whole.
  Widget _actions(BuildContext context, List<Widget> buttons) {
    if (MediaQuery.textScalerOf(context).scale(1) > 1.2) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final (i, b) in buttons.indexed) ...[
            if (i > 0) const SizedBox(height: 8),
            b,
          ],
        ],
      );
    }
    return Row(
      children: [
        for (final (i, b) in buttons.indexed) ...[
          if (i > 0) const SizedBox(width: 8),
          Expanded(child: b),
        ],
      ],
    );
  }

  Future<void> _showResolveDialog(
    BuildContext context,
    WidgetRef ref,
    AlertItem alert,
  ) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = TextEditingController();
    String? error;

    final reason = await showDialog<String>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setLocalState) => AppDialog(
          title: l10n.alertsResolveDialogTitle,
          content: TextField(
            controller: ctrl,
            maxLines: 3,
            decoration: InputDecoration(
              labelText: l10n.alertsResolveReasonLabel,
              errorText: error,
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(ctx).pop(),
              child: Text(l10n.commonCancel),
            ),
            FilledButton(
              onPressed: () {
                final text = ctrl.text.trim();
                if (text.isEmpty) {
                  setLocalState(() => error = l10n.alertsResolveReasonRequired);
                  return;
                }
                Navigator.of(ctx).pop(text);
              },
              child: Text(l10n.alertsActionSubmit),
            ),
          ],
        ),
      ),
    );
    ctrl.dispose();
    if (reason != null) {
      await ref
          .read(sessionControllerProvider.notifier)
          .resolveAlert(alert.id, reason: reason);
    }
  }

  Future<void> _showAckDialog(
    BuildContext context,
    WidgetRef ref,
    AlertItem alert,
  ) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = TextEditingController();
    final note = await showDialog<String>(
      context: context,
      builder: (ctx) => AppDialog(
        title: l10n.alertsAckDialogTitle,
        content: TextField(
          controller: ctrl,
          maxLines: 2,
          decoration: InputDecoration(labelText: l10n.alertsAckNoteLabel),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(),
            child: Text(l10n.commonCancel),
          ),
          FilledButton(
            onPressed: () => Navigator.of(ctx).pop(ctrl.text.trim()),
            child: Text(l10n.alertsActionSubmit),
          ),
        ],
      ),
    );
    ctrl.dispose();
    if (note != null) {
      await ref
          .read(sessionControllerProvider.notifier)
          .acknowledgeAlert(alert.id, reason: note);
    }
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final canAct = state.activeFarm?.isSupervisorOrAbove ?? false;

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        PageTitle(l10n.alertsTitle),
        if (!canAct)
          AppCard(tone: Tone.info, child: Text(l10n.alertsViewOnlyNote)),
        if (state.alerts.isEmpty)
          EmptyState(icon: Icons.notifications_none, message: l10n.alertsEmpty)
        else
          ...state.alerts.map(
            (alert) => AppCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      StatusChip(
                        label: _severityLabel(l10n, alert.severity),
                        tone: switch (alert.severity) {
                          'CRITICAL' => Tone.critical,
                          'WARNING' => Tone.warning,
                          _ => Tone.info,
                        },
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          _statusLabel(l10n, alert.status),
                          textAlign: TextAlign.end,
                          style: const TextStyle(
                            color: AppColors.muted,
                            fontSize: 12,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 8),
                  Text(
                    alertCodeLabel(AppLocalizations.of(context)!, alert.code),
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  const SizedBox(height: 4),
                  Text(alert.message),
                  if (canAct && state.isOnline) ...[
                    const SizedBox(height: AppSpace.gap),
                    _actions(context, [
                      if (alert.status == 'OPEN')
                        SecondaryButton(
                          label: l10n.alertsAcknowledge,
                          onPressed: () => _showAckDialog(context, ref, alert),
                        ),
                      PrimaryButton(
                        label: l10n.alertsResolve,
                        onPressed: () =>
                            _showResolveDialog(context, ref, alert),
                      ),
                    ]),
                  ],
                ],
              ),
            ),
          ),
      ],
    );
  }
}
