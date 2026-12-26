import 'package:bumi_mobile/features/shell/mobile_shell.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

List<RouteBase> get _routes => [
  ShellRoute(builder: (_, _, child) => MobileShell(child: child), routes: [stub('/home')]),
  stub('/scan'),
];

void main() {
  testWidgets('menu holds language and sign out', (tester) async {
    await tester.pumpWidget(wrapRoutes(_routes, state: session()));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Menu'));
    await tester.pumpAndSettle();
    expect(find.text('EN / ID'), findsOneWidget);
    expect(find.text('Sign Out'), findsOneWidget);
  });

  testWidgets('scan button opens /scan', (tester) async {
    await tester.pumpWidget(wrapRoutes(_routes, state: session()));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Scan QR Label'));
    await tester.pumpAndSettle();
    expect(find.text('at /scan'), findsOneWidget);
  });

  testWidgets('long farm name keeps the actions on screen', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(wrapRoutes(
      _routes,
      state: session(farmName: 'Perkebunan Percobaan Sumber Makmur Sejahtera Utara', queued: 999),
      locale: const Locale('id'),
      textScale: 1.6,
    ));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(tester.getTopRight(find.byTooltip('Menu')).dx, lessThanOrEqualTo(360));
  });
}
