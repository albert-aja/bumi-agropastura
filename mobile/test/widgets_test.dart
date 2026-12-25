import 'package:bumi_mobile/core/widgets/buttons.dart';
import 'package:bumi_mobile/core/widgets/headings.dart';
import 'package:bumi_mobile/core/widgets/kpi_card.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

import 'support/ui_harness.dart';

const _kpis = <Kpi>[
  (label: 'Queued', value: 999, tone: Tone.neutral, icon: Icons.circle),
  (label: 'Conflicts', value: 999, tone: Tone.critical, icon: Icons.circle),
  (label: 'Open Alerts', value: 999, tone: Tone.warning, icon: Icons.circle),
  (label: 'Zones', value: 999, tone: Tone.neutral, icon: Icons.circle),
];

void main() {
  testWidgets('StatusChip shows its word, not colour alone', (tester) async {
    await tester.pumpWidget(
      wrapUi(const StatusChip(label: 'CRITICAL', tone: Tone.critical)),
    );
    expect(find.text('CRITICAL'), findsOneWidget);
  });

  testWidgets('KpiCard is one row at scale 1 and two rows at 1.6', (
    tester,
  ) async {
    phoneScreen(tester);
    await tester.pumpWidget(wrapUi(const KpiCard(items: _kpis)));
    expect(
      tester.getTopLeft(find.text('Queued')).dy,
      tester.getTopLeft(find.text('Open Alerts')).dy,
    );

    await tester.pumpWidget(
      wrapUi(const KpiCard(items: _kpis), textScale: 1.6),
    );
    await tester.pumpAndSettle();
    expect(
      tester.getTopLeft(find.text('Open Alerts')).dy,
      greaterThan(tester.getTopLeft(find.text('Queued')).dy),
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('PrimaryButton is a FilledButton at least 52 high', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapUi(PrimaryButton(label: 'Save', onPressed: () {}, icon: Icons.check)),
    );
    expect(
      tester.getSize(find.byWidgetPredicate((w) => w is FilledButton)).height,
      greaterThanOrEqualTo(52),
    );
  });

  testWidgets('SectionHeader hides the action when onAction is null', (
    tester,
  ) async {
    await tester.pumpWidget(
      wrapUi(const SectionHeader('My work', actionLabel: 'See all')),
    );
    expect(find.text('See all'), findsNothing);
  });
}
