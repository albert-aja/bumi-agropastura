import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

List<RouteBase> get _routes => [
  GoRoute(
    path: '/home',
    builder: (_, _) => const Scaffold(body: HomeScreen()),
  ),
  stub('/tasks'),
  stub('/alerts'),
];

void main() {
  testWidgets('shows the four counts and no Field Ops shortcut', (
    tester,
  ) async {
    await tester.pumpWidget(wrapRoutes(_routes, state: session(queued: 3)));
    await tester.pumpAndSettle();
    for (final label in ['Queued', 'Conflicts', 'Open Alerts', 'Zones']) {
      expect(find.text(label), findsOneWidget);
    }
    expect(find.text('3'), findsOneWidget);
    expect(find.text('Field Ops'), findsNothing);
  });

  testWidgets('no farm access shows only that message', (tester) async {
    await tester.pumpWidget(wrapRoutes(_routes, state: session(noFarm: true)));
    await tester.pumpAndSettle();
    expect(find.text('Queued'), findsNothing);
    expect(find.byIcon(Icons.lock_outline), findsOneWidget);
  });

  testWidgets('auth pause banner appears when refresh is required', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapRoutes(_routes, state: session(authRequired: true)),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('Sync paused'), findsOneWidget);
  });

  for (final (index, path) in [(0, '/tasks'), (1, '/alerts')]) {
    testWidgets('see all goes to $path', (tester) async {
      phoneScreen(tester);
      await tester.pumpWidget(wrapRoutes(_routes, state: session()));
      await tester.pumpAndSettle();
      final button = find.text('See all').at(index);
      await tester.ensureVisible(button);
      await tester.pumpAndSettle();
      await tester.tap(button);
      await tester.pumpAndSettle();
      expect(find.text('at $path'), findsOneWidget);
      // the task list is not a tab, so it must keep a way back
      if (path == '/tasks') expect(GoRouter.of(tester.element(find.text('at $path'))).canPop(), isTrue);
    });
  }

  testWidgets('no overflow in Indonesian with large text', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes(
        _routes,
        state: session(queued: 999, authRequired: true),
        locale: const Locale('id'),
        textScale: 1.6,
      ),
    );
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });
}
