import '../../core/db/local_database.dart';

class ChecklistItem {
  const ChecklistItem({
    required this.id,
    required this.label,
    required this.required,
    required this.done,
    this.watchOut,
  });

  final String id;
  final String label;
  final bool required;
  final bool done;

  /// Common mistake to avoid on this step, if the order has one.
  final String? watchOut;

  ChecklistItem copyWith({bool? done}) => ChecklistItem(
    id: id,
    label: label,
    required: required,
    done: done ?? this.done,
    watchOut: watchOut,
  );

  Map<String, Object?> toJson() => {
    'id': id,
    'label': label,
    'required': required,
    'done': done,
    'watchOut': watchOut,
  };

  factory ChecklistItem.fromJson(Map<String, dynamic> j) => ChecklistItem(
    id: j['id'] as String,
    label: j['label'] as String,
    required: j['required'] == true,
    done: j['done'] == true,
    watchOut: j['watchOut'] as String?,
  );
}

/// A photo the server holds; its bytes are fetched on demand.
class AttachmentRef {
  const AttachmentRef({required this.id, required this.fileName});

  final String id;
  final String fileName;

  factory AttachmentRef.fromJson(Map<String, dynamic> j) =>
      AttachmentRef(id: j['id'] as String, fileName: j['fileName'] as String? ?? '');

  Map<String, Object?> toJson() => {'id': id, 'fileName': fileName};

  static List<AttachmentRef> list(Object? json) => [
    for (final a in json as List<dynamic>? ?? const [])
      AttachmentRef.fromJson(Map<String, dynamic>.from(a as Map)),
  ];
}

class WorkOrder {
  const WorkOrder({
    required this.id,
    required this.title,
    required this.status,
    this.description,
    this.priority = 'normal',
    this.assignedTo,
    this.dueDate,
    this.startedAt,
    this.completedAt,
    this.zoneId,
    this.checklist = const [],
    this.photos = const [],
  });

  final String id;
  final String title;
  final String status; // assigned | in_progress | completed | cancelled
  final String? description;
  final String priority;
  final String? assignedTo;
  final DateTime? dueDate;
  final DateTime? startedAt;
  final DateTime? completedAt;
  final String? zoneId;
  final List<ChecklistItem> checklist;
  final List<AttachmentRef> photos;

  bool get isOpen => status == 'assigned' || status == 'in_progress';

  bool isMine(String? userId) => assignedTo == null || assignedTo == userId;

  bool isOverdue(DateTime now) =>
      isOpen &&
      dueDate != null &&
      dueDate!.isBefore(DateTime(now.year, now.month, now.day));

  bool get requiredDone => checklist.every((c) => !c.required || c.done);

  WorkOrder copyWith({
    String? status,
    DateTime? startedAt,
    DateTime? completedAt,
    List<ChecklistItem>? checklist,
  }) => WorkOrder(
    id: id,
    title: title,
    status: status ?? this.status,
    description: description,
    priority: priority,
    assignedTo: assignedTo,
    dueDate: dueDate,
    startedAt: startedAt ?? this.startedAt,
    completedAt: completedAt ?? this.completedAt,
    zoneId: zoneId,
    checklist: checklist ?? this.checklist,
    photos: photos,
  );

  Map<String, Object?> toJson() => {
    'id': id,
    'title': title,
    'status': status,
    'description': description,
    'priority': priority,
    'assignedTo': assignedTo,
    'dueDate': dueDate?.toIso8601String(),
    'startedAt': startedAt?.toIso8601String(),
    'completedAt': completedAt?.toIso8601String(),
    'zoneId': zoneId,
    'checklist': [for (final c in checklist) c.toJson()],
    'attachments': [for (final a in photos) a.toJson()],
  };

  factory WorkOrder.fromJson(Map<String, dynamic> j) => WorkOrder(
    id: j['id'] as String,
    title: j['title'] as String,
    status: j['status'] as String,
    description: j['description'] as String?,
    priority: j['priority'] as String? ?? 'normal',
    assignedTo: j['assignedTo'] as String?,
    dueDate: DateTime.tryParse(j['dueDate'] as String? ?? ''),
    startedAt: DateTime.tryParse(j['startedAt'] as String? ?? ''),
    completedAt: DateTime.tryParse(j['completedAt'] as String? ?? ''),
    zoneId: j['zoneId'] as String?,
    checklist: [
      for (final c in j['checklist'] as List<dynamic>? ?? const [])
        ChecklistItem.fromJson(Map<String, dynamic>.from(c as Map)),
    ],
    photos: AttachmentRef.list(j['attachments']),
  );
}

