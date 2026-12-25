import 'dart:typed_data';

import 'package:bumi_mobile/core/widgets/buttons.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/sync/sync_engine.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/stock/stock_logic.dart';
import 'package:bumi_mobile/features/stock/stock_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:dio/dio.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

final _t0 = DateTime.utc(2026, 4, 1, 7);

SyncRecord _intent({String id = '1', String status = 'pending', num quantity = 5}) => SyncRecord(
      localId: id,
      tenantId: 'o',
      farmId: 'f',
      recordType: consumptionType,
      payload: {
        'group': 'stock:item-1',
        'holdOnRefusal': false,
        'path': '/farms/f/inventory/issues',
        'body': {'itemId': 'item-1', 'quantity': quantity},
      },
      createdAt: _t0,
      updatedAt: _t0,
      syncStatus: status,
      idempotencyKey: id,
    );

class _Ok implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}

class _Transport implements MutationTransport {
  _Transport(this.handler);
  final Future<MutationOutcome> Function(SyncRecord) handler;
  int sent = 0;
  @override
  Future<MutationOutcome> send(SyncRecord record) {
    sent++;
    return handler(record);
  }
}

/// Answers each request with a status code, or throws the given Dio failure.
class _Adapter implements HttpClientAdapter {
  _Adapter(this.reply);
  final Object Function(RequestOptions) reply;
  final calls = <String>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? body, Future<void>? cancel) async {
    calls.add(options.method);
    final r = reply(options);
    if (r is DioExceptionType) throw DioException(requestOptions: options, type: r);
    final status = r as int;
    final data = status >= 400 ? '{"detail":"not enough stock"}' : (options.method == 'GET' ? '[]' : '{}');
    return ResponseBody.fromString(data, status, headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    });
  }

  @override
  void close({bool force = false}) {}
}

class _Session extends SessionController {
  _Session(super.ref, List<String> scopes) {
    state = SessionState(
      isAuthenticated: true,
      userId: 'me',
      activeFarmId: 'f',
      farms: [
        BootstrapFarm(
          id: 'f',
          organizationId: 'o',
          code: 'A',
          name: 'A',
          timezone: 'Asia/Jakarta',
          role: 'field_operator',
          scopes: scopes,
          enabledModules: const {'inventory': true},
        ),
      ],
    );
  }
}

class _Work extends FieldWorkController {
  _Work(super.ref, FieldWorkState initial) {
    state = initial;
  }
  final used = <Map<String, Object?>>[];
  @override
  Future<void> consume({
    required String itemId,
    required num quantity,
    required String referenceType,
    required String referenceId,
  }) async {
    used.add({'itemId': itemId, 'quantity': quantity, 'type': referenceType, 'id': referenceId});
  }

  @override
  Future<void> sync() async {}
}

const _stock = [
  {'id': 'item-1', 'itemId': 'item-1', 'code': 'UREA', 'name': 'Urea', 'uomCode': 'kg', 'onHand': 100, 'expired': 10, 'reserved': 20, 'available': 70},
  {'id': 'item-2', 'itemId': 'item-2', 'code': 'SALT', 'name': 'Salt', 'uomCode': 'kg', 'onHand': 3, 'expired': 0, 'reserved': 0, 'available': 3},
];

late _Work _work;

Widget _app(Widget home, {List<String> scopes = const ['all'], FieldWorkState? state}) => ProviderScope(
      overrides: [
        sessionControllerProvider.overrideWith((ref) => _Session(ref, scopes)),
        fieldWorkProvider.overrideWith((ref) => _work = _Work(
            ref,
            state ??
                const FieldWorkState(stock: _stock, zones: [
                  {'id': 'z1', 'name': 'Zone A1'},
                ]))),
      ],
      child: MaterialApp(
        localizationsDelegates: bumiLocalizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: home,
      ),
    );

