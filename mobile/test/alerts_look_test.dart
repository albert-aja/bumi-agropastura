import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:bumi_mobile/features/alerts/alerts_screen.dart';
import 'package:bumi_mobile/widgets/ui/bumi_bottom_sheet.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

const _alert = AlertItem(
  id: 'a',
  code: 'WATER_LOW',
  severity: 'CRITICAL',
  status: 'OPEN',
  message: 'Below wilting point',
);

List<RouteBase> get _routes => [
  GoRoute(
    path: '/home',
    builder: (_, _) => const Scaffold(body: AlertsScreen()),
  ),
];

void main() {
  testWidgets('severity is a chip with humanized title', (tester) async {
    await tester.pumpWidget(
      wrapRoutes(_routes, state: session(alerts: const [_alert])),
    );
    await tester.pumpAndSettle();
    expect(find.widgetWithText(StatusChip, 'CRITICAL'), findsOneWidget);
    expect(find.text('Low Water'), findsOneWidget);
    expect(find.text('All (1)'), findsOneWidget);
    expect(find.text('Critical (1)'), findsOneWidget);
  });

  testWidgets('acknowledge and resolve open BumiBottomSheet', (tester) async {
    await tester.pumpWidget(
      wrapRoutes(_routes, state: session(alerts: const [_alert])),
    );
    await tester.pumpAndSettle();
    for (final action in ['Acknowledge', 'Resolve']) {
      await tester.tap(find.text(action));
      await tester.pumpAndSettle();
      expect(find.byType(BumiBottomSheet), findsOneWidget);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
    }
  });

  testWidgets(
    'alert buttons fit a narrow screen in Indonesian with large text',
    (tester) async {
      phoneScreen(tester);
      await tester.pumpWidget(
        wrapRoutes(
          _routes,
          state: session(alerts: const [_alert]),
          locale: const Locale('id'),
          textScale: 1.6,
        ),
      );
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('shows unconfirmed limits note in English and Indonesian', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapRoutes(_routes, state: session(alerts: const [_alert])),
    );
    await tester.pumpAndSettle();
    expect(
      find.text(
        'Some limits are example values. Check in the field before you act.',
      ),
      findsOneWidget,
    );

    await tester.pumpWidget(
      wrapRoutes(
        _routes,
        state: session(alerts: const [_alert]),
        locale: const Locale('id'),
      ),
    );
    await tester.pumpAndSettle();
    expect(
      find.text(
        'Sebagian batas adalah nilai contoh. Periksa di lapangan sebelum bertindak.',
      ),
      findsOneWidget,
    );
  });

  testWidgets('hides unconfirmed limits note when all modules are confirmed', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapRoutes(
        _routes,
        state: session(alerts: const [_alert], unconfirmedModules: const []),
      ),
    );
    await tester.pumpAndSettle();
    expect(
      find.text(
        'Some limits are example values. Check in the field before you act.',
      ),
      findsNothing,
    );
  });

  testWidgets('shows unconfirmed limits note when modules are unconfirmed', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapRoutes(
        _routes,
        state: session(
          alerts: const [_alert],
          unconfirmedModules: const ['fauna.thi'],
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(
      find.text(
        'Some limits are example values. Check in the field before you act.',
      ),
      findsOneWidget,
    );
  });
}
