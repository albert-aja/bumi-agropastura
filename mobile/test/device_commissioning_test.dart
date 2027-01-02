import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/scan/scan_target.dart';
import 'package:bumi_mobile/features/sensors/device_commissioning_sheet.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

const _deviceId = '00000000-0000-0000-0016-000000000001';

Widget _wrap(Widget child) => MaterialApp(
      theme: buildAppTheme(),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: const Locale('en'),
      home: Scaffold(body: child),
    );

void main() {
  group('ScanTarget device URI', () {
    test('parses valid bumi://v1/device/{uuid} and rejects malformed inputs', () {
      final t = ScanTarget.parse('bumi://v1/device/$_deviceId');
      expect(t, isNotNull);
      expect(t!.isDevice, isTrue);
      expect(t.id, _deviceId);
      expect(ScanTarget.parse('bumi://v1/device/not-a-uuid'), isNull);
      expect(ScanTarget.parse('https://example.com/device/$_deviceId'), isNull);
    });
  });

  group('evaluateFirstPacket', () {
    test('distinguishes waiting, simulated-only, and verified live packets', () {
      expect(evaluateFirstPacket({'lastSeenAt': null}), FirstPacketStatus.waiting);
      expect(
        evaluateFirstPacket({'lastSeenAt': '2027-01-02T03:00:00Z', 'simulated': true}),
        FirstPacketStatus.simulatedOnly,
      );
      expect(
        evaluateFirstPacket({'lastSeenAt': '2027-01-02T03:00:00Z', 'simulated': false}),
        FirstPacketStatus.verifiedLive,
      );
    });
  });

  group('DeviceCommissioningSheet', () {
    testWidgets('shows waiting state and em dashes when unreceived/null', (tester) async {
      await tester.pumpWidget(
        _wrap(
          const DeviceCommissioningSheet(
            device: {
              'serial': 'SOIL-99',
              'typeCode': 'SOIL_PROBE',
              'simulated': false,
              'lastSeenAt': null,
              'lastBatteryV': null,
              'batteryRunwayDays': null,
              'attachment': null,
            },
          ),
        ),
      );
      expect(find.text('Waiting for first packet'), findsOneWidget);
      expect(find.text('SOIL-99 · SOIL_PROBE'), findsOneWidget);
      expect(find.text('—'), findsWidgets);
    });

    testWidgets('warns on simulated packet and fires quick log actions', (tester) async {
      final actions = <CommissioningAction>[];
      await tester.pumpWidget(
        _wrap(
          DeviceCommissioningSheet(
            device: const {
              'serial': 'SIM-01',
              'typeCode': 'RAIN_GAUGE',
              'simulated': true,
              'lastSeenAt': '2027-01-02T03:00:00Z',
              'lastBatteryV': 3.85,
              'batteryRunwayDays': 30,
              'attachment': {
                'targetName': 'Block A',
                'installLat': -6.2,
                'installLon': 106.8,
                'landmarkNote': 'East gate post',
              },
            },
            onAction: actions.add,
          ),
        ),
      );
      expect(find.text('Simulated'), findsOneWidget);
      expect(find.text('Simulated packet only'), findsOneWidget);
      expect(find.textContaining('never counts as hardware-verified'), findsOneWidget);

      await tester.tap(find.text('Log Reading'));
      await tester.tap(find.text('Log Battery Swap'));
      await tester.tap(find.text('Log Cleaning'));
      expect(actions, [
        CommissioningAction.logReading,
        CommissioningAction.batterySwap,
        CommissioningAction.cleaningInspection,
      ]);
    });
  });
}
