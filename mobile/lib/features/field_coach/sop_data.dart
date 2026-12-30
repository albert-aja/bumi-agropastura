import '../../l10n/app_localizations.dart';

/// Operational topics for the just-in-time "Cara Benar" SOP drawer.
enum FieldCoachTopic {
  feeding,
  spraying,
  waterReading,
  harvest,
  palmHarvest,
  cocoaFermentation,
  coffeeFermentation,
  paddyDrying,
  carcassChilling,
  compostTurning,
}

/// Maps a crop code to its matching post-harvest SOP topic, or null if none.
FieldCoachTopic? postHarvestTopicForCrop(String? cropCode) =>
    switch (cropCode?.trim().toUpperCase()) {
      'COCOA' => FieldCoachTopic.cocoaFermentation,
      'COFFEE' => FieldCoachTopic.coffeeFermentation,
      'PADI' => FieldCoachTopic.paddyDrying,
      _ => null,
    };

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
    case FieldCoachTopic.cocoaFermentation:
      return SopGuide(
        title: l10n.fcSopCocoaTitle,
        steps: [
          l10n.fcSopCocoaStep1,
          l10n.fcSopCocoaStep2,
          l10n.fcSopCocoaStep3,
          l10n.fcSopCocoaStep4,
        ],
        watchOut: l10n.fcSopCocoaWatchOut,
      );
    case FieldCoachTopic.coffeeFermentation:
      return SopGuide(
        title: l10n.fcSopCoffeeTitle,
        steps: [
          l10n.fcSopCoffeeStep1,
          l10n.fcSopCoffeeStep2,
          l10n.fcSopCoffeeStep3,
          l10n.fcSopCoffeeStep4,
        ],
        watchOut: l10n.fcSopCoffeeWatchOut,
      );
    case FieldCoachTopic.paddyDrying:
      return SopGuide(
        title: l10n.fcSopPaddyTitle,
        steps: [
          l10n.fcSopPaddyStep1,
          l10n.fcSopPaddyStep2,
          l10n.fcSopPaddyStep3,
          l10n.fcSopPaddyStep4,
        ],
        watchOut: l10n.fcSopPaddyWatchOut,
      );
    case FieldCoachTopic.carcassChilling:
      return SopGuide(
        title: l10n.fcSopCarcassTitle,
        steps: [
          l10n.fcSopCarcassStep1,
          l10n.fcSopCarcassStep2,
          l10n.fcSopCarcassStep3,
          l10n.fcSopCarcassStep4,
        ],
        watchOut: l10n.fcSopCarcassWatchOut,
      );
    case FieldCoachTopic.compostTurning:
      return SopGuide(
        title: l10n.fcSopCompostTitle,
        steps: [
          l10n.fcSopCompostStep1,
          l10n.fcSopCompostStep2,
          l10n.fcSopCompostStep3,
          l10n.fcSopCompostStep4,
        ],
        watchOut: l10n.fcSopCompostWatchOut,
      );
  }
}
