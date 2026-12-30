import 'package:dio/dio.dart';
import 'package:fl_chart/fl_chart.dart';
import '../../core/format.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import 'sensor_text.dart';
import 'sensors_repository.dart';

/// The charted number of each period: the mean, a total, or the minutes a flag was on. Null for a gap.
num? _value(Map<String, Object?> history, Map point) =>
    switch (history['kind']) {
      'total' => point['total'] as num?,
      'flag' => point['minutesOn'] as num?,
      _ => point['mean'] as num?,
    };

/// A gap becomes a null spot, so the line breaks there instead of dropping to zero.
List<FlSpot> chartSpots(Map<String, Object?> history) {
  final points = history['points']! as List;
  return [
    for (var i = 0; i < points.length; i++)
      if (_value(history, points[i] as Map) case final value?)
        FlSpot(i.toDouble(), value.toDouble())
      else
        FlSpot.nullSpot,
  ];
}

/// Lowest and highest of each period. Both are null together, which the shading between them requires.
(List<FlSpot>, List<FlSpot>) bandSpots(Map<String, Object?> history) {
  final points = history['points']! as List;
  final low = <FlSpot>[], high = <FlSpot>[];
  for (var i = 0; i < points.length; i++) {
    final point = points[i] as Map;
    final min = point['min'] as num?, max = point['max'] as num?;
    final known = min != null && max != null;
    low.add(known ? FlSpot(i.toDouble(), min.toDouble()) : FlSpot.nullSpot);
    high.add(known ? FlSpot(i.toDouble(), max.toDouble()) : FlSpot.nullSpot);
  }
  return (low, high);
}

/// One chart per channel of a place, over 24 hours, 7 days or 30 days.
class SensorDetailScreen extends StatefulWidget {
  const SensorDetailScreen({
    super.key,
    required this.farmId,
    required this.place,
  });

  final String farmId;
  final Map<String, Object?> place;

  @override
  State<SensorDetailScreen> createState() => _SensorDetailScreenState();
}

class _SensorDetailScreenState extends State<SensorDetailScreen> {
  String _range = '24h';

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(widget.place['name']! as String)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          SegmentedButton<String>(
            segments: [
              ButtonSegment(value: '24h', label: Text(l10n.sensorRange24h)),
              ButtonSegment(value: '7d', label: Text(l10n.sensorRange7d)),
              ButtonSegment(value: '30d', label: Text(l10n.sensorRange30d)),
            ],
            selected: {_range},
            onSelectionChanged: (s) => setState(() => _range = s.single),
          ),
          const SizedBox(height: 12),
          for (final r in widget.place['readings']! as List)
            _ChannelChart(
              key: ValueKey('${(r as Map)['channel']} $_range'),
              farmId: widget.farmId,
              place: widget.place,
              channel: r['channel']! as String,
              range: _range,
            ),
        ],
      ),
    );
  }
}

class _ChannelChart extends ConsumerStatefulWidget {
  const _ChannelChart({
    super.key,
    required this.farmId,
    required this.place,
    required this.channel,
    required this.range,
  });

  final String farmId;
  final Map<String, Object?> place;
  final String channel;
  final String range;

  @override
  ConsumerState<_ChannelChart> createState() => _ChannelChartState();
}

class _ChannelChartState extends ConsumerState<_ChannelChart> {
  late Future<Map<String, Object?>> _history = _load();

