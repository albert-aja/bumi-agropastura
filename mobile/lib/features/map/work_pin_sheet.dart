import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_theme.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../alerts/alert_detail_screen.dart';
import '../alerts/alert_summary_card.dart';
import '../work/work_list.dart';
import 'work_pins.dart';

/// What is open on one field, after its pin is tapped: alerts first, then work orders.
class WorkPinSheet extends StatelessWidget {
  const WorkPinSheet({super.key, required this.pin});

  final WorkPin pin;

  @override
  Widget build(BuildContext context) => BumiBottomSheet(
    title: pin.zoneName,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final alert in pin.alerts) ...[
          AlertSummaryCard(
            alert,
            onTap: () => Navigator.of(context).push(
              MaterialPageRoute<void>(builder: (_) => AlertDetailScreen(alert: alert)),
            ),
          ),
          const SizedBox(height: AppSpace.gap),
        ],
        for (final order in pin.orders) ...[
          WorkOrderTile(order),
          const SizedBox(height: AppSpace.gap),
        ],
      ],
    ),
  );
}
