import 'dart:convert';

import 'package:path/path.dart' as p;
import 'package:sqflite/sqflite.dart';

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
  });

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
  );
}

/// Local SQLite store with explicit sync metadata, caches, cursors, and attachment queue.
class LocalDatabase {
  LocalDatabase._(this._db);

  final Database _db;
  static const int schemaVersion = 1;

  static Future<LocalDatabase> open({
    DatabaseFactory? factory,
    String? pathOverride,
  }) async {
    final dbFactory = factory ?? databaseFactory;
    final dbPath = pathOverride ??
        p.join(await dbFactory.getDatabasesPath(), 'bumi_agropastura.db');
    final db = await dbFactory.openDatabase(
      dbPath,
      options: OpenDatabaseOptions(
        version: schemaVersion,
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
        },
      ),
    );
    return LocalDatabase._(db);
  }

  Future<void> enqueue(SyncRecord record) async {
    await _db.insert(
      'sync_records',
      record.toRow(),
      conflictAlgorithm: ConflictAlgorithm.abort,
    );
  }

  Future<List<SyncRecord>> pendingRecords({required DateTime now}) async {
    final nowIso = now.toUtc().toIso8601String();
    final rows = await _db.query(
      'sync_records',
      where: "sync_status IN ('pending','failed') AND (next_retry_at IS NULL OR next_retry_at <= ?)",
      whereArgs: [nowIso],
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

  Future<int> unsyncedCount() async {
    final res = await _db.rawQuery(
      "SELECT COUNT(*) AS cnt FROM sync_records WHERE sync_status != 'synced'",
    );
    return Sqflite.firstIntValue(res) ?? 0;
  }

  Future<int> conflictCount() async {
    final res = await _db.rawQuery(
      "SELECT COUNT(*) AS cnt FROM sync_records WHERE sync_status = 'conflict'",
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
    await batch.commit(noResult: true);
  }

  Future<List<Map<String, Object?>>> readCachedZones(String farmId) async {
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

  /// Wipes all cached farm data, sync queue, cursors, and attachments (only after logout confirmation).
  Future<void> clearAll() async {
    await _db.transaction((txn) async {
      await txn.delete('sync_records');
      await txn.delete('cached_farms');
      await txn.delete('cached_zones');
      await txn.delete('cached_alerts');
      await txn.delete('sync_cursors');
      await txn.delete('attachment_queue');
    });
  }

  Future<void> close() => _db.close();
}
