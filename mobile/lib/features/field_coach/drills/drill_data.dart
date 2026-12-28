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

/// Offline 3-question (~60s) operational best-practice drill.
class FieldDrill {
  const FieldDrill({
    required this.id,
    required this.title,
    required this.badgeLabel,
    required this.domainLabel,
    required this.careGuideDomain,
    required this.questions,
  });

  final String id;
  final String title;
  final String badgeLabel;
  final String domainLabel;
  final String careGuideDomain;
  final List<DrillQuestion> questions;
}

/// Ordered catalog of 6 offline, advisory-only Field Drills.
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
];
