import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/data_as_of.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';
import 'field_reports.dart';
import 'report_data.dart';

/// Reports already filled in: waiting ones first, then the latest sent ones.
class ReportListScreen extends ConsumerStatefulWidget {
  const ReportListScreen({super.key});

  @override
  ConsumerState<ReportListScreen> createState() => _ReportListScreenState();
}

/// Who and when, under a report's title.
String reportByline(AppLocalizations l10n, FieldReport report, String? userId) => [
  DateFormat('d MMM y HH:mm', l10n.localeName).format(report.observedAt.toLocal()),
  report.reportedBy == userId ? l10n.reportByYou : l10n.reportByOther,
].join(' · ');

class _ReportListScreenState extends ConsumerState<ReportListScreen> with ReportData {
  @override
  Widget build(BuildContext context) {
    watchReportSources();
    final l10n = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(l10n.reportsTitle)),
      body: RefreshIndicator(
        onRefresh: loadReports,
        child: ListView(
          padding: const EdgeInsets.all(AppSpace.screen),
          physics: const AlwaysScrollableScrollPhysics(),
          children: _content(l10n),
        ),
      ),
    );
  }

  List<Widget> _content(AppLocalizations l10n) {
    final userId = ref.watch(sessionControllerProvider).userId;
    final all = allReports();
    final failed = error;
    final expired = failed is DioException && failed.response?.statusCode == 401;
    return [
      if (failed != null) ...[
        ErrorBanner(message: expired ? l10n.sensorSignInAgain : l10n.reportsLoadFailed),
        TextButton(onPressed: loadReports, child: Text(l10n.sensorRetry)),
      ],
      DataAsOf(reports?.loadedAt),
      if (reports == null && failed == null)
        const Center(child: CircularProgressIndicator())
      else if (reports?.offline == true && reports?.loadedAt == null)
        ErrorBanner(message: l10n.reportsNothingSaved)
      else if (all.isEmpty && failed == null)
        Padding(padding: const EdgeInsets.symmetric(vertical: 24), child: Text(l10n.reportsEmpty)),
      for (final report in all)
        Padding(
          padding: const EdgeInsets.only(bottom: AppSpace.gap),
          child: BumiCard(
            onTap: () => context.push('/reports/${report.id}'),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  formOf(report)?.name(l10n.localeName) ?? l10n.reportUnknownForm,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 2),
                Text(
                  reportByline(l10n, report, userId),
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                if (report.waiting) ...[
                  const SizedBox(height: 8),
                  BumiStatusBadge(label: l10n.reportWaiting, tone: Tone.warning),
                ],
              ],
            ),
          ),
        ),
    ];
  }
}
