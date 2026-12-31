import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/alerts/alert_detail_screen.dart';
import 'package:bumi_mobile/features/alerts/alert_summary_card.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/map/work_pin_sheet.dart';
import 'package:bumi_mobile/features/map/work_pins.dart';
import 'package:bumi_mobile/features/work/work_list.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';

final _pin = WorkPin(
  zoneId: 'z1',
  zoneName: 'North terrace with a rather long field name',
  lat: 0,
  lon: 0,
  alerts: const [
    AlertItem(id: 'a1', zoneId: 'z1', code: 'SOIL_DRY', severity: 'CRITICAL', status: 'OPEN', message: 'Dry soil'),
  ],
  orders: const [
    WorkOrder(id: 'w1', title: 'Fix the pump', status: 'assigned', zoneId: 'z1'),
  ],
);

const _features = {
  'type': 'FeatureCollection',
  'features': [
    {
      'properties': {'subjectType': 'zone', 'subjectId': 'z1', 'name': 'North terrace'},
      'geometry': {
        'type': 'Point',
        'coordinates': [0, 0],
      },
    },
  ],
};

Widget _app({Locale locale = const Locale('en'), double textScale = 1.0}) => wrapRoutes(
  [
    GoRoute(path: '/home', builder: (_, _) => Scaffold(body: WorkPinSheet(pin: _pin))),
    stub('/work/:id'),
  ],
  state: session(alerts: _pin.alerts),
  work: FieldWorkState(mapFeatures: _features, orders: _pin.orders),
  locale: locale,
  textScale: textScale,
);

void main() {
  testWidgets('lists alerts before orders', (tester) async {
    await tester.pumpWidget(_app());
    await tester.pumpAndSettle();

    expect(find.text(_pin.zoneName), findsWidgets);
    expect(
      tester.getTopLeft(find.byType(AlertSummaryCard)).dy,
      lessThan(tester.getTopLeft(find.byType(WorkOrderTile)).dy),
    );
  });

  testWidgets('an item closed while the sheet is open leaves it', (tester) async {
    await tester.pumpWidget(_app());
    await tester.pumpAndSettle();
    final container = ProviderScope.containerOf(tester.element(find.byType(WorkPinSheet)));

    (container.read(sessionControllerProvider.notifier) as FakeSession).alertsNow(const []);
    await tester.pumpAndSettle();

    expect(find.byType(AlertSummaryCard), findsNothing);
    expect(find.byType(WorkOrderTile), findsOneWidget);
  });

  testWidgets('tapping an order opens /work/:id', (tester) async {
    await tester.pumpWidget(_app());
    await tester.pumpAndSettle();

    await tester.tap(find.text('Fix the pump'));
    await tester.pumpAndSettle();

    expect(find.text('at /work/:id'), findsOneWidget);
  });

  testWidgets('tapping an alert opens AlertDetailScreen', (tester) async {
    await tester.pumpWidget(_app());
    await tester.pumpAndSettle();

    await tester.tap(find.byType(AlertSummaryCard));
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));

    expect(find.byType(AlertDetailScreen), findsOneWidget);
  });

  testWidgets('no overflow at text scale 1.5', (tester) async {
    tester.view.physicalSize = const Size(360, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    for (final locale in const [Locale('en'), Locale('id')]) {
      await tester.pumpWidget(_app(locale: locale, textScale: 1.5));
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull, reason: locale.languageCode);
    }
  });
}
