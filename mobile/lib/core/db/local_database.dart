import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:path/path.dart' as p;
import 'package:sqflite/sqflite.dart';
import 'package:sqflite_sqlcipher/sqflite.dart' as cipher;

import '../auth/offline_session_manager.dart';
import '../network/weather_models.dart';

/// Mandatory sync metadata stored on every outbound/mutable record.
class SyncRecord {
  const SyncRecord({
    required this.localId,
    this.serverId,
    required this.tenantId,
    required this.farmId,
    required this.recordType,
    required this.payload,
    required this.createdAt,
    required this.updatedAt,
    required this.syncStatus,
    this.lastSyncedAt,
    this.conflictStatus = 'none',
    this.conflictDetail,
    required this.idempotencyKey,
    this.retryCount = 0,
    this.nextRetryAt,
    this.lastError,
    this.userId = '',
  });

  /// Who queued it. Empty means the database stamps its current [LocalDatabase.owner].
  final String userId;
  final String localId;
  final String? serverId;
  final String tenantId;
  final String farmId;
  final String recordType;
  final Map<String, Object?> payload;
  final DateTime createdAt;
  final DateTime updatedAt;
  final String syncStatus; // pending | syncing | synced | failed | conflict
  final DateTime? lastSyncedAt;
  final String conflictStatus; // none | server_rejected | needs_review | resolved
  final String? conflictDetail;
  final String idempotencyKey;
  final int retryCount;
  final DateTime? nextRetryAt;
  final String? lastError;

  Map<String, Object?> toRow() => {
    'local_id': localId,
    'server_id': serverId,
    'tenant_id': tenantId,
    'farm_id': farmId,
    'record_type': recordType,
    'payload_json': jsonEncode(payload),
    'created_at': createdAt.toUtc().toIso8601String(),
    'updated_at': updatedAt.toUtc().toIso8601String(),
    'sync_status': syncStatus,
    'last_synced_at': lastSyncedAt?.toUtc().toIso8601String(),
    'conflict_status': conflictStatus,
    'conflict_detail': conflictDetail,
    'idempotency_key': idempotencyKey,
    'retry_count': retryCount,
    'next_retry_at': nextRetryAt?.toUtc().toIso8601String(),
    'last_error': lastError,
    'user_id': userId,
  };

  factory SyncRecord.fromRow(Map<String, Object?> row) => SyncRecord(
    localId: row['local_id']! as String,
    serverId: row['server_id'] as String?,
    tenantId: row['tenant_id']! as String,
    farmId: row['farm_id']! as String,
    recordType: row['record_type']! as String,
    payload: Map<String, Object?>.from(
      jsonDecode(row['payload_json']! as String) as Map<String, dynamic>,
    ),
    createdAt: DateTime.parse(row['created_at']! as String),
    updatedAt: DateTime.parse(row['updated_at']! as String),
    syncStatus: row['sync_status']! as String,
    lastSyncedAt: row['last_synced_at'] == null
        ? null
        : DateTime.parse(row['last_synced_at']! as String),
    conflictStatus: row['conflict_status'] as String? ?? 'none',
    conflictDetail: row['conflict_detail'] as String?,
    idempotencyKey: row['idempotency_key']! as String,
    retryCount: row['retry_count'] as int? ?? 0,
    nextRetryAt: row['next_retry_at'] == null
        ? null
        : DateTime.parse(row['next_retry_at']! as String),
    lastError: row['last_error'] as String?,
    userId: row['user_id'] as String? ?? '',
  );
}

/// A compressed photo waiting to upload, kept apart from data mutations.
class PendingAttachment {
  const PendingAttachment({
    required this.id,
    required this.farmId,
    required this.subjectType,
    required this.subjectId,
    required this.filePath,
    required this.mimeType,
    required this.byteSize,
    required this.sha256,
    required this.createdAt,
    this.status = 'pending',
    this.lastError,
    this.userId = '',
  });

  final String userId;

  /// Also the server `clientId`, which makes upload init repeatable.
  final String id;
  final String farmId;
  final String subjectType;
  final String subjectId;
  final String filePath;
  final String mimeType;
  final int byteSize;
  final String sha256;
  final DateTime createdAt;
  final String status; // pending | rejected | uploaded
  final String? lastError;

  Map<String, Object?> toRow() => {
    'local_attachment_id': id,
    'farm_id': farmId,
    'subject_type': subjectType,
    'parent_local_id': subjectId,
    'local_file_path': filePath,
    'mime_type': mimeType,
    'byte_size': byteSize,
    'sha256': sha256,
    'created_at': createdAt.toUtc().toIso8601String(),
    'upload_status': status,
    'last_error': lastError,
    'user_id': userId,
  };

