import 'package:material_ui/material_ui.dart';

import '../theme/app_colors.dart';
import 'app_card.dart';

typedef Kpi = ({String label, int value, Tone tone, IconData icon});

/// Headline numbers in one card: all in a row, or two by two with large text.
class KpiCard extends StatelessWidget {
  const KpiCard({super.key, required this.items});

  final List<Kpi> items;

  @override
  Widget build(BuildContext context) {
    final perRow = MediaQuery.textScalerOf(context).scale(1) > 1.2
        ? 2
        : items.length;
    return AppCard(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 16),
      child: Column(
        children: [
          for (var i = 0; i < items.length; i += perRow)
            Padding(
              padding: EdgeInsets.only(top: i == 0 ? 0 : 14),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  for (final k in items.skip(i).take(perRow))
                    Expanded(child: _Cell(k)),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

class _Cell extends StatelessWidget {
  const _Cell(this.kpi);

  final Kpi kpi;

  @override
  Widget build(BuildContext context) => Column(
    children: [
      Container(
        width: 38,
        height: 38,
        decoration: BoxDecoration(
          color: kpi.tone.tint(context),
          shape: BoxShape.circle,
        ),
        child: Icon(kpi.icon, size: 20, color: kpi.tone.textColor(context)),
      ),
      const SizedBox(height: 6),
      FittedBox(
        fit: BoxFit.scaleDown,
        child: Text(
          '${kpi.value}',
          style: Theme.of(context).textTheme.headlineSmall,
        ),
      ),
      Text(
        kpi.label,
        textAlign: TextAlign.center,
        style: TextStyle(fontSize: 12, color: context.colors.muted),
      ),
    ],
  );
}
