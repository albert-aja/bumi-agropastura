import 'package:bumi_mobile/features/auth/login_screen.dart';
import 'package:bumi_mobile/features/auth/offline_pin_screen.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

List<RouteBase> get _routes => [
  GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
  GoRoute(path: '/pin-unlock', builder: (_, _) => const OfflinePinScreen()),
];

Future<void> _open(
  WidgetTester tester,
  String path, {
  Locale locale = const Locale('en'),
  double scale = 1,
}) async {
  phoneScreen(tester);
  await tester.pumpWidget(
    wrapRoutes(
      _routes,
      state: session(noFarm: true),
      initial: path,
      locale: locale,
      textScale: scale,
    ),
  );
  await tester.pumpAndSettle();
}

void main() {
  testWidgets(
    'login shows logo, headline, fields, PIN link and language switch',
    (tester) async {
      await _open(tester, '/login');
      expect(find.bySemanticsLabel('Bumi Agropastura'), findsOneWidget);
      expect(
        find.text('Plan the estate.\nRecord the field.\nTrace every batch.'),
        findsOneWidget,
      );
      expect(find.byType(TextField), findsNWidgets(2));
      expect(find.textContaining('Unlock your cached shift'), findsOneWidget);
      expect(find.text('EN'), findsOneWidget);
      expect(find.text('ID'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('sign in is reachable with the keyboard open and large text', (
    tester,
  ) async {
    await _open(tester, '/login', locale: const Locale('id'), scale: 1.6);
    tester.view.viewInsets = const FakeViewPadding(bottom: 320);
    await tester.pumpAndSettle();
    await tester.ensureVisible(
      find.byWidgetPredicate((w) => w is FilledButton),
    );
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(
      tester.getBottomLeft(find.byWidgetPredicate((w) => w is FilledButton)).dy,
      lessThanOrEqualTo(480),
    );
  });

  testWidgets('PIN screen keeps its error for a short PIN', (tester) async {
    await _open(tester, '/pin-unlock');
    await tester.enterText(find.byType(TextField), '12');
    await tester.tap(find.text('Unlock'));
    await tester.pump();
    expect(find.text('PIN must be 4 to 6 digits.'), findsOneWidget);
  });
}
