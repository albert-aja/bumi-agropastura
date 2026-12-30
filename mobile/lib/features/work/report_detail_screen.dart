import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/data_as_of.dart';
import '../../core/widgets/photo_viewer.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';
import 'field_reports.dart';
import 'field_work_controller.dart';
import 'report_data.dart';
import 'report_list_screen.dart';
import 'work_models.dart';

class ReportDetailScreen extends ConsumerStatefulWidget {
  const ReportDetailScreen({super.key, required this.reportId});

  final String reportId;

  @override
  ConsumerState<ReportDetailScreen> createState() => _ReportDetailScreenState();
}

class _ReportDetailScreenState extends ConsumerState<ReportDetailScreen> with ReportData {
  @override
  Widget build(BuildContext context) {
    watchReportSources();
    final l10n = AppLocalizations.of(context)!;
    final report = allReports().where((r) => r.id == widget.reportId).firstOrNull;
    return Scaffold(
      appBar: AppBar(title: Text(l10n.reportsTitle)),
      body: report == null
          ? reports == null && error == null
                ? const Center(child: CircularProgressIndicator())
                : EmptyState(icon: Icons.search_off, message: l10n.reportsNothingSaved)
          : ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: _content(l10n, report),
            ),
    );
  }

  List<Widget> _content(AppLocalizations l10n, FieldReport report) {
    final session = ref.watch(sessionControllerProvider);
    final work = ref.watch(fieldWorkProvider);
    final farmId = session.activeFarm!.id;
    final form = formOf(report);
    final lang = l10n.localeName;
    // without the form, the stored keys are the only labels there are
    final fields =
        form?.fields ??
        [
          for (final key in report.answers.keys)
            TemplateField(key: key, type: 'text', required: false, labelEn: key, labelId: key),
        ];
    final photos = <PhotoSource>[
      // still on this phone, also when the report itself has already been sent
      for (final a in work.attachments)
        if (a.subjectId == report.id) LocalPhoto(a.filePath),
      for (final p in report.photos) RemotePhoto(farmId, p.id),
    ];
    final zone = work.zones.where((z) => z['id'] == report.zoneId).firstOrNull;
    return [
      Text(
        form?.name(lang) ?? l10n.reportUnknownForm,
        style: Theme.of(context).textTheme.titleLarge,
      ),
      const SizedBox(height: 4),
      Text(reportByline(l10n, report, session.userId), style: Theme.of(context).textTheme.bodySmall),
      if (report.waiting) ...[
        const SizedBox(height: 8),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: BumiStatusBadge(label: l10n.reportWaiting, tone: Tone.warning),
        ),
      ] else
        DataAsOf(reports?.loadedAt),
      const SizedBox(height: AppSpace.gap),
      BumiCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final field in fields) ...[
              Text(field.label(lang), style: Theme.of(context).textTheme.bodySmall),
              Text(
                answerText(l10n, field, report.answers[field.key]),
                style: Theme.of(context).textTheme.titleSmall,
              ),
              const SizedBox(height: 10),
            ],
            if (zone != null) Text('${zone['name'] ?? zone['code']}'),
            if (report.latitude != null && report.longitude != null)
              Text(
                report.accuracyM == null
                    ? '${report.latitude!.toStringAsFixed(5)}, ${report.longitude!.toStringAsFixed(5)}'
                    : l10n.reportGpsCoords(
                        report.latitude!.toStringAsFixed(5),
                        report.longitude!.toStringAsFixed(5),
                        report.accuracyM!.round(),
                      ),
                style: Theme.of(context).textTheme.bodySmall,
              ),
          ],
        ),
      ),
      if (photos.isNotEmpty) ...[
        const SizedBox(height: AppSpace.gap),
        Text(l10n.photoSent, style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 8),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            for (var i = 0; i < photos.length; i++) PhotoThumb(photos: photos, index: i),
          ],
        ),
      ],
    ];
  }
}
