import '../../core/db/local_database.dart';
import '../../core/format.dart';
import '../../l10n/app_localizations.dart';
import '../ops/ops_forms.dart';
import '../ops/ops_labels.dart';
import '../stock/stock_logic.dart';
import 'field_work_controller.dart';
import 'work_list.dart';

/// Keys that are bookkeeping, not something the user typed.
const _hidden = {
  'id', 'observedAt', 'elsewhere', 'at', 'templateId', 'workOrderId', 'latitude', 'longitude', 'accuracyM',
};

/// What the user sent, as label/value rows with names instead of ids.
List<(String, String)> sentRows(AppLocalizations l10n, SyncRecord record, FieldWorkState work) {
  final body = Map<String, Object?>.from(record.payload['body'] as Map? ?? const {});
  String named(List<Map<String, Object?>> list, Object? id) =>
      '${list.where((e) => e['id'] == id).firstOrNull?['name'] ?? id}';
  if (record.recordType == consumptionType) {
    final item = work.stock.where((s) => s['itemId'] == body['itemId']).firstOrNull;
    final target = switch (body['referenceType']) {
      'work_order' => work.order('${body['referenceId']}')?.title,
      'zone' => named(work.zones, body['referenceId']),
      _ => named(work.groups, body['referenceId']),
    };
    return [
      (l10n.stockItem, '${item?['name'] ?? body['itemId']}'),
      (l10n.opsFieldQuantity, formatQuantity(l10n.localeName, body['quantity'])),
      (l10n.stockUsedFor, target ?? '${body['referenceId']}'),
    ];
  }
  return [
    for (final e in body.entries)
      if (!_hidden.contains(e.key) && e.value != null && !e.key.endsWith('Source') &&
          !(e.key == 'backInService' && body['type'] != 'repair') &&
          !e.key.endsWith('Quality'))
        (
          switch (e.key) {
            'readingDate' || 'eventDate' || 'planDate' => l10n.opsFieldDate,
            'irrigationLineId' => l10n.opsFieldLineId,
            'answers' => l10n.syncItemReport,
            'done' => l10n.workChecklist,
            _ => opsFieldLabel(l10n, OpsAction.reading, e.key),
          },
          switch (e.key) {
            'irrigationLineId' =>
              '${work.lines.where((l) => l['lineId'] == e.value).firstOrNull?['name'] ?? e.value}',
            'type' => switch (e.value) {
              'feeding' => l10n.actionFeedLog,
              'weighing' => l10n.actionWeight,
              'output' => l10n.actionLivestockOutput,
              'movement' => l10n.actionMovement,
              'hours' => l10n.actionEngineHours,
              'fuel' => l10n.actionFuel,
              'maintenance' => l10n.actionMaintenance,
              _ => opsOptionLabel(l10n, '${e.value}'),
            },
            'zoneId' => named(work.zones, e.value),
            'toPenId' => named(work.pens, e.value),
            'groupId' => named(work.groups, e.value),
            'animalIds' => [
              for (final id in e.value! as List)
                '${work.animals.where((a) => a['id'] == id).firstOrNull?['tag'] ?? id}',
            ].join(', '),
            'givenAt' => formatDay(
              l10n.localeName, DateTime.parse('${e.value}').toLocal().toIso8601String()),
            'animalId' =>
              '${work.animals.where((a) => a['id'] == e.value).firstOrNull?['tag'] ?? e.value}',
            'done' || 'backInService' => e.value == true ? l10n.reportYes : l10n.reportNo,
            _ when e.value is num => formatNumber(l10n.localeName, e.value! as num, digits: 4),
            _ when e.key.endsWith('Date') || e.key == 'vaccineExpiresOn' => formatDay(l10n.localeName, '${e.value}'),
            _ => e.value is Map
                ? (e.value! as Map).values.join(', ')
                : opsOptionLabel(l10n, '${e.value}'),
          },
        ),
  ];
}

/// The server's current view of the same subject, from the last download.
List<(String, String)> serverRows(AppLocalizations l10n, SyncRecord record, FieldWorkState work) {
  final group = record.payload['group'];
  if (record.recordType == consumptionType) {
    final itemId = (record.payload['body'] as Map?)?['itemId'];
    final item = work.stock.where((s) => s['itemId'] == itemId).firstOrNull;
    if (item == null) return const [];
    final uom = '${item['uomCode']}';
    return [
      (
        '${item['name']}',
        l10n.stockBalance(
            formatQuantity(l10n.localeName, item['available']),
            formatQuantity(l10n.localeName, item['onHand']), uom),
      ),
    ];
  }
  Map<String, Object?>? find(List<Map<String, Object?>> list) =>
      list.where((e) => e['id'] == group).firstOrNull;

  final order = work.order('$group');
  if (order != null) {
    return [(order.title, workStatusLabel(l10n, order.status))];
  }
  final herd = find(work.groups);
  if (herd != null) {
    return [
      (l10n.opsFieldGroupId, '${herd['name']}'),
      (l10n.opsFieldHead, formatQuantity(l10n.localeName, herd['headCount'])),
      if (herd['quarantined'] == true) (l10n.compareHold, l10n.compareQuarantine),
      if (herd['withdrawalUntil'] != null)
        (l10n.compareHold, l10n.compareWithdrawal(formatDay(l10n.localeName, '${herd['withdrawalUntil']}'))),
    ];
  }
  final unit = find(work.equipment);
  if (unit != null) {
    return [
      (l10n.opsFieldEquipmentId, '${unit['name']}'),
      if (unit['engineHours'] != null) (l10n.opsFieldEngineHours, formatQuantity(l10n.localeName, unit['engineHours'])),
    ];
  }
  return const [];
}
