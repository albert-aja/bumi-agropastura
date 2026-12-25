import 'package:flutter/material.dart';

import '../../core/network/api_models.dart';
import '../../core/theme/app_colors.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import 'alert_labels.dart';

String severityLabel(AppLocalizations l10n, String severity) =>
    switch (severity) {
      'CRITICAL' => l10n.alertsSeverityCritical,
      'WARNING' => l10n.alertsSeverityWarning,
      _ => l10n.alertsSeverityInfo,
    };

Tone severityTone(String severity) => switch (severity) {
  'CRITICAL' => Tone.critical,
  'WARNING' => Tone.warning,
  _ => Tone.info,
};

/// Short form of an alert: severity, what happened, which rule.
class AlertSummaryCard extends StatelessWidget {
  const AlertSummaryCard(this.alert, {super.key, required this.onTap});

  final AlertItem alert;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => AppCard(
    onTap: onTap,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        StatusChip(
          label: severityLabel(AppLocalizations.of(context)!, alert.severity),
          tone: severityTone(alert.severity),
        ),
        const SizedBox(height: 8),
        Text(alert.message, style: Theme.of(context).textTheme.titleMedium),
        Text(
          alertCodeLabel(AppLocalizations.of(context)!, alert.code),
          style: const TextStyle(color: AppColors.muted, fontSize: 12),
        ),
      ],
    ),
  );
}