/// Shows queued-but-unsent actions on top of the server copy. Refused actions are not shown.
List<WorkOrder> applyPending(List<WorkOrder> orders, List<SyncRecord> records) {
  final byId = {for (final o in orders) o.id: o};
  for (final r in records) {
    final order = byId[r.payload['group']];
    if (order == null || r.syncStatus == 'conflict') continue;
    final body = Map<String, dynamic>.from(
      r.payload['body'] as Map? ?? const {},
    );
    final at = DateTime.tryParse(body['at'] as String? ?? '');
    byId[order.id] = switch (r.recordType) {
      'work_order_start' => order.copyWith(
        status: 'in_progress',
        startedAt: at,
      ),
      'work_order_complete' => order.copyWith(
        status: 'completed',
        completedAt: at,
      ),
      'work_order_checklist' => order.copyWith(
        checklist: [
          for (final c in order.checklist)
            c.id == r.payload['itemId']
                ? c.copyWith(done: body['done'] == true)
                : c,
        ],
      ),
      _ => order,
    };
  }
  return [for (final o in orders) byId[o.id]!];
}

/// Open orders for this user: overdue first, then high priority, then due date.
List<WorkOrder> myWork(List<WorkOrder> orders, String? userId, DateTime now) {
  int rank(WorkOrder o) =>
      o.isOverdue(now) ? 0 : (o.priority == 'high' ? 1 : 2);
  final mine = orders.where((o) => o.isOpen && o.isMine(userId)).toList();
  mine.sort((a, b) {
    final byRank = rank(a).compareTo(rank(b));
    if (byRank != 0) return byRank;
    return (a.dueDate ?? DateTime(9999)).compareTo(b.dueDate ?? DateTime(9999));
  });
  return mine;
}

/// Cached equipment whose configured service interval has elapsed.
List<Map<String, Object?>> dueEquipmentServices(
  List<Map<String, Object?>> equipment,
  DateTime now,
) {
  return [
    for (final unit in equipment)
      if (_equipmentServiceDue(unit, now)) unit,
  ];
}

bool _equipmentServiceDue(Map<String, Object?> unit, DateTime now) {
  if (unit['status'] == 'retired') return false;
  final hoursInterval = num.tryParse('${unit['serviceIntervalHours'] ?? ''}');
  if (hoursInterval != null) {
    final baseline = num.tryParse('${unit['serviceBaselineHours'] ?? ''}');
    final current = num.tryParse('${unit['engineHours'] ?? ''}');
    return baseline != null &&
        current != null &&
        current >= baseline + hoursInterval;
  }
  final daysInterval = int.tryParse('${unit['serviceIntervalDays'] ?? ''}');
  final baselineAt = DateTime.tryParse('${unit['serviceBaselineAt'] ?? ''}');
  if (daysInterval == null || baselineAt == null) return false;
  return !now.toUtc().isBefore(
    baselineAt.toUtc().add(Duration(days: daysInterval)),
  );
}

class TemplateField {
  const TemplateField({
    required this.key,
    required this.type,
    required this.required,
    required this.labelEn,
    required this.labelId,
    this.options = const [],
  });

  final String key;
  final String type; // text | number | boolean | choice
  final bool required;
  final String labelEn;
  final String labelId;
  final List<String> options;

  String label(String lang) => lang == 'id' ? labelId : labelEn;

  factory TemplateField.fromJson(Map<String, dynamic> j) => TemplateField(
    key: j['key'] as String,
    type: j['type'] as String,
    required: j['required'] == true,
    labelEn: j['labelEn'] as String,
    labelId: j['labelId'] as String,
    options: [
      for (final o in j['options'] as List<dynamic>? ?? const []) o as String,
    ],
  );
}

class ReportTemplate {
  const ReportTemplate({
    required this.id,
    required this.kind,
    required this.nameEn,
    required this.nameId,
    required this.fields,
  });

  final String id;
  final String kind; // report | inspection
  final String nameEn;
  final String nameId;
  final List<TemplateField> fields;

  String name(String lang) => lang == 'id' ? nameId : nameEn;

  factory ReportTemplate.fromJson(Map<String, dynamic> j) => ReportTemplate(
    id: j['id'] as String,
    kind: j['kind'] as String,
    nameEn: j['nameEn'] as String,
    nameId: j['nameId'] as String,
    fields: [
      for (final f in j['fields'] as List<dynamic>)
        TemplateField.fromJson(Map<String, dynamic>.from(f as Map)),
    ],
  );
}
