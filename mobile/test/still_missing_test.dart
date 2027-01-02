import 'package:bumi_mobile/features/home/today_sections.dart';
import 'package:bumi_mobile/widgets/ui/bumi_bottom_sheet.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

import 'support/ui_harness.dart';

void main() {
  testWidgets('a long list shows three of each kind until asked for the rest', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(wrapUi(SingleChildScrollView(
      child: StillMissingSection(
        zones: [for (var i = 1; i <= 2; i++) {'id': 'z$i', 'name': 'Zone $i'}],
        herds: [for (var i = 1; i <= 40; i++) {'id': 'g$i', 'name': 'Herd $i'}],
      ),
    )));
    expect(find.text('Zone 2'), findsOneWidget);
    expect(find.text('Herd 3'), findsOneWidget);
    expect(find.text('Herd 4'), findsNothing);

    await tester.tap(find.text('Show all 40 herds'));
    await tester.pumpAndSettle();
    // the rest opens in a pop-up, the dashboard stays short
    final sheet = find.byType(BumiBottomSheet);
    expect(find.descendant(of: sheet, matching: find.text('Herd 40')), findsOneWidget);
    expect(find.descendant(of: sheet, matching: find.text('Zone 1')), findsNothing);

    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.text('Herd 4'), findsNothing);
  });
}
