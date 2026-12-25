import 'package:material_ui/material_ui.dart';

import '../../core/network/api_models.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import 'alert_text.dart';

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

/// Short form of an alert with left accent bar, severity chip, and humanized title.
class AlertSummaryCard extends StatelessWidget {
  const AlertSummaryCard(this.alert, {super.key, required this.onTap});

  final AlertItem alert;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final tone = severityTone(alert.severity);
    final humanized = describeEnum(l10n, alert.code);

    return BumiCard(
      accentColor: tone.color(context),
      onTap: onTap,
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              StatusChip(
                label: severityLabel(l10n, alert.severity),
                tone: tone,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  humanized.label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: context.colors.muted,
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
              Icon(Icons.chevron_right, size: 18, color: context.colors.muted),
            ],
          ),
          const SizedBox(height: 8),
          Text(alertText(l10n, alert), style: Theme.of(context).textTheme.titleMedium),
        ],
      ),
    );
  }
}
