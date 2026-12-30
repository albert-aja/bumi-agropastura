import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('WorkOrder keeps server photos through JSON', () {
    final parsed = WorkOrder.fromJson({
      'id': 'w1',
      'title': 'Fix gate',
      'status': 'assigned',
      'attachments': [
        {'id': 'a1', 'fileName': 'x.jpg'},
      ],
    });

    final again = WorkOrder.fromJson(parsed.toJson().cast<String, dynamic>());

    expect(again.photos.single.id, 'a1');
    expect(again.copyWith(status: 'in_progress').photos.single.fileName, 'x.jpg');
  });
}
