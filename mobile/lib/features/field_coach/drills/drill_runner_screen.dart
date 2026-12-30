import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_theme.dart';
import '../../../core/widgets/buttons.dart';
import '../../../l10n/app_localizations.dart';
import '../../../widgets/ui/bumi_card.dart';
import '../../../widgets/ui/bumi_status_badge.dart';
import '../../help/care_guide_screen.dart';
import '../../work/drill_sharing.dart';
import 'drill_data.dart';
import 'drill_engine.dart';
import 'drill_progress_store.dart';

/// 60-second interactive 3-question Field Drill runner.
class DrillRunnerScreen extends ConsumerStatefulWidget {
  const DrillRunnerScreen({
    super.key,
    required this.drill,
    this.onResultRecorded,
  });

  final FieldDrill drill;

  /// Optional callback for standalone widget tests without a full provider.
  final ValueChanged<DrillResult>? onResultRecorded;

  @override
  ConsumerState<DrillRunnerScreen> createState() => _DrillRunnerScreenState();
}

class _DrillRunnerScreenState extends ConsumerState<DrillRunnerScreen> {
  int _index = 0;
  late List<int?> _answers;
  DrillResult? _result;

  @override
  void initState() {
    super.initState();
    _answers = List<int?>.filled(widget.drill.questions.length, null);
  }

  void _selectOption(int optionIdx) {
    if (_answers[_index] != null) return;
    setState(() {
      _answers[_index] = optionIdx;
    });
  }

  Future<void> _advance() async {
    if (_index + 1 < widget.drill.questions.length) {
      setState(() => _index++);
      return;
    }
    final res = evaluateDrill(
      drillId: widget.drill.id,
      correctIndices: [for (final q in widget.drill.questions) q.correctIndex],
      selectedAnswers: _answers,
    );
    if (widget.onResultRecorded != null) {
      widget.onResultRecorded!(res);
    } else {
      await ref.read(drillProgressProvider.notifier).recordResult(res);
      if (res.badgeEarned) {
        final updated = ref.read(drillProgressProvider);
        await ref.read(drillSharingProvider.notifier).onBadgesChanged(updated);
      }
    }
    if (!mounted) return;
    setState(() => _result = res);
  }

