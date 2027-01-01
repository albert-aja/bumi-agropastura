import 'dart:math';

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
final Map<String, CareCueText> careCueTexts = {
  reentryCaution: (l10n, cue) => l10n.careCueReentry(
    _time(l10n, DateTime.tryParse('${cue.params['reentryAllowedAt']}') ?? cue.showUntil),
    '${cue.params['product'] ?? '—'}',
  ),
  recentSprayNoReentry: (l10n, cue) => l10n.careCueRecentSpray,
  holdFeed: _holdFeedText,
  gradeSizes: (l10n, cue) => l10n.careCueGradeSizes('${cue.params['ageDays'] ?? '—'}'),
  checkFeedTray: (l10n, cue) => l10n.careCueFeedTray,
  'BROODING_CHECK': (l10n, cue) => l10n.careCueBrooding,
  'FEED_STAGE_CHANGE': (l10n, cue) => l10n.careCueFeedStage('${cue.params['ageDays'] ?? '—'}'),
  'LATE_GROWTH_HEAT': (l10n, cue) => l10n.careCueLateHeat('${cue.params['ageDays'] ?? '—'}'),
  newArrivalWatch: (l10n, cue) =>
      l10n.careCueNewArrival('${cue.params['heads'] ?? '—'}', _date(l10n, cue.params['arrivedOn'])),
  postWeaningWatch: (l10n, cue) => cue.params['count'] == null
      ? l10n.careCuePostWeaning('${cue.params['tag'] ?? cue.subjectLabel}', _date(l10n, cue.params['weanedOn']))
      : l10n.careCuePostWeaningHerd('${cue.params['count']}'),
  treeImmatureCare: (l10n, cue) => cue.params['cropCode'] == 'OIL_PALM'
      ? l10n.careCuePalmImmature('${cue.params['ageYears'] ?? '—'}')
      : l10n.careCueTreeImmature('${cue.params['ageYears'] ?? '—'}'),
  treeMatureCare: (l10n, cue) => cue.params['cropCode'] == 'OIL_PALM'
      ? l10n.careCuePalmMature('${cue.params['ageYears'] ?? '—'}')
      : l10n.careCueTreeMature('${cue.params['ageYears'] ?? '—'}'),
  criticalStage: (l10n, cue) {
    final crop = '${cue.params['cropName'] ?? cue.params['cropCode'] ?? '—'}';
    final kind = '${cue.params['kind']}';
    return cue.params['expectedOn'] == null
        ? l10n.careCueStageNow(crop, kind)
        : l10n.careCueStageExpected(crop, kind, _date(l10n, cue.params['expectedOn']));
  },
  heatCheckDue: (l10n, cue) => l10n.careCueHeatCheck(_tag(cue), _date(l10n, cue.params['date'])),
  birthDue: (l10n, cue) => l10n.careCueBirthDue(_tag(cue), _date(l10n, cue.params['date'])),
  dryOffDue: (l10n, cue) => l10n.careCueDryOff(_tag(cue), _date(l10n, cue.params['date'])),
  weaningDue: (l10n, cue) => l10n.careCueWeaning(_tag(cue), _date(l10n, cue.params['date'])),
  rebreedDue: (l10n, cue) => l10n.careCueRebreed(_tag(cue), _date(l10n, cue.params['date'])),
  pondWaterCheck: (l10n, cue) => l10n.careCuePondWater(
    [
      for (final reason in cue.params['reasons'] as List? ?? const [])
        switch (reason) {
          'DO_LOW' => l10n.careCueReasonDoLow,
          'TEMP_OUT_OF_BAND' => l10n.careCueReasonTemp,
          'PH_OUT_OF_BAND' => l10n.careCueReasonPh,
          'SALINITY_OUT_OF_BAND' => l10n.careCueReasonSalinity,
          _ => '$reason',
        },
    ].join(', '),
    _time(l10n, DateTime.tryParse('${cue.params['readingAt']}') ?? cue.showFrom),
  ),
};

String _tag(CareCue cue) => '${cue.params['tag'] ?? cue.subjectLabel}';

String _date(AppLocalizations l10n, Object? value) {
  final date = DateTime.tryParse('$value');
  return date == null ? '—' : DateFormat.MMMd(l10n.localeName).format(date);
}

String _holdFeedText(AppLocalizations l10n, CareCue cue) {
  final date = _date(l10n, cue.params['plannedOn']);
  final text = switch (cue.params['reason']) {
    'harvest' => l10n.careCueHoldFeedHarvest(date),
    'slaughter' => l10n.careCueHoldFeedSlaughter(date),
    _ => l10n.careCueHoldFeedTransport(date),
  };
  final heads = cue.params['heads'];
  final tags = cue.params['animalTags'];
  return [
    text,
    if (heads != null) l10n.careCueHeads('$heads'),
    if (tags is List && tags.isNotEmpty) l10n.careCueOnlyAnimals(tags.join(', ')),
  ].join(' ');
}

/// Cues about people's safety: shown first, in the critical tone with a warning icon.
const _criticalCodes = sprayCodes;

/// Older than this, the list may miss a recent spray.
const _staleAfter = Duration(hours: 24);

String _time(AppLocalizations l10n, DateTime time) =>
    DateFormat.MMMd(l10n.localeName).add_Hm().format(time.toLocal());

Icon _icon(BuildContext context, CareCue cue, {double? size}) => _criticalCodes.contains(cue.code)
    ? Icon(Icons.warning_amber_rounded, size: size, color: context.colors.critical)
    : Icon(Icons.info_outline, size: size, color: context.colors.warningDark);

