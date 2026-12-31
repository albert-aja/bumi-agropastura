import 'dart:io';
import 'dart:math';

import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/field_coach/cara_benar_sheet.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_data.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_engine.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_progress_store.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_runner_screen.dart';
import 'package:bumi_mobile/features/field_coach/drills/field_drills_screen.dart';
import 'package:bumi_mobile/features/field_coach/mixing_ration_sheet.dart';
import 'package:bumi_mobile/features/field_coach/post_harvest_guides.dart';
import 'package:bumi_mobile/features/field_coach/sop_data.dart';
import 'package:bumi_mobile/features/field_coach/visual_guides_sheet.dart';
import 'package:bumi_mobile/features/field_coach/why_flag_expander.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/widgets/ui/bumi_sync_banner.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// Every drill has a result, so the hub shows its longest badges.
class _Progress extends DrillProgressController {
  _Progress(super.ref) {
    state = {
      'safe_spraying': const DrillProgress(
        drillId: 'safe_spraying',
        bestScore: 3,
        totalQuestions: 3,
        passed: true,
      ),
    };
  }

  @override
  Future<void> refresh() async {}

  @override
  Future<void> recordResult(DrillResult result) async {}
}

double _contrast(Color a, Color b) {
  final x = a.computeLuminance(), y = b.computeLuminance();
  return (max(x, y) + 0.05) / (min(x, y) + 0.05);
}

Future<void> _pump(
  WidgetTester tester,
  Widget home, {
  required String locale,
  required double scale,
}) async {
  tester.view.physicalSize = const Size(360, 640);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(
    ProviderScope(
      overrides: [drillProgressProvider.overrideWith(_Progress.new)],
      child: MaterialApp(
        key: UniqueKey(),
        locale: Locale(locale),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        theme: buildAppTheme(),
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context)
              .copyWith(textScaler: TextScaler.linear(scale)),
          child: child!,
        ),
        home: home,
      ),
    ),
  );
  await tester.pumpAndSettle();
}

/// Builds every lazy child, so an overflow below the fold is also reported.
Future<void> _scrollThrough(WidgetTester tester) async {
  final scrollable = find.byType(Scrollable).first;
  for (var i = 0; i < 12; i++) {
    await tester.drag(scrollable, const Offset(0, -400));
    await tester.pumpAndSettle();
  }
}

