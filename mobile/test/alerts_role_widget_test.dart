import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/alerts/alert_text.dart';
import 'package:bumi_mobile/l10n/app_localizations_en.dart';
import 'package:bumi_mobile/l10n/app_localizations_id.dart';
import 'package:bumi_mobile/features/alerts/alerts_screen.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'support/fake_session.dart';

class _SeededController extends SessionController {
  _SeededController(super.ref, SessionState initial) {
    state = initial;
  }
}

BootstrapFarm _farm(String role) => BootstrapFarm(
  id: 'f-1',
  organizationId: 'o-1',
  code: 'ALPHA',
  name: 'Alpha Farm',
  timezone: 'Asia/Jakarta',
  role: role,
  scopes: const ['all'],
  enabledModules: const {'crop_plantation': true},
);

const _alert = AlertItem(
  id: 'a-1',
  zoneId: 'z-1',
  code: 'WATER_STRESS',
  severity: 'WARNING',
  status: 'OPEN',
  message: 'Soil moisture low',
);

Widget _wrap(SessionState state) => ProviderScope(
  overrides: [
    sessionControllerProvider.overrideWith(
      (ref) => _SeededController(ref, state),
    ),
    fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
  ],
  child: const MaterialApp(
    locale: Locale('en'),
    localizationsDelegates: bumiLocalizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(body: AlertsScreen()),
  ),
);

void main() {
  test('a nutrient plan shortfall names only what is short, in both languages', () {
    final alert = AlertItem.fromJson({
      'id': 'n1',
      'code': 'NUTRIENT_PLAN_SHORT',
      'severity': 'WARNING',
      'status': 'OPEN',
      'message': 'server fallback',
      'details': {'blockCode': 'B1', 'season': '2027 A', 'shortN': 12.5, 'shortP': 0, 'shortK': 0},
    });
    expect(
      alertText(AppLocalizationsEn(), alert),
      'Block B1, 2027 A: still short N 12.5 kg. Hold more fertilizer for this block.',
    );
    expect(
      alertText(AppLocalizationsId(), alert),
      'Blok B1, 2027 A: masih kurang N 12,5 kg. Sisihkan lebih banyak pupuk untuk blok ini.',
    );
    expect(alertTitle(AppLocalizationsEn(), 'NUTRIENT_PLAN_SHORT'), 'Fertilizer Plan Short');
    expect(alertTitle(AppLocalizationsId(), 'NUTRIENT_PLAN_SHORT'), 'Rencana Pupuk Kurang');
  });

  test('a farm-level alert has no zone and survives the cache round trip', () {
    final alert = AlertItem.fromJson({
      'id': 'a1',
      'zoneId': null,
      'code': 'FERTILIZER_EXPIRY',
      'severity': 'WARNING',
      'status': 'OPEN',
      'message': 'near expiry',
    });
    expect(alert.zoneId, isNull);
    expect(AlertItem.fromJson(alert.toJson()).zoneId, isNull);
  });

  testWidgets('field_operator sees view-only alert note and no ack/resolve buttons', (tester) async {
    await tester.pumpWidget(
      _wrap(
        SessionState(
          isAuthenticated: true,
          isOnline: true,
          farms: [_farm('field_operator')],
          activeFarmId: 'f-1',
          alerts: const [_alert],
          locale: const Locale('en'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Acknowledge'), findsNothing);
    expect(find.text('Resolve'), findsNothing);
    expect(find.textContaining('Only supervisors or managers'), findsOneWidget);
  });

  testWidgets('supervisor Resolve dialog blocks blank reason', (tester) async {
    await tester.pumpWidget(
      _wrap(
        SessionState(
          isAuthenticated: true,
          isOnline: true,
          farms: [_farm('supervisor')],
          activeFarmId: 'f-1',
          alerts: const [_alert],
          locale: const Locale('en'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Acknowledge'), findsOneWidget);
    expect(find.text('Resolve'), findsOneWidget);

    await tester.tap(find.text('Resolve'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Confirm'));
    await tester.pumpAndSettle();

    expect(
      find.text('Please enter a non-empty reason to resolve this alert.'),
      findsOneWidget,
    );
  });
}
