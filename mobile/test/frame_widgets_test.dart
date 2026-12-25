import 'package:bumi_mobile/core/widgets/floating_nav_bar.dart';
import 'package:bumi_mobile/core/widgets/sync_status_pill.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

import 'support/ui_harness.dart';

const _items = <NavItem>[
  (
    icon: Icons.today_outlined,
    selectedIcon: Icons.today,
    label: 'My Work',
    badge: 0,
  ),
  (
    icon: Icons.checklist_outlined,
    selectedIcon: Icons.checklist,
    label: 'Tasks',
    badge: 0,
  ),
  (
    icon: Icons.agriculture_outlined,
    selectedIcon: Icons.agriculture,
    label: 'Field Ops',
    badge: 0,
  ),
  (
    icon: Icons.notifications_outlined,
    selectedIcon: Icons.notifications,
    label: 'Alerts',
    badge: 999,
  ),
];

Widget _bar(ValueChanged<int> onSelected) => Align(
  alignment: Alignment.bottomCenter,
  child: FloatingNavBar(index: 0, onSelected: onSelected, items: _items),
);

void main() {
  testWidgets('only the selected tab shows its label', (tester) async {
    await tester.pumpWidget(wrapUi(_bar((_) {})));
    expect(find.text('My Work'), findsOneWidget);
    expect(find.text('Tasks'), findsNothing);
  });

  testWidgets(
    'unselected tab keeps its name for screen readers and is tappable',
    (tester) async {
      final semantics = tester.ensureSemantics();
      var tapped = -1;
      await tester.pumpWidget(wrapUi(_bar((i) => tapped = i)));
      final tasks = find.bySemanticsLabel('Tasks');
      expect(tasks, findsOneWidget);
      expect(tester.getSize(tasks).height, greaterThanOrEqualTo(48));
      expect(tester.getSize(tasks).width, greaterThanOrEqualTo(48));
      await tester.tap(tasks);
      expect(tapped, 1);
      semantics.dispose();
    },
  );

  testWidgets('badge shows the alert count', (tester) async {
    await tester.pumpWidget(wrapUi(_bar((_) {})));
    expect(
      find.text('99+'),
      findsOneWidget,
    ); // capped so it cannot cover the label
  });

  testWidgets('bar has no overflow with a long label at 1.6', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapUi(
        Align(
          child: FloatingNavBar(
            index: 0,
            onSelected: (_) {},
            items: const [
              (
                icon: Icons.today_outlined,
                selectedIcon: Icons.today,
                label: 'Pekerjaan Saya Hari Ini',
                badge: 0,
              ),
              (
                icon: Icons.checklist_outlined,
                selectedIcon: Icons.checklist,
                label: 'Tugas',
                badge: 0,
              ),
              (
                icon: Icons.agriculture_outlined,
                selectedIcon: Icons.agriculture,
                label: 'Operasi',
                badge: 0,
              ),
              (
                icon: Icons.notifications_outlined,
                selectedIcon: Icons.notifications,
                label: 'Peringatan',
                badge: 999,
              ),
            ],
          ),
        ),
        textScale: 1.6,
      ),
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('pill shows 999 queued without overflow', (tester) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapUi(
        const Center(
          child: SyncStatusPill(
            isOnline: true,
            queuedCount: 999,
            conflictCount: 0,
          ),
        ),
        textScale: 1.6,
      ),
    );
    expect(find.text('999 queued'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
