import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/fire_models.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';

/// Fixed patrol points due today, merging cached server visits with unsynced local stops.
class PointList extends ConsumerStatefulWidget {
  const PointList({super.key});

  @override
  ConsumerState<PointList> createState() => _PointListState();
}

class _PointListState extends ConsumerState<PointList> {
  GpsFix? _gps;

  @override
  void initState() {
    super.initState();
    ref.read(gpsReaderProvider)().then((fix) {
      if (mounted && fix != null) setState(() => _gps = fix);
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(fieldWorkProvider);
    final points = state.patrolPointVisits(gps: _gps);
    if (points.isEmpty) return const SizedBox.shrink();

    final unvisited = points.where((p) => p.visitedAt == null).toList();
    final visited = points.where((p) => p.visitedAt != null).toList();

    Widget row(PatrolPointVisit p) {
      final dist = _gps == null ? null : distanceMeters(_gps!.latitude, _gps!.longitude, p.lat, p.lon);
      return AppCard(
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(p.name, style: Theme.of(context).textTheme.titleSmall),
                  if (dist != null)
                    Text(l10n.firePointDistanceM(dist.round()), style: Theme.of(context).textTheme.bodySmall),
                ],
              ),
            ),
            if (p.visitedAt != null)
              StatusChip(
                label: p.proven ? l10n.firePointProven : l10n.firePointNotProven,
                tone: p.proven ? Tone.ok : Tone.warning,
              ),
          ],
        ),
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(l10n.firePointsNotVisited(unvisited.length)),
        for (final p in unvisited) row(p),
        if (visited.isNotEmpty) ...[
          SectionHeader(l10n.firePointsVisited(visited.length)),
          for (final p in visited) row(p),
        ],
      ],
    );
  }
}

