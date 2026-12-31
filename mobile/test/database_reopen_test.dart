import 'dart:io';
import 'dart:math';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const plugin = MethodChannel('com.davidmartos96.sqflite_sqlcipher');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late Directory dir;

  setUp(() async {
    dir = await Directory.systemTemp.createTemp('bumi_reopen');
    // After Back the process keeps the old open connection, and the plugin
    // hands it back for the same path, so any read "without a key" succeeds.
    messenger.setMockMethodCallHandler(plugin, (call) async {
      if (call.method == 'openDatabase') return {'id': 1, 'recovered': true};
      if (call.method == 'query') {
        return [
          {'count(*)': 3},
        ];
      }
      return null;
    });
  });

  tearDown(() async {
    messenger.setMockMethodCallHandler(plugin, null);
    await dir.delete(recursive: true);
  });

  Future<String> fileWith(List<int> bytes) async {
    final file = File('${dir.path}/bumi.db');
    await file.writeAsBytes(bytes);
    return file.path;
  }

  test('an encrypted file is not plain while an old connection lives', () async {
    final random = Random(7);
    final path = await fileWith(List.generate(4096, (_) => random.nextInt(256)));
    expect(await LocalDatabase.isPlainFile(path), isFalse);
  });

  test('a plain SQLite file is recognised', () async {
    final path = await fileWith([
      ...'SQLite format 3'.codeUnits,
      0,
      ...List.filled(100, 0),
    ]);
    expect(await LocalDatabase.isPlainFile(path), isTrue);
  });

  test('an empty file is not plain', () async {
    expect(await LocalDatabase.isPlainFile(await fileWith([])), isFalse);
  });
}
