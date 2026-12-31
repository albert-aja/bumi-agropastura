import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/alerts/alert_detail_screen.dart';
import 'package:bumi_mobile/features/alerts/alerts_screen.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/equipment_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/fake_session.dart';

// A field's controller must outlive the sheet's closing animation. These tests
// close each sheet and fail if anything touches a disposed controller.

class _Session extends SessionController {
  _Session(super.ref) {
    state = const SessionState(
      isAuthenticated: true,
      isOnline: true,
      farms: [
        BootstrapFarm(
          id: 'f-1',
          organizationId: 'o-1',
          code: 'A',
          name: 'Farm',
          timezone: 'Asia/Jakarta',
          role: 'manager',
          scopes: ['all'],
          enabledModules: {'field_ops': true, 'crop_plantation': true},
        ),
      ],
      activeFarmId: 'f-1',
      alerts: [_alert],
    );
  }

  @override
  Future<void> acknowledgeAlert(String alertId, {String? reason}) async {}

  @override
  Future<void> resolveAlert(String alertId, {required String reason}) async {}
}

const _alert = AlertItem(
  id: 'a-1',
  zoneId: 'z-1',
  code: 'WATER_STRESS',
  severity: 'WARNING',
  status: 'OPEN',
  message: 'Soil moisture low',
);

Future<void> _open(
  WidgetTester tester,
  Widget home, [
  FieldWorkState work = const FieldWorkState(),
]) async {
  tester.view.physicalSize = const Size(1200, 2400);
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        sessionControllerProvider.overrideWith(_Session.new),
        fieldWorkProvider.overrideWith((ref) => FakeWork(ref, work)),
      ],
      child: MaterialApp.router(
        locale: const Locale('en'),
        localizationsDelegates: bumiLocalizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        routerConfig: GoRouter(
          routes: [GoRoute(path: '/', builder: (_, _) => home)],
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _tap(WidgetTester tester, String text) async {
  await tester.tap(find.text(text).last);
  await tester.pumpAndSettle();
}

void main() {
  final screens = <String, Widget Function()>{
    'alert list': () => const Scaffold(body: AlertsScreen()),
    'alert detail': () => AlertDetailScreen(
      alert: _alert,
      transitionsLoader: (_, _) async => const [],
    ),
  };
  for (final screen in screens.entries) {
    for (final action in ['Acknowledge', 'Resolve']) {
      testWidgets('${screen.key}: $action sheet closes cleanly', (
        tester,
      ) async {
        await _open(tester, screen.value());
        await _tap(tester, action);
        await tester.enterText(find.byType(TextField), 'checked');
        await _tap(tester, 'Confirm');
        expect(tester.takeException(), isNull);
        expect(find.byType(TextField), findsNothing);
      });
    }
  }

  testWidgets('service interval dialog closes cleanly', (tester) async {
    await _open(
      tester,
      const EquipmentScreen(),
      const FieldWorkState(
        equipment: [
          {
            'id': '1',
            'code': 'TR-01',
            'name': 'Tractor',
            'status': 'operational',
            'category': 'vehicle',
            'serviceIntervalHours': 200,
          },
        ],
      ),
    );
    await tester.tap(find.textContaining('TR-01'));
    await tester.pumpAndSettle();
    await _tap(tester, 'Service interval');
    await tester.enterText(find.byType(TextFormField), '250');
    await _tap(tester, 'Cancel');
    expect(tester.takeException(), isNull);
  });
}
