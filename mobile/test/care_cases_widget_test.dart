import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/home/today_sections.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

Widget _wrap(Widget child, {Locale locale = const Locale('en')}) {
  return MaterialApp(
    locale: locale,
    theme: BumiTheme.light(),
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(body: SingleChildScrollView(child: child)),
  );
}

void main() {
  testWidgets('NeedsCareTodaySection hides when empty', (tester) async {
    await tester.pumpWidget(_wrap(const NeedsCareTodaySection(careCases: [])));
    expect(find.text('Needs Care Today'), findsNothing);
  });

  testWidgets('NeedsCareTodaySection renders active care case with safety info (EN)', (tester) async {
    await tester.pumpWidget(
      _wrap(
        const NeedsCareTodaySection(
          careCases: [
            {
              'id': '00000000-0000-0000-0000-000000000001',
              'animalId': '00000000-0000-0000-0000-000000000002',
              'animalTag': 'TAG-CARE-01',
              'penName': 'Pen A',
              'conditionName': 'Mastitis',
              'severity': 'critical',
              'isolationRequired': true,
              'withdrawalUntilDate': '2027-01-05',
            },
          ],
        ),
      ),
    );
    expect(find.text('Needs Care Today'), findsOneWidget);
    expect(find.text('Vet / Supervisor Care Plan'), findsOneWidget);
    expect(find.text('TAG-CARE-01'), findsOneWidget);
    expect(find.text('Critical'), findsOneWidget);
    expect(find.textContaining('Mastitis'), findsOneWidget);
    expect(find.textContaining('Pen A'), findsOneWidget);
    expect(find.textContaining('Isolation required'), findsOneWidget);
    expect(find.textContaining('2027-01-05'), findsOneWidget);
  });

  testWidgets('NeedsCareTodaySection renders Indonesian labels (ID)', (tester) async {
    await tester.pumpWidget(
      _wrap(
        const NeedsCareTodaySection(
          careCases: [
            {
              'id': '00000000-0000-0000-0000-000000000001',
              'groupId': '00000000-0000-0000-0000-000000000003',
              'groupCode': 'H-01',
              'conditionName': 'PMK',
              'severity': 'moderate',
              'isolationRequired': false,
            },
          ],
        ),
        locale: const Locale('id'),
      ),
    );
    expect(find.text('Perlu Perawatan Hari Ini'), findsOneWidget);
    expect(find.text('H-01'), findsOneWidget);
    expect(find.text('Sedang'), findsOneWidget);
    expect(find.textContaining('PMK'), findsOneWidget);
  });
}
