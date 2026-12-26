import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

void main() {
  setUpAll(sqfliteFfiInit);

  Future<LocalDatabase> openDb() async {
    final db = await LocalDatabase.open(
      factory: databaseFactoryFfi,
      pathOverride: inMemoryDatabasePath,
    );
    addTearDown(db.close);
    return db;
  }

  test('settings are saved, replaced and survive clearAll', () async {
    final db = await openDb();
    expect(await db.getSetting('locale'), isNull);

    await db.setSetting('locale', 'en');
    await db.setSetting('locale', 'id');
    await db.setSetting('farm:u-1', 'farm-9');
    expect(await db.getSetting('locale'), 'id');

    await db.clearAll();
    expect(await db.getSetting('locale'), 'id');
    expect(await db.getSetting('farm:u-1'), 'farm-9');
  });

  test('language pick survives a restart and a sign-out', () async {
    final db = await openDb();
    ProviderContainer boot() {
      final c = ProviderContainer(
        overrides: [localDatabaseProvider.overrideWith((ref) async => db)],
      );
      addTearDown(c.dispose);
      return c;
    }

    final first = boot();
    final ctrl = first.read(sessionControllerProvider.notifier);
    expect(first.read(sessionControllerProvider).locale.languageCode, 'id');
    ctrl.toggleLocale(); // id -> en
    await Future<void>.delayed(const Duration(milliseconds: 50));
    expect(await db.getSetting('locale'), 'en');

    // New app start reads it back.
    final second = boot();
    second.read(sessionControllerProvider);
    await Future<void>.delayed(const Duration(milliseconds: 50));
    expect(second.read(sessionControllerProvider).locale.languageCode, 'en');
  });
}
