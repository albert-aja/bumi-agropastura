import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';
import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import 'bumi_card.dart';
import 'bumi_status_badge.dart';

/// Read-only list of forward harvest and milestone date estimates.
/// Uses theme tokens only, tabular figures, and renders `—` when date is null.
class BumiMilestoneList extends StatelessWidget {
  const BumiMilestoneList({
    super.key,
    required this.milestones,
    this.title,
  });

  final List<dynamic> milestones;
  final String? title;

  static const _tabular = [FontFeature.tabularFigures()];

  String _codeLabel(AppLocalizations l10n, String code) => switch (code) {
    'crop_harvest' => l10n.milestoneCodeCropHarvest,
    'oil_palm_next_round' => l10n.milestoneCodeOilPalmNextRound,
    'poultry_point_of_lay' => l10n.milestoneCodePoultryPointOfLay,
    'poultry_peak_lay' => l10n.milestoneCodePoultryPeakLay,
    'poultry_culling' => l10n.milestoneCodePoultryCulling,
    'poultry_hatch' => l10n.milestoneCodePoultryHatch,
    'pond_target_size' => l10n.milestoneCodePondTargetSize,
    _ => code,
  };

  String _statusLabel(AppLocalizations l10n, String status) => switch (status) {
    'overdue' => l10n.milestoneStatusOverdue,
    'due_soon' => l10n.milestoneStatusDueSoon,
    'upcoming' => l10n.milestoneStatusUpcoming,
    'ready' => l10n.milestoneStatusReady,
    _ => l10n.milestoneStatusMissingData,
  };

  Tone _statusTone(String status) => switch (status) {
    'overdue' => Tone.critical,
    'due_soon' => Tone.warning,
    'ready' => Tone.ok,
    'upcoming' => Tone.info,
    _ => Tone.neutral,
  };

  String _missingLabel(AppLocalizations l10n, String? reason) =>
      switch (reason) {
        'no_harvest_gdd_trait' => l10n.milestoneMissingNoHarvestGddTrait,
        'no_recent_gdd' => l10n.milestoneMissingNoRecentGdd,
        'zero_gdd_rate' => l10n.milestoneMissingZeroGddRate,
        'no_harvest_history' => l10n.milestoneMissingNoHarvestHistory,
        'no_rotation_trait' => l10n.milestoneMissingNoRotationTrait,
        'missing_placed_on' => l10n.milestoneMissingPlacedOn,
        'missing_hatch_set_on' => l10n.milestoneMissingHatchSetOn,
        'no_poultry_trait' => l10n.milestoneMissingNoPoultryTrait,
        'no_recent_sample' => l10n.milestoneMissingNoRecentSample,
        'no_target_size_trait' => l10n.milestoneMissingNoTargetSizeTrait,
        'no_growth_config' => l10n.milestoneMissingNoGrowthConfig,
        'horizon_exceeded' => l10n.milestoneMissingHorizonExceeded,
        _ => '—',
      };

  @override
  Widget build(BuildContext context) {
    if (milestones.isEmpty) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    final colors = context.colors;

    return BumiCard(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (title != null && title!.isNotEmpty) ...[
            Text(title!, style: Theme.of(context).textTheme.titleSmall),
            const SizedBox(height: 10),
          ],
          for (var i = 0; i < milestones.length; i++) ...[
            if (i > 0) ...[
              const SizedBox(height: 8),
              Divider(height: 1, color: colors.border),
              const SizedBox(height: 8),
            ],
            _buildRow(context, l10n, milestones[i] as Map<String, dynamic>),
          ],
        ],
      ),
    );
  }

  Widget _buildRow(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, dynamic> m,
  ) {
    final colors = context.colors;
    final code = (m['milestoneCode'] as String?) ?? '';
    final status = (m['status'] as String?) ?? 'missing_data';
    final estDate = m['estimatedDate'] as String?;
    final daysRem = (m['daysRemaining'] as num?)?.toInt();
    final missingReason = m['missingReason'] as String?;
    final isPlaceholder = m['isPlaceholder'] == true;
    final detail = m['detailLabel'] as String?;
    final basis = m['basisSummary'] as String?;

    final subText = (estDate == null || daysRem == null)
        ? _missingLabel(l10n, missingReason)
        : (daysRem < 0
            ? l10n.milestoneDaysOverdue(daysRem.abs())
            : (daysRem == 0
                ? l10n.milestoneDaysReady
                : l10n.milestoneDaysIn(daysRem)));

    final metaParts = <String>[
      if (detail != null && detail.isNotEmpty) detail,
      if (basis != null && basis.isNotEmpty) basis,
    ];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 6,
          runSpacing: 6,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(
              _codeLabel(l10n, code),
              style: TextStyle(
                fontSize: 14,
                fontWeight: FontWeight.w600,
                color: colors.text,
              ),
            ),
            BumiStatusBadge(
              label: _statusLabel(l10n, status),
              tone: _statusTone(status),
            ),
            if (isPlaceholder)
              BumiStatusBadge(
                label: l10n.milestonePlaceholder,
                tone: Tone.warning,
              ),
          ],
        ),
        const SizedBox(height: 4),
        Wrap(
          spacing: 8,
          runSpacing: 4,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(
              estDate == null || estDate.isEmpty
                  ? '—'
                  : formatDay(l10n.localeName, estDate),
              style: TextStyle(
                fontSize: 15,
                fontWeight: FontWeight.w600,
                color: colors.text,
                fontFeatures: _tabular,
              ),
            ),
            Text(
              subText,
              style: TextStyle(
                fontSize: 12,
                color: colors.muted,
                fontFeatures: _tabular,
              ),
            ),
          ],
        ),
        if (metaParts.isNotEmpty) ...[
          const SizedBox(height: 2),
          Text(
            metaParts.join(' · '),
            style: TextStyle(
              fontSize: 12,
              color: colors.muted,
              fontFeatures: _tabular,
            ),
          ),
        ],
      ],
    );
  }
}
