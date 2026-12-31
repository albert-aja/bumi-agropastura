import 'dart:convert';
import 'dart:typed_data';

import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

/// Pages rows the way the server does: at most 200 from the asked offset.
class _Server implements HttpClientAdapter {
  _Server(this.rows, {this.addedAfterFirstPage});
  final List<String> rows;

  /// A row another person adds while the phone is between two pages.
  final String? addedAfterFirstPage;

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? body, Future<void>? cancel) async {
    final offset = int.parse(options.uri.queryParameters['offset'] ?? '0');
    final page = [for (final id in rows.skip(offset).take(200)) {'id': id}];
    if (offset == 0 && addedAfterFirstPage != null) rows.insert(0, addedAfterFirstPage!);
    return ResponseBody.fromString(jsonEncode(page), 200, headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    });
  }

  @override
  void close({bool force = false}) {}
}

ApiClient _client(_Server server) => ApiClient(
      tokenProvider: () async => 't',
      dio: Dio()..httpClientAdapter = server,
    );

void main() {
  test('work orders past the first server page are fetched', () async {
    final ids = [for (var i = 0; i < 450; i++) 'w$i'];
    final got = await _client(_Server([...ids])).workOrders('f');
    expect([for (final d in got) d['id']], ids);
  });

  test('a row shifted onto the next page is kept once', () async {
    final ids = [for (var i = 0; i < 250; i++) 'w$i'];
    final got = await _client(_Server([...ids], addedAfterFirstPage: 'new')).workOrders('f');
    // w199 comes back on both pages; the local cache refuses the same id twice
    expect([for (final d in got) d['id']], ids);
  });
}