  factory PendingAttachment.fromRow(Map<String, Object?> r) => PendingAttachment(
    id: r['local_attachment_id']! as String,
    farmId: r['farm_id']! as String,
    subjectType: r['subject_type']! as String,
    subjectId: r['parent_local_id']! as String,
    filePath: r['local_file_path']! as String,
    mimeType: r['mime_type']! as String,
    byteSize: r['byte_size']! as int,
    sha256: r['sha256']! as String,
    createdAt: DateTime.parse(r['created_at']! as String),
    status: r['upload_status']! as String,
    lastError: r['last_error'] as String?,
    userId: r['user_id'] as String? ?? '',
  );
}

/// Local SQLite store with explicit sync metadata, caches, cursors, and attachment queue.
class LocalDatabase {
  LocalDatabase._(this._db);

  final Database _db;

  /// Cached lists already decoded, keyed by farm and kind, so that reloading a screen does not
  /// decode every list again. The rows are shared between readers: copy one before changing it.
  final _decoded = <(String, String), List<Map<String, Object?>>>{};
  final _versions = <(String, String), int>{};
  int _clears = 0;

  /// The kind under which zones are remembered; no cached document uses it.
  static const _zonesKind = ' zones';

  void _forget((String, String) key) {
    _versions[key] = (_versions[key] ?? 0) + 1;
    _decoded.remove(key);
  }

  void _forgetAll() {
    _clears++;
    _decoded.clear();
  }

  Future<List<Map<String, Object?>>> _remembered(
    (String, String) key,
    Future<List<Map<String, Object?>>> Function() load,
  ) async {
    final known = _decoded[key];
    if (known != null) return List.of(known);
    final before = (_clears, _versions[key] ?? 0);
    final rows = await load();
    // a write that happened during the read must not be hidden by what was read before it
    if (before == (_clears, _versions[key] ?? 0)) _decoded[key] = rows;
    return List.of(rows);
  }
  static const int schemaVersion = 6;

  /// The person signed in. Queue reads and counts only ever see this person's rows.
  String owner = '';

  static const MethodChannel _backupChannel =
      MethodChannel('com.bumi.agropastura/backup_exclusion');

