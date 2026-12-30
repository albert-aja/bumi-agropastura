import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_forms.dart';
import 'package:bumi_mobile/features/aquaculture/aqua_models.dart';
import 'package:bumi_mobile/features/field_coach/cara_benar_sheet.dart';
import 'package:bumi_mobile/features/field_coach/field_coach_math.dart';
import 'package:bumi_mobile/features/field_coach/flag_explainers.dart';
import 'package:bumi_mobile/features/field_coach/mixing_ration_sheet.dart';
import 'package:bumi_mobile/features/field_coach/post_harvest_guides.dart';
import 'package:bumi_mobile/features/field_coach/sop_data.dart';
import 'package:bumi_mobile/features/field_coach/visual_guides_sheet.dart';
import 'package:bumi_mobile/features/field_coach/why_flag_expander.dart';
import 'package:bumi_mobile/features/ops/ops_forms.dart';
import 'package:bumi_mobile/features/ops/ops_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

class _TestWork extends FieldWorkController {
  _TestWork(super.ref, FieldWorkState initial) {
    state = initial;
  }
}

Widget _wrap(Widget child, {Locale locale = const Locale('en')}) {
  return MaterialApp(
    locale: locale,
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    theme: buildAppTheme(),
    home: Scaffold(body: child),
  );
}

