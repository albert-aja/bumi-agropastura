import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/widgets/app_card.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/photo_banner.dart';
import '../../l10n/app_localizations.dart';
import '../notifications/push_widgets.dart';
import '../work/field_work_controller.dart';
import 'fire_card.dart';
import 'point_list.dart';
import 'stop_form.dart';

class FireScreen extends ConsumerWidget {
  const FireScreen({super.key});

  static String _direction(AppLocalizations l10n, String bearing) => switch (bearing) {
    'N' => l10n.fireDirN,
    'NE' => l10n.fireDirNE,
    'E' => l10n.fireDirE,
    'SE' => l10n.fireDirSE,
    'S' => l10n.fireDirS,
    'SW' => l10n.fireDirSW,
    'W' => l10n.fireDirW,
    _ => l10n.fireDirNW,
  };

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final dates = MaterialLocalizations.of(context);
    final state = ref.watch(fieldWorkProvider);
    final controller = ref.read(fieldWorkProvider.notifier);
    final patrol = state.activePatrol;
    final stops = patrol?['stops'] as List<Object?>? ?? const [];
    String when(DateTime t) {
      final local = t.toLocal();
      return '${dates.formatShortDate(local)} ${dates.formatTimeOfDay(TimeOfDay.fromDateTime(local))}';
    }

    return Scaffold(
      appBar: AppBar(title: Text(l10n.fireTitle)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const AskPushOnce(),
          const PhotoStrip(Photos.landFire),
          FireCard(summary: state.fire),
          const SizedBox(height: 8),
          Text(l10n.fireDisclaimer, style: Theme.of(context).textTheme.bodySmall),
          SectionHeader(l10n.firePatrol),
          if (patrol == null)
            FilledButton.icon(
              onPressed: controller.startPatrol,
              icon: const Icon(Icons.directions_walk),
              label: Text(l10n.fireStartPatrol),
            )
          else
            AppCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Text(l10n.firePatrolStarted(when(DateTime.parse(patrol['startedAt']! as String)))),
                  Text(l10n.fireStopCount(stops.length)),
                  const SizedBox(height: 8),
                  FilledButton.icon(
                    onPressed: () => Navigator.of(
                      context,
                    ).push(MaterialPageRoute<void>(builder: (_) => const StopForm())),
                    icon: const Icon(Icons.add_location_alt_outlined),
                    label: Text(l10n.fireAddStop),
                  ),
                  OutlinedButton(
                    onPressed: controller.finishPatrol,
                    child: Text(l10n.fireFinishPatrol),
                  ),
                ],
              ),
            ),
          const PointList(),
          if (state.fire case final fire? when fire.hotspots.isNotEmpty) ...[
            SectionHeader(l10n.fireHotspotsTitle),
            for (final h in fire.hotspots)
              AppCard(
                child: Text(
                  '${h.distanceKm.toStringAsFixed(1)} km ${_direction(l10n, h.bearing)} · ${when(h.acquiredAt)}',
                ),
              ),
          ],
        ],
      ),
    );
  }
}
