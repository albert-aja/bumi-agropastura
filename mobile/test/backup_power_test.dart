import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/ops/backup_power_screen.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

Map<String, Object?> _sampleOverview() => {
      'generatorCount': 2,
      'generators': [
        {
          'equipmentId': 'g-1',
          'code': 'GEN-01',
          'name': 'Main Genset',
          'location': 'Power house',
          'equipmentStatus': 'operational',
          'effectiveFuelL': 480,
          'standaloneRuntimeHours': 38.4,
          'sharedPoolRuntimeHours': 26.7,
          'sharedFuelGeneratorCount': 2,
          'sharedPoolIncomplete': false,
          'overloadWarning': false,
          'drillStatus': 'ok',
          'readinessStatus': 'ready',
          'linkedAssets': [
            {
              'assetType': 'cold_room',
              'assetId': 'cr-1',
              'assetCode': 'CR-1',
              'assetName': 'Milk cold room',
            },
          ],
        },
        {
          'equipmentId': 'g-2',
          'code': 'GEN-02',
          'name': 'Pond Genset',
          'equipmentStatus': 'operational',
          'effectiveFuelL': null,
          'standaloneRuntimeHours': null,
          'sharedPoolRuntimeHours': null,
          'sharedFuelGeneratorCount': 0,
          'sharedPoolIncomplete': false,
          'overloadWarning': true,
          'drillStatus': 'never_drilled',
          'readinessStatus': 'critical',
          'linkedAssets': [],
        },
      ],
      'linkableAssets': [
        {
          'assetType': 'pump',
          'assetId': 'p-2',
          'code': 'P-2',
          'name': 'Pump 2',
          'criticalPriority': true,
          'linked': false,
        },
      ],
    };

Widget _wrap(Locale locale, Widget child) => MaterialApp(
      locale: locale,
      theme: buildAppTheme(),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(body: child),
    );

void main() {
  test('backup_power_drill uses appendOnly conflict policy', () {
    expect(policyForRecordType(backupPowerDrillType), ConflictPolicy.appendOnly);
  });

  testWidgets('renders EN and ID readiness cards, missing dashes, and unlinked warning',
      (tester) async {
    await tester.pumpWidget(
      _wrap(
        const Locale('en'),
        BackupPowerBody(overview: _sampleOverview(), onSubmitDrill: (_) async {}),
      ),
    );
    expect(find.textContaining('Record-only readiness view'), findsOneWidget);
    expect(find.text('GEN-01 · Main Genset'), findsOneWidget);
    expect(find.textContaining('38.4 h'), findsOneWidget);
    expect(find.textContaining('—'), findsWidgets);
    expect(find.textContaining('1 unlinked critical assets'), findsOneWidget);

    await tester.pumpWidget(
      _wrap(
        const Locale('id'),
        BackupPowerBody(overview: _sampleOverview(), onSubmitDrill: (_) async {}),
      ),
    );
    await tester.pump();
    expect(find.textContaining('Tampilan kesiapan saja'), findsOneWidget);
    expect(find.textContaining('1 aset kritis belum tertaut'), findsOneWidget);
  });

  testWidgets('validates required issues on fail and submits offline drill payload',
      (tester) async {
    Map<String, Object?>? submitted;
    await tester.pumpWidget(
      _wrap(
        const Locale('en'),
        BackupPowerBody(
          overview: _sampleOverview(),
          onSubmitDrill: (body) async => submitted = body,
        ),
      ),
    );

    await tester.tap(find.text('GEN-01 · Main Genset'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Log load-transfer drill'));
    await tester.pumpAndSettle();

    // Switch outcome to Fail and verify validation rejects blank issuesFound
    await tester.tap(find.text('Pass'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Fail').last);
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('Save drill'));
    await tester.tap(find.text('Save drill'));
    await tester.pumpAndSettle();
    expect(find.text('Describe issues when outcome is not Pass.'), findsOneWidget);
    expect(submitted, isNull);

    // Fill issues and submit
    await tester.enterText(
      find.widgetWithText(TextFormField, 'Issues found'),
      'Battery dip on cold start',
    );
    await tester.ensureVisible(find.text('Save drill'));
    await tester.tap(find.text('Save drill'));
    await tester.pumpAndSettle();

    expect(submitted, isNotNull);
    expect(submitted!['generatorEquipmentId'], 'g-1');
    expect(submitted!['outcome'], 'fail');
    expect(submitted!['issuesFound'], 'Battery dip on cold start');
  });
}

