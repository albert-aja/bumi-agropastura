import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/theme/enum_formatter.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/alerts/alerts_screen.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/profile/profile_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/widgets/ui/bumi_numeric_field.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

void main() {
  test('enum formatter humanizes known codes in EN and ID and falls back', () async {
    final en = await AppLocalizations.delegate.load(const Locale('en'));
    final id = await AppLocalizations.delegate.load(const Locale('id'));

    expect(formatEnumLabel(en, 'TELEMETRY_STALE'), 'Stale Telemetry');
    expect(formatEnumLabel(id, 'TELEMETRY_STALE'), 'Telemetri Basi');
    expect(formatEnumLabel(en, 'DATA_INCOMPLETE'), 'Incomplete Data');
    expect(formatEnumLabel(id, 'DATA_INCOMPLETE'), 'Data Tidak Lengkap');
    expect(formatEnumLabel(en, 'FLOW_METER'), 'Flow Meter');
    expect(formatEnumLabel(en, 'OIL_PALM'), 'Oil Palm');
    expect(formatEnumLabel(id, 'OIL_PALM'), 'Kelapa Sawit');
    expect(formatEnumLabel(en, 'SOME_CUSTOM_EVENT'), 'Some Custom Event');
    expect(formatEnumLabel(en, null), '—');
  });

  testWidgets('BumiNumericField distinguishes observed 0 from missing', (
    tester,
  ) async {
    TriStateReadingValue current = const TriStateReadingValue.missing();
    await tester.pumpWidget(
      wrapUi(
        StatefulBuilder(
          builder: (_, setState) => BumiNumericField(
            label: 'Rainfall',
            unit: 'mm',
            value: current,
            onChanged: (v) => setState(() => current = v),
          ),
        ),
      ),
    );

    expect(find.text('Not recorded'), findsOneWidget);
    await tester.enterText(find.byType(TextField), '0');
    await tester.pumpAndSettle();

    expect(current.isMissing, isFalse);
    expect(current.value, 0.0);
    expect(current.quality, 'measured');
    expect(find.text('Recorded'), findsOneWidget);
    expect(find.textContaining('observed zero'), findsOneWidget);
    expect(find.text('Manual'), findsOneWidget);
  });

  testWidgets('AlertsScreen filters by severity and shows Report Issue for operator', (
    tester,
  ) async {
    const alerts = [
      AlertItem(
        id: 'a1',
        code: 'BELOW_WILTING_POINT',
        severity: 'CRITICAL',
        status: 'OPEN',
        message: 'Zone A dry',
      ),
      AlertItem(
        id: 'a2',
        code: 'TELEMETRY_STALE',
        severity: 'WARNING',
        status: 'ACKNOWLEDGED',
        message: 'Sensor silent',
      ),
    ];

    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (_, _) => const Scaffold(body: AlertsScreen()),
          ),
          stub('/report'),
        ],
        state: session(
          active: farm(role: 'field_operator'),
          alerts: alerts,
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Below Wilting Point'), findsOneWidget);
    expect(find.text('Stale Telemetry'), findsOneWidget);
    expect(find.text('Report Issue'), findsNWidgets(2));

    await tester.tap(find.text('Critical (1)'));
    await tester.pumpAndSettle();

    expect(find.text('Below Wilting Point'), findsOneWidget);
    expect(find.text('Stale Telemetry'), findsNothing);
  });

  testWidgets('OpsScreen separates actual irrigation from planned irrigation', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (_, _) => const OpsScreen(action: OpsAction.irrigation),
          ),
        ],
        state: session(),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('Actual Execution'), findsOneWidget);

    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (_, _) =>
                const OpsScreen(action: OpsAction.irrigationPlan),
          ),
        ],
        state: session(),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('Advisory Schedule'), findsOneWidget);
  });

  testWidgets('ProfileScreen displays sync queue, language toggle, and storage', (
    tester,
  ) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes(
        [
          GoRoute(
            path: '/home',
            builder: (_, _) => const Scaffold(body: ProfileScreen()),
          ),
        ],
        state: session(queued: 2),
        work: const FieldWorkState(
          zones: [
            {'id': 'z1', 'code': 'ZA', 'name': 'Zone A'},
          ],
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Profile & Sync'), findsOneWidget);
    expect(find.text('Sync Now'), findsOneWidget);
    expect(find.text('EN'), findsOneWidget);
    expect(find.text('ID'), findsOneWidget);
    await tester.scrollUntilVisible(
      find.text('Offline Storage'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    expect(find.text('Offline Storage'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
