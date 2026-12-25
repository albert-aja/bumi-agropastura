import 'package:bumi_mobile/core/widgets/states.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:bumi_mobile/features/map/farm_map_screen.dart';
import 'package:bumi_mobile/features/ops/equipment_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

const _units = [
  {'id': '1', 'code': 'P-01', 'name': 'Pump', 'status': 'operational', 'category': 'pump'},
  {'id': '2', 'code': 'T-02', 'name': 'Tractor', 'status': 'under_repair', 'category': 'vehicle', 'location': 'Shed'},
];

void main() {
  testWidgets('equipment status is a chip', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(wrapRoutes(
      [GoRoute(path: '/home', builder: (_, _) => const EquipmentScreen())],
      state: session(),
      work: const FieldWorkState(equipment: _units),
      locale: const Locale('id'),
      textScale: 1.6,
    ));
    await tester.pumpAndSettle();
    expect(find.byType(StatusChip), findsNWidgets(2));
    expect(tester.takeException(), isNull);
  });

  testWidgets('map without downloaded features shows an empty state', (tester) async {
    await tester.pumpWidget(
      wrapRoutes([GoRoute(path: '/home', builder: (_, _) => const FarmMapScreen())], state: session()),
    );
    await tester.pumpAndSettle();
    expect(find.byType(EmptyState), findsOneWidget);
  });
}
