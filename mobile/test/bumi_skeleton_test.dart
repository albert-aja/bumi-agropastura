import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/widgets/ui/bumi_skeleton.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  testWidgets('BumiCardSkeletonList renders requested skeleton cards with label', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: buildAppTheme(),
        home: const Scaffold(
          body: BumiCardSkeletonList(count: 3, label: 'Loading...'),
        ),
      ),
    );

    expect(find.byType(BumiCardSkeleton), findsNWidgets(3));
    expect(find.bySemanticsLabel('Loading...'), findsOneWidget);
  });
}
