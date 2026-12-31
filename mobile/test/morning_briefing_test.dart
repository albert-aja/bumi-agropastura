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

  test('synced briefing formats real DTO shapes in EN and ID without raw UUIDs or enums', () {
    final input = briefingInput(
      farm: farm(
        role: 'supervisor',
        modules: const {'field_ops': true, 'crop_plantation': true, 'livestock': true, 'aquaculture': true},
      ),
      session: session().copyWith(dataAsOf: DateTime(2026, 12, 29, 6)),
      work: const FieldWorkState(
        zones: [
          {'id': 'z1', 'code': 'A1'},
        ],
        pendingPlans: [
          {'id': 'p1', 'zoneId': 'z1', 'planDate': '2026-12-29', 'plannedDepthMm': 12.5, 'status': 'suggested'},
          {'id': 'p2', 'zoneId': 'z1', 'planDate': '2026-12-30', 'plannedDepthMm': null, 'status': 'pending_approval'},
        ],
        feedShortfalls: [
          {'name': 'Cattle A', 'code': 'H1', 'requestedKg': 50, 'issuedKg': 20.5},
          {'name': 'COH-01', 'code': 'COH-01', 'requestedKg': 10, 'issuedKg': null},
        ],
        handovers: [
          {
            'shiftLabel': 'morning',
            'domain': 'all',
            'recordedByName': 'Budi',
            'createdAt': '2026-12-29T06:00:00Z',
            'note': 'Pump 2 checked',
          },
        ],
      ),
      now: DateTime(2026, 12, 29, 7),
    );
    final outEn = formatMorningBriefing(en, input);
    expect(outEn, contains('- A1: 29 Dec 2026, 12.5 mm, Suggested'));
    expect(outEn, contains('- A1: 30 Dec 2026, —, Pending approval'));
    expect(outEn, isNot(contains('z1')));
    expect(outEn, isNot(contains('pending_approval')));
    expect(outEn, isNot(contains('suggested')));
    expect(outEn, contains('- Cattle A (H1): requested 50 kg, issued 20.5 kg'));
    expect(outEn, contains('- COH-01: requested 10 kg, issued —'));
    expect(outEn, contains('- Morning, All areas, Budi, 29 Dec 2026'));
    expect(outEn, contains('- Pump 2 checked'));

    final outId = formatMorningBriefing(id, input);
    expect(outId, contains('12,5 mm, Disarankan'));
    expect(outId, contains('—, Menunggu persetujuan'));
    expect(outId, contains('Cattle A (H1): diminta 50 kg, dikeluarkan 20,5 kg'));
    expect(outId, contains('Pagi, Semua bidang, Budi'));
  });

  test('briefing enforces supervisor and full-scope gating for feed shortfalls and no field_ops gate on handovers', () {
    const cachedWork = FieldWorkState(
      feedShortfalls: [
        {'name': 'Cattle A', 'code': 'H1', 'requestedKg': 50, 'issuedKg': 20},
      ],
      handovers: [
        {
          'shiftLabel': 'afternoon',
          'domain': 'livestock',
          'recordedByName': null,
          'createdAt': '2026-12-29T15:00:00Z',
          'note': 'Checked trough',
        },
      ],
    );

    final opInput = briefingInput(
      farm: farm(
        role: 'field_operator',
        scopes: const ['livestock'],
        modules: const {'livestock': true},
      ),
      session: session().copyWith(dataAsOf: DateTime(2026, 12, 29, 6)),
      work: cachedWork,
      now: DateTime(2026, 12, 29, 7),
    );
    expect(opInput.feedShortfalls, isNull);
    expect(opInput.handovers, isNotNull);
    final opOut = formatMorningBriefing(id, opInput);
    expect(opOut, contains('*${id.briefingFeedHeading}*\n- ${id.briefingUnavailable}'));
    expect(opOut, contains('Sore, Peternakan, Tanpa nama'));
    expect(opOut, contains('Checked trough'));

    final partialScopeInput = briefingInput(
      farm: farm(
        role: 'supervisor',
        scopes: const ['livestock'],
        modules: const {'livestock': true, 'aquaculture': true},
      ),
      session: session().copyWith(dataAsOf: DateTime(2026, 12, 29, 6)),
      work: cachedWork,
      now: DateTime(2026, 12, 29, 7),
    );
    expect(partialScopeInput.feedShortfalls, isNull);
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
