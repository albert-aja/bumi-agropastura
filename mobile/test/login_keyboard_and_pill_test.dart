import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/features/auth/login_screen.dart';
import 'package:bumi_mobile/widgets/ui/bumi_card.dart';
import 'package:bumi_mobile/widgets/ui/bumi_status_badge.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

void main() {
  testWidgets('focusing the password brings Sign In above the keyboard', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes(
        [GoRoute(path: '/login', builder: (_, _) => const LoginScreen())],
        state: session(noFarm: true),
        initial: '/login',
      ),
    );
    await tester.pumpAndSettle();

    await tester.showKeyboard(find.byType(TextField).last);
    tester.view.viewInsets = const FakeViewPadding(bottom: 340);
    await tester.pumpAndSettle();

    expect(
      tester.getBottomLeft(find.byWidgetPredicate((w) => w is FilledButton)).dy,
      lessThanOrEqualTo(800 - 340),
    );
    for (final field in tester.widgetList<TextField>(find.byType(TextField))) {
      expect(field.scrollPadding, const EdgeInsets.only(bottom: 120));
    }
    expect(
      tester
          .widget<SingleChildScrollView>(find.byType(SingleChildScrollView))
          .keyboardDismissBehavior,
      ScrollViewKeyboardDismissBehavior.onDrag,
    );
    expect(tester.takeException(), isNull);
  });

  for (final (name, value) in [
    ('Not recorded', const TriStateReadingValue.missing()),
    ('Recorded', const TriStateReadingValue.recorded(3)),
  ]) {
    for (final label in ['Rainfall', 'Maximum temperature in the shade']) {
      testWidgets('"$name" pill sits top right beside "$label"', (tester) async {
        phoneScreen(tester);
        await tester.pumpWidget(
          wrapUi(
            TriStateNumberField(label: label, unit: '°C', value: value, onChanged: (_) {}),
          ),
        );

        final pill = tester.getRect(find.byType(BumiStatusBadge).first);
        final title = tester.getRect(find.text('$label (°C)'));
        final field = tester.getRect(find.byType(TextField));
        expect(pill.right, moreOrLessEquals(field.right, epsilon: 1));
        expect(pill.top, moreOrLessEquals(title.top, epsilon: 2));
        expect(title.right, lessThan(pill.left));
        expect(find.byType(BumiCard), findsOneWidget);
        expect(tester.takeException(), isNull);
      });
    }
  }
}
