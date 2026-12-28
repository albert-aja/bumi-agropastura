import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import 'field_coach_math.dart';

/// 1-tap button to open a pure-Flutter offline visual field guide.
class VisualGuideButton extends StatelessWidget {
  const VisualGuideButton({
    super.key,
    required this.label,
    required this.onPressed,
    this.icon = Icons.visibility_outlined,
  });

  final String label;
  final VoidCallback onPressed;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    return OutlinedButton.icon(
      style: OutlinedButton.styleFrom(
        minimumSize: const Size(48, 48),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        side: BorderSide(color: context.colors.borderStrong),
        foregroundColor: context.colors.brand,
        backgroundColor: context.colors.card,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.button),
        ),
      ),
      onPressed: onPressed,
      icon: Icon(icon, size: 18),
      label: Text(
        label,
        style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600),
      ),
    );
  }
}

/// Opens the Body Condition Score (BCS 1–5) offline visual reference sheet.
Future<void> showBcsGuideSheet(BuildContext context) => showBumiSheet<void>(
  context,
  builder: (_) => const BcsGuideSheet(),
);

/// Opens the Oil Palm FFB Ripeness (Fraksi 00–5) offline visual sheet.
Future<void> showPalmFraksiGuideSheet(BuildContext context) =>
    showBumiSheet<void>(
      context,
      builder: (_) => const PalmFraksiGuideSheet(),
    );

/// Opens the Pond Water Color & Behavior offline visual sheet.
Future<void> showPondWaterGuideSheet(BuildContext context) =>
    showBumiSheet<void>(
      context,
      builder: (_) => const PondWaterGuideSheet(),
    );

class _BcsBand {
  const _BcsBand({
    required this.score,
    required this.title,
    required this.cue,
    required this.detail,
    required this.tone,
    required this.fillFraction,
  });

  final int score;
  final String title;
  final String cue;
  final String detail;
  final Tone tone;
  final double fillFraction;
}

/// Offline visual & tactile BCS 1–5 scale for cattle, goats, and sheep.
class BcsGuideSheet extends StatefulWidget {
  const BcsGuideSheet({super.key});

  @override
  State<BcsGuideSheet> createState() => _BcsGuideSheetState();
}

class _BcsGuideSheetState extends State<BcsGuideSheet> {
  int _selected = 3;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final bands = [
      _BcsBand(
        score: 1,
        title: l10n.fcBcs1Title,
        cue: l10n.fcBcs1Cue,
        detail: l10n.fcBcs1Detail,
        tone: Tone.critical,
        fillFraction: 0.2,
      ),
      _BcsBand(
        score: 2,
        title: l10n.fcBcs2Title,
        cue: l10n.fcBcs2Cue,
        detail: l10n.fcBcs2Detail,
        tone: Tone.warning,
        fillFraction: 0.4,
      ),
      _BcsBand(
        score: 3,
        title: l10n.fcBcs3Title,
        cue: l10n.fcBcs3Cue,
        detail: l10n.fcBcs3Detail,
        tone: Tone.ok,
        fillFraction: 0.6,
      ),
      _BcsBand(
        score: 4,
        title: l10n.fcBcs4Title,
        cue: l10n.fcBcs4Cue,
        detail: l10n.fcBcs4Detail,
        tone: Tone.warning,
        fillFraction: 0.8,
      ),
      _BcsBand(
        score: 5,
        title: l10n.fcBcs5Title,
        cue: l10n.fcBcs5Cue,
        detail: l10n.fcBcs5Detail,
        tone: Tone.critical,
        fillFraction: 1.0,
      ),
    ];

    final active = bands.firstWhere((b) => b.score == _selected);

    return BumiBottomSheet(
      title: l10n.fcGuideBcsTitle,
      subtitle: l10n.fcGuideBcsSubtitle,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final band in bands)
            BumiCard(
              tone: band.score == _selected ? band.tone : Tone.neutral,
              accentColor: band.tone.color(context),
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
              onTap: () => setState(() => _selected = band.score),
              child: Row(
                children: [
                  SizedBox(
                    width: 44,
                    child: _BcsGaugeBar(
                      fraction: band.fillFraction,
                      color: band.tone.color(context),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          band.title,
                          style: TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w700,
                            color: context.colors.text,
                            fontFeatures: BumiTheme.tabularFigures,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          band.cue,
                          style: TextStyle(
                            fontSize: 12,
                            color: context.colors.secondary,
                          ),
                        ),
                      ],
                    ),
                  ),
                  Icon(
                    band.score == _selected
                        ? Icons.radio_button_checked
                        : Icons.radio_button_off,
                    color: band.tone.textColor(context),
                    size: 20,
                  ),
                ],
              ),
            ),
          const SizedBox(height: 4),
          BumiCard(
            tone: active.tone,
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  active.title,
                  style: TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                    color: active.tone.textColor(context),
                    fontFeatures: BumiTheme.tabularFigures,
                  ),
                ),
                const SizedBox(height: 4),
                Text(
                  active.detail,
                  style: TextStyle(fontSize: 13, color: context.colors.text),
                ),
              ],
            ),
          ),
          Text(
            l10n.fcAdvisoryNote,
            style: TextStyle(fontSize: 12, color: context.colors.muted),
          ),
        ],
      ),
    );
  }
}

class _BcsGaugeBar extends StatelessWidget {
  const _BcsGaugeBar({required this.fraction, required this.color});