void main() {
  setUpAll(sqfliteFfiInit);

  Future<LocalDatabase> openDb() async {
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    return db;
  }

  test('queued quantity counts unsent usage only, never refused records', () {
    final records = [
      _intent(quantity: 5),
      _intent(id: '2', status: 'failed', quantity: 2.5),
      _intent(id: '3', status: 'conflict', quantity: 100),
    ];
    expect(queuedQuantity(records, 'item-1'), 7.5);
    expect(queuedQuantity(records, 'item-2'), 0);
  });

  group('stock records in the sync engine', () {
    Future<(LocalDatabase, _Transport)> flush(MutationOutcome outcome, {void Function(SyncRecord)? during}) async {
      final db = await openDb();
      await db.enqueue(_intent());
      final transport = _Transport((r) async {
        during?.call((await db.getRecord('1'))!);
        return outcome;
      });
      await SyncEngine(db: db, tokenRefresher: _Ok(), transport: transport, clock: () => _t0).flushQueue();
      return (db, transport);
    }

    test('are held for review while in flight, so a killed app never sends them twice', () async {
      String? during;
      final (db, _) = await flush(const MutationOutcome.success(), during: (r) => during = r.syncStatus);
      expect(during, 'conflict');
      expect((await db.getRecord('1'))!.syncStatus, 'synced');
    });

    test('go back to the queue when the server was certainly not reached', () async {
      final (db, _) = await flush(const MutationOutcome.retryableError('offline'));
      final r = (await db.getRecord('1'))!;
      expect(r.syncStatus, 'failed');
      expect(r.conflictStatus, 'none');
      expect(r.conflictDetail, isNull);
    });

    test('stay held and are not resent when the answer was lost', () async {
      final (db, transport) = await flush(const MutationOutcome.conflict(stockUnconfirmed));
      expect((await db.getRecord('1'))!.conflictDetail, contains(stockUnconfirmed));
      await SyncEngine(db: db, tokenRefresher: _Ok(), transport: transport, clock: () => _t0.add(const Duration(days: 1)))
          .flushQueue();
      expect(transport.sent, 1);
    });
  });

  group('sending a stock issue', () {
    Future<(MutationOutcome, _Adapter)> send(Object Function(RequestOptions) reply) async {
      final adapter = _Adapter(reply);
      final dio = Dio(BaseOptions(baseUrl: 'http://x'))..httpClientAdapter = adapter;
      final out = await ApiClient(tokenProvider: () async => 't', dio: dio).send(_intent());
      return (out, adapter);
    }

    Object Function(RequestOptions) onPost(Object post) => (o) => o.method == 'GET' ? 200 : post;

    test('does not post when the server cannot be reached first', () async {
      final (out, adapter) = await send((_) => DioExceptionType.connectionError);
      expect(out.status, MutationStatus.retryableError);
      expect(adapter.calls, ['GET']);
    });

    test('refuses, rather than retrying forever, when access to stock is gone', () async {
      final (out, adapter) = await send((_) => 403);
      expect(out.status, MutationStatus.rejected);
      expect(adapter.calls, ['GET']);
    });

    test('succeeds', () async {
      final (out, _) = await send(onPost(200));
      expect(out.status, MutationStatus.success);
    });

    test('keeps the server refusal', () async {
      final (out, _) = await send(onPost(409));
      expect(out.status, MutationStatus.conflict);
      expect(out.message, 'not enough stock');
    });

    test('retries when the post never connected', () async {
      final (out, _) = await send(onPost(DioExceptionType.connectionTimeout));
      expect(out.status, MutationStatus.retryableError);
    });

    test('never retries blind after a lost or server-error answer', () async {
      for (final failure in <Object>[DioExceptionType.receiveTimeout, DioExceptionType.connectionError, 500, 502]) {
        final (out, _) = await send(onPost(failure));
        expect(out.status, MutationStatus.conflict, reason: '$failure');
        expect(out.message, stockUnconfirmed);
      }
    });
  });

  testWidgets('stock list shows balances, queued usage and filters by search', (tester) async {
    await tester.pumpWidget(_app(const StockScreen(), state: FieldWorkState(stock: _stock, records: [_intent()])));
    expect(find.text('Urea'), findsOneWidget);
    expect(find.textContaining('Available: 70 kg'), findsOneWidget);
    expect(find.textContaining('Waiting to send: 5 kg'), findsOneWidget);
    await tester.enterText(find.byType(TextField), 'salt');
    await tester.pump();
    expect(find.text('Urea'), findsNothing);
    expect(find.text('Salt'), findsOneWidget);
  });

  testWidgets('expired stock is a chip with words, and Save sits in the bottom bar', (tester) async {
    await tester.pumpWidget(_app(const StockScreen(), state: FieldWorkState(stock: _stock)));
    expect(find.widgetWithText(StatusChip, 'Expired: 10 kg'), findsOneWidget);

    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(_app(const StockUseScreen(), state: FieldWorkState(stock: _stock)));
    expect(find.descendant(of: find.byType(BottomActionBar), matching: find.text('Save')), findsOneWidget);
  });

  testWidgets('without the inventory scope usage cannot be recorded', (tester) async {
    await tester.pumpWidget(_app(const StockScreen(), scopes: const ['crop']));
    await tester.tap(find.text('Urea'));
    await tester.pumpAndSettle();
    expect(find.byType(StockUseScreen), findsNothing);
  });

  testWidgets('usage form queues only a complete, positive entry', (tester) async {
    await tester.pumpWidget(_app(const StockUseScreen(itemId: 'item-1')));
    final save = find.widgetWithText(FilledButton, 'Save');

    await tester.tap(save);
    await tester.pump();
    expect(_work.used, isEmpty);

    await tester.enterText(find.byKey(const Key('stockQuantity')), '4.5');
    await tester.tap(find.byKey(const Key('stockTargetType')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Zone').last);
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('stockTarget')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Zone A1').last);
    await tester.pumpAndSettle();
    await tester.tap(save);
    await tester.pumpAndSettle();

    expect(_work.used, [
      {'itemId': 'item-1', 'quantity': 4.5, 'type': 'zone', 'id': 'z1'},
    ]);
  });
}
