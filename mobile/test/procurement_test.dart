import 'package:bumi_mobile/features/stock/goods_receipt_screen.dart';
import 'package:bumi_mobile/features/stock/stock_count_screen.dart';
import 'package:flutter_test/flutter_test.dart';

Map<String, Object?>? receipt(List<Map<String, String>> lines) => buildGoodsReceipt(
  id: 'r',
  orderId: 'o',
  deliveredOn: '2026-06-01',
  noteNo: '',
  notes: '',
  lines: lines,
);

Map<String, Object?>? count(Map<String, String> quantities) => buildStockCount(
  id: 'c',
  binId: 'b',
  countedAt: DateTime.utc(2026, 6, 1),
  notes: '',
  sheet: const [
    {'binId': 'b', 'lotId': 'l1', 'itemId': 'i'},
    {'binId': 'b', 'lotId': 'l2', 'itemId': 'i'},
    {'binId': 'other', 'lotId': 'l3', 'itemId': 'i'},
  ],
  quantities: quantities,
  found: const [],
);

void main() {
  test('a delivery needs a lot and bin for accepted goods and a reason for rejected ones', () {
    expect(receipt([{'orderLineId': 'a'}]), isNull);
    expect(receipt([{'orderLineId': 'a', 'accepted': '5'}]), isNull);
    expect(receipt([{'orderLineId': 'a', 'rejected': '2'}]), isNull);
    expect(receipt([{'orderLineId': 'a', 'accepted': '5,5', 'lot': 'L', 'bin': 'b'}]), isNotNull);
    expect(receipt([{'orderLineId': 'a', 'rejected': '2', 'reason': 'damaged'}]), isNotNull);
  });

  test('an empty count field is left out and zero is sent', () {
    expect(count({}), isNull);
    final lines = count({'l1': '0', 'l2': '', 'l3': '9'})!['lines']! as List;
    expect(lines, hasLength(1));
    expect((lines.single as Map)['countedQty'], 0);
    expect(count({'l1': 'x'}), isNull);
  });
}