  /// Opens the phone database.
  ///
  /// With no [factory] (the real app) the file is encrypted with SQLCipher.
  /// The random key lives in [keyStore] (Android Keystore / iOS Keychain). An
  /// older unencrypted file is encrypted in place on first start. A [factory]
  /// (tests, desktop) opens a plain file as before.
  ///
  /// On iOS, [excludeFromBackup] defaults to calling the native AppDelegate
  /// channel so `bumi_agropastura.db` (plus `-wal` / `-shm`) are excluded from
  /// iCloud/iTunes backups. Tests can pass a custom callback to verify wiring.
  static Future<LocalDatabase> open({
    DatabaseFactory? factory,
    String? pathOverride,
    SecureKeyValueStore? keyStore,
    String? legacyOwner,
    Future<void> Function(String dbPath)? excludeFromBackup,
  }) async {
    final encrypted = factory == null;
    assert(!encrypted || keyStore != null, 'keyStore is needed to encrypt');
    final dbPath = pathOverride ??
        p.join(
          encrypted
              ? await cipher.getDatabasesPath()
              : await factory.getDatabasesPath(),
          'bumi_agropastura.db',
        );
    final options = OpenDatabaseOptions(
        version: schemaVersion,
        onUpgrade: (db, from, to) async {
          if (from < 2) await _upgradeToV2(db);
          if (from < 3) await _upgradeToV3(db);
          if (from < 4) await _upgradeToV4(db);
          // Rows from before belong to whoever signed in last on this phone.
          if (from < 5) await _upgradeToV5(db, legacyOwner ?? '');
          if (from < 6) await _upgradeToV6(db);
        },
        onCreate: (db, version) async {
          await db.execute('''
            CREATE TABLE sync_records (
              local_id        TEXT PRIMARY KEY,
              server_id       TEXT,
              tenant_id       TEXT NOT NULL,
              farm_id         TEXT NOT NULL,
              record_type     TEXT NOT NULL,
              payload_json    TEXT NOT NULL,
              created_at      TEXT NOT NULL,
              updated_at      TEXT NOT NULL,
              sync_status     TEXT NOT NULL,
              last_synced_at  TEXT,
              conflict_status TEXT NOT NULL DEFAULT 'none',
              conflict_detail TEXT,
              idempotency_key TEXT NOT NULL UNIQUE,
              retry_count     INTEGER NOT NULL DEFAULT 0,
              next_retry_at   TEXT,
              last_error      TEXT
            )
          ''');
          await db.execute(
            'CREATE INDEX ix_sync_status ON sync_records (sync_status, next_retry_at)',
          );
          await db.execute('''
            CREATE TABLE cached_farms (
              id              TEXT PRIMARY KEY,
              organization_id TEXT NOT NULL,
              code            TEXT NOT NULL,
              name            TEXT NOT NULL,
              timezone        TEXT NOT NULL,
              role            TEXT NOT NULL,
              scopes_json     TEXT NOT NULL,
              modules_json    TEXT NOT NULL,
              updated_at      TEXT NOT NULL
            )
          ''');
          await db.execute('''
            CREATE TABLE cached_zones (
              id         TEXT PRIMARY KEY,
              farm_id    TEXT NOT NULL,
              data_json  TEXT NOT NULL,
              updated_at TEXT NOT NULL
            )
          ''');
          await db.execute('''
            CREATE TABLE cached_alerts (
              id         TEXT PRIMARY KEY,
              farm_id    TEXT NOT NULL,
              status     TEXT NOT NULL,
              data_json  TEXT NOT NULL,
              updated_at TEXT NOT NULL
            )
          ''');
          await db.execute('''
            CREATE TABLE sync_cursors (
              farm_id   TEXT NOT NULL,
              resource  TEXT NOT NULL,
              cursor_ts TEXT NOT NULL,
              PRIMARY KEY (farm_id, resource)
            )
          ''');
          await db.execute('''
            CREATE TABLE attachment_queue (
              local_attachment_id  TEXT PRIMARY KEY,
              parent_local_id      TEXT NOT NULL,
              local_file_path      TEXT NOT NULL,
              mime_type            TEXT NOT NULL,
              byte_size            INTEGER NOT NULL,
              sha256               TEXT NOT NULL,
              upload_status        TEXT NOT NULL DEFAULT 'pending',
              server_attachment_id TEXT,
              retry_count          INTEGER NOT NULL DEFAULT 0,
              last_error           TEXT,
              created_at           TEXT NOT NULL
            )
          ''');
          await _upgradeToV2(db);
          await _upgradeToV3(db);
          await _upgradeToV4(db);
          await _upgradeToV5(db, '');
          await _upgradeToV6(db);
        },
    );
    final backupHook = excludeFromBackup ?? _excludeFromIosBackup;
    if (!encrypted) {
      final db = await factory.openDatabase(dbPath, options: options);
      await backupHook(dbPath);
      return _opened(db, legacyOwner);
    }
    final key = await _databaseKey(keyStore!);
    final db = await _openEncrypted(dbPath, key, options);
    await backupHook(dbPath);
    return _opened(db, legacyOwner);
  }

  static Future<LocalDatabase> _opened(Database db, String? legacyOwner) async {
    final local = LocalDatabase._(db)..owner = legacyOwner ?? '';
    try {
      await local.purgeAccepted(DateTime.now());
    } on DatabaseException catch (e) {
      // old rows can wait for the next start; the app must open
      debugPrint('cleanup of accepted records failed: $e');
    }
    return local;
  }

  /// No-op off iOS and in headless unit tests where the platform channel is absent.
  static Future<void> _excludeFromIosBackup(String dbPath) async {
    if (!Platform.isIOS || dbPath == inMemoryDatabasePath) return;
    try {
      await _backupChannel.invokeMethod<bool>(
        'excludeFromBackup',
        <String, Object>{'path': dbPath},
      );
    } on MissingPluginException {
      // Safe fallback if plugin registration has not run yet (e.g. unit tests).
    } on PlatformException {
      // Do not block opening the local database if the OS rejects the flag.
    }
  }

  static Future<String> _databaseKey(SecureKeyValueStore store) async {
    final saved = await store.read(OfflineSessionManager.dbKeyName);
    if (saved != null && saved.isNotEmpty) return saved;
    final rnd = Random.secure();
    final key = List.generate(
      32,
      (_) => rnd.nextInt(256).toRadixString(16).padLeft(2, '0'),
    ).join();
    await store.write(OfflineSessionManager.dbKeyName, key);
    return key;
  }

  static Future<Database> _openEncrypted(
    String path,
    String key,
    OpenDatabaseOptions options,
  ) async {
    Future<Database> openIt() async {
      final db = await cipher.openDatabase(
        path,
        password: key,
        version: options.version,
        onCreate: options.onCreate,
        onUpgrade: options.onUpgrade,
      );
      await db.rawQuery('SELECT count(*) FROM sqlite_master'); // key check
      return db;
    }

    if (await File(path).exists() && await isPlainFile(path)) {
      await _encryptInPlace(path, key);
    }
    try {
      return await openIt();
    } on DatabaseException catch (e) {
      // Never silently wipe an unreadable encrypted database: preserve a timestamped
      // backup copy first and record it so the UI warns the user.
      final src = File(path);
      if (await src.exists()) {
        final ts = DateTime.now().toUtc().millisecondsSinceEpoch;
        final backupPath = '$path.corrupt-$ts.bak';
        try {
          await src.copy(backupPath);
          lastRecoveryBackupPath = backupPath;
          lastRecoveryError = e.toString();
        } catch (_) {
          lastRecoveryBackupPath = path;
          lastRecoveryError = e.toString();
        }
      }
      await _deleteFiles(path);
      return openIt();
    }
  }

