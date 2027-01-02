import 'package:bumi_mobile/core/widgets/buttons.dart';
import 'package:bumi_mobile/core/widgets/photo_banner.dart';
import 'package:bumi_mobile/features/field_ops/field_ops_launcher_screen.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

const _all = {'field_ops': true, 'crop_plantation': true, 'livestock': true};

List<RouteBase> get _routes => [
  GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: FieldOpsLauncherScreen())),
  GoRoute(path: '/ops', builder: (_, _) => const OpsScreen(action: OpsAction.reading)),
];

Future<void> _open(WidgetTester tester, {String role = 'supervisor', Map<String, bool> modules = _all,
    List<String> scopes = const ['all'], Locale locale = const Locale('en'), double scale = 1}) async {
  tester.view.physicalSize = const Size(360, 4000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(wrapRoutes(_routes,
      state: session(active: farm(role: role, modules: modules, scopes: scopes)), locale: locale, textScale: scale));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('field operator has no Plan Irrigation tile, supervisor has', (tester) async {
    await _open(tester, role: 'field_operator');
    expect(find.text('Plan Irrigation'), findsNothing);
    await _open(tester);
    expect(find.text('Plan Irrigation'), findsOneWidget);
  });

  testWidgets('livestock section hidden without the module', (tester) async {
    await _open(tester, modules: const {'field_ops': true});
    expect(find.text('Livestock Operations'), findsNothing);
    expect(find.text('Feed Log'), findsNothing);
  });

  testWidgets('crop and livestock sections carry their photos', (tester) async {
    Finder photo(String asset) => find.byWidgetPredicate((w) => w is PhotoBanner && w.photo == asset);
    await _open(tester);
    expect(photo(Photos.seedlings), findsOneWidget);
    expect(photo(Photos.holstein), findsOneWidget);
    await _open(tester, modules: const {'horticulture_hydroponics': true});
    expect(photo(Photos.vegetables), findsOneWidget);
    expect(photo(Photos.seedlings), findsNothing);
  });

  testWidgets('equipment tile needs the module and the scope', (tester) async {
    await _open(tester, scopes: const ['crop']);
    expect(find.text('Equipment & Facilities'), findsNothing);
    await _open(tester);
    expect(find.text('Equipment & Facilities'), findsOneWidget);
  });

  testWidgets('tiles sit two to a row, one with large text, without overflow', (tester) async {
    await _open(tester);
    expect(tester.getTopLeft(find.text('Farm Map')).dy, tester.getTopLeft(find.text('Scan QR Label')).dy);
    await _open(tester, locale: const Locale('id'), scale: 1.6);
    expect(tester.takeException(), isNull);
  });

  testWidgets('Farm Map switches to the map tab from a pushed screen', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(wrapRoutes([
      GoRoute(path: '/field-ops', builder: (_, _) => const Scaffold(body: FieldOpsLauncherScreen())),
      ShellRoute(builder: (_, _, child) => child, routes: [stub('/home'), stub('/map')]),
    ], state: session(), initial: '/home'));
    await tester.pumpAndSettle();
    GoRouter.of(tester.element(find.text('at /home'))).push('/field-ops');
    await tester.pumpAndSettle();
    await tester.tap(find.text('Farm Map'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(find.text('at /map'), findsOneWidget);
  });

  testWidgets('ops Save is in the bottom bar and above the keyboard', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(wrapRoutes(_routes, state: session(), initial: '/ops'));
    await tester.pumpAndSettle();
    final save = find.descendant(of: find.byType(BottomActionBar), matching: find.text('Save'));
    expect(save, findsOneWidget);
    tester.view.viewInsets = const FakeViewPadding(bottom: 320);
    await tester.pumpAndSettle();
    expect(tester.getBottomLeft(save).dy, lessThanOrEqualTo(480));
    expect(tester.takeException(), isNull);
  });
}
