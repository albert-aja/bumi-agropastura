import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/auth/offline_session_manager.dart';
import '../../core/config/app_config.dart';
import '../../core/db/form_draft_store.dart';
import '../../core/db/local_database.dart';
import '../../core/network/api_client.dart';
import '../../core/network/api_models.dart';
import '../../core/network/weather_models.dart';
import '../../core/push/push_service.dart';
import '../field_coach/drills/drill_progress_store.dart';
import '../work/drill_sharing.dart';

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

final localDatabaseProvider = FutureProvider<LocalDatabase>((ref) async {
  final keyStore = ref.read(secureStoreProvider);
  // Read before opening: an upgrade gives old queued rows to this person.
  final lastPerson = await ref.read(offlineSessionManagerProvider).cachedUserId();
  return LocalDatabase.open(keyStore: keyStore, legacyOwner: lastPerson);
});

class SessionState {
  const SessionState({
    this.isAuthenticated = false,
    this.isOfflineUnlocked = false,
    this.isOnline = true,
    this.authRefreshRequired = false,
    this.userId,
    this.displayName,
    this.farms = const [],
    this.activeFarmId,
    this.alerts = const [],
    this.zonesCount = 0,
    this.queuedCount = 0,
    this.conflictCount = 0,
    this.othersCount = 0,
    this.dataAsOf,
    this.lastSyncedAt,
    this.syncFailed = false,
    this.locale = const Locale('id'),
    this.weather,
    this.unconfirmedModules,
  });

  final bool isAuthenticated;
  final bool isOfflineUnlocked;
  final bool isOnline;
  final bool authRefreshRequired;
  final String? userId;
  final String? displayName;
  final List<BootstrapFarm> farms;
  final String? activeFarmId;
  final List<AlertItem> alerts;
  final int zonesCount;
  final int queuedCount;
  final int conflictCount;
  /// Unsent records of other people waiting on this phone.
  final int othersCount;
  /// When the active farm's data was last downloaded in full.
  final DateTime? dataAsOf;
  final DateTime? lastSyncedAt;
  final bool syncFailed;
  final Locale locale;
  /// Last forecast loaded from the cache; check its farmId against [activeFarm].
  final WeatherCache? weather;
  /// Null until `/unconfirmed-modules` has been fetched for the active farm;
  /// empty list means all modules are confirmed.
  final List<String>? unconfirmedModules;

  /// True when any module uses placeholder values, or before the server has
  /// been asked (safe default offline).
  bool get hasUnconfirmedValues =>
      unconfirmedModules == null || unconfirmedModules!.isNotEmpty;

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
    String? displayName,
    bool clearDisplayName = false,
    List<BootstrapFarm>? farms,
    String? activeFarmId,
    List<AlertItem>? alerts,
    int? zonesCount,
    int? queuedCount,
    int? conflictCount,
    int? othersCount,
    DateTime? dataAsOf,
    bool clearDataAsOf = false,
    DateTime? lastSyncedAt,
    bool? syncFailed,
    Locale? locale,
    WeatherCache? weather,
    List<String>? unconfirmedModules,
    bool clearUnconfirmedModules = false,
  }) => SessionState(
    isAuthenticated: isAuthenticated ?? this.isAuthenticated,
    isOfflineUnlocked: isOfflineUnlocked ?? this.isOfflineUnlocked,
    isOnline: isOnline ?? this.isOnline,
    authRefreshRequired: authRefreshRequired ?? this.authRefreshRequired,
    userId: userId ?? this.userId,
    displayName: clearDisplayName ? null : displayName ?? this.displayName,
    farms: farms ?? this.farms,
    activeFarmId: activeFarmId ?? this.activeFarmId,
    alerts: alerts ?? this.alerts,
    zonesCount: zonesCount ?? this.zonesCount,
    queuedCount: queuedCount ?? this.queuedCount,
    conflictCount: conflictCount ?? this.conflictCount,
    othersCount: othersCount ?? this.othersCount,
    dataAsOf: clearDataAsOf ? null : dataAsOf ?? this.dataAsOf,
    lastSyncedAt: lastSyncedAt ?? this.lastSyncedAt,
    syncFailed: syncFailed ?? this.syncFailed,
    locale: locale ?? this.locale,
    weather: weather ?? this.weather,
    unconfirmedModules: clearUnconfirmedModules
        ? null
        : unconfirmedModules ?? this.unconfirmedModules,
  );
}

class SessionController extends StateNotifier<SessionState> {
  SessionController(this._ref) : super(const SessionState()) {
    unawaited(_restoreLocale());
  }

  static const _kLocale = 'locale';
  static String _farmKey(String userId) => 'farm:$userId';
  static String _nameKey(String userId) => 'name:$userId';

