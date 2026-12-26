import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/auth/offline_session_manager.dart';
import '../../core/config/app_config.dart';
import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';
import '../../core/network/api_models.dart';
import '../../core/network/weather_models.dart';
import '../../core/push/push_service.dart';

final secureStoreProvider = Provider<SecureKeyValueStore>(
  (ref) => FlutterSecureKeyValueStore(),
);

final offlineSessionManagerProvider = Provider<OfflineSessionManager>(
  (ref) => OfflineSessionManager(
    store: ref.watch(secureStoreProvider),
    graceHours: AppConfig.offlineShiftGraceHours,
  ),
);

/// The app offers the PIN screen once per start; after that sign-in stays put.
final startupPinOfferedProvider = StateProvider<bool>((ref) => false);

final localDatabaseProvider = FutureProvider<LocalDatabase>(
  (ref) => LocalDatabase.open(keyStore: ref.read(secureStoreProvider)),
);

class SessionState {
  const SessionState({
    this.isAuthenticated = false,
    this.isOfflineUnlocked = false,
    this.isOnline = true,
    this.authRefreshRequired = false,
    this.userId,
    this.farms = const [],
    this.activeFarmId,
    this.alerts = const [],
    this.zonesCount = 0,
    this.queuedCount = 0,
    this.conflictCount = 0,
    this.lastSyncedAt,
    this.syncFailed = false,
    this.locale = const Locale('id'),
    this.weather,
  });

  final bool isAuthenticated;
  final bool isOfflineUnlocked;
  final bool isOnline;
  final bool authRefreshRequired;
  final String? userId;
  final List<BootstrapFarm> farms;
  final String? activeFarmId;
  final List<AlertItem> alerts;
  final int zonesCount;
  final int queuedCount;
  final int conflictCount;
  final DateTime? lastSyncedAt;
  final bool syncFailed;
  final Locale locale;
  /// Last forecast loaded from the cache; check its farmId against [activeFarm].
  final WeatherCache? weather;

  BootstrapFarm? get activeFarm {
    if (farms.isEmpty) return null;
    for (final f in farms) {
      if (f.id == activeFarmId) return f;
    }
    return farms.first;
  }

  SessionState copyWith({
    bool? isAuthenticated,
    bool? isOfflineUnlocked,
    bool? isOnline,
    bool? authRefreshRequired,
    String? userId,
    List<BootstrapFarm>? farms,
    String? activeFarmId,
    List<AlertItem>? alerts,
    int? zonesCount,
    int? queuedCount,
    int? conflictCount,
    DateTime? lastSyncedAt,
    bool? syncFailed,
    Locale? locale,
    WeatherCache? weather,
  }) => SessionState(
    isAuthenticated: isAuthenticated ?? this.isAuthenticated,
    isOfflineUnlocked: isOfflineUnlocked ?? this.isOfflineUnlocked,
    isOnline: isOnline ?? this.isOnline,
    authRefreshRequired: authRefreshRequired ?? this.authRefreshRequired,
    userId: userId ?? this.userId,
    farms: farms ?? this.farms,
    activeFarmId: activeFarmId ?? this.activeFarmId,
    alerts: alerts ?? this.alerts,
    zonesCount: zonesCount ?? this.zonesCount,
    queuedCount: queuedCount ?? this.queuedCount,
    conflictCount: conflictCount ?? this.conflictCount,
    lastSyncedAt: lastSyncedAt ?? this.lastSyncedAt,
    syncFailed: syncFailed ?? this.syncFailed,
    locale: locale ?? this.locale,
    weather: weather ?? this.weather,
  );
}

class SessionController extends StateNotifier<SessionState> {
  SessionController(this._ref) : super(const SessionState()) {
    unawaited(_restoreLocale());
  }

  static const _kLocale = 'locale';
  static String _farmKey(String userId) => 'farm:$userId';

