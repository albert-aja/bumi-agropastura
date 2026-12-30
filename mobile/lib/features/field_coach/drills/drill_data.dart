import '../../../l10n/app_localizations.dart';

/// A single multiple-choice question inside a 60-second Field Drill.
class DrillQuestion {
  const DrillQuestion({
    required this.prompt,
    required this.options,
    required this.correctIndex,
    required this.why,
  }) : assert(options.length == 3),
       assert(correctIndex >= 0 && correctIndex < 3);

  final String prompt;
  final List<String> options;
  final int correctIndex;
  final String why;
}

/// Pack grouping for Field Drills so core progress stays stable.
enum DrillPack { core, postHarvest }

/// Offline 3-question (~60s) operational best-practice drill.
class FieldDrill {
  const FieldDrill({
    required this.id,
    required this.title,
    required this.badgeLabel,
    required this.domainLabel,
    required this.careGuideDomain,
    required this.questions,
    this.pack = DrillPack.core,
  });

  final String id;
  final String title;
  final String badgeLabel;
  final String domainLabel;
  final String careGuideDomain;
  final List<DrillQuestion> questions;
  final DrillPack pack;
}

/// Ordered catalog of 10 offline, advisory-only Field Drills (6 core + 4 post-harvest).
List<FieldDrill> getFieldDrills(AppLocalizations l10n) => [
  FieldDrill(
    id: 'safe_spraying',
    title: l10n.fdD1Title,
    badgeLabel: l10n.fdD1Badge,
    domainLabel: l10n.fdDomainCrop,
    careGuideDomain: 'crop',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD1Q1,
        options: [l10n.fdD1Q1A, l10n.fdD1Q1B, l10n.fdD1Q1C],
        correctIndex: 0,
        why: l10n.fdD1Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD1Q2,
        options: [l10n.fdD1Q2A, l10n.fdD1Q2B, l10n.fdD1Q2C],
        correctIndex: 1,
        why: l10n.fdD1Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD1Q3,
        options: [l10n.fdD1Q3A, l10n.fdD1Q3B, l10n.fdD1Q3C],
        correctIndex: 1,
        why: l10n.fdD1Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'smart_feeding',
    title: l10n.fdD2Title,
    badgeLabel: l10n.fdD2Badge,
    domainLabel: l10n.fdDomainLivestock,
    careGuideDomain: 'livestock',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD2Q1,
        options: [l10n.fdD2Q1A, l10n.fdD2Q1B, l10n.fdD2Q1C],
        correctIndex: 0,
        why: l10n.fdD2Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD2Q2,
        options: [l10n.fdD2Q2A, l10n.fdD2Q2B, l10n.fdD2Q2C],
        correctIndex: 0,
        why: l10n.fdD2Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD2Q3,
        options: [l10n.fdD2Q3A, l10n.fdD2Q3B, l10n.fdD2Q3C],
        correctIndex: 1,
        why: l10n.fdD2Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'heat_withdrawal',
    title: l10n.fdD3Title,
    badgeLabel: l10n.fdD3Badge,
    domainLabel: l10n.fdDomainLivestock,
    careGuideDomain: 'livestock',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD3Q1,
        options: [l10n.fdD3Q1A, l10n.fdD3Q1B, l10n.fdD3Q1C],
        correctIndex: 1,
        why: l10n.fdD3Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD3Q2,
        options: [l10n.fdD3Q2A, l10n.fdD3Q2B, l10n.fdD3Q2C],
        correctIndex: 1,
        why: l10n.fdD3Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD3Q3,
        options: [l10n.fdD3Q3A, l10n.fdD3Q3B, l10n.fdD3Q3C],
        correctIndex: 0,
        why: l10n.fdD3Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'palm_ripeness',
    title: l10n.fdD4Title,
    badgeLabel: l10n.fdD4Badge,
    domainLabel: l10n.fdDomainCrop,
    careGuideDomain: 'crop',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD4Q1,
        options: [l10n.fdD4Q1A, l10n.fdD4Q1B, l10n.fdD4Q1C],
        correctIndex: 1,
        why: l10n.fdD4Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD4Q2,
        options: [l10n.fdD4Q2A, l10n.fdD4Q2B, l10n.fdD4Q2C],
        correctIndex: 1,
        why: l10n.fdD4Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD4Q3,
        options: [l10n.fdD4Q3A, l10n.fdD4Q3B, l10n.fdD4Q3C],
        correctIndex: 0,
        why: l10n.fdD4Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'pond_water',
    title: l10n.fdD5Title,
    badgeLabel: l10n.fdD5Badge,
    domainLabel: l10n.fdDomainAqua,
    careGuideDomain: 'aquaculture',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD5Q1,
        options: [l10n.fdD5Q1A, l10n.fdD5Q1B, l10n.fdD5Q1C],
        correctIndex: 0,
        why: l10n.fdD5Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD5Q2,
        options: [l10n.fdD5Q2A, l10n.fdD5Q2B, l10n.fdD5Q2C],
        correctIndex: 1,
        why: l10n.fdD5Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD5Q3,
        options: [l10n.fdD5Q3A, l10n.fdD5Q3B, l10n.fdD5Q3C],
        correctIndex: 1,
        why: l10n.fdD5Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'honest_records',
    title: l10n.fdD6Title,
    badgeLabel: l10n.fdD6Badge,
    domainLabel: l10n.fdDomainRecords,
    careGuideDomain: 'all',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD6Q1,
        options: [l10n.fdD6Q1A, l10n.fdD6Q1B, l10n.fdD6Q1C],
        correctIndex: 0,
        why: l10n.fdD6Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD6Q2,
        options: [l10n.fdD6Q2A, l10n.fdD6Q2B, l10n.fdD6Q2C],
        correctIndex: 0,
        why: l10n.fdD6Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD6Q3,
        options: [l10n.fdD6Q3A, l10n.fdD6Q3B, l10n.fdD6Q3C],
        correctIndex: 1,
        why: l10n.fdD6Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'cocoa_coffee_fermentation',
    pack: DrillPack.postHarvest,
    title: l10n.fdD7Title,
    badgeLabel: l10n.fdD7Badge,
    domainLabel: l10n.fdDomainCrop,
    careGuideDomain: 'crop',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD7Q1,
        options: [l10n.fdD7Q1A, l10n.fdD7Q1B, l10n.fdD7Q1C],
        correctIndex: 1,
        why: l10n.fdD7Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD7Q2,
        options: [l10n.fdD7Q2A, l10n.fdD7Q2B, l10n.fdD7Q2C],
        correctIndex: 0,
        why: l10n.fdD7Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD7Q3,
        options: [l10n.fdD7Q3A, l10n.fdD7Q3B, l10n.fdD7Q3C],
        correctIndex: 2,
        why: l10n.fdD7Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'paddy_drying',
    pack: DrillPack.postHarvest,
    title: l10n.fdD8Title,
    badgeLabel: l10n.fdD8Badge,
    domainLabel: l10n.fdDomainCrop,
    careGuideDomain: 'crop',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD8Q1,
        options: [l10n.fdD8Q1A, l10n.fdD8Q1B, l10n.fdD8Q1C],
        correctIndex: 0,
        why: l10n.fdD8Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD8Q2,
        options: [l10n.fdD8Q2A, l10n.fdD8Q2B, l10n.fdD8Q2C],
        correctIndex: 2,
        why: l10n.fdD8Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD8Q3,
        options: [l10n.fdD8Q3A, l10n.fdD8Q3B, l10n.fdD8Q3C],
        correctIndex: 1,
        why: l10n.fdD8Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'carcass_chilling',
    pack: DrillPack.postHarvest,
    title: l10n.fdD9Title,
    badgeLabel: l10n.fdD9Badge,
    domainLabel: l10n.fdDomainLivestock,
    careGuideDomain: 'livestock',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD9Q1,
        options: [l10n.fdD9Q1A, l10n.fdD9Q1B, l10n.fdD9Q1C],
        correctIndex: 2,
        why: l10n.fdD9Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD9Q2,
        options: [l10n.fdD9Q2A, l10n.fdD9Q2B, l10n.fdD9Q2C],
        correctIndex: 0,
        why: l10n.fdD9Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD9Q3,
        options: [l10n.fdD9Q3A, l10n.fdD9Q3B, l10n.fdD9Q3C],
        correctIndex: 1,
        why: l10n.fdD9Q3Why,
      ),
    ],
  ),
  FieldDrill(
    id: 'compost_turning',
    pack: DrillPack.postHarvest,
    title: l10n.fdD10Title,
    badgeLabel: l10n.fdD10Badge,
    domainLabel: l10n.fdDomainLivestock,
    careGuideDomain: 'livestock',
    questions: [
      DrillQuestion(
        prompt: l10n.fdD10Q1,
        options: [l10n.fdD10Q1A, l10n.fdD10Q1B, l10n.fdD10Q1C],
        correctIndex: 1,
        why: l10n.fdD10Q1Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD10Q2,
        options: [l10n.fdD10Q2A, l10n.fdD10Q2B, l10n.fdD10Q2C],
        correctIndex: 0,
        why: l10n.fdD10Q2Why,
      ),
      DrillQuestion(
        prompt: l10n.fdD10Q3,
        options: [l10n.fdD10Q3A, l10n.fdD10Q3B, l10n.fdD10Q3C],
        correctIndex: 2,
        why: l10n.fdD10Q3Why,
      ),
    ],
  ),
];