  /// Set when an unreadable SQLCipher file had to be backed up and recreated.
  static String? lastRecoveryBackupPath;
  static String? lastRecoveryError;

  static void clearRecoveryNotice() {
    lastRecoveryBackupPath = null;
    lastRecoveryError = null;
  }

  /// A plain SQLite file starts with this text; an encrypted one starts with
  /// random salt. Read the bytes rather than opening the file: after Back the
  /// process keeps the old connection, and the plugin hands it to any new open
  /// of the same path, so a read "without a key" would succeed.
  @visibleForTesting
  static Future<bool> isPlainFile(String path) async {
    const header = 'SQLite format 3\u0000';
    final file = await File(path).open();
    try {
      return listEquals(await file.read(header.length), header.codeUnits);
    } finally {
      await file.close();
    }
  }

  /// Copies every table into a new encrypted file, then swaps it in.
  static Future<void> _encryptInPlace(String path, String key) async {
    final tmp = '$path.enc';
    await _deleteFiles(tmp);
    final plain = await cipher.openDatabase(path);
    try {
      final version = await plain.getVersion();
      await plain.execute("ATTACH DATABASE '$tmp' AS encrypted KEY '$key'");
      await plain.rawQuery("SELECT sqlcipher_export('encrypted')");
      await plain.execute('PRAGMA encrypted.user_version = $version');
      await plain.execute('DETACH DATABASE encrypted');
    } finally {
      await plain.close();
    }
    await _deleteFiles(path);
    await File(tmp).rename(path);
  }

  static Future<void> _deleteFiles(String path) async {
    for (final suffix in ['', '-journal', '-wal', '-shm']) {
      final f = File('$path$suffix');
      if (await f.exists()) await f.delete();
    }
  }

  static Future<void> _upgradeToV2(Database db) async {
    await db.execute('''
      CREATE TABLE cached_docs (
        farm_id   TEXT NOT NULL,
        kind      TEXT NOT NULL,
        id        TEXT NOT NULL,
        data_json TEXT NOT NULL,
        PRIMARY KEY (farm_id, kind, id)
      )
    ''');
    await db.execute(
      "ALTER TABLE attachment_queue ADD COLUMN farm_id TEXT NOT NULL DEFAULT ''",
    );
    await db.execute(
      "ALTER TABLE attachment_queue ADD COLUMN subject_type TEXT NOT NULL DEFAULT ''",
    );
  }

  static Future<void> _upgradeToV5(Database db, String legacyOwner) async {
    for (final table in ['sync_records', 'attachment_queue']) {
      final columns = await db.rawQuery('PRAGMA table_info($table)');
      if (columns.isEmpty || columns.any((c) => c['name'] == 'user_id')) continue;
      await db.execute("ALTER TABLE $table ADD COLUMN user_id TEXT NOT NULL DEFAULT ''");
      await db.update(table, {'user_id': legacyOwner});
    }
    await db.update('cached_docs', {'kind': 'fire_patrol:$legacyOwner'}, where: "kind = 'fire_patrol'");
    if ((await db.rawQuery('PRAGMA table_info(sync_records)')).isNotEmpty) {
      await db.execute('CREATE INDEX IF NOT EXISTS ix_sync_owner ON sync_records (user_id, sync_status)');
    }
  }

  /// Small choices that outlive a sign-out (language, last farm per person).
  static Future<void> _upgradeToV4(Database db) async {
    await db.execute('''
      CREATE TABLE IF NOT EXISTS app_settings (
        key   TEXT PRIMARY KEY,
        value TEXT NOT NULL
      )
    ''');
  }

  /// Not touched by [clearAll]: these are preferences, not farm data.
  Future<String?> getSetting(String key) async {
    final rows = await _db.query(
      'app_settings',
      where: 'key = ?',
      whereArgs: [key],
      limit: 1,
    );
    return rows.isEmpty ? null : rows.first['value'] as String;
  }

  Future<void> setSetting(String key, String value) async {
    await _db.insert(
      'app_settings',
      {'key': key, 'value': value},
      conflictAlgorithm: ConflictAlgorithm.replace,
    );
  }

