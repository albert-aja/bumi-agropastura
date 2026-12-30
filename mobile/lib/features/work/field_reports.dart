import '../../core/db/local_database.dart';
import '../../core/format.dart';
import '../../l10n/app_localizations.dart';
import 'work_models.dart';

/// Saved-list kinds. All form versions are kept, so an old report shows its own labels.
const reportKind = 'field_report';
const reportTemplateKind = 'report_template_all';

class FieldReport {
  const FieldReport({
    required this.id,
    required this.templateId,
    required this.answers,
    required this.observedAt,
    this.zoneId,
    this.workOrderId,
    this.reportedBy,
    this.latitude,
    this.longitude,
    this.accuracyM,
    this.photos = const [],
    this.waiting = false,
  });

  final String id;
  final String templateId;
  final String? zoneId;
  final String? workOrderId;
  final String? reportedBy;
  final Map<String, Object?> answers;
  final DateTime observedAt;
  final double? latitude;
  final double? longitude;
  final double? accuracyM;
  final List<AttachmentRef> photos;

  /// Still on this phone only.
  final bool waiting;

  factory FieldReport.fromJson(
    Map<String, dynamic> j, {
    String? reportedBy,
    bool waiting = false,
  }) => FieldReport(
    id: j['id'] as String,
    templateId: j['templateId'] as String,
    zoneId: j['zoneId'] as String?,
    workOrderId: j['workOrderId'] as String?,
    reportedBy: reportedBy ?? j['reportedBy'] as String?,
    answers: Map<String, Object?>.from(j['answers'] as Map? ?? const {}),
    observedAt: DateTime.parse(j['observedAt'] as String),
    latitude: (j['latitude'] as num?)?.toDouble(),
    longitude: (j['longitude'] as num?)?.toDouble(),
    accuracyM: (j['accuracyM'] as num?)?.toDouble(),
    photos: AttachmentRef.list(j['attachments']),
    waiting: waiting,
  );
}

/// Waiting reports first, then sent ones, each newest first. A report the server refused is not
/// shown here: it is listed under conflicts.
List<FieldReport> mergeReports(List<FieldReport> sent, List<SyncRecord> records) {
  final sentIds = {for (final r in sent) r.id};
  final waiting = [
    for (final r in records)
      if (r.recordType == 'field_report' &&
          r.syncStatus != 'conflict' &&
          !sentIds.contains(r.localId))
        FieldReport.fromJson(
          Map<String, dynamic>.from(r.payload['body']! as Map),
          reportedBy: r.userId,
          waiting: true,
        ),
  ];
  int newestFirst(FieldReport a, FieldReport b) => b.observedAt.compareTo(a.observedAt);
  return [...waiting..sort(newestFirst), ...[...sent]..sort(newestFirst)];
}

/// A missing answer says so; it is never shown as 0 or "No".
String answerText(AppLocalizations l10n, TemplateField field, Object? answer) {
  if (answer == null || (answer is String && answer.trim().isEmpty)) return l10n.reportUnanswered;
  if (answer is bool) return answer ? l10n.reportYes : l10n.reportNo;
  if (answer is num) return formatNumber(l10n.localeName, answer, digits: 6);
  return '$answer';
}
