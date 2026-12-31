import 'dart:io';

import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/alerts/alerts_screen.dart';
import 'package:bumi_mobile/core/widgets/floating_nav_bar.dart';
import 'package:bumi_mobile/core/widgets/headings.dart';
import 'package:bumi_mobile/core/widgets/kpi_card.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:bumi_mobile/features/shell/mobile_shell.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

bool _cut(WidgetTester tester, Finder f) =>
    tester.renderObject<RenderParagraph>(f).didExceedMaxLines;

List<RouteBase> get _shell => [
  ShellRoute(
    builder: (_, _, child) => MobileShell(child: child),
    routes: [stub('/home')],
  ),
];

void main() {
  // Real glyph widths: the test font is far wider than Plus Jakarta Sans.
  setUpAll(() async {
    final bytes = File('assets/fonts/PlusJakartaSans-Variable.ttf').readAsBytesSync();
    await (FontLoader(
      'PlusJakartaSans',
    )..addFont(Future.value(ByteData.view(bytes.buffer)))).load();
  });

  testWidgets('Acknowledge stays on one line on a 360 wide phone', (
    tester,
  ) async {
    phoneScreen(tester);
    const alert = AlertItem(
      id: 'a',
      code: 'X',
      severity: 'CRITICAL',
      status: 'OPEN',
      message: 'm',
    );
    await tester.pumpWidget(
      wrapRoutes([
        GoRoute(
          path: '/home',
          builder: (_, _) => const Scaffold(body: AlertsScreen()),
        ),
      ], state: session(alerts: const [alert])),
    );
    await tester.pumpAndSettle();
    expect(tester.getSize(find.text('Acknowledge')).height, lessThan(30));
  });

  testWidgets(
    'a measured field without a unit shows no brackets, and its help in full',
    (tester) async {
      phoneScreen(tester);
      await tester.pumpWidget(
        wrapUi(
          TriStateNumberField(
            label: 'Rainfall (mm)',
            unit: '',
            value: const TriStateReadingValue.missing(),
            onChanged: (_) {},
          ),
        ),
      );
      expect(find.text('Rainfall (mm)'), findsOneWidget);
      expect(_cut(tester, find.textContaining('Blank means missing')), isFalse);
    },
  );

  testWidgets('open farm menu shows long names in full', (tester) async {
    phoneScreen(tester);
    const north = 'Kebun Sumber Makmur Sejahtera Utara';
    const south = 'Kebun Sumber Makmur Sejahtera Selatan';
    await tester.pumpWidget(
      wrapRoutes(
        _shell,
        state: session(
          farmName: north,
          others: [farm(id: 'g', name: south)],
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byType(DropdownButton<String>));
    await tester.pumpAndSettle();
    expect(_cut(tester, find.text(south).last), isFalse);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'a narrow status chip wraps instead of cutting off the quantity',
    (tester) async {
      const label = 'Menunggu dikirim: 1250,5 kg';
      await tester.pumpWidget(
        wrapUi(
          const Center(
            child: SizedBox(
              width: 200,
              child: StatusChip(label: label, tone: Tone.warning),
            ),
          ),
          textScale: 1.6,
        ),
      );
      expect(_cut(tester, find.text(label)), isFalse);
    },
  );

  testWidgets('sign-in-required pill is not cut off in Indonesian', (
    tester,
  ) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes(
        _shell,
        state: session(authRequired: true),
        locale: const Locale('id'),
      ),
    );
    await tester.pumpAndSettle();
    expect(_cut(tester, find.text('Masuk untuk sinkron')), isFalse);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'alert badge does not cover the selected label, and is read out',
    (tester) async {
      final semantics = tester.ensureSemantics();
      phoneScreen(tester);
      await tester.pumpWidget(
        wrapUi(
          Align(
            child: FloatingNavBar(
              index: 1,
              onSelected: (_) {},
              items: const [
                (
                  icon: Icons.today,
                  selectedIcon: Icons.today,
                  label: 'My Work',
                  badge: 0,
                ),
                (
                  icon: Icons.notifications,
                  selectedIcon: Icons.notifications,
                  label: 'Alerts',
                  badge: 999,
                ),
              ],
            ),
          ),
        ),
      );
      expect(
        tester.getRect(find.text('99+')).right,
        lessThanOrEqualTo(tester.getRect(find.text('Alerts')).left),
      );
      expect(find.bySemanticsLabel('Alerts, 999'), findsOneWidget);
      semantics.dispose();
    },
  );

  testWidgets(
    'home shows the sync warning first and no empty band under the numbers',
    (tester) async {
      await tester.pumpWidget(
        wrapRoutes([
          GoRoute(
            path: '/home',
            builder: (_, _) => const Scaffold(body: HomeScreen()),
          ),
        ], state: session(authRequired: true)),
      );
      await tester.pumpAndSettle();
      expect(
        tester.getTopLeft(find.textContaining('Sync paused')).dy,
        lessThan(tester.getTopLeft(find.text("Today's Overview")).dy),
      );
      // Whichever section comes first (weather, fire or work) starts right under.
      expect(
        tester.getTopLeft(find.byType(SectionHeader).first).dy -
            tester.getBottomLeft(find.byType(KpiCard)).dy,
        lessThan(40),
      );
    },
  );
}