  Future<void> deleteSetting(String key) async {
    await _db.delete('app_settings', where: 'key = ?', whereArgs: [key]);
  }

  /// Removes every setting whose key starts with [prefix] (form drafts on sign-out).
  Future<void> deleteSettingsWithPrefix(String prefix) async {
    await _db.delete(
      'app_settings',
      where: 'substr(key, 1, ?) = ?',
      whereArgs: [prefix.length, prefix],
    );
  }

  /// This person's mutations the server accepted since [since], newest first.
  Future<List<SyncRecord>> syncedRecords({required DateTime since}) async {
    final rows = await _db.query(
      'sync_records',
      where: "sync_status = 'synced' AND user_id = ? AND last_synced_at >= ?",
      whereArgs: [owner, since.toUtc().toIso8601String()],
      orderBy: 'last_synced_at DESC',
    );
    return rows.map(SyncRecord.fromRow).toList();
  }

  /// Crop treatments the server accepted, whoever recorded them on this phone and however long ago (up to
  /// [acceptedRetention]): a long re-entry interval outlasts the two days of sent work.
  Future<List<SyncRecord>> syncedTreatments() async {
    final rows = await _db.query('sync_records', where: "sync_status = 'synced' AND record_type = 'crop_treatment'");
    return rows.map(SyncRecord.fromRow).toList();
  }

  static Future<void> _upgradeToV3(Database db) async {
    await db.execute('''
      CREATE TABLE cached_weather_forecasts (
        farm_id       TEXT NOT NULL,
        forecast_date TEXT NOT NULL,
        payload_json  TEXT NOT NULL,
        fetched_at    TEXT,
        synced_at     TEXT NOT NULL,
        PRIMARY KEY (farm_id, forecast_date)
      )
    ''');
  }

  static Future<void> _upgradeToV6(Database db) async {
    await db.execute('''
      CREATE TABLE IF NOT EXISTS cached_weather_hourly (
        farm_id       TEXT NOT NULL,
        forecast_hour TEXT NOT NULL,
        payload_json  TEXT NOT NULL,
        fetched_at    TEXT,
        synced_at     TEXT NOT NULL,
        PRIMARY KEY (farm_id, forecast_hour)
      )
    ''');
  }

  /// Replaces the farm's cached daily and hourly forecast. A farm without coordinates is kept as one row with an empty date.
  Future<void> cacheForecast(String farmId, Map<String, Object?> response, DateTime syncedAt) async {
    final located = response['hasCoordinates'] == true;
    final days = located ? (response['days'] as List<Object?>? ?? const []) : const <Object?>[];
    final hours = located ? (response['hours'] as List<Object?>? ?? const []) : const <Object?>[];
    final fetchedAt = response['fetchedAt'] as String?;
    final syncedIso = syncedAt.toIso8601String();
    Map<String, Object?> row(String date, Object? payload) => {
      'farm_id': farmId,
      'forecast_date': date,
      'payload_json': jsonEncode(payload),
      'fetched_at': fetchedAt,
      'synced_at': syncedIso,
    };
    await _db.transaction((txn) async {
      await txn.delete('cached_weather_forecasts', where: 'farm_id = ?', whereArgs: [farmId]);
      await txn.delete('cached_weather_hourly', where: 'farm_id = ?', whereArgs: [farmId]);
      if (!located) await txn.insert('cached_weather_forecasts', row('', const <String, Object?>{}));
      for (final d in days) {
        await txn.insert('cached_weather_forecasts', row((d! as Map)['date'] as String, d));
      }
      for (final h in hours) {
        final hourMap = h! as Map;
        await txn.insert('cached_weather_hourly', {
          'farm_id': farmId,
          'forecast_hour': hourMap['time'] as String,
          'payload_json': jsonEncode(hourMap),
          'fetched_at': fetchedAt,
          'synced_at': syncedIso,
        });
      }
    });
  }

  /// Null when nothing was ever pulled for the farm.
  Future<WeatherCache?> readForecast(String farmId) async {
    final rows = await _db.query(
      'cached_weather_forecasts',
      where: 'farm_id = ?',
      whereArgs: [farmId],
      orderBy: 'forecast_date ASC',
    );
    if (rows.isEmpty) return null;
    final located = rows.first['forecast_date'] != '';
    final hourRows = located
        ? await _db.query(
            'cached_weather_hourly',
            where: 'farm_id = ?',
            whereArgs: [farmId],
            orderBy: 'forecast_hour ASC',
          )
        : const <Map<String, Object?>>[];
    return WeatherCache(
      farmId: farmId,
      hasCoordinates: located,
      days: located
          ? rows
                .map((r) => WeatherDay.fromJson(
                      Map<String, Object?>.from(jsonDecode(r['payload_json']! as String) as Map),
                    ))
                .toList()
          : const [],
      hours: located
          ? hourRows
                .map((r) => WeatherHour.fromJson(
                      Map<String, Object?>.from(jsonDecode(r['payload_json']! as String) as Map),
                    ))
                .toList()
          : const [],
      syncedAt: DateTime.parse(rows.first['synced_at']! as String),
    );
  }

