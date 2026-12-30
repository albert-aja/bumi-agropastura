import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/field_coach/post_harvest_guides.dart';
import 'package:bumi_mobile/features/help/care_guide_data.dart';
import 'package:bumi_mobile/features/help/care_guide_screen.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  test('care guide filters offline and excludes Luwak/Crocodile/Wheat', () {
    final codes = kCareGuideItems.map((e) => e.code).toList();
    expect(codes, isNot(contains('LUWAK')));
    expect(codes, isNot(contains('CROCODILE')));
    expect(codes, isNot(contains('WHEAT')));

    final aqua = filterCareGuide('', 'aquaculture');
    expect(aqua, isNotEmpty);
    expect(aqua.every((e) => e.domain == 'aquaculture'), isTrue);

    final nila = filterCareGuide('nila', 'all');
    expect(nila.map((e) => e.code), contains('TILAPIA'));

    final pig = kCareGuideItems.firstWhere((e) => e.code == 'PIG');
    expect(pig.halalNoteEn?.toLowerCase(), contains('halal'));
    expect(pig.halalNoteId?.toLowerCase(), contains('halal'));
  });

  testWidgets('CareGuideScreen lists 5 post-harvest SOPs and 4 visual guides and opens sheet', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        locale: const Locale('en'),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        theme: buildAppTheme(),
        home: const CareGuideScreen(),
      ),
    );
    await tester.pumpAndSettle();

    final titles = const [
      'Cocoa fermentation',
      'Coffee fermentation',
      'Paddy drying',
      'Carcass chilling',
      'Compost turning',
      'Cocoa cut test',
      'Paddy dryness check',
      'Carcass surface check',
      'Compost squeeze test',
    ];
    final seen = <String>{};
    for (var i = 0; i < 12 && seen.length < titles.length; i++) {
      for (final title in titles) {
        if (find.text(title).evaluate().isNotEmpty) {
          seen.add(title);
        }
      }
      if (seen.length < titles.length) {
        await tester.drag(find.byType(ListView), const Offset(0, -250));
        await tester.pumpAndSettle();
      }
    }
    expect(seen, containsAll(titles));

    final target = find.text('Carcass surface check');
    await tester.ensureVisible(target);
    await tester.pumpAndSettle();
    await tester.tap(target);
    await tester.pumpAndSettle();
    expect(find.byType(PostHarvestGuideSheet), findsOneWidget);
    expect(
      find.text('Visual check only. Does not replace meat inspection.'),
      findsOneWidget,
    );
  });
}
