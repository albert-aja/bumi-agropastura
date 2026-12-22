import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_models.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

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
        builder: (ctx, setLocalState) => AlertDialog(
          title: Text(l10n.alertsResolveDialogTitle),
          content: TextField(
            controller: ctrl,
            maxLines: 3,
            decoration: InputDecoration(
              labelText: l10n.alertsResolveReasonLabel,
              errorText: error,
              border: const OutlineInputBorder(),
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
      builder: (ctx) => AlertDialog(
        title: Text(l10n.alertsAckDialogTitle),
        content: TextField(
          controller: ctrl,
          maxLines: 2,
          decoration: InputDecoration(
            labelText: l10n.alertsAckNoteLabel,
            border: const OutlineInputBorder(),
          ),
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
      padding: const EdgeInsets.all(16),
      children: [
        Text(
          l10n.alertsTitle,
          style: Theme.of(context).textTheme.headlineSmall?.copyWith(
            fontWeight: FontWeight.w800,
          ),
        ),
        if (!canAct) ...[
          const SizedBox(height: 8),
          Card(
            color: const Color(0xFFF1F5F9),
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: Text(l10n.alertsViewOnlyNote),
            ),
          ),
        ],
        const SizedBox(height: 12),
        if (state.alerts.isEmpty)
          Card(
            child: Padding(
              padding: const EdgeInsets.all(20),
              child: Text(l10n.alertsEmpty),
            ),
          )
        else
          ...state.alerts.map(
            (alert) => Card(
              margin: const EdgeInsets.symmetric(vertical: 6),
              child: Padding(
                padding: const EdgeInsets.all(14),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Chip(label: Text(_severityLabel(l10n, alert.severity))),
                        const SizedBox(width: 8),
                        Chip(label: Text(_statusLabel(l10n, alert.status))),
                      ],
                    ),
                    const SizedBox(height: 6),
                    Text(
                      alert.code,
                      style: const TextStyle(fontWeight: FontWeight.w800),
                    ),
                    const SizedBox(height: 4),
                    Text(alert.message),
                    if (canAct && state.isOnline) ...[
                      const SizedBox(height: 12),
                      Wrap(
                        spacing: 8,
                        children: [
                          if (alert.status == 'OPEN')
                            OutlinedButton(
                              onPressed: () =>
                                  _showAckDialog(context, ref, alert),
                              child: Text(l10n.alertsAcknowledge),
                            ),
                          FilledButton(
                            onPressed: () =>
                                _showResolveDialog(context, ref, alert),
                            child: Text(l10n.alertsResolve),
                          ),
                        ],
                      ),
                    ],
                  ],
                ),
              ),
            ),
          ),
      ],
    );
  }
}