  /// The name shown on this phone while there is no signal.
  Future<String?> _cachedName(String userId) async {
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      final name = await db.getSetting(_nameKey(userId));
      return name == null || name.isEmpty ? null : name;
    } catch (_) {
      return null;
    }
  }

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
  /// Whose token [_accessToken] is.
  String? _tokenUserId;
  final _syncClients = <ApiClient>{};

  /// Goes up before and after saved data is wiped. A download that saw it move must not save.
  int get wipeCount => _wipeCount;
  int _wipeCount = 0;

  ApiClient get apiClient => ApiClient(
    tokenProvider: () async => _accessToken,
  );

  /// A client that only ever sends with [userId]'s token and can be cut off.
  ApiClient syncClient(String userId) {
    late final ApiClient client;
    client = ApiClient(
      tokenProvider: () async {
        if (!isSyncCurrent(userId) || !_syncClients.contains(client)) {
          throw StateError('the signed-in person changed');
        }
        return _accessToken;
      },
    );
    _syncClients.add(client);
    return client;
  }

  /// False once [userId] signed out or somebody else's token arrived.
  bool isSyncCurrent(String userId) =>
      state.userId == userId && (_tokenUserId == null || _tokenUserId == userId);

  void releaseSyncClient(ApiClient client) => _syncClients.remove(client);

  /// Cuts off every running sync, requests in flight included.
  void abortSync() {
    for (final c in _syncClients) {
      c.close();
    }
    _syncClients.clear();
  }

  /// The server accepted the sign-in just now: the offline window starts again.
  Future<void> recordServerContact() async {
    await _ref.read(offlineSessionManagerProvider).recordServerContact(DateTime.now());
  }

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

  Future<void> requestSmsCode(String phone) => apiClient.requestSmsCode(phone);

  Future<void> signInWithSmsCode({
    required String phone,
    required String code,
  }) async {
    final res = await apiClient.verifySmsCode(phone: phone, code: code);
    await completeOnlineSignIn(
      accessToken: res.accessToken,
      userId: res.userId,
      refreshToken: res.refreshToken,
      expiresIn: res.expiresIn,
    );
  }

  /// Changes the signed-in person's own name; needs a connection.
  Future<void> updateDisplayName(String name) async {
    await ensureFreshToken();
    final stored = await apiClient.updateDisplayName(name);
    final userId = state.userId;
    if (userId != null) await _saveSetting(_nameKey(userId), stored);
    state = state.copyWith(displayName: stored);
  }

  Future<bool>? _refreshInFlight;

  /// True only when a JWT for the signed-in user is ready to send.
  /// After an offline PIN unlock this exchanges the stored refresh token
  /// through the backend `/auth/refresh` endpoint.
  /// Deduplicates concurrent calls behind a single in-flight Future so parallel
  /// requests do not race refresh tokens.
  Future<bool> ensureFreshToken() {
    final now = DateTime.now();
    if (_accessToken != null &&
        (state.userId == null || _tokenUserId == null || _tokenUserId == state.userId) &&
        _tokenExpiresAt != null &&
        _tokenExpiresAt!.isAfter(now.add(const Duration(seconds: 30)))) {
      return Future.value(true);
    }
    final running = _refreshInFlight;
    if (running != null) return running;
    late final Future<bool> started;
    // a crew switch drops the field, so an older refresh must not clear a newer one
    started = _doRefreshToken(now).whenComplete(() {
      if (identical(_refreshInFlight, started)) _refreshInFlight = null;
    });
    return _refreshInFlight = started;
  }

  Future<bool> _doRefreshToken(DateTime now) async {
    try {
      final mgr = _ref.read(offlineSessionManagerProvider);
      final refreshToken = await mgr.readRefreshToken();
      if (refreshToken == null) return _accessToken != null;
      final res = await apiClient.refreshAuth(refreshToken);
      // the server has replaced the token either way: keep it for its owner
      await mgr.saveRefreshToken(res.refreshToken, userId: res.userId);
      if (state.userId != null && res.userId != state.userId) return false;
      _accessToken = res.accessToken;
      _tokenUserId = res.userId;
      _tokenExpiresAt = now.add(Duration(seconds: res.expiresIn));
      await recordServerContact();
      state = state.copyWith(authRefreshRequired: false);
      if (_pushOwed) {
        _pushOwed = false;
        unawaited(_ref.read(pushControllerProvider.notifier).onSignedIn());
      }
      return true;
    } on DioException catch (e) {
      // the server refused the stored sign-in: waiting for signal will not help
      final status = e.response?.statusCode;
      if (status == 400 || status == 401) state = state.copyWith(authRefreshRequired: true);
      return false;
    } catch (_) {
      return false;
    }
  }

  Future<void> refreshCounts() async {
    final db = await _ref.read(localDatabaseProvider.future);
    final queued = await db.unsyncedCount();
    final conflicts = await db.conflictCount();
    final others = await db.othersUnsyncedCount();
    // Read `state` only now: `state = state.copyWith(x: await ...)` would copy it
    // before waiting and would undo anything that changed meanwhile.
    state = state.copyWith(
      queuedCount: queued,
      conflictCount: conflicts,
      othersCount: others,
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
    state = state.copyWith(activeFarmId: farmId, clearDataAsOf: true);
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
    final mgr = _ref.read(offlineSessionManagerProvider);
    final previous = await mgr.cachedUserId();
    if (state.userId != null && state.userId != userId) abortSync();
    _accessToken = accessToken;
    _tokenUserId = userId;
    _tokenExpiresAt = DateTime.now().add(Duration(seconds: expiresIn));

    final BootstrapResponse boot;
    try {
      boot = await apiClient.bootstrap();
    } catch (_) {
      _accessToken = null;
      _tokenUserId = null;
      rethrow;
    }
    // Opened while the previous person is still the cached one, for the upgrade.
    final db = await _ref.read(localDatabaseProvider.future);
    await mgr.recordOnlineAuth(userId: userId, now: DateTime.now());
    if (refreshToken != null) await mgr.saveRefreshToken(refreshToken);
    if (previous != null && previous != userId) {
      _wipeCount++;
      await db.clearCaches();
      await FormDraftStore.wipeAll(db);
      await LastEntryStore.wipeAll(db);
      _wipeCount++;
    }
    db.owner = boot.userId;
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
    await _saveSetting(_nameKey(boot.userId), boot.displayName ?? '');
    final queued = await db.unsyncedCount();
    final conflicts = await db.conflictCount();
    final others = await db.othersUnsyncedCount();
    state = state.copyWith(
      displayName: boot.displayName,
      clearDisplayName: boot.displayName == null,
      isAuthenticated: true,
      isOfflineUnlocked: false,
      isOnline: true,
      authRefreshRequired: false,
      userId: boot.userId,
      farms: boot.farms,
      activeFarmId: activeId,
      locale: locale,
      queuedCount: queued,
      conflictCount: conflicts,
      othersCount: others,
    );

    await mgr.syncCrewProfile(
      userId: boot.userId,
      displayName: boot.displayName ?? '',
      farms: await db.readCachedFarms(),
    );
    _pushOwed = false;
    unawaited(_ref.read(pushControllerProvider.notifier).onSignedIn());

    if (activeId != null) {
      await refreshActiveFarmOnline(activeId);
    }
  }

  Future<void> completeOfflineUnlock() async {
    final mgr = _ref.read(offlineSessionManagerProvider);
    final userId = await mgr.cachedUserId();
    final db = await _ref.read(localDatabaseProvider.future);
    db.owner = userId ?? '';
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
    final name = userId == null ? null : await _cachedName(userId);
    final queued = await db.unsyncedCount();
    final conflicts = await db.conflictCount();
    final others = await db.othersUnsyncedCount();
    state = state.copyWith(
      displayName: name,
      clearDisplayName: name == null,
      isAuthenticated: true,
      isOfflineUnlocked: true,
      isOnline: false,
      authRefreshRequired: true,
      userId: userId,
      farms: farms,
      activeFarmId: activeId,
      queuedCount: queued,
      conflictCount: conflicts,
      othersCount: others,
    );
    if (activeId != null) {
      await _loadCachedFarmData(activeId);
    }
    await rememberForCrew();
  }

  /// Keeps the signed-in person on the shared phone's crew list, once they have a Shift PIN.
  Future<void> rememberForCrew() async {
    final userId = state.userId;
    if (userId == null) return;
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      await _ref.read(offlineSessionManagerProvider).syncCrewProfile(
        userId: userId,
        displayName: state.displayName ?? '',
        farms: await db.readCachedFarms(),
      );
    } catch (_) {
      // The crew list is a convenience: it must never break sign-in or the PIN.
    }
  }

  /// Alerts on this phone must follow the person holding it, once they can be reached.
  bool _pushOwed = false;

  /// Hands a shared phone to another crew member by their PIN, without a connection.
  /// False when the PIN is wrong, used up or too old. Nobody's unsent work moves.
  Future<bool> switchCrew(String userId, String pin) async {
    final mgr = _ref.read(offlineSessionManagerProvider);
    if (!await mgr.switchCrewWithPin(userId, pin, DateTime.now())) return false;
    abortSync();
    _accessToken = null;
    _tokenUserId = null;
    _tokenExpiresAt = null;
    _refreshInFlight = null;
    _pushOwed = true;
    _wipeCount++;
    final db = await _ref.read(localDatabaseProvider.future);
    final farms = await mgr.crewFarms(userId);
    // Downloads made for other roles or scopes must not be shown to this person.
    if (_access(await db.readCachedFarms()) != _access(farms)) await db.clearCaches();
    await db.cacheFarms(farms);
    db.owner = userId;
    final name = (await mgr.listCrewProfiles()).where((p) => p.userId == userId).firstOrNull?.displayName;
    if (name != null && name != userId) await _saveSetting(_nameKey(userId), name);
    _wipeCount++;
    state = SessionState(locale: state.locale, isAuthenticated: state.isAuthenticated, userId: userId);
    await completeOfflineUnlock();
    return true;
  }

  static String _access(List<Map<String, Object?>> farms) =>
      ([for (final f in farms) '${f['id']} ${f['role']} ${f['scopes_json']}']..sort()).join('|');

  /// Shows what a finished sync downloaded.
  Future<void> reloadFarmData() async {
    final farm = state.activeFarm;
    if (farm != null) await _loadCachedFarmData(farm.id);
    await refreshCounts();
  }

  Future<void> refreshActiveFarmOnline(String farmId) async {
    if (_accessToken == null || _accessToken!.isEmpty) return;
    final db = await _ref.read(localDatabaseProvider.future);
    final now = DateTime.now().toUtc();
    final zones = await apiClient.zones(farmId);
    final alerts = await apiClient.openAlerts(farmId);
    await db.cacheZones(farmId, zones, now);
    await db.replaceAlerts(farmId, alerts.map((a) => a.toJson()).toList(), now);
    state = state.copyWith(lastSyncedAt: DateTime.now(), syncFailed: false);
    await _loadCachedFarmData(farmId);
    await refreshWeather(farmId);
    await refreshUnconfirmedModules(farmId);
  }

  /// Convenience fetch: a failure keeps the cached list and never fails a sync.
  Future<void> refreshUnconfirmedModules(String farmId) async {
    try {
      final modules = await apiClient.unconfirmedModules(farmId);
      final db = await _ref.read(localDatabaseProvider.future);
      await db.setSetting('unconfirmed:$farmId', jsonEncode(modules));
      if (state.activeFarmId == farmId) {
        state = state.copyWith(unconfirmedModules: modules);
      }
    } catch (_) {
      // keep what is cached
    }
  }

  /// The forecast is a convenience: a failure keeps the cached one and never fails a sync.
  Future<void> refreshWeather(String farmId) async {
    try {
      final db = await _ref.read(localDatabaseProvider.future);
      await db.cacheForecast(farmId, await apiClient.weatherForecast(farmId), DateTime.now().toUtc());
      final weather = await db.readForecast(farmId);
      state = state.copyWith(weather: weather);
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
    final asOf = await db.getSetting('synced:$farmId');
    final rawUnconfirmed = await db.getSetting('unconfirmed:$farmId');
    final unconfirmed = rawUnconfirmed == null
        ? null
        : (jsonDecode(rawUnconfirmed) as List<dynamic>)
              .map((e) => e.toString())
              .toList();
    final weather = await db.readForecast(farmId);
    final queued = await db.unsyncedCount();
    final conflicts = await db.conflictCount();
    state = state.copyWith(
      dataAsOf: asOf == null ? null : DateTime.parse(asOf),
      zonesCount: zones.length,
      alerts: alerts,
      weather: weather,
      unconfirmedModules: unconfirmed,
      clearUnconfirmedModules: unconfirmed == null,
      queuedCount: queued,
      conflictCount: conflicts,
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

  /// Unsent work stays on the phone for its owner unless [deleteUnsent].
  Future<void> signOut({bool deleteUnsent = false}) async {
    // First, so nothing is still being sent while the tokens go.
    abortSync();
    _wipeCount++;
    // Before the token goes, so the server can still drop this phone.
    await _ref.read(pushControllerProvider.notifier).signOut();
    await _endBackendSession();
    _accessToken = null;
    _tokenUserId = null;
    _tokenExpiresAt = null;
    final db = await _ref.read(localDatabaseProvider.future);
    if (deleteUnsent) {
      for (final path in await db.deleteOwnQueue()) {
        final file = File(path);
        if (file.existsSync()) file.deleteSync();
      }
    }
    await db.clearCaches();
    _wipeCount++;
    await DrillProgressStore.wipe(db, db.owner);
    await DrillSharingStore.wipeForUser(db, db.owner);
    await FormDraftStore.wipeAll(db);
    await LastEntryStore.wipeAll(db);
    await _ref.read(offlineSessionManagerProvider).wipeSession();
    db.owner = '';
    // Language is a preference: it stays after sign-out.
    state = SessionState(locale: state.locale);
  }
}

final sessionControllerProvider =
    StateNotifierProvider<SessionController, SessionState>(
  (ref) => SessionController(ref),
);
