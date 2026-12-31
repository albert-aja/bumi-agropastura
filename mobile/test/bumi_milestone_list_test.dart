import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/widgets/ui/bumi_milestone_list.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

Widget _wrap(Widget child, Locale locale) {
  return MaterialApp(
    locale: locale,
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    theme: ThemeData(extensions: const [AppColors.light]),
    home: Scaffold(body: child),
  );
}

void main() {
  final sample = [
    {
      'domain': 'poultry',
      'milestoneCode': 'poultry_point_of_lay',
      'status': 'upcoming',
      'estimatedDate': '2027-01-26',
      'daysRemaining': 26,
      'missingReason': null,
      'isPlaceholder': true,
      'detailLabel': 'Layer Poultry',
      'basisSummary': '126d from placement',
    },
    {
      'domain': 'aquaculture',
      'milestoneCode': 'pond_target_size',
      'status': 'missing_data',
      'estimatedDate': null,
      'daysRemaining': null,
      'missingReason': 'no_recent_sample',
      'isPlaceholder': false,
      'detailLabel': 'AQ-01 · CATFISH',
      'basisSummary': null,
    },
  ];

  testWidgets('renders milestone estimates and em-dash fallback in EN', (tester) async {
    await tester.pumpWidget(
      _wrap(
        BumiMilestoneList(
          milestones: sample,
          title: 'Harvest & Milestone Estimates',
        ),
        const Locale('en'),
      ),
    );
    expect(find.text('Harvest & Milestone Estimates'), findsOneWidget);
    expect(find.text('Point of lay'), findsOneWidget);
    expect(find.text('Placeholder trait'), findsOneWidget);
    expect(find.text('In 26d'), findsOneWidget);
    expect(find.text('—'), findsOneWidget);
    expect(find.text('Needs a recent weight sample'), findsOneWidget);
  });

  testWidgets('renders Indonesian labels cleanly', (tester) async {
    await tester.pumpWidget(
      _wrap(
        BumiMilestoneList(milestones: sample),
        const Locale('id'),
      ),
    );
    expect(find.text('Awal bertelur'), findsOneWidget);
    expect(find.text('Parameter sementara'), findsOneWidget);
    expect(find.text('Dalam 26h'), findsOneWidget);
    expect(find.text('Perlu sampel berat terbaru'), findsOneWidget);
  });
}
