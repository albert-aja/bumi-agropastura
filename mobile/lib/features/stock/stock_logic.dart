/// Stock usage rules shared by the screens and the sync queue.
library;

import '../../core/format.dart';
import '../../core/db/local_database.dart';

export '../../core/sync/sync_engine.dart' show consumptionType, stockUnconfirmed;

/// What the server accepts as the consumer of stock.
const consumerTypes = ['work_order', 'zone', 'herd'];

/// Usage of one item still waiting to be sent. Held or refused records are left out: the
/// server may or may not have them, so the downloaded balance is never adjusted by them.
num queuedQuantity(List<SyncRecord> records, String itemId) {
  num total = 0;
  for (final r in records) {
    final body = r.payload['body'] as Map?;
    if (r.recordType == 'consumption_intent' && r.syncStatus != 'conflict' && body?['itemId'] == itemId) {
      total += body!['quantity']! as num;
    }
  }
  return total;
}

/// 70.0 reads as 70.
String formatQuantity(String locale, Object? v) {
  final n = v is num ? v : num.tryParse('$v') ?? 0;
  return formatNumber(locale, n, digits: 4);
}