void main() {
  group('field_coach_math', () {
    test('calculates sprayer dilution accurately for 1 and N tanks', () {
      final single = calculateSprayerDilution(
        tankVolumeL: 16,
        dosePerLiterMl: 2.5,
      );
      expect(single, isNotNull);
      expect(single!.mlPerTank, 40);
      expect(single.totalMixMl, 40);
      expect(single.totalMixL, 16);

      final multi = calculateSprayerDilution(
        tankVolumeL: 16,
        dosePerLiterMl: 2.5,
        tankCount: 3,
      );
      expect(multi, isNotNull);
      expect(multi!.mlPerTank, 40);
      expect(multi.totalMixMl, 120);
      expect(multi.totalMixL, 48);
    });

    test('calculates ration split by headcount and by total kg', () {
      final byHead = calculateRationByHead(
        headCount: 10,
        kgPerHead: 4.5,
        foragePct: 70,
      );
      expect(byHead, isNotNull);
      expect(byHead!.totalKg, 45);
      expect(byHead.forageKg, closeTo(31.5, 0.001));
      expect(byHead.concentrateKg, closeTo(13.5, 0.001));

      final byTotal = calculateRationFromTotal(
        totalKg: 100,
        foragePct: 60,
      );
      expect(byTotal, isNotNull);
      expect(byTotal!.forageKg, 60);
      expect(byTotal.concentrateKg, 40);
    });

    test('rejects null, zero, negative, NaN, and Infinity inputs', () {
      expect(
        calculateSprayerDilution(tankVolumeL: null, dosePerLiterMl: 2),
        isNull,
      );
      expect(
        calculateSprayerDilution(tankVolumeL: 0, dosePerLiterMl: 2),
        isNull,
      );
      expect(
        calculateSprayerDilution(tankVolumeL: -16, dosePerLiterMl: 2),
        isNull,
      );
      expect(
        calculateSprayerDilution(
          tankVolumeL: 16,
          dosePerLiterMl: double.nan,
        ),
        isNull,
      );
      expect(
        calculateSprayerDilution(
          tankVolumeL: 16,
          dosePerLiterMl: double.infinity,
        ),
        isNull,
      );
      expect(
        calculateSprayerDilution(
          tankVolumeL: 16,
          dosePerLiterMl: 2,
          tankCount: 0,
        ),
        isNull,
      );

      expect(
        calculateRationByHead(headCount: 0, kgPerHead: 5, foragePct: 70),
        isNull,
      );
      expect(
        calculateRationByHead(headCount: 5, kgPerHead: null, foragePct: 70),
        isNull,
      );
      expect(
        calculateRationByHead(headCount: 5, kgPerHead: -1, foragePct: 70),
        isNull,
      );
      expect(
        calculateRationByHead(headCount: 5, kgPerHead: 4, foragePct: 110),
        isNull,
      );
      expect(
        calculateRationFromTotal(totalKg: double.infinity, foragePct: 70),
        isNull,
      );
      expect(formatCoachNumber(double.nan), '—');
      expect(formatCoachNumber(40.0), '40');
      expect(formatCoachNumber(31.5), '31.5');
    });
  });

  group('CaraBenarSheet & SOPs', () {
    testWidgets('opens from Feeding, Spraying, Harvest, and Palm Harvest ops', (
      tester,
    ) async {
      const workState = FieldWorkState(
        groups: [
          {
            'id': 'g1',
            'name': 'Dairy Herd',
            'species': 'cattle',
            'purpose': 'dairy',
            'headCount': 12,
          },
        ],
        zones: [
          {'id': 'z1', 'name': 'Block A'},
        ],
        blocks: [
          {
            'id': 'b1',
            'name': 'Palm Block 1',
            'zones': [
              {'id': 'z1', 'name': 'Block A'},
            ],
          },
        ],
      );

      for (final action in [
        OpsAction.feed,
        OpsAction.cropTreatment,
        OpsAction.harvest,
        OpsAction.palmHarvest,
      ]) {
        await tester.pumpWidget(
          ProviderScope(
            overrides: [
              fieldWorkProvider.overrideWith((ref) => _TestWork(ref, workState)),
            ],
            child: MaterialApp(
              locale: const Locale('en'),
              localizationsDelegates: AppLocalizations.localizationsDelegates,
              supportedLocales: AppLocalizations.supportedLocales,
              theme: buildAppTheme(),
              home: OpsScreen(
                action: action,
                initial: const {'groupId': 'g1'},
              ),
            ),
          ),
        );
        await tester.pumpAndSettle();

        expect(find.byType(FieldCoachChip), findsOneWidget);
        await tester.tap(find.byType(FieldCoachChip));
        await tester.pumpAndSettle();

        expect(find.byType(CaraBenarSheet), findsOneWidget);
        expect(find.text('Watch out for...'), findsOneWidget);
        if (action == OpsAction.feed) {
          expect(
            find.textContaining('Ruminants (cattle/goat/sheep)'),
            findsOneWidget,
          );
        }

        // Dismiss sheet before next action
        Navigator.of(tester.element(find.byType(CaraBenarSheet))).pop();
        await tester.pumpAndSettle();
      }
    });

    testWidgets('opens from AquaWaterForm in Indonesian', (tester) async {
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            fieldWorkProvider.overrideWith(
              (ref) => _TestWork(ref, const FieldWorkState()),
            ),
          ],
          child: _wrap(
            const AquaWaterForm(
              units: [
                WaterUnit(
                  id: 'u1',
                  code: 'P1',
                  name: 'Pond 1',
                  unitType: 'pond',
                  waterType: 'freshwater',
                ),
              ],
            ),
            locale: const Locale('id'),
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.byType(FieldCoachChip));
      await tester.pumpAndSettle();

      expect(find.byType(CaraBenarSheet), findsOneWidget);
      expect(find.text('SOP Pengukuran Air Akuakultur'), findsOneWidget);
      expect(find.text('Hindari kesalahan ini'), findsOneWidget);
    });
  });

  group('Offline Visual Guides', () {
    testWidgets('BCS 1-5 guide renders all 5 bands and updates detail on tap', (
      tester,
    ) async {
      await tester.pumpWidget(_wrap(const BcsGuideSheet()));
      await tester.pumpAndSettle();

      expect(find.text('1 · Emaciated'), findsOneWidget);
      expect(find.text('2 · Thin'), findsOneWidget);
      expect(find.text('3 · Ideal'), findsAtLeastNWidgets(1));
      expect(find.text('4 · Fat'), findsOneWidget);
      expect(find.text('5 · Obese'), findsOneWidget);

      await tester.tap(find.text('1 · Emaciated'));
      await tester.pumpAndSettle();
      expect(
        find.textContaining('protrude sharply with no palpable fat cover'),
        findsOneWidget,
      );
    });

    testWidgets('Oil Palm Fraksi 00-5 guide renders all fractions offline', (
      tester,
    ) async {
      await tester.pumpWidget(_wrap(const PalmFraksiGuideSheet()));
      await tester.pumpAndSettle();

      expect(find.text('Fraksi 00 · Very Unripe'), findsOneWidget);
      expect(find.text('Fraksi 0 · Unripe'), findsOneWidget);
      expect(find.text('Fraksi 1 · Under-ripe'), findsOneWidget);
      expect(find.text('Fraksi 2 · Optimal Ripe'), findsOneWidget);
      expect(find.text('Fraksi 3 · Optimal Ripe'), findsOneWidget);
      expect(find.text('Fraksi 4 · Over-ripe'), findsOneWidget);
      expect(find.text('Fraksi 5 · Rotten / Over-aged'), findsOneWidget);
      expect(find.text('Optimal'), findsNWidgets(2));
    });

    testWidgets('Pond Water Color guide renders swatches and behavior cues', (
      tester,
    ) async {
      await tester.pumpWidget(_wrap(const PondWaterGuideSheet()));
      await tester.pumpAndSettle();

      expect(find.text('Bright Green / Olive Green'), findsOneWidget);
      expect(find.text('Brownish-Green / Tea Brown'), findsOneWidget);
      expect(find.text('Very Dark Green / Scum'), findsOneWidget);
      expect(find.text('Clear / Pale Water'), findsOneWidget);
      expect(find.text('Reddish / Rust / Milky'), findsOneWidget);
      expect(find.text('Fish & Shrimp Behavior Cues'), findsOneWidget);
    });
  });

  group('WhyFlagExpander & flag_explainers', () {
    testWidgets('covers all required codes and expands on tap in EN and ID', (
      tester,
    ) async {
      final codes = [
        'PHI_HOLD_ACTIVE',
        'PHI_CONFLICT_ON_HARVEST',
        'RETROACTIVE_PHI_CONFLICT',
        'WITHDRAWAL_HOLD_ACTIVE',
        'RETROACTIVE_WITHDRAWAL_CONFLICT',
        'FAUNA_HEAT_MILD',
        'FAUNA_HEAT_CRITICAL',
        'APPETITE_DROP_ALERT',
        'OVERCROWDING_WARN',
        'AQUA_HIGH_AMMONIA',
        'AQUA_LOW_DO',
        'AQUA_PH_OUT_OF_RANGE',
        'MOISTURE_DROP_ANOMALY',
        'SUSPECT_CLOG_OR_LEAK',
        'NUTRIENT_DEFICIT',
        'DATA_INCOMPLETE',
      ];

      await tester.pumpWidget(
        _wrap(
          Builder(
            builder: (context) {
              final l10n = AppLocalizations.of(context)!;
              for (final c in codes) {
                final exp = lookupFlagExplainer(l10n, c);
                expect(exp, isNotNull, reason: 'Missing explainer for $c');
                expect(exp!.whyMatters, isNotEmpty);
                expect(exp.whatToCheckNext, isNotEmpty);
              }
              return const WhyFlagExpander(code: 'PHI_HOLD_ACTIVE');
            },
          ),
          locale: const Locale('id'),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Kenapa?'), findsOneWidget);
      expect(find.text('Kenapa ini penting'), findsNothing);

      await tester.tap(find.text('Kenapa?'));
      await tester.pumpAndSettle();

      expect(find.text('Kenapa ini penting'), findsOneWidget);
      expect(find.text('Apa yang perlu dicek'), findsOneWidget);
    });

    testWidgets('renders on withdrawal banner in AquaEventForm', (tester) async {
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            fieldWorkProvider.overrideWith(
              (ref) => _TestWork(ref, const FieldWorkState()),
            ),
          ],
          child: _wrap(
            const AquaEventForm(
              cohorts: [
                AquaCohort(
                  id: 'c1',
                  code: 'C-01',
                  waterUnitId: 'u1',
                  waterUnitCode: 'P1',
                  profileCode: 'TILAPIA',
                  commodityGroup: 'finfish',
                  usesFeed: true,
                  status: 'active',
                  withdrawalActive: true,
                  withdrawalUntilDate: '2026-12-31',
                ),
              ],
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.byType(WhyFlagExpander), findsOneWidget);
      await tester.tap(find.text('Why?'));
      await tester.pumpAndSettle();
      expect(find.text('Why this matters'), findsOneWidget);
    });
  });

  group('Mixing & Ration Split Helper', () {
    testWidgets(
      'RationSplitSheet does not mutate OpsScreen quantity unless Copy total to form is tapped',
      (tester) async {
        const workState = FieldWorkState(
          groups: [
            {'id': 'g1', 'name': 'Herd A', 'species': 'cattle', 'headCount': 10},
          ],
        );

        await tester.pumpWidget(
          ProviderScope(
            overrides: [
              fieldWorkProvider.overrideWith(
                (ref) => _TestWork(ref, workState),
              ),
            ],
            child: MaterialApp(
              locale: const Locale('en'),
              localizationsDelegates: AppLocalizations.localizationsDelegates,
              supportedLocales: AppLocalizations.supportedLocales,
              theme: buildAppTheme(),
              home: const OpsScreen(
                action: OpsAction.feed,
                initial: {'groupId': 'g1'},
              ),
            ),
          ),
        );
        await tester.pumpAndSettle();

        await tester.tap(find.byType(FieldHelperButton));
        await tester.pumpAndSettle();

        expect(find.byType(RationSplitSheet), findsOneWidget);
        // Pre-filled headCount = 10, kgPerHead blank -> total is '—'
        expect(find.text('—'), findsNWidgets(3));

        // Enter 4.5 kg/head
        await tester.enterText(
          find.widgetWithText(TextField, 'Feed per head (kg)'),
          '4.5',
        );
        await tester.pumpAndSettle();

        expect(find.text('45 kg'), findsOneWidget);
        expect(find.text('31.5 kg'), findsOneWidget);
        expect(find.text('13.5 kg'), findsOneWidget);

        // Dismiss WITHOUT tapping "Copy total to form" -> quantity remains blank
        Navigator.of(tester.element(find.byType(RationSplitSheet))).pop();
        await tester.pumpAndSettle();
        expect(find.text('45'), findsNothing);

        // Re-open and explicitly tap "Copy total to form"
        await tester.tap(find.byType(FieldHelperButton));
        await tester.pumpAndSettle();
        await tester.enterText(
          find.widgetWithText(TextField, 'Feed per head (kg)'),
          '4.5',
        );
        await tester.pumpAndSettle();

        await tester.tap(find.text('Copy total to form'));
        await tester.pumpAndSettle();

        expect(find.text('45'), findsOneWidget);
      },
    );
  });

  group('post_harvest_coach', () {
    test('postHarvestTopicForCrop maps COCOA, COFFEE, PADI and returns null otherwise', () {
      expect(
        postHarvestTopicForCrop('COCOA'),
        FieldCoachTopic.cocoaFermentation,
      );
      expect(
        postHarvestTopicForCrop('coffee'),
        FieldCoachTopic.coffeeFermentation,
      );
      expect(postHarvestTopicForCrop(' PADI '), FieldCoachTopic.paddyDrying);
      expect(postHarvestTopicForCrop('OIL_PALM'), isNull);
      expect(postHarvestTopicForCrop(null), isNull);
    });

    testWidgets('all 5 post-harvest SOPs and 4 guides are non-empty and contain no digits in EN/ID', (
      tester,
    ) async {
      final digitRe = RegExp(r'[0-9]');
      final topics = const [
        FieldCoachTopic.cocoaFermentation,
        FieldCoachTopic.coffeeFermentation,
        FieldCoachTopic.paddyDrying,
        FieldCoachTopic.carcassChilling,
        FieldCoachTopic.compostTurning,
      ];
      for (final loc in const [Locale('en'), Locale('id')]) {
        await tester.pumpWidget(
          _wrap(
            Builder(
              builder: (context) {
                final l10n = AppLocalizations.of(context)!;
                for (final topic in topics) {
                  final sop = getSopGuide(l10n, topic);
                  expect(sop.steps.length, 4);
                  for (final step in sop.steps) {
                    expect(step, isNotEmpty);
                    expect(digitRe.hasMatch(step), isFalse, reason: step);
                  }
                  expect(sop.watchOut, isNotEmpty);
                  expect(
                    digitRe.hasMatch(sop.watchOut),
                    isFalse,
                    reason: sop.watchOut,
                  );
                }
                for (final guide in PostHarvestGuide.values) {
                  final content = getPostHarvestGuide(l10n, guide);
                  expect(content.rows.length, 4);
                  for (final row in content.rows) {
                    expect(row.whatYouSee, isNotEmpty);
                    expect(row.whatToDo, isNotEmpty);
                    expect(
                      digitRe.hasMatch(row.whatYouSee),
                      isFalse,
                      reason: row.whatYouSee,
                    );
                    expect(
                      digitRe.hasMatch(row.whatToDo),
                      isFalse,
                      reason: row.whatToDo,
                    );
                  }
                }
                return const SizedBox.shrink();
              },
            ),
            locale: loc,
          ),
        );
      }
    });

    testWidgets('harvest form shows second chip for PADI zone only', (
      tester,
    ) async {
      final workWithPadi = FieldWorkState(
        zones: const [
          {'id': 'z1', 'code': 'P1', 'name': 'Rice Plot', 'cropCode': 'PADI'},
          {'id': 'z2', 'code': 'V1', 'name': 'Veg Plot'},
        ],
      );

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            fieldWorkProvider.overrideWith(
              (ref) => _TestWork(ref, workWithPadi),
            ),
          ],
          child: MaterialApp(
            locale: const Locale('en'),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            theme: buildAppTheme(),
            home: const OpsScreen(
              action: OpsAction.harvest,
              initial: {'zoneId': 'z1'},
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.byType(FieldCoachChip), findsNWidgets(2));
      expect(find.text('Paddy drying'), findsOneWidget);

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            fieldWorkProvider.overrideWith(
              (ref) => _TestWork(ref, workWithPadi),
            ),
          ],
          child: MaterialApp(
            locale: const Locale('en'),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            theme: buildAppTheme(),
            home: const OpsScreen(
              key: ValueKey('z2'),
              action: OpsAction.harvest,
              initial: {'zoneId': 'z2'},
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.byType(FieldCoachChip), findsOneWidget);
    });
  });
}
