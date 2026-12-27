import 'package:flutter_test/flutter_test.dart';
import 'package:bumi_mobile/features/help/care_guide_data.dart';

void main() {
  test('care guide filters offline and excludes Luwak/Crocodile/Wheat', () {
    final codes = kCareGuideItems.map((e) => e.code).toList();
    expect(codes, isNot(contains('LUWAK')));
    expect(codes, isNot(contains('CROCODILE')));
    expect(codes, isNot(contains('WHEAT')));

    final aqua = filterCareGuide('', 'aquaculture');
    expect(aqua, isNotEmpty);
    expect(aqua.every((e) => e.domain == 'aquaculture'), isTrue);

    final nila = filterCareGuide('nila', 'all');
    expect(nila.map((e) => e.code), contains('TILAPIA'));

    final pig = kCareGuideItems.firstWhere((e) => e.code == 'PIG');
    expect(pig.halalNoteEn?.toLowerCase(), contains('halal'));
    expect(pig.halalNoteId?.toLowerCase(), contains('halal'));
  });
}
