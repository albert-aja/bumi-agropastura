import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/db/voice_note_store.dart';
import 'package:bumi_mobile/features/scan/ear_tag_matcher.dart';
import 'package:flutter_test/flutter_test.dart';

class _MemStore implements SecureKeyValueStore {
  final Map<String, String> data = {};

  @override
  Future<void> deleteAll() async => data.clear();

  @override
  Future<String?> read(String key) async => data[key];

  @override
  Future<void> write(String key, String value) async => data[key] = value;
}

void main() {
  group('ear_tag_matcher', () {
    final groups = [
      {
        'id': 'g1',
        'code': 'DAIRY-A',
        'name': 'Dairy Herd A',
        'animals': [
          {'id': 'a1', 'tag': 'IDN-0012-45'},
          {'id': 'a2', 'tag': 'RFID:9900-1122'},
        ],
      },
    ];

    test('matches normalized exact ear tag and trailing digits', () {
      expect(normalizeEarTag(' idn - 0012_45 '), 'IDN001245');
      final exact = matchEarTags('idn001245', groups);
      expect(exact, hasLength(1));
      expect(exact.first.id, 'a1');
      expect(exact.first.exact, isTrue);

      final partial = matchEarTags('1122', groups);
      expect(partial, hasLength(1));
      expect(partial.first.id, 'a2');
      expect(partial.first.exact, isFalse);
    });

    test('finds an animal that is cached apart from its herd', () {
      final found = matchEarTags('cow-01', [
        {'id': 'g1', 'code': 'DAIRY-A', 'name': 'Dairy Herd A'},
      ], animals: [
        {'id': 'a9', 'groupId': 'g1', 'tag': 'COW-01'},
      ]);
      expect(found.single.id, 'a9');
      expect(found.single.isGroup, isFalse);
      expect(found.single.label, 'COW-01 · Dairy Herd A');
    });

    test('returns empty for blank or short unknown queries', () {
      expect(matchEarTags('   ', groups), isEmpty);
      expect(matchEarTags('99', groups), isEmpty);
    });
  });

  group('VoiceNoteMeta', () {
    test('enforces duration and size limits', () {
      final ok = VoiceNoteMeta(
        id: 'v1',
        label: 'Zone note',
        durationSec: 30,
        byteSize: 512 * 1024,
        createdAt: DateTime.utc(2027, 1, 1),
      );
      expect(ok.withinLimits, isTrue);

      final tooLong = VoiceNoteMeta(
        id: 'v2',
        label: 'Too long',
        durationSec: 61,
        byteSize: 1024,
        createdAt: DateTime.utc(2027, 1, 1),
      );
      expect(tooLong.withinLimits, isFalse);
    });
  });

  group('OfflineSessionManager multi-crew switching', () {
    test('switches cached user only with that crew member PIN', () async {
      final store = _MemStore();
      final mgr = OfflineSessionManager(store: store, pinIterations: 100);
      final now = DateTime.utc(2027, 1, 1, 8);

      await mgr.registerCrewProfile(
        userId: 'u-1',
        displayName: 'Budi',
        pin: '112233',
        now: now,
      );
      await mgr.registerCrewProfile(
        userId: 'u-2',
        displayName: 'Siti',
        pin: '445566',
        now: now,
      );

      final profiles = await mgr.listCrewProfiles();
      expect(profiles.map((p) => p.userId), containsAll(['u-1', 'u-2']));

      expect(await mgr.switchCrewWithPin('u-1', '000000', now), isFalse);
      expect(await mgr.switchCrewWithPin('u-1', '112233', now), isTrue);
      expect(await mgr.cachedUserId(), 'u-1');

      expect(await mgr.switchCrewWithPin('u-2', '445566', now), isTrue);
      expect(await mgr.cachedUserId(), 'u-2');
    });
  });
}
