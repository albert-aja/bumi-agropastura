import 'dart:convert';
import 'dart:typed_data';

import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/core/utils/photo_recovery.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/widgets/ui/unsaved_changes_guard.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

class _PagedAdapter implements HttpClientAdapter {
  final List<String> requestedUrls = [];

  @override
  void close({bool force = false}) {}

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requestedUrls.add(options.uri.toString());
    final offset = int.tryParse(options.uri.queryParameters['offset'] ?? '0') ?? 0;
    if (offset == 0) {
      final rows = [
        for (var i = 0; i < 2; i++) {'id': 'id-$i', 'name': 'Row $i'},
      ];
      return ResponseBody.fromString(
        jsonEncode(rows),
        200,
        headers: {
          Headers.contentTypeHeader: ['application/json'],
          'x-has-more': ['true'],
        },
      );
    }
    // Include duplicate 'id-1' to verify deduplication across page boundaries.
    final rows = [
      {'id': 'id-1', 'name': 'Row 1 dup'},
      {'id': 'id-2', 'name': 'Row 2'},
    ];
    return ResponseBody.fromString(
      jsonEncode(rows),
      200,
      headers: {
        Headers.contentTypeHeader: ['application/json'],
        'x-has-more': ['false'],
      },
    );
  }
}

void main() {
  test('D5 mobile pagination follows X-Has-More and deduplicates by id', () async {
    final adapter = _PagedAdapter();
    final dio = Dio(BaseOptions(baseUrl: 'http://test/api/v1'))..httpClientAdapter = adapter;
    final client = ApiClient(dio: dio, tokenProvider: () async => 'tok');

    final orders = await client.workOrders('f1');
    expect(orders.map((r) => r['id']).toList(), ['id-0', 'id-1', 'id-2']);
    expect(adapter.requestedUrls.length, 2);

    adapter.requestedUrls.clear();
    final animals = await client.animals('f1');
    expect(animals.map((r) => r['id']).toList(), ['id-0', 'id-1', 'id-2']);
    expect(adapter.requestedUrls.length, 2);
  });

  test('recoverLostCameraPhoto returns null safely in non-Android test env', () async {
    expect(await recoverLostCameraPhoto(), isNull);
  });

  testWidgets('UnsavedChangesGuard prompts before popping when dirty', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => const UnsavedChangesGuard(
                    isDirty: true,
                    child: Scaffold(body: Text('Form Body')),
                  ),
                ),
              ),
              child: const Text('Open'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
    expect(find.text('Form Body'), findsOneWidget);

    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.text('Discard unsaved changes?'), findsOneWidget);

    await tester.tap(find.text('Keep editing'));
    await tester.pumpAndSettle();
    expect(find.text('Form Body'), findsOneWidget);
  });

  testWidgets('Discard runs onDiscard, then closes', (tester) async {
    var discarded = 0;
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => UnsavedChangesGuard(
                    isDirty: true,
                    onDiscard: () async => discarded++,
                    child: const Scaffold(body: Text('Form Body')),
                  ),
                ),
              ),
              child: const Text('Open'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();

    await tester.tap(find.text('Discard'));
    await tester.pumpAndSettle();

    expect(discarded, 1);
    expect(find.text('Form Body'), findsNothing);
  });
}
