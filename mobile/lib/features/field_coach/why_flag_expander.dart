import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import 'flag_explainers.dart';

/// Compact expandable "Why?" / "Kenapa?" micro-explainer for alert cards and
/// active PHI / withdrawal warning banners.
class WhyFlagExpander extends StatefulWidget {
  const WhyFlagExpander({
    super.key,
    required this.code,
  });

  final String code;

  @override
  State<WhyFlagExpander> createState() => _WhyFlagExpanderState();
}

class _WhyFlagExpanderState extends State<WhyFlagExpander> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final explainer = lookupFlagExplainer(l10n, widget.code);
    if (explainer == null) return const SizedBox.shrink();

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton.icon(
            style: TextButton.styleFrom(
              minimumSize: const Size(48, 48),
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
              foregroundColor: context.colors.brand,
            ),
            onPressed: () => setState(() => _expanded = !_expanded),
            icon: Icon(
              _expanded ? Icons.expand_less : Icons.help_outline,
              size: 18,
            ),
            label: Text(
              l10n.fcWhyButton,
              style: const TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w700,
              ),
            ),
          ),
        ),
        if (_expanded)
          BumiCard(
            tone: Tone.info,
            margin: const EdgeInsets.only(bottom: 4),
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.fcWhyMattersLabel,
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                    color: context.colors.infoDark,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  explainer.whyMatters,
                  style: TextStyle(
                    fontSize: 13,
                    color: context.colors.text,
                  ),
                ),
                const SizedBox(height: 8),
                Text(
                  l10n.fcWhatToCheckLabel,
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                    color: context.colors.infoDark,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  explainer.whatToCheckNext,
                  style: TextStyle(
                    fontSize: 13,
                    color: context.colors.text,
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}
