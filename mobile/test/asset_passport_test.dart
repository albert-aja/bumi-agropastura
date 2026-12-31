import 'package:bumi_mobile/features/care/care_cue.dart';
import 'package:bumi_mobile/features/care/care_cue_banner.dart';
import 'package:bumi_mobile/features/care/mother_badges.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/features/scan/scan_target.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'support/ui_harness.dart';

void main() {
  const id = '11111111-2222-3333-4444-555555555555';

  group('ScanTarget passport support', () {
    test('parses all passport-supported bumi://v1 asset types', () {
      for (final type in const ['block', 'zone', 'animal', 'herd', 'water_unit', 'group']) {
        final target = ScanTarget.parse('bumi://v1/$type/$id');
        expect(target, isNotNull, reason: 'should parse $type');
        expect(target!.supportsPassport, isTrue);
        expect(
          target.passportType,
          type == 'group' ? 'herd' : type,
        );
      }
    });

    test('rejects non-bumi or invalid UUID payloads', () {
      expect(ScanTarget.parse('https://example.com/zone/$id'), isNull);
      expect(ScanTarget.parse('bumi://v1/zone/not-a-uuid'), isNull);
      expect(ScanTarget.parse('bumi://v1/unknown/$id'), isNull);
    });

    test('marks work_order and equipment as non-passport targets', () {
      expect(ScanTarget.parse('bumi://v1/work_order/$id')!.supportsPassport, isFalse);
      expect(ScanTarget.parse('bumi://v1/equipment/$id')!.supportsPassport, isFalse);
    });
  });

  group('mother badges', () {
    testWidgets('one badge for each state that holds, none without a state', (tester) async {
      await tester.pumpWidget(wrapUi(Builder(
        builder: (context) => Column(
          children: motherBadges(AppLocalizations.of(context)!, const {'pregnant': true, 'matedUnchecked': false}),
        ),
      )));
      expect(find.text('Pregnant'), findsOneWidget);
      expect(find.text('Lactating'), findsNothing);
      expect(find.text('Mated, not checked'), findsNothing);

      await tester.pumpWidget(wrapUi(Builder(
        builder: (context) => Column(children: motherBadges(AppLocalizations.of(context)!, null)),
      )));
      expect(find.text('Pregnant'), findsNothing);
    });
  });

  group('tree care cues', () {
    CareCue cue(String code, String cropCode) => CareCue(
      id: code,
      code: code,
      subjectType: 'block',
      subjectId: id,
      subjectLabel: 'North block',
      showFrom: DateTime.utc(2020),
      showUntil: DateTime.utc(2100),
      params: {'cropCode': cropCode, 'ageYears': 2},
    );

    testWidgets('the block banner names the oil palm work only for oil palm', (tester) async {
      await tester.pumpWidget(wrapUi(CareCueBanner(cues: [cue(treeImmatureCare, 'OIL_PALM')])));
      expect(find.textContaining('kastrasi'), findsOneWidget);

      await tester.pumpWidget(wrapUi(CareCueBanner(cues: [cue(treeImmatureCare, 'COCOA')])));
      expect(find.textContaining('kastrasi'), findsNothing);
    });

    testWidgets('Home leaves tree cues out', (tester) async {
      await tester.pumpWidget(wrapUi(CareTodaySection(cues: [cue(treeMatureCare, 'OIL_PALM')])));
      expect(find.text('North block'), findsNothing);
    });
  });
}
