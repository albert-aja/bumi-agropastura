import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_data.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_engine.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_progress_store.dart';
import 'package:bumi_mobile/features/field_coach/drills/drill_runner_screen.dart';
import 'package:bumi_mobile/features/field_coach/drills/field_drills_screen.dart';
import 'package:bumi_mobile/features/profile/profile_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

class _TestDrillController extends DrillProgressController {
  _TestDrillController(super.ref, Map<String, DrillProgress> initial) {
    state = initial;
  }

  @override
  Future<void> refresh() async {}

  @override
  Future<void> recordResult(DrillResult result) async {
    state = {
      ...state,
      result.drillId: mergeDrillProgress(
        previous: state[result.drillId],
        result: result,
      ),
    };
  }
}

class _TestSession extends SessionController {
  _TestSession(super.ref) {
    state = const SessionState(isAuthenticated: true);
  }
}

class _TestWork extends FieldWorkController {
  _TestWork(super.ref) {
    state = const FieldWorkState();
  }
}

Widget _wrap(Widget child, {Locale locale = const Locale('en')}) {
  return MaterialApp(
    locale: locale,
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    theme: buildAppTheme(),
    home: child,
  );
}

void main() {
  setUpAll(() {
    sqfliteFfiInit();
  });

  group('drill_engine & drill_data', () {
    testWidgets('all 10 drills (6 core + 4 post-harvest) have 3 valid questions in EN and ID', (
      tester,
    ) async {
      final digitRe = RegExp(r'[0-9]');
      for (final loc in [const Locale('en'), const Locale('id')]) {
        await tester.pumpWidget(
          _wrap(
            Builder(
              builder: (context) {
                final l10n = AppLocalizations.of(context)!;
                final drills = getFieldDrills(l10n);
                expect(drills.length, 10);
                expect(drills.map((d) => d.id).toSet().length, 10);
                final core = drills.where((d) => d.pack == DrillPack.core);
                final post = drills.where(
                  (d) => d.pack == DrillPack.postHarvest,
                );
                expect(core.length, 6);
                expect(post.length, 4);
                expect(post.map((d) => d.id), containsAll(const [
                  'cocoa_coffee_fermentation',
                  'paddy_drying',
                  'carcass_chilling',
                  'compost_turning',
                ]));
                for (final d in drills) {
                  expect(d.title, isNotEmpty);
                  expect(d.badgeLabel, isNotEmpty);
                  expect(d.questions.length, 3);
                  if (d.pack == DrillPack.postHarvest) {
                    expect(
                      d.questions.map((q) => q.correctIndex).toSet().length,
                      greaterThan(1),
                      reason: '${d.id} answers should not share one position',
                    );
                  }
                  for (final q in d.questions) {
                    expect(q.prompt, isNotEmpty);
                    expect(q.options.length, 3);
                    expect(q.correctIndex, inInclusiveRange(0, 2));
                    expect(q.why, isNotEmpty);
                    if (d.pack == DrillPack.postHarvest) {
                      expect(digitRe.hasMatch(q.prompt), isFalse);
                      expect(digitRe.hasMatch(q.why), isFalse);
                      for (final opt in q.options) {
                        expect(digitRe.hasMatch(opt), isFalse);
                      }
                    }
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

    test('evaluateDrill scores 0..3 and awards badge only on 3/3', () {
      final pass = evaluateDrill(
        drillId: 'safe_spraying',
        correctIndices: const [0, 1, 1],
        selectedAnswers: const [0, 1, 1],
      );
      expect(pass.score, 3);
      expect(pass.totalQuestions, 3);
      expect(pass.badgeEarned, isTrue);

      final fail = evaluateDrill(
        drillId: 'safe_spraying',
        correctIndices: const [0, 1, 1],
        selectedAnswers: const [0, 2, 1],
      );
      expect(fail.score, 2);
      expect(fail.badgeEarned, isFalse);
    });

    test('mergeDrillProgress preserves earned badge and bestScore on retry', () {
      final first = mergeDrillProgress(
        result: const DrillResult(
          drillId: 'smart_feeding',
          score: 3,
          totalQuestions: 3,
          badgeEarned: true,
        ),
      );
      expect(first.passed, isTrue);
      expect(first.bestScore, 3);

      final retryLower = mergeDrillProgress(
        previous: first,
        result: const DrillResult(
          drillId: 'smart_feeding',
          score: 1,
          totalQuestions: 3,
          badgeEarned: false,
        ),
      );
      expect(retryLower.passed, isTrue);
      expect(retryLower.bestScore, 3);
    });
  });

  group('DrillProgressStore', () {
    test('persists per userId, isolates User A vs User B, and wipes cleanly', () async {
      final db = await LocalDatabase.open(
        factory: databaseFactoryFfi,
        pathOverride: inMemoryDatabasePath,
      );
      addTearDown(db.close);

      await DrillProgressStore.recordAttempt(
        db,
        'userA',
        const DrillResult(
          drillId: 'safe_spraying',
          score: 3,
          totalQuestions: 3,
          badgeEarned: true,
        ),
      );
      await DrillProgressStore.recordAttempt(
        db,
        'userB',
        const DrillResult(
          drillId: 'pond_water',
          score: 2,
          totalQuestions: 3,
          badgeEarned: false,
        ),
      );

      final aProgress = await DrillProgressStore.load(db, 'userA');
      final bProgress = await DrillProgressStore.load(db, 'userB');
      expect(aProgress['safe_spraying']?.passed, isTrue);
      expect(aProgress.containsKey('pond_water'), isFalse);
      expect(bProgress['pond_water']?.bestScore, 2);
      expect(bProgress['pond_water']?.passed, isFalse);
      expect(bProgress.containsKey('safe_spraying'), isFalse);

      await DrillProgressStore.wipe(db, 'userA');
      expect(await DrillProgressStore.load(db, 'userA'), isEmpty);
      expect((await DrillProgressStore.load(db, 'userB'))['pond_water']?.bestScore, 2);
    });
  });

  group('FieldDrillsScreen & DrillRunnerScreen widgets', () {
    testWidgets('DrillRunnerScreen reveals immediate feedback and offers Try Again on <3/3', (
      tester,
    ) async {
      late FieldDrill drill;
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            drillProgressProvider.overrideWith(
              (ref) => _TestDrillController(ref, const {}),
            ),
          ],
          child: _wrap(
            Builder(
              builder: (context) {
                drill = getFieldDrills(AppLocalizations.of(context)!).first;
                return DrillRunnerScreen(drill: drill);
              },
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('1 / 3'), findsOneWidget);
      // Pick wrong option on Q1 (correct is 0 -> pick option 1)
      await tester.tap(find.text(drill.questions[0].options[1]));
      await tester.pumpAndSettle();

      expect(find.text('Good check — here is why:'), findsOneWidget);
      expect(find.text(drill.questions[0].why), findsOneWidget);
      await tester.tap(find.text('Next'));
      await tester.pumpAndSettle();

      // Pick correct on Q2 and Q3
      expect(find.text('2 / 3'), findsOneWidget);
      await tester.tap(
        find.text(drill.questions[1].options[drill.questions[1].correctIndex]),
      );
      await tester.pumpAndSettle();
      expect(find.text('Right on!'), findsOneWidget);
      await tester.tap(find.text('Next'));
      await tester.pumpAndSettle();

      await tester.tap(
        find.text(drill.questions[2].options[drill.questions[2].correctIndex]),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('See Result'));
      await tester.pumpAndSettle();

      expect(find.text('Score: 2 / 3'), findsOneWidget);
      expect(find.text('Try Again'), findsOneWidget);
    });

    testWidgets('FieldDrillsScreen renders all 6 drills and updates X / 6 badge count after 3/3', (
      tester,
    ) async {
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            drillProgressProvider.overrideWith(
              (ref) => _TestDrillController(ref, const {}),
            ),
          ],
          child: _wrap(const FieldDrillsScreen()),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('0 / 6 Badges Earned'), findsOneWidget);
      expect(find.text('Safe Spraying & PHI'), findsOneWidget);
      expect(find.text('Smart Livestock Feeding'), findsOneWidget);
      await tester.scrollUntilVisible(
        find.text('Honest Field Records (Zero vs. Missing)'),
        300,
      );
      expect(
        find.text('Honest Field Records (Zero vs. Missing)'),
        findsOneWidget,
      );
      await tester.drag(find.byType(ListView), const Offset(0, 1200));
      await tester.pumpAndSettle();

      // Start first drill
      await tester.tap(find.text('Start').first);
      await tester.pumpAndSettle();

      final l10n = AppLocalizations.of(
        tester.element(find.byType(DrillRunnerScreen)),
      )!;
      final drill = getFieldDrills(l10n).first;

      for (var i = 0; i < 3; i++) {
        final q = drill.questions[i];
        await tester.tap(find.text(q.options[q.correctIndex]));
        await tester.pumpAndSettle();
        await tester.tap(find.text(i < 2 ? 'Next' : 'See Result'));
        await tester.pumpAndSettle();
      }

      expect(find.text('Skill Badge Earned!'), findsOneWidget);
      expect(find.text('Score: 3 / 3'), findsOneWidget);

      await tester.tap(find.text('Done'));
      await tester.pumpAndSettle();

      expect(find.text('1 / 6 Badges Earned'), findsOneWidget);
    });

    testWidgets('ProfileScreen displays Field Drills tile and navigates to /field-drills', (
      tester,
    ) async {
      final router = GoRouter(
        initialLocation: '/profile',
        routes: [
          GoRoute(
            path: '/profile',
            builder: (_, _) => const Scaffold(body: ProfileScreen()),
          ),
          GoRoute(
            path: '/field-drills',
            builder: (_, _) => const FieldDrillsScreen(),
          ),
        ],
      );

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            sessionControllerProvider.overrideWith((ref) => _TestSession(ref)),
            fieldWorkProvider.overrideWith((ref) => _TestWork(ref)),
            drillProgressProvider.overrideWith(
              (ref) => _TestDrillController(ref, const {
                'safe_spraying': DrillProgress(
                  drillId: 'safe_spraying',
                  bestScore: 3,
                  totalQuestions: 3,
                  passed: true,
                ),
              }),
            ),
          ],
          child: MaterialApp.router(
            locale: const Locale('en'),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            theme: buildAppTheme(),
            routerConfig: router,
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.scrollUntilVisible(find.text('Field Drills'), 300);
      expect(find.text('Field Drills'), findsOneWidget);
      expect(find.text('1 / 6 badges'), findsOneWidget);

      await tester.tap(find.text('Field Drills'));
      await tester.pumpAndSettle();

      expect(find.byType(FieldDrillsScreen), findsOneWidget);
      expect(find.text('1 / 6 Badges Earned'), findsOneWidget);
    });

    testWidgets('core badges keep 6 / 6 on hub and profile while post-harvest shows 0 / 4', (
      tester,
    ) async {
      final coreProgress = <String, DrillProgress>{
        for (final id in const [
          'safe_spraying',
          'smart_feeding',
          'heat_withdrawal',
          'palm_ripeness',
          'pond_water',
          'honest_records',
        ])
          id: DrillProgress(
            drillId: id,
            bestScore: 3,
            totalQuestions: 3,
            passed: true,
          ),
      };

      final router = GoRouter(
        initialLocation: '/profile',
        routes: [
          GoRoute(
            path: '/profile',
            builder: (_, _) => const Scaffold(body: ProfileScreen()),
          ),
          GoRoute(
            path: '/field-drills',
            builder: (_, _) => const FieldDrillsScreen(),
          ),
        ],
      );

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            sessionControllerProvider.overrideWith((ref) => _TestSession(ref)),
            fieldWorkProvider.overrideWith((ref) => _TestWork(ref)),
            drillProgressProvider.overrideWith(
              (ref) => _TestDrillController(ref, coreProgress),
            ),
          ],
          child: MaterialApp.router(
            locale: const Locale('en'),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            theme: buildAppTheme(),
            routerConfig: router,
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.scrollUntilVisible(find.text('Field Drills'), 300);
      expect(find.text('6 / 6 badges'), findsOneWidget);

      await tester.tap(find.text('Field Drills'));
      await tester.pumpAndSettle();

      expect(find.text('6 / 6 Badges Earned'), findsOneWidget);
      await tester.scrollUntilVisible(find.text('Post-harvest'), 300);
      expect(find.text('Post-harvest'), findsOneWidget);
      expect(find.text('0 / 4 badges'), findsOneWidget);
    });
  });
}