void main() {
  test('no font size below 12 in lib', () {
    final small = RegExp(r'fontSize:\s*(\d|1[01])(\.\d+)?(?![\d.])');
    final offenders = [
      for (final f in Directory('lib').listSync(recursive: true))
        if (f is File && f.path.endsWith('.dart'))
          for (final (i, line) in f.readAsLinesSync().indexed)
            if (small.hasMatch(line)) '${f.path}:${i + 1}',
    ];
    expect(offenders, isEmpty);
  });

  test('input and checkbox borders meet 3:1 outdoor contrast', () {
    expect(_contrast(AppColors.light.borderStrong, AppColors.light.card), greaterThanOrEqualTo(3.0));
    expect(_contrast(AppColors.dark.borderStrong, AppColors.dark.card), greaterThanOrEqualTo(3.0));
  });

  test('theme text styles are at least 12', () {
    for (final brightness in Brightness.values) {
      final theme = buildAppTheme(brightness);
      final t = theme.textTheme;
      for (final style in [t.bodySmall, t.labelSmall, t.labelMedium]) {
        // Unset sizes come from the typography geometry: labelSmall is 11.
        expect(style!.fontSize, isNotNull);
        expect(style.fontSize, greaterThanOrEqualTo(12));
      }
    }
  });

  for (final (name, c) in [
    ('light', AppColors.light),
    ('dark', AppColors.dark),
  ]) {
    final surfaces = [c.page, c.card, c.subtle, c.brandSoft];

    test('$name body text pairs meet 4.5:1', () {
      final pairs = <(String, Color, List<Color>)>[
        ('text', c.text, surfaces),
        ('secondary', c.secondary, [...surfaces, c.warningTint]),
        (
          'muted',
          c.muted,
          [
            ...surfaces,
            c.track,
            c.okTint,
            c.warningTint,
            c.criticalTint,
            c.infoTint,
          ],
        ),
        ('brand', c.brand, surfaces),
        // brandSoft is excluded: no screen puts these on it.
        ('okDark', c.okDark, [c.page, c.card, c.subtle, c.okTint]),
        ('warningDark', c.warningDark, [c.page, c.card, c.warningTint]),
        ('criticalDark', c.criticalDark, [...surfaces, c.criticalTint]),
        ('infoDark', c.infoDark, [...surfaces, c.infoTint]),
        ('onBrand', c.onBrand, [c.brand, c.brandDark, c.critical]),
        ('onSide', c.onSide, [c.side]),
      ];
      for (final (label, fg, backgrounds) in pairs) {
        for (final bg in backgrounds) {
          expect(
            _contrast(fg, bg),
            greaterThanOrEqualTo(4.5),
            reason: '$label on ${AppColors.hex(bg)}',
          );
        }
      }
    });

    test('$name icons and accents meet 3:1', () {
      for (final fg in [
        c.ok,
        c.warning,
        c.critical,
        c.water,
        c.sage,
        c.muted,
      ]) {
        for (final bg in surfaces) {
          expect(
            _contrast(fg, bg),
            greaterThanOrEqualTo(3),
            reason: '${AppColors.hex(fg)} on ${AppColors.hex(bg)}',
          );
        }
      }
    });
  }

  test('solid status colours are not used as text colour', () {
    final textWithSolid = RegExp(
      r'(TextStyle\(|styleFrom\(\s*foregroundColor:|bodySmall\?\.copyWith\()'
      r'[^;{}]{0,80}?colors\.(ok|warning|critical|water)\b',
    );
    final offenders = [
      for (final f in Directory('lib').listSync(recursive: true))
        if (f is File && f.path.endsWith('.dart'))
          if (textWithSolid.hasMatch(f.readAsStringSync())) f.path,
    ];
    expect(offenders, isEmpty);
  });

  test('field_coach imports no network code', () {
    final network = RegExp(
      r'''import\s+['"](package:(dio|http)/|dart:io|[^'"]*(api_client|core/api|sync))'''
      r'|Image\.network|NetworkImage',
    );
    final offenders = [
      for (final f in Directory(
        'lib/features/field_coach',
      ).listSync(recursive: true))
        if (f is File && network.hasMatch(f.readAsStringSync())) f.path,
    ];
    expect(offenders, isEmpty);
  });

  testWidgets('tappable sync pill is at least 48dp high', (tester) async {
    await _pump(
      tester,
      Scaffold(
        body: Center(
          child: BumiSyncBanner(
            isOnline: true,
            queuedCount: 0,
            conflictCount: 0,
            onTap: () {},
          ),
        ),
      ),
      locale: 'en',
      scale: 1,
    );
    expect(
      tester.getSize(find.byType(InkWell)).height,
      greaterThanOrEqualTo(48),
    );
  });

  for (final locale in ['en', 'id']) {
    for (final scale in [1.3, 1.4, 1.5]) {
      group('360x640, $locale, ${scale}x', () {
        testWidgets('drill hub', (tester) async {
          await _pump(
            tester,
            const FieldDrillsScreen(),
            locale: locale,
            scale: scale,
          );
          await _scrollThrough(tester);
        });

        testWidgets('every drill question, feedback and result', (
          tester,
        ) async {
          final l10n = lookupAppLocalizations(Locale(locale));
          for (final drill in getFieldDrills(l10n)) {
            await _pump(
              tester,
              DrillRunnerScreen(drill: drill),
              locale: locale,
              scale: scale,
            );
            for (var i = 0; i < drill.questions.length; i++) {
              final q = drill.questions[i];
              final option = find.text(q.options[q.correctIndex]);
              await tester.scrollUntilVisible(
                option,
                200,
                scrollable: find.byType(Scrollable).first,
              );
              await tester.ensureVisible(option);
              await tester.pumpAndSettle();
              await tester.tap(option);
              await tester.pumpAndSettle();
              final next = find.text(
                i + 1 < drill.questions.length
                    ? l10n.fdNextButton
                    : l10n.fdFinishButton,
              );
              await tester.scrollUntilVisible(
                next,
                200,
                scrollable: find.byType(Scrollable).first,
              );
              await tester.ensureVisible(next);
              await tester.pumpAndSettle();
              await tester.tap(next);
              await tester.pumpAndSettle();
            }
            await _scrollThrough(tester);
          }
        });

        testWidgets('how-to sheets', (tester) async {
          for (final topic in FieldCoachTopic.values) {
            await _pump(
              tester,
              Scaffold(
                body: CaraBenarSheet(topic: topic, species: 'cattle'),
              ),
              locale: locale,
              scale: scale,
            );
            await _scrollThrough(tester);
          }
        });

        testWidgets('visual guides, calculators and why expander', (
          tester,
        ) async {
          for (final sheet in <Widget>[
            const BcsGuideSheet(),
            const PalmFraksiGuideSheet(),
            const PondWaterGuideSheet(),
            for (final guide in PostHarvestGuide.values)
              PostHarvestGuideSheet(guide: guide),
            const SprayerDilutionSheet(),
            const RationSplitSheet(initialHeadCount: 9999),
          ]) {
            await _pump(
              tester,
              Scaffold(body: sheet),
              locale: locale,
              scale: scale,
            );
            // Large inputs make the longest result rows.
            final fields = find.byType(TextField);
            for (var i = 0; i < fields.evaluate().length; i++) {
              await tester.enterText(fields.at(i), '9999');
            }
            await tester.pumpAndSettle();
            await _scrollThrough(tester);
          }
          await _pump(
            tester,
            const Scaffold(
              body: SingleChildScrollView(
                child: WhyFlagExpander(code: 'PHI_HOLD_ACTIVE'),
              ),
            ),
            locale: locale,
            scale: scale,
          );
          await tester.tap(find.byType(TextButton));
          await tester.pumpAndSettle();
        });
      });
    }
  }
}