  void _restart() {
    setState(() {
      _index = 0;
      _answers = List<int?>.filled(widget.drill.questions.length, null);
      _result = null;
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final total = widget.drill.questions.length;

    return Scaffold(
      appBar: AppBar(title: Text(widget.drill.title)),
      body: SafeArea(
        child: _result == null
            ? _buildQuestionBody(context, l10n, total)
            : _buildSummaryBody(context, l10n, _result!),
      ),
    );
  }

  Widget _buildQuestionBody(
    BuildContext context,
    AppLocalizations l10n,
    int total,
  ) {
    final q = widget.drill.questions[_index];
    final picked = _answers[_index];
    final answered = picked != null;
    final isCorrect = picked == q.correctIndex;

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        // Wraps instead of overflowing at large text sizes.
        Wrap(
          spacing: 8,
          runSpacing: 6,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            BumiStatusBadge(
              label: l10n.fdQuestionProgress(_index + 1, total),
              tone: Tone.brand,
            ),
            BumiStatusBadge(
              label: widget.drill.domainLabel,
              tone: Tone.neutral,
            ),
            Text(
              l10n.fdDurationTag,
              style: TextStyle(
                fontSize: 12,
                fontWeight: FontWeight.w600,
                color: context.colors.muted,
                fontFeatures: BumiTheme.tabularFigures,
              ),
            ),
          ],
        ),
        const SizedBox(height: 10),
        ClipRRect(
          borderRadius: BorderRadius.circular(AppRadius.pill),
          child: LinearProgressIndicator(
            value: (_index + (answered ? 1 : 0)) / total,
            minHeight: 8,
            backgroundColor: context.colors.track,
            color: context.colors.brand,
          ),
        ),
        const SizedBox(height: AppSpace.section),
        BumiCard(
          tone: Tone.neutral,
          padding: const EdgeInsets.all(16),
          child: Text(
            q.prompt,
            style: TextStyle(
              fontSize: 16,
              fontWeight: FontWeight.w700,
              color: context.colors.text,
              height: 1.35,
            ),
          ),
        ),
        for (var i = 0; i < q.options.length; i++)
          _OptionCard(
            label: q.options[i],
            answered: answered,
            isSelected: picked == i,
            isCorrectOption: i == q.correctIndex,
            onTap: answered ? null : () => _selectOption(i),
          ),
        if (answered) ...[
          const SizedBox(height: 4),
          BumiCard(
            tone: isCorrect ? Tone.ok : Tone.warning,
            accentColor: isCorrect
                ? context.colors.ok
                : context.colors.warning,
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Icon(
                      isCorrect
                          ? Icons.check_circle_outline
                          : Icons.info_outline,
                      size: 18,
                      color: isCorrect
                          ? context.colors.okDark
                          : context.colors.warningDark,
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        isCorrect
                            ? l10n.fdFeedbackCorrect
                            : l10n.fdFeedbackReview,
                        style: TextStyle(
                          fontSize: 14,
                          fontWeight: FontWeight.w700,
                          color: isCorrect
                              ? context.colors.okDark
                              : context.colors.warningDark,
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 6),
                Text(
                  q.why,
                  style: TextStyle(fontSize: 13, color: context.colors.text),
                ),
              ],
            ),
          ),
          const SizedBox(height: 4),
          PrimaryButton(
            label: _index + 1 < total ? l10n.fdNextButton : l10n.fdFinishButton,
            onPressed: _advance,
          ),
        ],
      ],
    );
  }

  Widget _buildSummaryBody(
    BuildContext context,
    AppLocalizations l10n,
    DrillResult result,
  ) {
    final passed = result.badgeEarned;
    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        BumiCard(
          tone: passed ? Tone.ok : Tone.warning,
          accentColor: passed ? context.colors.ok : context.colors.warning,
          padding: const EdgeInsets.all(20),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Icon(
                    passed ? Icons.verified_outlined : Icons.replay_outlined,
                    size: 28,
                    color: passed
                        ? context.colors.okDark
                        : context.colors.warningDark,
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      passed
                          ? l10n.fdResultTitlePassed
                          : l10n.fdResultTitleRetry,
                      style: TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.w700,
                        color: context.colors.text,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  BumiStatusBadge(
                    label: l10n.fdResultScore(
                      result.score,
                      result.totalQuestions,
                    ),
                    tone: passed ? Tone.ok : Tone.warning,
                  ),
                  if (passed)
                    BumiStatusBadge(
                      label: widget.drill.badgeLabel,
                      tone: Tone.brand,
                      icon: Icons.workspace_premium_outlined,
                    ),
                ],
              ),
              const SizedBox(height: 12),
              Text(
                passed ? l10n.fdResultPassedBody : l10n.fdResultRetryBody,
                style: TextStyle(fontSize: 14, color: context.colors.secondary),
              ),
            ],
          ),
        ),
        const SizedBox(height: 4),
        if (!passed) ...[
          PrimaryButton(
            label: l10n.fdTryAgainButton,
            icon: Icons.refresh,
            onPressed: _restart,
          ),
          const SizedBox(height: AppSpace.gap),
        ],
        SecondaryButton(
          label: l10n.fdOpenCareGuideButton,
          icon: Icons.menu_book_outlined,
          onPressed: () => Navigator.of(context).push(
            MaterialPageRoute<void>(builder: (_) => const CareGuideScreen()),
          ),
        ),
        const SizedBox(height: AppSpace.gap),
        passed
            ? PrimaryButton(
                label: l10n.fdDoneButton,
                onPressed: () => Navigator.of(context).pop(),
              )
            : SecondaryButton(
                label: l10n.fdDoneButton,
                onPressed: () => Navigator.of(context).pop(),
              ),
      ],
    );
  }
}

class _OptionCard extends StatelessWidget {
  const _OptionCard({
    required this.label,
    required this.answered,
    required this.isSelected,
    required this.isCorrectOption,
    required this.onTap,
  });

  final String label;
  final bool answered;
  final bool isSelected;
  final bool isCorrectOption;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    Tone tone = Tone.neutral;
    Color? accent;
    IconData icon = Icons.radio_button_unchecked;

    if (answered) {
      if (isCorrectOption) {
        tone = Tone.ok;
        accent = context.colors.ok;
        icon = Icons.check_circle_outline;
      } else if (isSelected) {
        tone = Tone.critical;
        accent = context.colors.critical;
        icon = Icons.cancel_outlined;
      }
    }

    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 48),
      child: BumiCard(
        tone: tone,
        accentColor: accent,
        onTap: onTap,
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(
              icon,
              size: 20,
              color: tone == Tone.neutral
                  ? context.colors.muted
                  : tone.textColor(context),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Text(
                label,
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: isSelected ? FontWeight.w700 : FontWeight.w500,
                  color: context.colors.text,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
