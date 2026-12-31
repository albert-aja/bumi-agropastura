import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:bumi_mobile/features/home/morning_briefing_formatter.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/date_symbol_data_local.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

AlertItem _alert(String severity, String message) => AlertItem(
  id: message,
  zoneId: 'z1',
  code: 'CRITICAL_DEFICIT',
  severity: severity,
  status: 'OPEN',
  message: message,
);

void main() {
  setUpAll(initializeDateFormatting);
  final en = lookupAppLocalizations(const Locale('en'));
  final id = lookupAppLocalizations(const Locale('id'));

  final full = BriefingInput(
    farmName: 'Kebun Utara',
    date: '2026-12-29',
    zones: const [
      {'id': 'z1', 'code': 'A1', 'cropCode': 'corn'},
      {'id': 'z2', 'code': 'B2'},
    ],
    waterZones: const [
      {'id': 'z1', 'code': 'A1', 'cropCode': 'corn'},
      {'id': 'z2', 'code': 'B2'},
    ],
    advice: const [
      {'id': 'z1', 'recommendedMm': 12.5, 'moistureMm': null},
    ],
    alerts: [_alert('INFO', 'info'), _alert('CRITICAL', 'crit'), _alert('WARNING', 'warn')],
    overdue: [
      WorkOrder(id: 'w', title: 'Fix pump', status: 'assigned', priority: 'high', dueDate: DateTime(2026, 12, 27), zoneId: 'z1'),
    ],
    missingReadingZones: const [
      {'id': 'z2', 'code': 'B2'},
    ],
    missingFeedingHerds: const [],
  );

  test('English: severity order, labels, and — for missing moisture', () {
    final out = formatMorningBriefing(en, full);
    expect(out, contains('*Morning Briefing* — Kebun Utara'));
    expect(out, contains('29 Dec 2026'));
    final critical = out.indexOf('*Critical*');
    expect(critical, greaterThan(-1));
    expect(out.indexOf('*Warning*'), greaterThan(critical));
    expect(out.indexOf('*Info*'), greaterThan(out.indexOf('*Warning*')));
    expect(out, contains('- A1 (Corn): recommended 12.5 mm, moisture —'));
    expect(out, contains('- Fix pump (A1): due 27 Dec 2026, priority High'));
    expect(out, contains('Zones missing soil-water reading (2): A1, B2'));
    expect(out, contains('No reading yet today (1): B2'));
    expect(out, isNot(contains('CRITICAL')));
  });

  test('Indonesian wording and decimals', () {
    final out = formatMorningBriefing(id, full);
    expect(out, contains('*Ringkasan Pagi*'));
    expect(out, contains('12,5 mm'));
    expect(out, contains('prioritas Tinggi'));
  });

  test('nothing cached prints — and Unavailable, never 0 or all clear', () {
    for (final l10n in [en, id]) {
      final out = formatMorningBriefing(l10n, const BriefingInput(farmName: 'F', date: '2026-12-29'));
      expect(out, contains('- ${l10n.briefingZones('—')}'));
      expect(out, contains('- ${l10n.briefingOpenAlerts('—')}'));
      expect(out, contains('- ${l10n.briefingWater('—')}'));
      expect(out, contains('*${l10n.briefingHandoverHeading}*\n- ${l10n.briefingUnavailable}'));
      expect(out, contains('*${l10n.briefingOverdueHeading}*\n- ${l10n.briefingUnavailable}'));
      expect(out, isNot(contains(l10n.briefingAllClear)));
    }
  });

  test('a phone that never synced reports nothing as known', () {
    final input = briefingInput(
      farm: farm(modules: const {'field_ops': true, 'crop_plantation': true, 'livestock': true}),
      session: session(),
      work: const FieldWorkState(),
      now: DateTime(2026, 12, 29),
    );
    expect(input.zones, isNull);
    expect(input.alerts, isNull);
    expect(input.overdue, isNull);
    expect(input.missingReadingZones, isNull);
    expect(input.pendingPlans, isNull);
    expect(input.feedShortfalls, isNull);
    expect(input.handovers, isNull);
  });

  test('synced briefing populates cached plans, feed shortfalls, and handovers', () {
    final input = briefingInput(
      farm: farm(modules: const {'field_ops': true, 'crop_plantation': true, 'livestock': true}),
      session: session().copyWith(dataAsOf: DateTime(2026, 12, 29, 6)),
      work: const FieldWorkState(
        pendingPlans: [
          {'zoneCode': 'Z1', 'planDate': '2026-12-29', 'plannedDepthMm': 12},
        ],
        feedShortfalls: [
          {'label': 'H1 · Silage', 'stockStatus': 'short'},
        ],
        handovers: [
          {'shiftLabel': 'Morning', 'note': 'Pump 2 checked'},
        ],
      ),
      now: DateTime(2026, 12, 29, 7),
    );
    expect(input.pendingPlans, ['Z1 · 2026-12-29 (12 mm)']);
    expect(input.feedShortfalls, ['H1 · Silage (short)']);
    expect(input.handovers, ['Morning: Pump 2 checked']);
  });

  testWidgets('HomeScreen copies the briefing and confirms', (tester) async {
    phoneScreen(tester);
    String? copied;
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'Clipboard.setData') copied = (call.arguments as Map)['text'] as String;
      return null;
    });
    await tester.pumpWidget(
      wrapRoutes([
        GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: HomeScreen())),
      ], state: session()),
    );
    await tester.pumpAndSettle();
    final button = find.text('Copy Briefing');
    await tester.scrollUntilVisible(button, 200, scrollable: find.byType(Scrollable).first);
    await tester.ensureVisible(button);
    await tester.pumpAndSettle();
    expect(
      tester.getSize(find.ancestor(of: button, matching: find.bySubtype<OutlinedButton>())).height,
      greaterThanOrEqualTo(48),
    );
    await tester.tap(button);
    await tester.pumpAndSettle();
    expect(copied, contains('*Morning Briefing* — Kebun Utara'));
    expect(find.text('Briefing copied.'), findsOneWidget);
  });
}