  /// Replaces the cached server list of one kind (work orders, templates).
  Future<void> cacheDocs(String farmId, String kind, List<Map<String, Object?>> docs) async {
    final batch = _db.batch();
    batch.delete('cached_docs', where: 'farm_id = ? AND kind = ?', whereArgs: [farmId, kind]);
    for (final d in docs) {
      batch.insert('cached_docs', {
        'farm_id': farmId,
        'kind': kind,
        'id': d['id']! as String,
        'data_json': jsonEncode(d),
      });
    }
    _forget((farmId, kind));
    try {
      await batch.commit(noResult: true);
    } finally {
      _forget((farmId, kind));
    }
  }

  /// Server order is preserved.
  Future<List<Map<String, Object?>>> readDocs(String farmId, String kind) =>
      _remembered((farmId, kind), () => _readDocRows(farmId, kind));

  Future<List<Map<String, Object?>>> _readDocRows(String farmId, String kind) async {
    final rows = await _db.query(
      'cached_docs',
      where: 'farm_id = ? AND kind = ?',
      whereArgs: [farmId, kind],
      orderBy: 'rowid',
    );
    return rows
        .map((r) => Map<String, Object?>.from(jsonDecode(r['data_json']! as String) as Map))
        .toList();
  }

  /// Every mutation not yet accepted by the server, oldest first.
  Future<List<SyncRecord>> unsyncedRecords({String? userId}) async {
    final rows = await _db.query(
      'sync_records',
      where: "sync_status != 'synced' AND user_id = ?",
      whereArgs: [userId ?? owner],
      orderBy: 'created_at ASC, rowid ASC',
    );
    return rows.map(SyncRecord.fromRow).toList();
  }

  /// Drops a mutation the server refused OR a repeatedly failing retryable record
  /// after the user explicitly chooses to discard it.
  Future<void> discardRecord(String localId) async {
    await _db.delete(
      'sync_records',
      where: "local_id = ? AND (sync_status = 'conflict' OR retry_count >= 1)",
      whereArgs: [localId],
    );
  }

  /// Resets retry backoff timers so a manual "Sync now" attempts waiting items immediately.
  Future<void> resetRetryBackoff({String? userId}) async {
    await _db.update(
      'sync_records',
      {'next_retry_at': null},
      where: "sync_status = 'pending' AND user_id = ?",
      whereArgs: [userId ?? owner],
    );
  }

  Future<void> enqueueAttachment(PendingAttachment a) async {
    await _db.insert('attachment_queue', {
      ...a.toRow(),
      if (a.userId.isEmpty) 'user_id': owner,
    });
  }

  Future<List<PendingAttachment>> pendingAttachments({String? userId}) async {
    final rows = await _db.query(
      'attachment_queue',
      where: "upload_status != 'uploaded' AND user_id = ?",
      whereArgs: [userId ?? owner],
      orderBy: 'created_at ASC',
    );
    return rows.map(PendingAttachment.fromRow).toList();
  }

  Future<void> markAttachment(String id, String status, {String? error}) async {
    await _db.update(
      'attachment_queue',
      {'upload_status': status, 'last_error': error},
      where: 'local_attachment_id = ?',
      whereArgs: [id],
    );
  }

  /// How long the phone keeps what the server accepted. The Work screen shows the last two days.
  static const acceptedRetention = Duration(days: 30);

  /// Removes everyone's accepted records and uploaded photo rows older than [acceptedRetention] and returns how
  /// many went. Unsent, refused and conflicting entries are never removed here.
  Future<int> purgeAccepted(DateTime now) async {
    final before = now.subtract(acceptedRetention).toUtc().toIso8601String();
    final records = await _db.delete(
      'sync_records',
      where: "sync_status = 'synced' AND last_synced_at < ?",
      whereArgs: [before],
    );
    final photos = await _db.delete(
      'attachment_queue',
      where: "upload_status = 'uploaded' AND created_at < ?",
      whereArgs: [before],
    );
    return records + photos;
  }

  /// Photos of a record that is sent again under a new id follow it.
  Future<void> moveAttachments(String fromSubjectId, String toSubjectId) async {
    await _db.update(
      'attachment_queue',
      {'parent_local_id': toSubjectId},
      where: 'parent_local_id = ?',
      whereArgs: [fromSubjectId],
    );
  }

