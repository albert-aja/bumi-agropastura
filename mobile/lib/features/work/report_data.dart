import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/network/api_client.dart';
import '../../core/sync/saved_list.dart';
import '../farm_context/farm_context_provider.dart';
import 'field_reports.dart';
import 'field_work_controller.dart';
import 'work_models.dart';

/// Forms and sent reports of one farm. Both sit behind the same permission, so a refusal on
/// either drops both saved copies.
Future<(SavedList, SavedList)> fetchReportData(
  SavedListSource source,
  String farmId, {
  required Future<List<Map<String, Object?>>> Function() forms,
  required Future<List<Map<String, Object?>>> Function() reports,
}) async {
  try {
    return (
      await source.load(farmId, reportTemplateKind, forms),
      await source.load(farmId, reportKind, reports),
    );
  } on DioException catch (e) {
    if (e.response?.statusCode == 403) {
      await source.forget(farmId, reportTemplateKind);
      await source.forget(farmId, reportKind);
    }
    rethrow;
  }
}

/// What the report screens show for the active farm: saved data at once, then the server's.
mixin ReportData<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  SavedList? reports;
  List<Map<String, Object?>> _forms = const [];
  Object? error;

  /// Only the newest request may change the screen; a slow one for another farm finishes unheard.
  int _request = 0;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => loadReports());
  }

  /// Call from build: reloads for another farm, and after queued reports were sent.
  void watchReportSources() {
    ref.listen(sessionControllerProvider.select((s) => s.activeFarm?.id), (_, _) {
      setState(() {
        reports = null;
        _forms = const [];
        error = null;
      });
      loadReports();
    });
    ref.listen(fieldWorkProvider.select((s) => s.records.length), (_, _) => loadReports());
    ref.listen(fieldWorkProvider.select((s) => s.attachments.length), (_, _) => loadReports());
  }

  Future<void> loadReports() async {
    final farmId = ref.read(sessionControllerProvider).activeFarm?.id;
    if (farmId == null) return;
    final request = ++_request;
    bool overtaken() => !mounted || request != _request;
    final source = ref.read(savedListProvider);
    ApiClient api() => ref.read(sessionControllerProvider.notifier).apiClient;
    try {
      if (reports == null) {
        final kept = await source.saved(farmId, reportKind);
        final forms = await source.saved(farmId, reportTemplateKind);
        if (overtaken()) return;
        if (kept != null) {
          setState(() {
            reports = kept;
            _forms = forms?.items ?? const [];
          });
        }
      }
      final (forms, list) = await fetchReportData(
        source,
        farmId,
        forms: () => api().allReportTemplates(farmId),
        reports: () => api().fieldReports(farmId),
      );
      if (overtaken()) return;
      setState(() {
        reports = list;
        _forms = forms.items;
        error = null;
      });
    } catch (e) {
      if (!overtaken()) {
        setState(() {
          // refused access takes what is on screen with it
          if (e is DioException && e.response?.statusCode == 403) reports = null;
          error = e;
        });
      }
    }
  }

  /// Sent and waiting reports of the active farm.
  List<FieldReport> allReports() {
    final farmId = ref.watch(sessionControllerProvider).activeFarm?.id;
    final records = ref.watch(fieldWorkProvider.select((s) => s.records));
    return mergeReports(
      [for (final r in reports?.items ?? const []) FieldReport.fromJson(r)],
      [for (final r in records) if (r.farmId == farmId) r],
    );
  }

  /// The form this report was filled in with, in the version it used.
  ReportTemplate? formOf(FieldReport report) {
    for (final f in _forms) {
      if (f['id'] == report.templateId) return ReportTemplate.fromJson(f);
    }
    return ref
        .watch(fieldWorkProvider.select((s) => s.templates))
        .where((t) => t.id == report.templateId)
        .firstOrNull;
  }
}
