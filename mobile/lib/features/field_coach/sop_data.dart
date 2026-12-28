import '../../l10n/app_localizations.dart';

/// Operational topics for the just-in-time "Cara Benar" SOP drawer.
enum FieldCoachTopic {
  feeding,
  spraying,
  waterReading,
  harvest,
  palmHarvest,
}

/// Offline, non-diagnostic SOP guide for a field form.
class SopGuide {
  const SopGuide({
    required this.title,
    required this.steps,
    required this.watchOut,
    this.speciesNote,
  });

  final String title;
  final List<String> steps;
  final String watchOut;
  final String? speciesNote;
}

/// Resolves the localized SOP steps and optional species/purpose note for [topic].
SopGuide getSopGuide(
  AppLocalizations l10n,
  FieldCoachTopic topic, {
  String? species,
  String? purpose,
}) {
  switch (topic) {
    case FieldCoachTopic.feeding:
      final norm = '${species ?? ''} ${purpose ?? ''}'.toLowerCase();
      String? note;
      if (norm.contains('pig') || norm.contains('swine') || norm.contains('babi')) {
        note = l10n.fcSopFeedNotePig;
      } else if (norm.contains('poultry') ||
          norm.contains('chicken') ||
          norm.contains('duck') ||
          norm.contains('layer') ||
          norm.contains('broiler')) {
        note = l10n.fcSopFeedNotePoultry;
      } else if (norm.contains('cattle') ||
          norm.contains('beef') ||
          norm.contains('dairy') ||
          norm.contains('goat') ||
          norm.contains('sheep') ||
          norm.contains('buffalo')) {
        note = l10n.fcSopFeedNoteRuminant;
      }
      return SopGuide(
        title: l10n.fcSopFeedTitle,
        steps: [
          l10n.fcSopFeedStep1,
          l10n.fcSopFeedStep2,
          l10n.fcSopFeedStep3,
          l10n.fcSopFeedStep4,
        ],
        watchOut: l10n.fcSopFeedWatchOut,
        speciesNote: note,
      );
    case FieldCoachTopic.spraying:
      return SopGuide(
        title: l10n.fcSopSprayTitle,
        steps: [
          l10n.fcSopSprayStep1,
          l10n.fcSopSprayStep2,
          l10n.fcSopSprayStep3,
          l10n.fcSopSprayStep4,
        ],
        watchOut: l10n.fcSopSprayWatchOut,
      );
    case FieldCoachTopic.waterReading:
      return SopGuide(
        title: l10n.fcSopWaterTitle,
        steps: [
          l10n.fcSopWaterStep1,
          l10n.fcSopWaterStep2,
          l10n.fcSopWaterStep3,
          l10n.fcSopWaterStep4,
        ],
        watchOut: l10n.fcSopWaterWatchOut,
      );
    case FieldCoachTopic.harvest:
      return SopGuide(
        title: l10n.fcSopHarvestTitle,
        steps: [
          l10n.fcSopHarvestStep1,
          l10n.fcSopHarvestStep2,
          l10n.fcSopHarvestStep3,
          l10n.fcSopHarvestStep4,
        ],
        watchOut: l10n.fcSopHarvestWatchOut,
      );
    case FieldCoachTopic.palmHarvest:
      return SopGuide(
        title: l10n.fcSopPalmTitle,
        steps: [
          l10n.fcSopPalmStep1,
          l10n.fcSopPalmStep2,
          l10n.fcSopPalmStep3,
          l10n.fcSopPalmStep4,
        ],
        watchOut: l10n.fcSopPalmWatchOut,
      );
  }
}