/// The cues this app has a sentence for, the safety ones first.
List<CareCue> _known(List<CareCue> cues) => [
  for (final critical in const [true, false])
    for (final c in cues)
      if (careCueTexts.containsKey(c.code) && _criticalCodes.contains(c.code) == critical) c,
];

class _AsOf extends StatelessWidget {
  const _AsOf(this.asOf);

  final DateTime asOf;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Text(l10n.careCueAsOf(_time(l10n, asOf)), style: TextStyle(fontSize: 12, color: context.colors.muted));
  }
}

/// A line that tells the worker not to rely on the list.
class _Warning extends StatelessWidget {
  const _Warning(this.icon, this.text);

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Icon(icon, size: 20, color: context.colors.warningDark),
      const SizedBox(width: 8),
      Expanded(child: Text(text)),
    ],
  );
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
  const CareCueBanner({super.key, required this.cues, this.asOf, this.fetchedAt, this.zone = false, this.spray = SprayInfo.shown, this.footer = const []});

  final SprayInfo spray;

  final List<CareCue> cues;

  /// When the server computed the list.
  final DateTime? asOf;

  /// Local device time when the list was fetched from the server.
  final DateTime? fetchedAt;

  /// A zone's banner is drawn even with no cue, so silence never reads as "safe to enter": it says how old the
  /// list is, or that there is no spray information to go by.
  final bool zone;

  /// Extra lines below the cues.
  final List<Widget> footer;

  @override
  Widget build(BuildContext context) {
    final known = _known(cues);
    if (known.isEmpty && !zone) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    // no "As of" time next to these: a fresh time would read as permission to enter
    final missing = !zone
        ? null
        : switch (spray) {
            SprayInfo.hidden => l10n.careCueSprayHidden,
            SprayInfo.unavailable => l10n.careCueSprayUnavailable,
            SprayInfo.shown => asOf == null ? l10n.careCueSprayUnavailable : null,
          };
    final now = DateTime.now();
    final refNow = effectiveCueNow(localNow: now, serverAsOf: asOf, fetchedAt: fetchedAt);
    final age = asOf == null ? null : refNow.difference(asOf!);
    final skewed = hasClockSkew(serverAsOf: asOf, fetchedAt: fetchedAt, localNow: now);
    final stale = zone && age != null && (age > _staleAfter || age < -clockTolerance || skewed);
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
                  _icon(context, cue, size: 20),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          careCueTexts[cue.code]!(l10n, cue),
                          style: _criticalCodes.contains(cue.code)
                              ? TextStyle(color: context.colors.criticalDark, fontWeight: FontWeight.w600)
                              : null,
                        ),
                        if (cue.placeholder) const _Placeholder(),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ...footer,
          if (missing != null)
            _Warning(Icons.warning_amber_rounded, missing)
          else if (stale)
            _Warning(Icons.history, l10n.careCueStaleNotice(_time(l10n, asOf!)))
          else if (asOf != null)
            _AsOf(asOf!),
        ],
      ),
    );
  }
}

/// Today's cues on Home: five at first, each opening its subject's passport.
class CareTodaySection extends StatefulWidget {
  const CareTodaySection({super.key, required this.cues, this.asOf, this.spray = SprayInfo.shown});

  final SprayInfo spray;

  static const collapsedCount = 5;

  final List<CareCue> cues;
  final DateTime? asOf;

  @override
  State<CareTodaySection> createState() => _CareTodaySectionState();
}

class _CareTodaySectionState extends State<CareTodaySection> {
  bool _all = false;

  static const _passportTypes = {'zone', 'block', 'herd', 'animal', 'water_unit'};

  /// An aquaculture cohort has no passport of its own, so it opens its pond.
  static String? _passportRoute(CareCue cue) {
    if (_passportTypes.contains(cue.subjectType)) return '/passport/${cue.subjectType}/${cue.subjectId}';
    final unit = cue.params['waterUnitId'];
    return unit == null ? null : '/passport/water_unit/$unit';
  }

  @override
  Widget build(BuildContext context) {
    // The feed-tray check belongs to the feeding form; on Home it would show every day, as would tree cues.
    final known = _known(widget.cues).where((c) => c.code != checkFeedTray && !treeCareCodes.contains(c.code)).toList();
    if (known.isEmpty && widget.spray != SprayInfo.unavailable) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    // the safety cues come first and are never collapsed
    final critical = known.where((c) => _criticalCodes.contains(c.code)).length;
    final limit = max(critical, CareTodaySection.collapsedCount);
    final shown = _all ? known : known.take(limit);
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
                  leading: _icon(context, cue),
                  title: Text(cue.subjectLabel),
                  subtitle: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(careCueTexts[cue.code]!(l10n, cue)),
                      if (cue.placeholder) const _Placeholder(),
                    ],
                  ),
                  onTap: _passportRoute(cue) == null ? null : () => context.push(_passportRoute(cue)!),
                ),
              if (!_all && known.length > limit)
                TextButton(
                  style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                  onPressed: () => setState(() => _all = true),
                  child: Text(l10n.careCueShowAll),
                ),
              if (widget.spray != SprayInfo.shown)
                _Warning(
                  Icons.warning_amber_rounded,
                  widget.spray == SprayInfo.hidden ? l10n.careCueSprayHidden : l10n.careCueSprayUnavailable,
                )
              else if (widget.asOf != null)
                _AsOf(widget.asOf!),
            ],
          ),
        ),
      ],
    );
  }
}
