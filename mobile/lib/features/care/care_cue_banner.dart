import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/headings.dart';
import '../../l10n/app_localizations.dart';
import 'care_cue.dart';

typedef CareCueText = String Function(AppLocalizations l10n, CareCue cue);

/// The sentence for each cue code this app knows. A code with no entry, for
/// example from a newer server, draws nothing.
final Map<String, CareCueText> careCueTexts = {};

List<CareCue> _known(List<CareCue> cues) => [
  for (final c in cues)
    if (careCueTexts.containsKey(c.code)) c,
];

class _AsOf extends StatelessWidget {
  const _AsOf(this.asOf);

  final DateTime asOf;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final time = DateFormat.MMMd(l10n.localeName).add_Hm().format(asOf.toLocal());
    return Text(l10n.careCueAsOf(time), style: TextStyle(fontSize: 12, color: context.colors.muted));
  }
}

class _Placeholder extends StatelessWidget {
  const _Placeholder();

  @override
  Widget build(BuildContext context) => Text(
    AppLocalizations.of(context)!.careCuePlaceholder,
    style: TextStyle(fontSize: 12, color: context.colors.muted),
  );
}

/// The cues of one subject. Pass only those active now (see [activeCues]).
class CareCueBanner extends StatelessWidget {
  const CareCueBanner({super.key, required this.cues, this.asOf});

  final List<CareCue> cues;

  /// When the server computed the list.
  final DateTime? asOf;

  @override
  Widget build(BuildContext context) {
    final known = _known(cues);
    if (known.isEmpty) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    return AppCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final cue in known)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Icon(Icons.info_outline, size: 20, color: context.colors.warningDark),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(careCueTexts[cue.code]!(l10n, cue)),
                        if (cue.placeholder) const _Placeholder(),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          if (asOf != null) _AsOf(asOf!),
        ],
      ),
    );
  }
}

/// Today's cues on Home: five at first, each opening its subject's passport.
class CareTodaySection extends StatefulWidget {
  const CareTodaySection({super.key, required this.cues, this.asOf});

  static const collapsedCount = 5;

  final List<CareCue> cues;
  final DateTime? asOf;

  @override
  State<CareTodaySection> createState() => _CareTodaySectionState();
}

class _CareTodaySectionState extends State<CareTodaySection> {
  bool _all = false;

  /// An aquaculture cohort has no passport of its own.
  static const _passportTypes = {'zone', 'block', 'herd', 'animal', 'water_unit'};

  @override
  Widget build(BuildContext context) {
    final known = _known(widget.cues);
    if (known.isEmpty) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    final shown = _all ? known : known.take(CareTodaySection.collapsedCount);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(l10n.careCueTodayTitle),
        AppCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final cue in shown)
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  leading: Icon(Icons.info_outline, color: context.colors.warningDark),
                  title: Text(cue.subjectLabel),
                  subtitle: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(careCueTexts[cue.code]!(l10n, cue)),
                      if (cue.placeholder) const _Placeholder(),
                    ],
                  ),
                  onTap: _passportTypes.contains(cue.subjectType)
                      ? () => context.push('/passport/${cue.subjectType}/${cue.subjectId}')
                      : null,
                ),
              if (!_all && known.length > CareTodaySection.collapsedCount)
                TextButton(
                  style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                  onPressed: () => setState(() => _all = true),
                  child: Text(l10n.careCueShowAll),
                ),
              if (widget.asOf != null) _AsOf(widget.asOf!),
            ],
          ),
        ),
      ],
    );
  }
}
