import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/alerts/alert_detail_screen.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/field_ops/field_ops_launcher_screen.dart';
import 'package:bumi_mobile/features/ops/soil_test_form.dart';
import 'package:bumi_mobile/features/ops/water_network_forms.dart';
import 'package:bumi_mobile/features/tasks/create_work_order_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'support/fake_session.dart';

class _SeededSession extends SessionController {
  _SeededSession(super.ref, SessionState initial) {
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
  enabledModules: const {
    'field_ops': true,
    'crop_plantation': true,
    'inventory': true,
    'livestock': true,
  },
);

const _criticalAlert = AlertItem(
  id: 'a-crit',
  zoneId: 'z-1',
  code: 'WATER_STRESS',
  severity: 'CRITICAL',
  status: 'OPEN',
  message: 'Soil moisture below wilting point',
  firstSeenDate: '2026-12-28',
  lastSeenDate: '2026-12-29',
);

Widget _wrap({
  required SessionState state,
  required Widget child,
}) => ProviderScope(
  overrides: [
    sessionControllerProvider.overrideWith(
      (ref) => _SeededSession(ref, state),
    ),
    fieldWorkProvider.overrideWith((ref) => FakeWork(ref)),
  ],
  child: MaterialApp(
    locale: const Locale('en'),
    localizationsDelegates: bumiLocalizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: child,
  ),
);

void main() {
  group('Sync engine policies for new supervisor mutations', () {
    test('maps every new mutation type to the right conflict policy', () {
      expect(policyForRecordType(workOrderCreateType), ConflictPolicy.appendOnly);
      expect(policyForRecordType(soilTestType), ConflictPolicy.appendOnly);
      expect(policyForRecordType(lineAttributeType), ConflictPolicy.appendOnly);
      expect(policyForRecordType(powerLimitType), ConflictPolicy.appendOnly);
      expect(policyForRecordType(powerLoadType), ConflictPolicy.appendOnly);
      expect(policyForRecordType(internalTransferType), ConflictPolicy.appendOnly);
      expect(policyForRecordType(reservationType), ConflictPolicy.stockLedger);
    });
  });

  group('Zero-vs-missing payload builders', () {
    test('soil test rejects all-blank and keeps blank fields null', () {
      expect(
        buildSoilTestPayload(
          zoneId: 'z-1',
          sampleDate: '2026-12-29',
          ecE: const TriStateReadingValue.missing(),
          availableN: const TriStateReadingValue.missing(),
          availableP: const TriStateReadingValue.missing(),
          availableK: const TriStateReadingValue.missing(),
          organicN: const TriStateReadingValue.missing(),
          inputUnit: 'kg_ha',
          pkBasis: 'elemental',
          sampleDepthCm: const TriStateReadingValue.missing(),
          bulkDensityGCm3: const TriStateReadingValue.missing(),
          source: 'manual',
          quality: 'measured',
        ),
        isNull,
      );

      final payload = buildSoilTestPayload(
        zoneId: 'z-1',
        sampleDate: '2026-12-29',
        ecE: const TriStateReadingValue.recorded(2.4),
        availableN: const TriStateReadingValue.missing(),
        availableP: const TriStateReadingValue.missing(),
        availableK: const TriStateReadingValue.missing(),
        organicN: const TriStateReadingValue.missing(),
        inputUnit: 'kg_ha',
        pkBasis: 'elemental',
        sampleDepthCm: const TriStateReadingValue.missing(),
        bulkDensityGCm3: const TriStateReadingValue.missing(),
        source: 'manual',
        quality: 'measured',
      )!;
      expect(payload['ecEDsM'], 2.4);
      expect(payload['availableN'], isNull);
      expect(payload['availableP'], isNull);
      expect(payload['availableK'], isNull);
      expect(payload['organicN'], isNull);
      expect(payload['sampleDepthCm'], isNull);
    });

    test('line attributes preserve null for blank optional values', () {
      final payload = buildLineAttributePayload(
        irrigationLineId: 'l-1',
        effectiveFrom: '2026-12-29',
        method: 'drip',
        wettedFraction: const TriStateReadingValue.missing(),
        waterEcDsM: const TriStateReadingValue.missing(),
        nominalPressureKpa: const TriStateReadingValue.recorded(150),
      );
      expect(payload['wettedFraction'], isNull);
      expect(payload['waterEcDsM'], isNull);
      expect(payload['nominalPressureKpa'], 150);
    });

    test('power limit and load reject blank/zero and convert kW to W', () {
      expect(
        buildPowerLimitPayload(
          effectiveFrom: '2026-12-29',
          maxPowerKw: const TriStateReadingValue.missing(),
        ),
        isNull,
      );
      expect(
        buildPowerLimitPayload(
          effectiveFrom: '2026-12-29',
          maxPowerKw: const TriStateReadingValue.recorded(0),
        ),
        isNull,
      );
      expect(
        buildPowerLimitPayload(
          effectiveFrom: '2026-12-29',
          maxPowerKw: const TriStateReadingValue.recorded(7.5),
        )?['maxPowerW'],
        7500,
      );
      expect(
        buildPowerLoadPayload(
          pumpId: 'p-1',
          effectiveFrom: '2026-12-29',
          ratedPowerKw: const TriStateReadingValue.recorded(2.2),
        )?['ratedPowerW'],
        2200,
      );
    });
  });

  group('AlertDetailScreen', () {
    test('maps alert severities to valid backend work-order priorities', () {
      expect(workOrderPriorityForAlert('CRITICAL'), 'high');
      expect(workOrderPriorityForAlert('WARNING'), 'normal');
      expect(workOrderPriorityForAlert('INFO'), 'low');
    });

    testWidgets('supervisor sees history timeline and Create work order handoff', (
      tester,
    ) async {
      await tester.pumpWidget(
        _wrap(
          state: SessionState(
            isAuthenticated: true,
            isOnline: true,
            farms: [_farm('supervisor')],
            activeFarmId: 'f-1',
            alerts: const [_criticalAlert],
          ),
          child: AlertDetailScreen(
            alert: _criticalAlert,
            transitionsLoader: (_, _) async => [
              AlertTransitionItem(
                id: 't-1',
                alertId: _criticalAlert.id,
                fromStatus: 'OPEN',
                toStatus: 'ACKNOWLEDGED',
                reason: 'Checking mainline valve',
                createdAt: DateTime.utc(2026, 12, 29, 8, 30),
              ),
            ],
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Status History'), findsOneWidget);
      expect(find.text('Checking mainline valve'), findsOneWidget);
      expect(find.text('Create work order'), findsOneWidget);

      await tester.tap(find.text('Create work order'));
      await tester.pumpAndSettle();

      expect(find.byType(CreateWorkOrderScreen), findsOneWidget);
      expect(find.text('High'), findsOneWidget);
    });

    testWidgets('field_operator does not see Create work order button', (
      tester,
    ) async {
      await tester.pumpWidget(
        _wrap(
          state: SessionState(
            isAuthenticated: true,
            isOnline: false,
            farms: [_farm('field_operator')],
            activeFarmId: 'f-1',
            alerts: const [_criticalAlert],
          ),
          child: const AlertDetailScreen(alert: _criticalAlert),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Status history requires a live connection.'), findsOneWidget);
      expect(find.text('Create work order'), findsNothing);
    });
  });

  group('FieldOpsLauncherScreen role gating', () {
    testWidgets('hides Supervisor Tools for field_operator', (tester) async {
      await tester.pumpWidget(
        _wrap(
          state: SessionState(
            isAuthenticated: true,
            isOnline: true,
            farms: [_farm('field_operator')],
            activeFarmId: 'f-1',
          ),
          child: const Scaffold(body: FieldOpsLauncherScreen()),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Supervisor Tools'), findsNothing);
      expect(find.text('Soil test'), findsNothing);
    });

    testWidgets('shows Supervisor Tools (without manager-only water forms) for supervisor', (
      tester,
    ) async {
      await tester.pumpWidget(
        _wrap(
          state: SessionState(
            isAuthenticated: true,
            isOnline: true,
            farms: [_farm('supervisor')],
            activeFarmId: 'f-1',
          ),
          child: const Scaffold(body: FieldOpsLauncherScreen()),
        ),
      );
      await tester.pumpAndSettle();

      await tester.scrollUntilVisible(find.text('Soil test'), 300);
      expect(find.text('Supervisor Tools'), findsOneWidget);
      expect(find.text('Soil test'), findsOneWidget);
      expect(find.text('New work order'), findsOneWidget);
      expect(find.text('Line attributes'), findsNothing);
      expect(find.text('Power limits'), findsNothing);
    });

    testWidgets('shows Line attributes and Power limits for manager', (
      tester,
    ) async {
      await tester.pumpWidget(
        _wrap(
          state: SessionState(
            isAuthenticated: true,
            isOnline: true,
            farms: [_farm('manager')],
            activeFarmId: 'f-1',
          ),
          child: const Scaffold(body: FieldOpsLauncherScreen()),
        ),
      );
      await tester.pumpAndSettle();

      await tester.scrollUntilVisible(find.text('Power limits'), 300);
      expect(find.text('Line attributes'), findsOneWidget);
      expect(find.text('Power limits'), findsOneWidget);
    });
  });
}