  Future<void> discardAttachment(String id) async {
    await _db.delete('attachment_queue', where: 'local_attachment_id = ?', whereArgs: [id]);
  }

  Future<void> enqueue(SyncRecord record) async {
    await _db.insert(
      'sync_records',
      {...record.toRow(), if (record.userId.isEmpty) 'user_id': owner},
      conflictAlgorithm: ConflictAlgorithm.abort,
    );
  }

  Future<List<SyncRecord>> pendingRecords({required DateTime now, String? userId}) async {
    final nowIso = now.toUtc().toIso8601String();
    final rows = await _db.query(
      'sync_records',
      where: "sync_status IN ('pending','failed') AND (next_retry_at IS NULL OR next_retry_at <= ?) AND user_id = ?",
      whereArgs: [nowIso, userId ?? owner],
      orderBy: 'created_at ASC',
    );
    return rows.map(SyncRecord.fromRow).toList();
  }

  Future<SyncRecord?> getRecord(String localId) async {
    final rows = await _db.query(
      'sync_records',
      where: 'local_id = ?',
      whereArgs: [localId],
      limit: 1,
    );
    return rows.isEmpty ? null : SyncRecord.fromRow(rows.first);
  }

  Future<void> markSynced({
    required String localId,
    String? serverId,
    required DateTime syncedAt,
  }) async {
    await _db.update(
      'sync_records',
      {
        'server_id': serverId,
        'sync_status': 'synced',
        'conflict_status': 'none',
        'conflict_detail': null,
        'last_synced_at': syncedAt.toUtc().toIso8601String(),
        'updated_at': syncedAt.toUtc().toIso8601String(),
        'last_error': null,
        'next_retry_at': null,
      },
      where: 'local_id = ?',
      whereArgs: [localId],
    );
  }

  Future<void> markRetry({
    required String localId,
    required int retryCount,
    required DateTime nextRetryAt,
    required String error,
    required DateTime now,
  }) async {
    await _db.update(
      'sync_records',
      {
        'sync_status': 'failed',
        'conflict_status': 'none',
        'conflict_detail': null,
        'retry_count': retryCount,
        'next_retry_at': nextRetryAt.toUtc().toIso8601String(),
        'last_error': error,
        'updated_at': now.toUtc().toIso8601String(),
      },
      where: 'local_id = ?',
      whereArgs: [localId],
    );
  }

  Future<void> markConflict({
    required String localId,
    required String conflictStatus,
    required String detail,
    required DateTime now,
  }) async {
    await _db.update(
      'sync_records',
      {
        'sync_status': 'conflict',
        'conflict_status': conflictStatus,
        'conflict_detail': detail,
        'last_error': detail,
        'next_retry_at': null,
        'updated_at': now.toUtc().toIso8601String(),
      },
      where: 'local_id = ?',
      whereArgs: [localId],
    );
  }

  Future<int> unsyncedCount() => _count("sync_status != 'synced'", "upload_status != 'uploaded'", '=');

  Future<int> conflictCount() => _count("sync_status = 'conflict'", "upload_status = 'rejected'", '=');

  /// Unsent work of other people on this phone. Only the number is ever shown.
  Future<int> othersUnsyncedCount() => _count("sync_status != 'synced'", "upload_status != 'uploaded'", '!=');

  Future<int> _count(String records, String files, String who) async {
    final res = await _db.rawQuery(
      'SELECT (SELECT COUNT(*) FROM sync_records WHERE $records AND user_id $who ?) + '
      '(SELECT COUNT(*) FROM attachment_queue WHERE $files AND user_id $who ?) AS cnt',
      [owner, owner],
    );
    return Sqflite.firstIntValue(res) ?? 0;
  }

  Future<void> cacheFarms(List<Map<String, Object?>> rows) async {
    final batch = _db.batch();
    batch.delete('cached_farms');
    for (final r in rows) {
      batch.insert('cached_farms', r, conflictAlgorithm: ConflictAlgorithm.replace);
    }
    await batch.commit(noResult: true);
  }

  Future<List<Map<String, Object?>>> readCachedFarms() => _db.query('cached_farms', orderBy: 'name ASC');

  Future<void> cacheZones(String farmId, List<Map<String, Object?>> zones, DateTime now) async {
    final batch = _db.batch();
    batch.delete('cached_zones', where: 'farm_id = ?', whereArgs: [farmId]);
    for (final z in zones) {
      batch.insert('cached_zones', {
        'id': z['id']! as String,
        'farm_id': farmId,
        'data_json': jsonEncode(z),
        'updated_at': now.toUtc().toIso8601String(),
      });
    }
    _forget((farmId, _zonesKind));
    try {
      await batch.commit(noResult: true);
    } finally {
      _forget((farmId, _zonesKind));
    }
  }