  final double fraction;
  final Color color;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 12,
      decoration: BoxDecoration(
        color: context.colors.track,
        borderRadius: BorderRadius.circular(AppRadius.pill),
        border: Border.all(color: context.colors.border),
      ),
      alignment: AlignmentDirectional.centerStart,
      child: FractionallySizedBox(
        widthFactor: fraction,
        child: Container(
          decoration: BoxDecoration(
            color: color,
            borderRadius: BorderRadius.circular(AppRadius.pill),
          ),
        ),
      ),
    );
  }
}

/// Offline Oil Palm FFB Ripeness Fractions (Fraksi 00–5) visual cheat sheet.
class PalmFraksiGuideSheet extends StatelessWidget {
  const PalmFraksiGuideSheet({super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final items = [
      (l10n.fcPalmF00Title, l10n.fcPalmF00Cue, context.colors.text, false),
      (l10n.fcPalmF01Title, l10n.fcPalmF01Cue, context.colors.warningDark, false),
      (l10n.fcPalmF1Title, l10n.fcPalmF1Cue, context.colors.warning, false),
      (l10n.fcPalmF2Title, l10n.fcPalmF2Cue, context.colors.ok, true),
      (l10n.fcPalmF3Title, l10n.fcPalmF3Cue, context.colors.okDark, true),
      (l10n.fcPalmF4Title, l10n.fcPalmF4Cue, context.colors.sun, false),
      (l10n.fcPalmF5Title, l10n.fcPalmF5Cue, context.colors.critical, false),
    ];

    return BumiBottomSheet(
      title: l10n.fcGuidePalmTitle,
      subtitle: l10n.fcGuidePalmSubtitle,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final (title, cue, swatch, isOptimal) in items)
            BumiCard(
              tone: isOptimal ? Tone.ok : Tone.neutral,
              accentColor: swatch,
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.all(12),
              child: Row(
                children: [
                  Container(
                    width: 24,
                    height: 24,
                    decoration: BoxDecoration(
                      color: swatch,
                      shape: BoxShape.circle,
                      border: Border.all(color: context.colors.borderStrong),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: Text(
                                title,
                                style: TextStyle(
                                  fontSize: 14,
                                  fontWeight: FontWeight.w700,
                                  color: context.colors.text,
                                  fontFeatures: BumiTheme.tabularFigures,
                                ),
                              ),
                            ),
                            if (isOptimal)
                              BumiStatusBadge(
                                label: l10n.fcPalmOptimalBadge,
                                tone: Tone.ok,
                              ),
                          ],
                        ),
                        const SizedBox(height: 2),
                        Text(
                          cue,
                          style: TextStyle(
                            fontSize: 12,
                            color: context.colors.secondary,
                            fontFeatures: BumiTheme.tabularFigures,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          Text(
            l10n.fcAdvisoryNote,
            style: TextStyle(fontSize: 12, color: context.colors.muted),
          ),
        ],
      ),
    );
  }
}

/// Offline Pond Water Color & Fish/Shrimp Behavior visual guide.
class PondWaterGuideSheet extends StatelessWidget {
  const PondWaterGuideSheet({super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colors = [
      (l10n.fcPondGreenTitle, l10n.fcPondGreenCue, Tone.ok, context.colors.ok),
      (l10n.fcPondBrownTitle, l10n.fcPondBrownCue, Tone.ok, context.colors.sage),
      (l10n.fcPondDarkTitle, l10n.fcPondDarkCue, Tone.warning, context.colors.brandDark),
      (l10n.fcPondClearTitle, l10n.fcPondClearCue, Tone.info, context.colors.water),
      (l10n.fcPondRedTitle, l10n.fcPondRedCue, Tone.critical, context.colors.critical),
    ];

    return BumiBottomSheet(
      title: l10n.fcGuidePondTitle,
      subtitle: l10n.fcGuidePondSubtitle,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final (title, cue, tone, swatch) in colors)
            BumiCard(
              tone: Tone.neutral,
              accentColor: tone.color(context),
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.all(12),
              child: Row(
                children: [
                  Container(
                    width: 28,
                    height: 28,
                    decoration: BoxDecoration(
                      color: swatch,
                      borderRadius: BorderRadius.circular(8),
                      border: Border.all(color: context.colors.borderStrong),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          title,
                          style: TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w700,
                            color: context.colors.text,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          cue,
                          style: TextStyle(
                            fontSize: 12,
                            color: context.colors.secondary,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 4),
          BumiCard(
            tone: Tone.warning,
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.fcPondBehaviorTitle,
                  style: TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                    color: context.colors.warningDark,
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  '• ${l10n.fcPondBehaviorHealthy}',
                  style: TextStyle(fontSize: 13, color: context.colors.text),
                ),
                const SizedBox(height: 4),
                Text(
                  '• ${l10n.fcPondBehaviorGasping}',
                  style: TextStyle(fontSize: 13, color: context.colors.text),
                ),
                const SizedBox(height: 4),
                Text(
                  '• ${l10n.fcPondBehaviorLethargy}',
                  style: TextStyle(fontSize: 13, color: context.colors.text),
                ),
              ],
            ),
          ),
          Text(
            l10n.fcAdvisoryNote,
            style: TextStyle(fontSize: 12, color: context.colors.muted),
          ),
        ],
      ),
    );
  }
}

/// Helper for formatting tabular numbers in Field Coach sheets.
String coachNum(double value) => formatCoachNumber(value);
