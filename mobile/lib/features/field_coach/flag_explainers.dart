import '../../l10n/app_localizations.dart';

/// Concise 2-line bilingual micro-explainer for operational & compliance flags.
class FlagExplainer {
  const FlagExplainer({
    required this.whyMatters,
    required this.whatToCheckNext,
  });

  final String whyMatters;
  final String whatToCheckNext;
}

/// Offline lookup table mapping alert/compliance codes to plain-language
/// explanations. Returns `null` for codes without a dedicated micro-explainer.
FlagExplainer? lookupFlagExplainer(AppLocalizations l10n, String code) {
  return switch (code.toUpperCase()) {
    'PHI_HOLD_ACTIVE' => FlagExplainer(
        whyMatters: l10n.fcWhyPhiHoldWhy,
        whatToCheckNext: l10n.fcWhyPhiHoldCheck,
      ),
    'PHI_CONFLICT_ON_HARVEST' => FlagExplainer(
        whyMatters: l10n.fcWhyPhiConflictWhy,
        whatToCheckNext: l10n.fcWhyPhiConflictCheck,
      ),
    'RETROACTIVE_PHI_CONFLICT' => FlagExplainer(
        whyMatters: l10n.fcWhyRetroPhiWhy,
        whatToCheckNext: l10n.fcWhyRetroPhiCheck,
      ),
    'WITHDRAWAL_HOLD_ACTIVE' => FlagExplainer(
        whyMatters: l10n.fcWhyWithdrawalWhy,
        whatToCheckNext: l10n.fcWhyWithdrawalCheck,
      ),
    'RETROACTIVE_WITHDRAWAL_CONFLICT' => FlagExplainer(
        whyMatters: l10n.fcWhyRetroWithdrawalWhy,
        whatToCheckNext: l10n.fcWhyRetroWithdrawalCheck,
      ),
    'FAUNA_HEAT_MILD' || 'HEAT_STRESS' => FlagExplainer(
        whyMatters: l10n.fcWhyHeatMildWhy,
        whatToCheckNext: l10n.fcWhyHeatMildCheck,
      ),
    'FAUNA_HEAT_CRITICAL' => FlagExplainer(
        whyMatters: l10n.fcWhyHeatCritWhy,
        whatToCheckNext: l10n.fcWhyHeatCritCheck,
      ),
    'APPETITE_DROP_ALERT' => FlagExplainer(
        whyMatters: l10n.fcWhyAppetiteWhy,
        whatToCheckNext: l10n.fcWhyAppetiteCheck,
      ),
    'OVERCROWDING_WARN' => FlagExplainer(
        whyMatters: l10n.fcWhyOvercrowdWhy,
        whatToCheckNext: l10n.fcWhyOvercrowdCheck,
      ),
    'AQUA_HIGH_AMMONIA' || 'HIGH_AMMONIA' || 'AQUA_NH3_HIGH' => FlagExplainer(
        whyMatters: l10n.fcWhyAmmoniaWhy,
        whatToCheckNext: l10n.fcWhyAmmoniaCheck,
      ),
    'AQUA_LOW_DO' || 'LOW_DO' || 'HYDRO_DO_LOW' => FlagExplainer(
        whyMatters: l10n.fcWhyDoWhy,
        whatToCheckNext: l10n.fcWhyDoCheck,
      ),
    'AQUA_PH_OUT_OF_RANGE' || 'AQUA_PH_ALERT' || 'PH_ALERT' => FlagExplainer(
        whyMatters: l10n.fcWhyPhWhy,
        whatToCheckNext: l10n.fcWhyPhCheck,
      ),
    'MOISTURE_DROP_ANOMALY' => FlagExplainer(
        whyMatters: l10n.fcWhyMoistureDropWhy,
        whatToCheckNext: l10n.fcWhyMoistureDropCheck,
      ),
    'SUSPECT_CLOG_OR_LEAK' || 'CLOGGED_LINE' || 'PIPE_BURST_LEAK' =>
      FlagExplainer(
        whyMatters: l10n.fcWhyClogLeakWhy,
        whatToCheckNext: l10n.fcWhyClogLeakCheck,
      ),
    'NUTRIENT_DEFICIT' || 'NUTRIENT_PLAN_SHORT' => FlagExplainer(
        whyMatters: l10n.fcWhyNutrientDefWhy,
        whatToCheckNext: l10n.fcWhyNutrientDefCheck,
      ),
    'DATA_INCOMPLETE' => FlagExplainer(
        whyMatters: l10n.fcWhyDataIncWhy,
        whatToCheckNext: l10n.fcWhyDataIncCheck,
      ),
    _ => null,
  };
}
