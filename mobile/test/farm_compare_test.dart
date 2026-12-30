import 'package:bumi_mobile/core/sync/saved_list.dart';
import 'package:bumi_mobile/features/farm_context/farm_compare_screen.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_lists.dart';
import 'support/fake_session.dart';

final _others = [farm(id: 'g', name: 'Kebun Selatan')];

Map<String, Object?> _row(String id, String name, {num? stress = 12.5, int alerts = 3}) => {
  'farmId': id,
  'farmName': name,
  'activeAlerts': alerts,
  'alertsPer100Ha': 1.5,
  'waterStressPct': stress,
  'sensorStalenessPct': 10,
  'completenessPct': 80,
};

Widget _app(
  List<Map<String, Object?>> rows, {
  Locale locale = const Locale('en'),
  double textScale = 1.0,
}) => wrapRoutes(
  [GoRoute(path: '/farms/compare', builder: (_, _) => const FarmCompareScreen())],
  initial: '/farms/compare',
  state: session(others: _others),
  locale: locale,
  textScale: textScale,
  overrides: [savedListProvider.overrideWithValue(FakeLists(lists: {'all': rows}))],
);

void main() {
  test('offered only to supervisors and above with two farms', () {
    expect(canCompareFarms(session(others: _others)), isTrue);
    expect(canCompareFarms(session()), isFalse);
    expect(canCompareFarms(session(active: farm(role: 'field_operator'), others: _others)), isFalse);
  });

  testWidgets('missing figures show a dash', (tester) async {
    await tester.pumpWidget(_app([_row('f', 'Utara', stress: null)]));
    await tester.pumpAndSettle();

    expect(find.text('—'), findsOneWidget);
  });

  testWidgets('zero is shown as zero', (tester) async {
    await tester.pumpWidget(_app([_row('f', 'Utara', alerts: 0)]));
    await tester.pumpAndSettle();

    expect(find.text('0'), findsOneWidget);
  });

  testWidgets('a small rate is not rounded to zero', (tester) async {
    await tester.pumpWidget(_app([{..._row('f', 'Utara'), 'alertsPer100Ha': 0.04}]));
    await tester.pumpAndSettle();

    expect(find.text('0.04'), findsOneWidget);
  });

  testWidgets('a farm this person no longer has is not shown', (tester) async {
    await tester.pumpWidget(_app([_row('f', 'Utara'), _row('gone', 'Lost')]));
    await tester.pumpAndSettle();

    expect(find.text('Utara'), findsOneWidget);
    expect(find.text('Lost'), findsNothing);
  });

  testWidgets('farms are listed by name, not by result', (tester) async {
    await tester.pumpWidget(_app([_row('g', 'Zulu', alerts: 9), _row('f', 'Alfa', alerts: 1)]));
    await tester.pumpAndSettle();

    expect(tester.getTopLeft(find.text('Alfa')).dy, lessThan(tester.getTopLeft(find.text('Zulu')).dy));
  });

  testWidgets('no overflow at text scale 1.5', (tester) async {
    tester.view.physicalSize = const Size(360, 640);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    for (final locale in const [Locale('en'), Locale('id')]) {
      await tester.pumpWidget(
        _app([_row('f', 'Kebun dengan nama yang sangat panjang sekali')], locale: locale, textScale: 1.5),
      );
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull, reason: locale.languageCode);
    }
  });
}
