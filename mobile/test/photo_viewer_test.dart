import 'dart:async';
import 'dart:io';

import 'package:bumi_mobile/core/media/attachment_cache.dart';
import 'package:bumi_mobile/core/widgets/photo_viewer.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;

import 'support/ui_harness.dart';

DioException _offline() => DioException(
  requestOptions: RequestOptions(),
  type: DioExceptionType.connectionError,
);

class _FakeCache extends AttachmentCache {
  _FakeCache({this.error})
    : super(directory: () async => Directory.systemTemp, download: (_, _) async => const []);

  final Object? error;
  int gets = 0;

  @override
  Future<File> get(String farmId, String id) async {
    gets++;
    throw error ?? _offline();
  }

  @override
  Future<File?> peek(String id) async => null;
}

Widget _thumbs(List<PhotoSource> photos, {AttachmentCache? cache}) => ProviderScope(
  overrides: [if (cache != null) attachmentCacheProvider.overrideWithValue(cache)],
  child: wrapUi(
    Row(children: [for (var i = 0; i < photos.length; i++) PhotoThumb(photos: photos, index: i)]),
  ),
);

void main() {
  group('AttachmentCache', () {
    late Directory dir;
    var calls = 0;

    setUp(() async {
      dir = await Directory.systemTemp.createTemp('bumi_cache');
      calls = 0;
    });
    tearDown(() => dir.delete(recursive: true));

    AttachmentCache cache([Future<List<int>> Function()? body]) => AttachmentCache(
      directory: () async => dir,
      download: (_, _) {
        calls++;
        return body == null ? Future.value([1, 2, 3]) : body();
      },
    );

    test('downloads once, then reads the saved file', () async {
      final c = cache();
      await c.get('f', 'a1');
      final file = await c.get('f', 'a1');

      expect(calls, 1);
      expect(await file.readAsBytes(), [1, 2, 3]);
    });

    test('an empty saved file is fetched again', () async {
      await File(p.join(dir.path, 'a1')).create();

      final file = await cache().get('f', 'a1');

      expect(await file.readAsBytes(), [1, 2, 3]);
    });

    test('a failed download leaves no file', () async {
      await expectLater(
        cache(() => Future.error(_offline())).get('f', 'a1'),
        throwsA(isA<DioException>()),
      );

      expect(await dir.list().toList(), isEmpty);
    });

    test('two requests for one photo download it once', () async {
      final gate = Completer<List<int>>();
      final c = cache(() => gate.future);
      final first = c.get('f', 'a1');
      final second = c.get('f', 'a1');
      gate.complete([9]);
      await Future.wait([first, second]);

      expect(calls, 1);
    });

    test('a photo dropped as damaged is fetched again', () async {
      final c = cache();
      await c.get('f', 'a1');
      await c.evict('a1');

      expect(await c.peek('a1'), isNull);
      await c.get('f', 'a1');
      expect(calls, 2);
    });
  });

  group('viewer', () {
    testWidgets('tapping a thumbnail opens the viewer at that photo', (tester) async {
      await tester.pumpWidget(_thumbs([LocalPhoto('a'), LocalPhoto('b'), LocalPhoto('c')]));
      await tester.tap(find.byType(PhotoThumb).at(1));
      await tester.pumpAndSettle();

      expect(find.text('2 / 3'), findsOneWidget);
    });

    testWidgets('an unavailable server photo says so', (tester) async {
      await tester.pumpWidget(_thumbs([RemotePhoto('f', 'a1')], cache: _FakeCache()));
      await tester.tap(find.byType(PhotoThumb));
      await tester.pumpAndSettle();

      expect(find.text('Connect once to see this photo.'), findsOneWidget);
    });

    testWidgets('a refused photo does not blame the connection', (tester) async {
      final refused = DioException(
        requestOptions: RequestOptions(),
        type: DioExceptionType.badResponse,
      );
      await tester.pumpWidget(_thumbs([RemotePhoto('f', 'a1')], cache: _FakeCache(error: refused)));
      await tester.tap(find.byType(PhotoThumb));
      await tester.pumpAndSettle();

      expect(find.text('This photo could not be loaded.'), findsOneWidget);
    });

    testWidgets('a server thumbnail does not download by itself', (tester) async {
      final fake = _FakeCache();
      await tester.pumpWidget(_thumbs([RemotePhoto('f', 'a1')], cache: fake));
      await tester.pumpAndSettle();

      expect(fake.gets, 0);
    });

    testWidgets('the close button is at least 48 by 48', (tester) async {
      await tester.pumpWidget(_thumbs([LocalPhoto('a')]));
      await tester.tap(find.byType(PhotoThumb));
      await tester.pumpAndSettle();

      final size = tester.getSize(find.byType(IconButton));
      expect(size.width, greaterThanOrEqualTo(48));
      expect(size.height, greaterThanOrEqualTo(48));
    });
  });
}