  Future<List<Map<String, Object?>>> readCachedZones(String farmId) =>
      _remembered((farmId, _zonesKind), () => _readZoneRows(farmId));

  Future<List<Map<String, Object?>>> _readZoneRows(String farmId) async {
    final rows = await _db.query('cached_zones', where: 'farm_id = ?', whereArgs: [farmId]);
    return rows
        .map((r) => Map<String, Object?>.from(jsonDecode(r['data_json']! as String) as Map<String, dynamic>))
        .toList();
  }

  Future<void> upsertAlerts(String farmId, List<Map<String, Object?>> alerts, DateTime now) async {
    final batch = _db.batch();
    for (final a in alerts) {
      batch.insert(
        'cached_alerts',
        {
          'id': a['id']! as String,
          'farm_id': farmId,
          'status': a['status']! as String,
          'data_json': jsonEncode(a),
          'updated_at': now.toUtc().toIso8601String(),
        },
        conflictAlgorithm: ConflictAlgorithm.replace,
      );
    }
    await batch.commit(noResult: true);
  }

  /// The server's open list is the truth: an alert closed elsewhere disappears here too.
  Future<void> replaceAlerts(String farmId, List<Map<String, Object?>> alerts, DateTime now) async {
    await _db.transaction((txn) async {
      await txn.delete('cached_alerts', where: 'farm_id = ?', whereArgs: [farmId]);
      for (final a in alerts) {
        await txn.insert('cached_alerts', {
          'id': a['id']! as String,
          'farm_id': farmId,
          'status': a['status']! as String,
          'data_json': jsonEncode(a),
          'updated_at': now.toUtc().toIso8601String(),
        }, conflictAlgorithm: ConflictAlgorithm.replace);
      }
    });
  }

  Future<List<Map<String, Object?>>> readCachedAlerts(String farmId) async {
    final rows = await _db.query('cached_alerts', where: 'farm_id = ?', whereArgs: [farmId]);
    return rows
        .map((r) => Map<String, Object?>.from(jsonDecode(r['data_json']! as String) as Map<String, dynamic>))
        .toList();
  }

  Future<String?> getCursor(String farmId, String resource) async {
    final rows = await _db.query(
      'sync_cursors',
      where: 'farm_id = ? AND resource = ?',
      whereArgs: [farmId, resource],
      limit: 1,
    );
    return rows.isEmpty ? null : rows.first['cursor_ts'] as String?;
  }

  Future<void> setCursor(String farmId, String resource, String cursorTs) async {
    await _db.insert(
      'sync_cursors',
      {'farm_id': farmId, 'resource': resource, 'cursor_ts': cursorTs},
      conflictAlgorithm: ConflictAlgorithm.replace,
    );
  }

  /// The folder the database is in; downloaded files sit beside it.
  String get directory => p.dirname(_db.path);

  /// Drops what was downloaded. Queued records, photos and open patrols stay for their owner.
  Future<void> clearCaches() async {
    _forgetAll();
    await _db.transaction((txn) async {
      for (final table in [
        'cached_farms',
        'cached_zones',
        'cached_alerts',
        'sync_cursors',
        'cached_weather_forecasts',
        'cached_weather_hourly',
      ]) {
        await txn.delete(table);
      }
      await txn.delete('cached_docs', where: "kind NOT LIKE 'fire_patrol:%'");
      await txn.delete('app_settings', where: "key LIKE 'synced:%'");
    });
    _forgetAll();
    // Next to the database file, so the folder follows the factory that opened it.
    if (_db.path == inMemoryDatabasePath) return;
    // trip_photos is where an older version of the app kept them
    for (final name in ['attachment_cache', 'trip_photos', 'map_packs']) {
      final dir = Directory(p.join(directory, name));
      if (await dir.exists()) await dir.delete(recursive: true);
    }
  }

  /// Deletes this person's unsent work and returns the photo files to remove.
  Future<List<String>> deleteOwnQueue() async {
    final files = [for (final a in await pendingAttachments()) a.filePath];
    await _db.delete('sync_records', where: 'user_id = ?', whereArgs: [owner]);
    await _db.delete('attachment_queue', where: 'user_id = ?', whereArgs: [owner]);
    await _db.delete('cached_docs', where: 'kind = ?', whereArgs: ['fire_patrol:$owner']);
    _forgetAll();
    return files;
  }

  /// Everything, everyone's. Only for tests and a full reset.
  Future<void> clearAll() async {
    await clearCaches();
    await _db.delete('sync_records');
    await _db.delete('attachment_queue');
    await _db.delete('cached_docs');
    _forgetAll();
  }

  Future<void> close() => _db.close();
}
