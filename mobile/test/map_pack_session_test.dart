import 'dart:io';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/map/map_pack_store.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/fake_session.dart';

final _calls = <String>[];

class _Api extends ApiClient {
  _Api() : super(tokenProvider: () async => null);

  @override
  Future<Map<String, Object?>> mapPack(String farmId) async {
    _calls.add('info');
    return {'available': false, 'reason': 'not_configured'};
  }
}

class _Session extends FakeSession {
  _Session(Ref ref) : super(ref, session());

  @override
  Future<bool> ensureFreshToken() async {
    _calls.add('token');
    return true;
  }

  @override
  ApiClient get apiClient => _Api();
}

void main() {
  setUpAll(sqfliteFfiInit);

  test('the sign-in is renewed before asking the server for a map', () async {
    final dir = await Directory.systemTemp.createTemp('bumi_pack');
    addTearDown(() => dir.delete(recursive: true));
    final db = await LocalDatabase.open(factory: databaseFactoryFfi, pathOverride: p.join(dir.path, 't.db'));
    addTearDown(db.close);
    final container = ProviderContainer(
      overrides: [
        sessionControllerProvider.overrideWith(_Session.new),
        localDatabaseProvider.overrideWith((ref) async => db),
      ],
    );
    addTearDown(container.dispose);

    final packs = await container.read(mapPacksProvider.future);
    await packs.info('f');

    expect(_calls, ['token', 'info']);
  });
}
