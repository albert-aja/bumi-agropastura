import '../../l10n/app_localizations.dart';

/// Words for the codes a field worker meets; any other code is shown as it is.
String alertCodeLabel(AppLocalizations l10n, String code) => switch (code) {
  'PHI_HOLD_ACTIVE' => l10n.alertPhiHoldActive,
  'PHI_CONFLICT_ON_HARVEST' => l10n.alertPhiConflictOnHarvest,
  'RETROACTIVE_PHI_CONFLICT' => l10n.alertRetroactivePhi,
  'RETROACTIVE_WITHDRAWAL_CONFLICT' => l10n.alertRetroactiveWithdrawal,
  'FAUNA_HEAT_MILD' => l10n.alertFaunaHeatMild,
  'FAUNA_HEAT_CRITICAL' => l10n.alertFaunaHeatCritical,
  'OVERCROWDING_WARN' => l10n.alertOvercrowding,
  'BATCH_SPLIT_DUE' => l10n.alertBatchSplitDue,
  _ => code,
};
