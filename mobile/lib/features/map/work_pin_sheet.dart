import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../alerts/alert_detail_screen.dart';
import '../alerts/alert_summary_card.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/work_list.dart';
import 'work_pins.dart';

/// What is open on one field, after its pin is tapped: alerts first, then work orders.
/// It follows the live data, so an item finished from here does not stay listed as open.
class WorkPinSheet extends ConsumerWidget {
  const WorkPinSheet({super.key, required this.pin});

  final WorkPin pin;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final session = ref.watch(sessionControllerProvider);
    final work = ref.watch(fieldWorkProvider);
    final live = buildWorkPins(
      features: work.mapFeatures ?? const {},
      alerts: session.alerts,
      orders: work.orders,
      userId: session.userId,
      seesAll: session.activeFarm?.isSupervisorOrAbove ?? false,
    ).pins.where((p) => p.zoneId == pin.zoneId).firstOrNull;

    return BumiBottomSheet(
      title: pin.zoneName,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (live == null)
            Text(
              AppLocalizations.of(context)!.mapPinEmpty,
              style: TextStyle(color: context.colors.secondary),
            ),
          for (final alert in live?.alerts ?? const []) ...[
            AlertSummaryCard(
              alert,
              onTap: () => Navigator.of(context).push(
                MaterialPageRoute<void>(builder: (_) => AlertDetailScreen(alert: alert)),
              ),
            ),
            const SizedBox(height: AppSpace.gap),
          ],
          for (final order in live?.orders ?? const []) ...[
            WorkOrderTile(order),
            const SizedBox(height: AppSpace.gap),
          ],
        ],
      ),
    );
  }
}