  /// The language the person picked last time, if any.
  Future<Locale?> _savedLocale() async {
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      final code = await db.getSetting(_kLocale);
      return code == 'id' || code == 'en' ? Locale(code!) : null;
    } catch (_) {
      return null;
    }
  }

  Future<void> _restoreLocale() async {
    final saved = await _savedLocale();
    if (saved != null && mounted) state = state.copyWith(locale: saved);
  }

  Future<void> _saveSetting(String key, String value) async {
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      await db.setSetting(key, value);
    } catch (_) {
      // A preference that cannot be saved must never break the screen.
    }
  }

  /// The farm this person had open last time, if they may still use it.
  Future<String?> _rememberedFarm(String userId, List<BootstrapFarm> farms) async {
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      final id = await db.getSetting(_farmKey(userId));
      return id != null && farms.any((f) => f.id == id) ? id : null;
    } catch (_) {
      return null;
    }
  }

  final Ref _ref;
  String? _accessToken;
  DateTime? _tokenExpiresAt;

  ApiClient get apiClient => ApiClient(
    tokenProvider: () async => _accessToken,
  );

  /// Signs in through the backend auth proxy so mobile never contacts Supabase.
  Future<void> signInWithPassword({
    required String email,
    required String password,
  }) async {
    final res = await apiClient.login(email: email, password: password);
    await completeOnlineSignIn(
      accessToken: res.accessToken,
      userId: res.userId,
      refreshToken: res.refreshToken,
      expiresIn: res.expiresIn,
    );
  }

  /// True only when a JWT for the signed-in user is ready to send.
  /// After an offline PIN unlock this exchanges the stored refresh token
  /// through the backend `/auth/refresh` endpoint.
  Future<bool> ensureFreshToken() async {
    final now = DateTime.now();
    if (_accessToken != null &&
        _tokenExpiresAt != null &&
        _tokenExpiresAt!.isAfter(now.add(const Duration(seconds: 30)))) {
      return true;
    }
    try {
      final mgr = _ref.read(offlineSessionManagerProvider);
      final refreshToken = await mgr.readRefreshToken();
      if (refreshToken == null) return _accessToken != null;
      final res = await apiClient.refreshAuth(refreshToken);
      if (state.userId != null && res.userId != state.userId) return false;
      _accessToken = res.accessToken;
      _tokenExpiresAt = now.add(Duration(seconds: res.expiresIn));
      await mgr.saveRefreshToken(res.refreshToken);
      state = state.copyWith(authRefreshRequired: false);
      return true;
    } catch (_) {
      return false;
    }
  }

  Future<void> refreshCounts() async {
    final db = await _ref.read(localDatabaseProvider.future);
    state = state.copyWith(
      queuedCount: await db.unsyncedCount(),
      conflictCount: await db.conflictCount(),
    );
  }

  void toggleLocale() {
    final next = state.locale.languageCode == 'id'
        ? const Locale('en')
        : const Locale('id');
    state = state.copyWith(locale: next);
    unawaited(_saveSetting(_kLocale, next.languageCode));
  }

  void setOnline(bool online) {
    state = state.copyWith(isOnline: online);
  }

  void recordSyncResult({required bool success, DateTime? at}) {
    state = state.copyWith(
      syncFailed: !success,
      isOnline: success ? true : state.isOnline,
      lastSyncedAt: success ? (at ?? DateTime.now()) : state.lastSyncedAt,
    );
  }

  void selectFarm(String farmId) {
    state = state.copyWith(activeFarmId: farmId);
    final userId = state.userId;
    if (userId != null) unawaited(_saveSetting(_farmKey(userId), farmId));
    _loadCachedFarmData(farmId);
  }

  Future<void> completeOnlineSignIn({
    required String accessToken,
    required String userId,
    String? refreshToken,
    int expiresIn = 3600,
  }) async {
    _accessToken = accessToken;
    _tokenExpiresAt = DateTime.now().add(Duration(seconds: expiresIn));
    final mgr = _ref.read(offlineSessionManagerProvider);
    await mgr.recordOnlineAuth(userId: userId, now: DateTime.now());
    if (refreshToken != null) await mgr.saveRefreshToken(refreshToken);

    final boot = await apiClient.bootstrap();
    final db = await _ref.read(localDatabaseProvider.future);
    final nowIso = DateTime.now().toUtc().toIso8601String();
    await db.cacheFarms(
      boot.farms
          .map(
            (f) => {
              'id': f.id,
              'organization_id': f.organizationId,
              'code': f.code,
              'name': f.name,
              'timezone': f.timezone,
              'role': f.role,
              'scopes_json': jsonEncode(f.scopes),
              'modules_json': jsonEncode(f.enabledModules),
              'updated_at': nowIso,
            },
          )
          .toList(),
    );

    final activeId =
        await _rememberedFarm(boot.userId, boot.farms) ??
        (boot.farms.isEmpty ? null : boot.farms.first.id);
    // The server language only decides the first time; a later pick wins.
    final locale = await _savedLocale() ?? Locale(boot.defaultLocale);
    state = state.copyWith(
      isAuthenticated: true,
      isOfflineUnlocked: false,
      isOnline: true,
      authRefreshRequired: false,
      userId: boot.userId,
      farms: boot.farms,
      activeFarmId: activeId,
      locale: locale,
      queuedCount: await db.unsyncedCount(),
      conflictCount: await db.conflictCount(),
    );

    unawaited(_ref.read(pushControllerProvider.notifier).onSignedIn());

    if (activeId != null) {
      await refreshActiveFarmOnline(activeId);
    }
  }

  Future<void> completeOfflineUnlock() async {
    final mgr = _ref.read(offlineSessionManagerProvider);
    final userId = await mgr.cachedUserId();
    final db = await _ref.read(localDatabaseProvider.future);
    final cachedFarmRows = await db.readCachedFarms();
    final farms = cachedFarmRows
        .map(
          (r) => BootstrapFarm(
            id: r['id']! as String,
            organizationId: r['organization_id']! as String,
            code: r['code']! as String,
            name: r['name']! as String,
            timezone: r['timezone']! as String,
            role: r['role']! as String,
            scopes: (jsonDecode(r['scopes_json']! as String) as List<dynamic>)
                .map((e) => e.toString())
                .toList(),
            enabledModules: (jsonDecode(r['modules_json']! as String)
                    as Map<String, dynamic>)
                .map((k, v) => MapEntry(k, v == true)),
          ),
        )
        .toList();
    final activeId =
        (userId == null ? null : await _rememberedFarm(userId, farms)) ??
        (farms.isEmpty ? null : farms.first.id);
    state = state.copyWith(
      isAuthenticated: true,
      isOfflineUnlocked: true,
      isOnline: false,
      authRefreshRequired: true,
      userId: userId,
      farms: farms,
      activeFarmId: activeId,
      queuedCount: await db.unsyncedCount(),
      conflictCount: await db.conflictCount(),
    );
    if (activeId != null) {
      await _loadCachedFarmData(activeId);
    }
  }

  Future<void> refreshActiveFarmOnline(String farmId) async {
    if (_accessToken == null || _accessToken!.isEmpty) return;
    final db = await _ref.read(localDatabaseProvider.future);
    final now = DateTime.now().toUtc();
    final zones = await apiClient.zones(farmId);
    final cursor = await db.getCursor(farmId, 'alerts');
    final alerts = await apiClient.alerts(farmId, updatedSince: cursor);
    await db.cacheZones(farmId, zones, now);
    await db.upsertAlerts(
      farmId,
      alerts.map((a) => a.toJson()).toList(),
      now,
    );
    await db.setCursor(farmId, 'alerts', now.toIso8601String());
    state = state.copyWith(lastSyncedAt: DateTime.now(), syncFailed: false);
    await _loadCachedFarmData(farmId);
    await refreshWeather(farmId);
  }

  /// The forecast is a convenience: a failure keeps the cached one and never fails a sync.
  Future<void> refreshWeather(String farmId) async {
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      await db.cacheForecast(farmId, await apiClient.weatherForecast(farmId), DateTime.now().toUtc());
      state = state.copyWith(weather: await db.readForecast(farmId));
    } catch (_) {
      // keep what is cached
    }
  }

  Future<void> _loadCachedFarmData(String farmId) async {
    final db = await _ref.read(localDatabaseProvider.future);
    final zones = await db.readCachedZones(farmId);
    final alertRows = await db.readCachedAlerts(farmId);
    final alerts = alertRows
        .map((r) => AlertItem.fromJson(Map<String, dynamic>.from(r)))
        .where((a) => a.status != 'RESOLVED')
        .toList();
    state = state.copyWith(
      zonesCount: zones.length,
      alerts: alerts,
      weather: await db.readForecast(farmId),
      queuedCount: await db.unsyncedCount(),
      conflictCount: await db.conflictCount(),
    );
  }

  Future<void> acknowledgeAlert(String alertId, {String? reason}) async {
    final farm = state.activeFarm;
    if (farm == null) return;
    final updated = await apiClient.acknowledgeAlert(
      farm.id,
      alertId,
      reason: reason,
    );
    final db = await _ref.read(localDatabaseProvider.future);
    await db.upsertAlerts(farm.id, [updated.toJson()], DateTime.now().toUtc());
    await _loadCachedFarmData(farm.id);
  }

  Future<void> resolveAlert(String alertId, {required String reason}) async {
    final farm = state.activeFarm;
    if (farm == null) return;
    final updated = await apiClient.resolveAlert(
      farm.id,
      alertId,
      reason: reason,
    );
    final db = await _ref.read(localDatabaseProvider.future);
    await db.upsertAlerts(farm.id, [updated.toJson()], DateTime.now().toUtc());
    await _loadCachedFarmData(farm.id);
  }

  Future<int> unsyncedCount() async {
    final db = await _ref.read(localDatabaseProvider.future);
    return db.unsyncedCount();
  }

  /// Drops the backend/Supabase session so a copied refresh token stops
  /// working. Best effort: with no signal the server call fails, and the
  /// local tokens are still wiped by [OfflineSessionManager.wipeSession].
  Future<void> _endBackendSession() async {
    final token = _accessToken;
    if (token == null || token.isEmpty) return;
    try {
      await apiClient.logout(token);
    } catch (_) {}
  }

  Future<void> confirmSignOutAndWipe() async {
    // Before the token goes, so the server can still drop this phone.
    await _ref.read(pushControllerProvider.notifier).signOut();
    await _endBackendSession();
    _accessToken = null;
    _tokenExpiresAt = null;
    final db = await _ref.read(localDatabaseProvider.future);
    for (final a in await db.pendingAttachments()) {
      final file = File(a.filePath);
      if (file.existsSync()) file.deleteSync();
    }
    await db.clearAll();
    await _ref.read(offlineSessionManagerProvider).wipeSession();
    // Language is a preference: it stays after sign-out.
    state = SessionState(locale: state.locale);
  }
}

final sessionControllerProvider =
    StateNotifierProvider<SessionController, SessionState>(
  (ref) => SessionController(ref),
);
