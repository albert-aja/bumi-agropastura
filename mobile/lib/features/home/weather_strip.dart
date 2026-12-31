import 'package:material_ui/material_ui.dart';

import '../../core/network/weather_models.dart';
import '../../core/utils/farm_date.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import 'spray_advisory.dart';

/// Advisory forecast from the last sync: three days, seven on request.
class WeatherStrip extends StatefulWidget {
  const WeatherStrip({super.key, required this.cache, this.now, this.timezone});

  final WeatherCache cache;
  final DateTime? now;
  final String? timezone;

  @override
  State<WeatherStrip> createState() => _WeatherStripState();
}

class _WeatherStripState extends State<WeatherStrip> {
  bool _week = false;

  /// WMO weather interpretation codes, grouped as on the web.
  static IconData _icon(int? code) => switch (code) {
    null => Icons.help_outline,
    0 => Icons.wb_sunny_outlined,
    <= 3 => Icons.wb_cloudy_outlined,
    <= 48 => Icons.foggy,
    >= 71 && <= 77 || 85 || 86 => Icons.ac_unit,
    >= 95 => Icons.thunderstorm_outlined,
    _ => Icons.grain,
  };

  static String _number(double? v, String unit) =>
      v == null ? '—' : '${v == v.roundToDouble() ? v.toStringAsFixed(0) : v.toStringAsFixed(1)}$unit';

  static String _sprayLabel(AppLocalizations l10n, SprayFlag flag) => switch (flag) {
    SprayFlag.good => l10n.sprayGood,
    SprayFlag.wind => l10n.sprayWind,
    SprayFlag.rain => l10n.sprayRain,
  };

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final dates = MaterialLocalizations.of(context);
    final text = Theme.of(context).textTheme;
    final cache = widget.cache;
    if (!cache.hasCoordinates) {
      return AppCard(
        child: Row(
          children: [
            const Icon(Icons.location_off_outlined),
            const SizedBox(width: 8),
            Expanded(child: Text(l10n.weatherNoLocation)),
          ],
        ),
      );
    }
    final now = widget.now ?? DateTime.now();
    final todayDate = farmTodayIso(widget.timezone, now: now);
    // a forecast kept offline must not show days that are over
    final coming = cache.days.where((d) => d.date.compareTo(todayDate) >= 0).toList();
    if (coming.isEmpty) return const SizedBox.shrink();
    final advisory = evaluateSprayAdvisory(
      days: cache.days,
      hours: cache.hours,
      todayDate: todayDate,
      now: now,
    );
    final synced = cache.syncedAt.toLocal();
    return AppCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Align(
            alignment: Alignment.centerLeft,
            child: StatusChip(label: l10n.weatherBadge, tone: Tone.info),
          ),
          if (advisory.flags.isNotEmpty) ...[
            const SizedBox(height: 8),
            Semantics(
              container: true,
              label: l10n.sprayHeading,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Wrap(
                    spacing: 8,
                    runSpacing: 6,
                    children: [
                      for (final flag in advisory.flags)
                        StatusChip(
                          label: _sprayLabel(l10n, flag),
                          tone: flag == SprayFlag.good ? Tone.ok : Tone.warning,
                        ),
                    ],
                  ),
                  const SizedBox(height: 4),
                  Text(
                    advisory.basis == SprayBasis.hourly6h
                        ? l10n.sprayNoteHourly
                        : l10n.sprayNote,
                    style: text.bodySmall,
                  ),
                ],
              ),
            ),
          ],
          for (final d in coming.take(_week ? 7 : 3))
            Padding(
              padding: const EdgeInsets.only(top: 10),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Icon(_icon(d.weatherCode), size: 22),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Wrap(
                      spacing: 12,
                      alignment: WrapAlignment.spaceBetween,
                      children: [
                        Text(dates.formatMediumDate(DateTime.parse(d.date)), style: text.titleSmall),
                        Text(
                          '${_number(d.rainMm, ' mm')} · ${d.rainProbPct == null ? '—' : '${d.rainProbPct}%'}',
                        ),
                        Text('${_number(d.tempMaxC, '°')} / ${_number(d.tempMinC, '°')}'),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          if (coming.length > 3)
            TextButton(
              onPressed: () => setState(() => _week = !_week),
              child: Text(_week ? l10n.weatherShowLess : l10n.weatherShowWeek),
            ),
          Text(
            l10n.weatherLastSynced(
              '${dates.formatShortDate(synced)} ${dates.formatTimeOfDay(TimeOfDay.fromDateTime(synced))}',
            ),
            style: text.bodySmall,
          ),
        ],
      ),
    );
  }
}