  Future<Map<String, Object?>> _load() => ref
      .read(sensorsSourceProvider)
      .history(
        widget.farmId,
        widget.place['targetType']! as String,
        widget.place['targetId']! as String,
        widget.channel,
        widget.range,
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return BumiCard(
      margin: const EdgeInsets.only(bottom: 12),
      child: FutureBuilder(
        future: _history,
        builder: (context, snapshot) {
          final history = snapshot.data;
          final unit = history == null
              ? ''
              : history['kind'] == 'flag'
              ? (widget.channel == 'door_open' ? l10n.sensorMinutesOpen : l10n.sensorMinutesOn)
              : unitLabel(l10n, history['unit']! as String);
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                [
                  channelLabel(l10n, widget.channel),
                  if (unit.isNotEmpty) '($unit)',
                ].join(' '),
                style: Theme.of(context).textTheme.titleSmall,
              ),
              const SizedBox(height: 8),
              if (snapshot.hasError) ...[
                Text(switch (snapshot.error) {
                  DioException(response: _?) => l10n.sensorChartFailed,
                  _ => l10n.sensorChartOffline,
                }),
                TextButton(onPressed: () => setState(() => _history = _load()), child: Text(l10n.sensorRetry)),
              ] else if (history == null)
                const Center(child: CircularProgressIndicator())
              else
                _chart(context, l10n, history),
            ],
          );
        },
      ),
    );
  }

  Widget _chart(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> history,
  ) {
    final spots = chartSpots(history);
    if (spots.every((s) => s == FlSpot.nullSpot)) {
      return EmptyState(icon: Icons.show_chart, message: l10n.sensorNoRange);
    }
    final points = history['points']! as List;
    final locale = Localizations.localeOf(context).toLanguageTag();
    final daily = history['period'] == 'day';
    String label(int i) {
      final start = DateTime.parse((points[i] as Map)['start']! as String);
      // a day starts at the farm's midnight; its middle falls on that date in the phone's zone too
      return daily
          ? DateFormat.MMMd(
              locale,
            ).format(start.add(const Duration(hours: 12)).toLocal())
          : DateFormat.MMMd(locale).add_Hm().format(start.toLocal());
    }

    final titles = FlTitlesData(
      topTitles: const AxisTitles(),
      rightTitles: const AxisTitles(),
      leftTitles: AxisTitles(
        sideTitles: SideTitles(
          showTitles: true,
          reservedSize: 40,
          getTitlesWidget: (value, meta) => SideTitleWidget(
            meta: meta,
            child: Text(
              formatNumber(AppLocalizations.of(context)!.localeName, value),
              style: const TextStyle(
                fontSize: 12,
                fontFeatures: BumiTheme.tabularFigures,
              ),
            ),
          ),
        ),
      ),
      bottomTitles: const AxisTitles(),
    );
    final last = points.length - 1;
    final (low, high) = bandSpots(history);
    final banded = low.any((s) => s != FlSpot.nullSpot);
    return Column(
      children: [
        SizedBox(
          height: 160,
          child: history['kind'] == 'value'
              ? LineChart(
                  LineChartData(
                    titlesData: titles,
                    borderData: FlBorderData(show: false),
                    minX: 0,
                    maxX: last.toDouble(),
                    // one rounded line for the measurement; the shading's edges have no colour to print in
                    lineTouchData: LineTouchData(
                      touchTooltipData: LineTouchTooltipData(
                        getTooltipItems: (touched) => [
                          for (final spot in touched)
                            spot.barIndex == 0
                                ? LineTooltipItem(sensorNumber(AppLocalizations.of(context)!.localeName, spot.y), TextStyle(color: AppColors.light.card))
                                : null,
                        ],
                      ),
                    ),
                    betweenBarsData: [
                      if (banded)
                        BetweenBarsData(fromIndex: 1, toIndex: 2, color: context.colors.water.withValues(alpha: .15)),
                    ],
                    lineBarsData: [
                      LineChartBarData(
                        spots: spots,
                        color: context.colors.water,
                        barWidth: 2,
                        // a lone point between two gaps has no line to show it
                        dotData: FlDotData(
                          checkToShowDot: (spot, bar) {
                            final i = spot.x.toInt();
                            return (i == 0 ||
                                    bar.spots[i - 1] == FlSpot.nullSpot) &&
                                (i == last ||
                                    bar.spots[i + 1] == FlSpot.nullSpot);
                          },
                        ),
                      ),
                      if (banded)
                        for (final edge in [low, high])
                          LineChartBarData(spots: edge, color: AppColors.transparent, dotData: const FlDotData(show: false)),
                    ],
                  ),
                )
              : BarChart(
                  BarChartData(
                    titlesData: titles,
                    borderData: FlBorderData(show: false),
                    barGroups: [
                      for (var i = 0; i <= last; i++)
                        BarChartGroupData(
                          x: i,
                          barRods: [
                            if (spots[i] != FlSpot.nullSpot)
                              BarChartRodData(
                                toY: spots[i].y,
                                color: context.colors.water,
                                width: last > 40 ? 1 : 6,
                              ),
                          ],
                        ),
                    ],
                  ),
                ),
        ),
        const SizedBox(height: 4),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Flexible(
              child: Text(
                label(0),
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ),
            Flexible(
              child: Text(
                label(last),
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ),
          ],
        ),
      ],
    );
  }
}
