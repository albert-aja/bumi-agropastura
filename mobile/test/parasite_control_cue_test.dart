import 'dart:convert';
import 'dart:typed_data';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/features/livestock/parasite_control_card.dart';
import 'package:bumi_mobile/features/livestock/parasite_control_cue.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

/// Answers like `GET /livestock/parasite-control/cues`: an object holding the rows, not a bare list.
class _Server implements HttpClientAdapter {
  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? stream, Future<void>? cancel) async =>
      ResponseBody.fromString(
        jsonEncode({
          'asOf': '2027-01-01',
          'timezone': 'Asia/Jakarta',
          'cues': [
            {'cueKey': 'k', 'cueType': 'INTERVAL', 'groupId': 'g1', 'state': 'OVERDUE', 'daysUntilDue': -2},
          ],
        }),
        200,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );

  @override
  void close({bool force = false}) {}
}

void main() {
  test('the cues are pulled from the reply object and cached', () async {
    sqfliteFfiInit();
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    final api = ApiClient(tokenProvider: () async => 't', dio: Dio()..httpClientAdapter = _Server());

    await pullParasiteCues(api: api, db: db, farmId: 'farm-1');

    expect([for (final c in await readDueParasiteCues(db, 'farm-1')) c.groupId], ['g1']);
  });

  test('only due cues are read back, overdue first; no history is never due', () async {
    sqfliteFfiInit();
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: inMemoryDatabasePath);
    addTearDown(db.close);
    Map<String, Object?> cue(String group, String state, int? days) =>
        {'id': '$group:k', 'cueKey': 'k', 'cueType': 'INTERVAL', 'groupId': group, 'state': state, 'daysUntilDue': days};
    await db.cacheDocs('farm-1', 'parasite_cue', [
      cue('soon', 'DUE_SOON', 3),
      cue('late', 'OVERDUE', -2),
      cue('none', 'UNSCHEDULED', null),
      cue('fine', 'ON_TRACK', 40),
    ]);

    final due = await readDueParasiteCues(db, 'farm-1');
    expect([for (final c in due) c.groupId], ['late', 'soon']);
  });

  testWidgets('ParasiteControlCard renders V2 paddock-move badge, details, dash, and MoA warning',
      (tester) async {
    const cue = ParasiteCueRow(
      cueKey: 'k1',
      cueType: 'PADDOCK_MOVE',
      triggerSource: 'PADDOCK_MOVE',
      state: 'UNSCHEDULED',
      groupId: 'g1',
      groupCode: 'HERD-B',
      paddockLabel: 'BLK-P1 · North Pasture',
      seasonLabel: 'Wet season',
      rotationHint: ParasiteRotationHint(
        lastModeOfActionGroup: 'ML',
        consecutiveCount: 3,
        warning: true,
        alertCode: 'RESISTANCE_ROTATION_WARNING',
      ),
    );

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData(extensions: const [AppColors.light]),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('en'),
        home: const Scaffold(body: ParasiteControlCard(cue: cue)),
      ),
    );

    expect(find.text('HERD-B'), findsOneWidget);
    expect(find.text('Post-paddock move'), findsOneWidget);
    expect(find.text('Paddock: BLK-P1 · North Pasture'), findsOneWidget);
    expect(find.text('Season: Wet season'), findsOneWidget);
    expect(find.text('Unscheduled'), findsOneWidget);
    expect(find.text('Next due: —'), findsOneWidget);
    expect(find.text('ML ×3 (consider rotating MoA)'), findsOneWidget);
  });
}
