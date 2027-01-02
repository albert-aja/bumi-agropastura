import 'package:dio/dio.dart';

import '../config/app_config.dart';
import '../db/local_database.dart';
import '../sync/attachment_uploader.dart';
import '../sync/sync_engine.dart';
import '../push/push_service.dart';
import 'api_models.dart';

/// Thin REST client wrapping `/api/v1`.
/// Always sends `X-Client-Platform: mobile` and Bearer JWT when available.
/// Never duplicates authoritative backend calculations or RBAC checks.
/// Fills the values [body] leaves out from the reading already stored.
Map<String, Object?> mergeReading(Map<String, Object?> body, Map<Object?, Object?> current) {
  final merged = Map<String, Object?>.from(body);
  for (final (key, prefix) in const [
    ('rainfallMm', 'rainfall'),
    ('tempMaxC', 'tempMax'),
    ('et0Mm', 'et0'),
    ('soilMoistureMm', 'soilMoisture'),
    ('tempMinC', 'tempMin'),
    ('rhMeanPct', 'rhMean'),
    ('et0ForecastMm', 'et0Forecast'),
  ]) {
    if (merged[key] != null || current[key] == null) continue;
    merged[key] = current[key];
    merged['${prefix}Source'] = current['${prefix}Source'];
    merged['${prefix}Quality'] = current['${prefix}Quality'];
  }
  return merged;
}

class ApiClient implements MutationTransport, UploadTransport, PushApi {
  ApiClient({
    required this._tokenProvider,
    Dio? dio,
    String? baseUrl,
  }) : _dio = dio ??
            Dio(
              BaseOptions(
                baseUrl: baseUrl ?? AppConfig.apiBaseUrl,
                connectTimeout: const Duration(seconds: 15),
                receiveTimeout: const Duration(seconds: 20),
                headers: const {'Content-Type': 'application/json'},
              ),
            ) {
    _dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) async {
          options.headers['X-Client-Platform'] = 'mobile';
          final token = await _tokenProvider();
          if (token != null && token.isNotEmpty) {
            options.headers['Authorization'] = 'Bearer $token';
          }
          handler.next(options);
        },
      ),
    );
  }

  final Future<String?> Function() _tokenProvider;
  final Dio _dio;

  /// Drops requests in flight.
  void close() => _dio.close(force: true);

  /// Every alert still open on the farm. No time filter: the phone clock may be wrong.
  Future<List<AlertItem>> openAlerts(String farmId) async {
    const page = 200;
    final all = <AlertItem>[];
    while (true) {
      final batch = await alerts(farmId, offset: all.length);
      all.addAll(batch);
      if (batch.length < page) return all;
    }
  }

  /// A daily reading carries only what was entered. A new revision replaces the
  /// day, so what is already stored is sent along again.
  Future<Object?> _readingBody(SyncRecord record) async {
    final body = Map<String, Object?>.from(record.payload['body']! as Map);
    final res = await _dio.get<Object?>(
      '/farms/${record.farmId}/zones/${body['zoneId']}/readings/${body['readingDate']}',
    );
    final current = res.data;
    return current is Map ? mergeReading(body, current) : body;
  }

  /// Fetches all pages from a paginated endpoint using `X-Has-More: true`,
  /// bounded at [maxPages] (default 20 pages / 4,000 rows) and deduplicated by `id`.
  Future<List<Map<String, Object?>>> _listAllPages(
    String path, {
    int pageSize = 200,
    int maxPages = 20,
  }) async {
    final all = <Object?, Map<String, Object?>>{};
    var offset = 0;
    final sep = path.contains('?') ? '&' : '?';
    for (var p = 0; p < maxPages; p++) {
      final res = await _dio.get<Object?>('$path${sep}limit=$pageSize&offset=$offset');
      final raw = res.data;
      final batch = raw is List
          ? [for (final row in raw) Map<String, Object?>.from(row as Map)]
          : const <Map<String, Object?>>[];
      for (final row in batch) {
        final id = row['id'];
        if (id != null) {
          all[id] = row;
        }
      }
      final hasMoreHeader = res.headers.value('x-has-more')?.toLowerCase();
      if (hasMoreHeader == 'false') break;
      if (batch.isEmpty) break;
      if (hasMoreHeader != 'true' && batch.length < pageSize) break;
      offset += batch.length;
    }
    return all.values.toList();
  }

  /// Every work order. Follows `X-Has-More: true` across pages past 200 rows.
  Future<List<Map<String, Object?>>> workOrders(String farmId) =>
      _listAllPages('/farms/$farmId/work-orders');

  Future<List<Map<String, Object?>>> deviceHealth(String farmId) =>
      _list('/farms/$farmId/devices/health');

  /// Every farm this person can open, each row stamped with the day it describes.
  Future<List<Map<String, Object?>>> farmsBenchmark() async {
    final res = await _dio.get<Map<String, dynamic>>('/farms/benchmark');
    final asOf = res.data?['asOfDate'];
    return [
      for (final row in res.data?['farms'] as List<dynamic>? ?? const [])
        {...Map<String, Object?>.from(row as Map), 'id': row['farmId'], 'asOfDate': asOf},
    ];
  }

  Future<List<Map<String, Object?>>> reportTemplates(String farmId) =>
      _list('/farms/$farmId/report-templates');

  /// Every form version, so an old report can show the labels it was filled in with.
  Future<List<Map<String, Object?>>> allReportTemplates(String farmId) =>
      _list('/farms/$farmId/report-templates?all=true');

  /// Newest first.
  Future<List<Map<String, Object?>>> fieldReports(String farmId, {int limit = 50}) =>
      _list('/farms/$farmId/field-reports?limit=$limit');

  Future<List<Map<String, Object?>>> irrigationLines(String farmId) =>
      _list('/farms/$farmId/irrigation-lines');

  Future<List<Map<String, Object?>>> powerSupplies(String farmId) =>
      _list('/farms/$farmId/power-supplies');

  Future<List<Map<String, Object?>>> pumps(String farmId) =>
      _list('/farms/$farmId/pumps');

  Future<List<Map<String, Object?>>> members(String farmId) =>
      _list('/farms/$farmId/members');

  Future<List<AlertTransitionItem>> alertTransitions(
    String farmId,
    String alertId,
  ) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/alerts/$alertId/transitions',
    );
    return (res.data ?? const [])
        .map((e) => AlertTransitionItem.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<List<Map<String, Object?>>> palmBlocks(String farmId) =>
      _list('/farms/$farmId/palm-harvest/blocks');

  Future<List<Map<String, Object?>>> mills(String farmId) =>
      _list('/farms/$farmId/mills');

  Future<List<Map<String, Object?>>> truckLoads(String farmId, {bool open = true}) =>
      _list('/farms/$farmId/truck-loads${open ? '?open=true' : ''}');

  Future<List<Map<String, Object?>>> irrigationPlans(
    String farmId, {
    bool upcoming = true,
    String? status,
  }) {
    final params = <String>[];
    if (upcoming) params.add('upcoming=true');
    if (status != null && status.isNotEmpty) params.add('status=$status');
    final q = params.isEmpty ? '' : '?${params.join('&')}';
    return _list('/farms/$farmId/irrigation-plans$q');
  }

  Future<Map<String, Object?>> livestockUnsettledFeedings(String farmId) async {
    final res = await _dio.get<Map<String, Object?>>(
      '/farms/$farmId/livestock/feedings/unsettled',
    );
    return res.data ?? const {};
  }

  Future<Map<String, Object?>> aquaUnsettledFeedings(String farmId) async {
    final res = await _dio.get<Map<String, Object?>>(
      '/farms/$farmId/aquaculture/feedings/unsettled',
    );
    return res.data ?? const {};
  }

  Future<List<Map<String, Object?>>> shiftHandovers(String farmId, {int limit = 5}) =>
      _list('/farms/$farmId/shift-handovers?limit=$limit');

  Future<void> cancelIrrigationPlan(String farmId, String id, String reason) async {
    await _dio.post<void>(
      '/farms/$farmId/irrigation-plans/$id/cancel',
      data: {'reason': reason},
    );
  }

  Future<List<Map<String, Object?>>> pens(String farmId) => _list('/farms/$farmId/pens');

  Future<List<Map<String, Object?>>> animalGroups(String farmId) =>
      _list('/farms/$farmId/animal-groups');

  /// Every animal on the farm. Follows `X-Has-More: true` across pages past 200 rows.
  Future<List<Map<String, Object?>>> animals(String farmId) =>
      _listAllPages('/farms/$farmId/livestock/animals');

  Future<List<Map<String, Object?>>> manureLots(String farmId, {bool available = true}) =>
      _list('/farms/$farmId/manure/lots?available=$available');

  Future<List<Map<String, Object?>>> digesters(String farmId) =>
      _list('/farms/$farmId/biogas/digesters');

  /// PMK and LSD due list as the server worked it out.
  Future<Map<String, Object?>> vaccinationDue(String farmId) async {
    final res = await _dio.get<Object?>('/farms/$farmId/livestock/vaccinations/due');
    return Map<String, Object?>.from(res.data! as Map);
  }

  /// 30-day PMK/LSD dose demand against unheld stock, as the server worked it out.
  Future<Map<String, Object?>> vaccinationDemandForecast(String farmId) async {
    final res = await _dio.get<Object?>(
      '/farms/$farmId/livestock/vaccinations/demand-forecast',
      queryParameters: {'days': 30},
    );
    return Map<String, Object?>.from(res.data! as Map);
  }

  /// Movement trips summary list for the farm.
  Future<List<Map<String, Object?>>> trips(String farmId) =>
      _list('/farms/$farmId/livestock/trips');

  /// Downloads attachment bytes (used for caching trip paper photos offline).
  Future<List<int>> downloadAttachment(String farmId, String attachmentId) async {
    final res = await _dio.get<List<int>>(
      '/farms/$farmId/attachments/$attachmentId/content',
      options: Options(responseType: ResponseType.bytes),
    );
    return res.data ?? const [];
  }

  /// The server may cut the file on this request, so it gets longer than usual.
  Future<Map<String, Object?>> mapPack(String farmId) async {
    final res = await _dio.get<Map<String, dynamic>>(
      '/farms/$farmId/map-pack',
      options: Options(receiveTimeout: const Duration(seconds: 75)),
    );
    return Map<String, Object?>.from(res.data!);
  }

  Future<Stream<List<int>>> mapPackContent(String farmId, String version, CancelToken? cancel) async {
    final res = await _dio.get<ResponseBody>(
      '/farms/$farmId/map-pack/$version/content',
      options: Options(responseType: ResponseType.stream),
      cancelToken: cancel,
    );
    return res.data!.stream;
  }

  Future<List<Map<String, Object?>>> equipment(String farmId) =>
      _list('/farms/$farmId/equipment');

  Future<Map<String, Object?>> backupPowerOverview(String farmId) async {
    final res = await _dio.get<Map<String, dynamic>>(
      '/farms/$farmId/backup-power/overview',
    );
    return Map<String, Object?>.from(res.data!);
  }

  /// Balance per item, keyed by item id for the local cache.
  Future<List<Map<String, Object?>>> stock(String farmId) async => [
        for (final s in await _list('/farms/$farmId/inventory/stock')) {...s, 'id': s['itemId']},
      ];

  Future<List<Map<String, Object?>>> invItems(String farmId) =>
      _list('/farms/$farmId/inventory/items');

  Future<List<Map<String, Object?>>> stockOrders(String farmId) =>
      _list('/farms/$farmId/procurement/orders?status=confirmed,partial');

  Future<List<Map<String, Object?>>> deliveryNotes(String farmId) =>
      _list('/farms/$farmId/commerce/delivery-notes');

  Future<List<Map<String, Object?>>> invBins(String farmId) =>
      _list('/farms/$farmId/inventory/bins');

  /// What to count, keyed by bin and lot for the local cache. Carries no quantities.
  Future<List<Map<String, Object?>>> countSheet(String farmId) async => [
    for (final s in await _list('/farms/$farmId/inventory/count-sheet'))
      {...s, 'id': '${s['binId']}:${s['lotId']}'},
  ];

  Future<List<Map<String, Object?>>> sensors(String farmId) => _list('/farms/$farmId/sensors');

  Future<Map<String, Object?>> sensorHistory(
    String farmId,
    String targetType,
    String targetId,
    String channel,
    String range,
  ) async {
    final res = await _dio.get<Map<String, dynamic>>(
      '/farms/$farmId/sensors/$targetType/$targetId/history',
      queryParameters: {'channel': channel, 'range': range},
    );
    return Map<String, Object?>.from(res.data!);
  }

  Future<List<Map<String, Object?>>> positions(String farmId) =>
      _list('/farms/$farmId/positions');

  Future<List<Map<String, Object?>>> track(String farmId, String deviceId) =>
      _list('/farms/$farmId/positions/$deviceId/track');

  /// GeoJSON FeatureCollection of everything mapped on the farm.
  Future<Map<String, Object?>> mapFeatures(String farmId) async {
    final res = await _dio.get<Map<String, dynamic>>('/farms/$farmId/gis/features');
    return Map<String, Object?>.from(res.data!);
  }

  Future<List<Map<String, Object?>>> _list(String path) async {
    final res = await _dio.get<List<dynamic>>(path);
    return (res.data ?? const [])
        .map((e) => Map<String, Object?>.from(e as Map))
        .toList();
  }

  Future<Map<String, Object?>> fireSummary(String farmId) async {
    final res = await _dio.get<Object?>('/farms/$farmId/fire/summary');
    return Map<String, Object?>.from(res.data! as Map);
  }

  Future<List<Map<String, Object?>>> firePointVisits(String farmId) =>
      _list('/farms/$farmId/fire/points/visits');

  @override
  Future<void> registerPushToken(String token, String platform, String locale) async {
    await _dio.put<Object?>(
      '/me/push-token',
      data: {'token': token, 'platform': platform, 'locale': locale},
    );
  }

  @override
  Future<void> deletePushToken(String token) async {
    await _dio.delete<Object?>('/me/push-token', data: {'token': token});
  }

  @override
  Future<bool> fireMessagesOn() async {
    final res = await _dio.get<Object?>('/me/notification-prefs');
    return (res.data! as Map)['fire'] as bool? ?? true;
  }

  @override
  Future<bool> setFireMessages(bool on) async {
    final res = await _dio.put<Object?>('/me/notification-prefs', data: {'fire': on});
    return (res.data! as Map)['fire'] as bool? ?? on;
  }

  /// Sends a queued mutation; the record carries its own path, body, and persistent Idempotency-Key.
  @override
  Future<MutationOutcome> send(SyncRecord record) async {
    try {
      await _dio.post<Object?>(
        record.payload['path']! as String,
        data: record.recordType == 'field_reading' ? await _readingBody(record) : record.payload['body'],
        options: Options(headers: {'Idempotency-Key': record.idempotencyKey}),
      );
      return const MutationOutcome.success();
    } on DioException catch (e) {
      final data = e.response?.data;
      final serverDetail = data is Map ? (data['detail'] as String?)?.trim() : null;
      final serverCode = data is Map ? (data['code'] as String?)?.trim() : null;
      final status = e.response?.statusCode;
      final message = _friendlyErrorMessage(status, serverCode, serverDetail, e.type);
      return switch (status) {
        null => MutationOutcome.retryableError(message, stopQueue: true),
        401 => MutationOutcome.retryableError(message, stopQueue: true),
        409 => MutationOutcome.conflict(message),
        429 => MutationOutcome.retryableError(message, stopQueue: true),
        400 || 403 || 404 || 422 => MutationOutcome.rejected(message),
        _ => MutationOutcome.retryableError(message),
      };
    }
  }

  static String _friendlyErrorMessage(
    int? status,
    String? code,
    String? detail,
    DioExceptionType type,
  ) {
    if (status == null) {
      return switch (type) {
        DioExceptionType.connectionTimeout ||
        DioExceptionType.sendTimeout ||
        DioExceptionType.receiveTimeout => 'error:timeout',
        _ => 'error:offline',
      };
    }
    if (status == 401) return 'error:session_expired';
    if (code != null && code.isNotEmpty) {
      if (detail != null && detail.isNotEmpty) return '$code: $detail';
      return code;
    }
    if (detail != null && detail.isNotEmpty) return detail;
    if (status >= 500) return 'INTERNAL_ERROR';
    return 'HTTP_$status';
  }

  @override
  Future<UploadState> initUpload(PendingAttachment a) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/farms/${a.farmId}/attachments/init',
      data: {
        'clientId': a.id,
        'subjectType': a.subjectType,
        'subjectId': a.subjectId,
        'fileName': '${a.id}.${a.mimeType == 'image/png' ? 'png' : 'jpg'}',
        'contentType': a.mimeType,
        'byteSize': a.byteSize,
        'sha256': a.sha256,
      },
    );
    return UploadState.fromJson(res.data!);
  }

  @override
  Future<void> uploadChunk(String farmId, String uploadId, int offset, List<int> bytes) async {
    await _dio.put<Object?>(
      '/farms/$farmId/attachments/$uploadId/chunks',
      queryParameters: {'offset': offset},
      data: Stream.value(bytes),
      options: Options(
        contentType: 'application/octet-stream',
        headers: {Headers.contentLengthHeader: bytes.length},
        sendTimeout: const Duration(seconds: 60),
      ),
    );
  }

  @override
  Future<void> completeUpload(String farmId, String uploadId) async {
    await _dio.post<Object?>('/farms/$farmId/attachments/$uploadId/complete');
  }

  Future<BootstrapResponse> bootstrap() async {
    final res = await _dio.get<Map<String, dynamic>>('/me/bootstrap');
    return BootstrapResponse.fromJson(res.data!);
  }

  Future<List<Map<String, Object?>>> zones(String farmId) async {
    final res = await _dio.get<List<dynamic>>('/farms/$farmId/zones');
    return (res.data ?? const [])
        .map((e) => Map<String, Object?>.from(e as Map<String, dynamic>))
        .toList();
  }

  Future<Map<String, Object?>> weatherForecast(String farmId) async {
    final res = await _dio.get<Map<String, dynamic>>('/farms/$farmId/weather/forecast');
    return Map<String, Object?>.from(res.data!);
  }

  Future<List<String>> unconfirmedModules(String farmId) async {
    final res = await _dio.get<List<dynamic>>('/farms/$farmId/unconfirmed-modules');
    return (res.data ?? const []).map((e) => e.toString()).toList();
  }

  Future<List<AlertItem>> alerts(
    String farmId, {
    bool includeResolved = false,
    String? updatedSince,
    int offset = 0,
  }) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/alerts',
      queryParameters: {
        'includeResolved': includeResolved,
        'updatedSince': ?updatedSince,
        if (offset > 0) 'offset': offset,
      },
    );
    return (res.data ?? const [])
        .map((e) => AlertItem.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<AlertItem> acknowledgeAlert(
    String farmId,
    String alertId, {
    String? reason,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/farms/$farmId/alerts/$alertId/acknowledge',
      data: {if (reason != null && reason.isNotEmpty) 'reason': reason},
    );
    return AlertItem.fromJson(res.data!);
  }

  Future<AlertItem> resolveAlert(
    String farmId,
    String alertId, {
    required String reason,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/farms/$farmId/alerts/$alertId/resolve',
      data: {'reason': reason.trim()},
    );
    return AlertItem.fromJson(res.data!);
  }

  Future<String> saveReading(
    String farmId,
    Map<String, Object?> payload, {
    required String idempotencyKey,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/farms/$farmId/readings',
      data: payload,
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return res.data!['id'] as String;
  }

  Future<String> saveIrrigationEvent(
    String farmId,
    Map<String, Object?> payload, {
    required String idempotencyKey,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/farms/$farmId/irrigation-events',
      data: payload,
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return res.data!['id'] as String;
  }

  /// The day's stored reading, or null when nothing was recorded.
  /// Water, feeding and trip data of one farm in one answer (see `pullPhoneCache`).
  Future<Map<String, Object?>> phoneCache(String farmId) async {
    final res = await _dio.get<Object?>('/farms/$farmId/phone-cache');
    return Map<String, Object?>.from(res.data! as Map);
  }

  Future<List<Map<String, Object?>>> lossRules(String farmId) async {
    final res = await _dio.get<List<dynamic>>('/farms/$farmId/loss-rules');
    return (res.data ?? const []).cast<Map<String, Object?>>();
  }

  /// Parasite control cues of one farm (see `pullParasiteCues`).
  Future<List<Map<String, Object?>>> parasiteCues(String farmId) async {
    final res = await _dio.get<Map<String, dynamic>>('/farms/$farmId/livestock/parasite-control/cues');
    return [
      for (final row in res.data?['cues'] as List<dynamic>? ?? const []) Map<String, Object?>.from(row as Map),
    ];
  }

  /// Care reminders of one farm (see `pullCareCues`).
  Future<Map<String, Object?>> careCues(String farmId) async {
    final res = await _dio.get<Object?>('/farms/$farmId/care-cues');
    return Map<String, Object?>.from(res.data! as Map);
  }

  Future<List<Map<String, Object?>>> waterUnits(String farmId) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/aquaculture/water-units',
    );
    return (res.data ?? const []).cast<Map<String, Object?>>();
  }

  Future<List<Map<String, Object?>>> aquaCohorts(String farmId) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/aquaculture/cohorts',
    );
    return (res.data ?? const []).cast<Map<String, Object?>>();
  }

  Future<Map<String, Object?>> aquaCohortGrowth(
    String farmId,
    String cohortId,
  ) async {
    final res = await _dio.get<Map<String, Object?>>(
      '/farms/$farmId/aquaculture/cohorts/$cohortId/growth',
    );
    return res.data ?? const {};
  }

  Future<AuthSessionResult> login({
    required String email,
    required String password,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/auth/login',
      data: {'email': email, 'password': password},
    );
    return AuthSessionResult.fromJson(res.data!);
  }

  Future<void> requestSmsCode(String phone) async {
    await _dio.post<void>('/auth/otp/request', data: {'phone': phone});
  }

  Future<AuthSessionResult> verifySmsCode({
    required String phone,
    required String code,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/auth/otp/verify',
      data: {'phone': phone, 'token': code},
    );
    return AuthSessionResult.fromJson(res.data!);
  }

  /// Returns the name as the server stored it.
  Future<String> updateDisplayName(String name) async {
    final res = await _dio.patch<Map<String, dynamic>>(
      '/me/profile',
      data: {'displayName': name},
    );
    return res.data!['displayName'] as String;
  }

  Future<AuthSessionResult> refreshAuth(String refreshToken) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/auth/refresh',
      data: {'refreshToken': refreshToken},
    );
    return AuthSessionResult.fromJson(res.data!);
  }

  Future<void> logout(String accessToken) async {
    await _dio.post<void>(
      '/auth/logout',
      options: Options(headers: {'Authorization': 'Bearer $accessToken'}),
    );
  }

  Future<Map<String, dynamic>> fetchAssetPassport(
    String farmId,
    String assetType,
    String assetId,
  ) async {
    final res = await _dio.get<Map<String, dynamic>>(
      '/farms/$farmId/passport/$assetType/$assetId',
    );
    return res.data ?? const {};
  }

  Future<List<Map<String, Object?>>> fetchCareCases(
    String farmId, {
    String status = 'active,recovering',
  }) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/health/care-cases',
      queryParameters: {'status': status},
    );
    return (res.data ?? const [])
        .whereType<Map>()
        .map((e) => Map<String, Object?>.from(e))
        .toList();
  }

  Future<Map<String, dynamic>> getMyFieldDrills(String farmId) async {
    final res = await _dio.get<Map<String, dynamic>>(
      '/farms/$farmId/field-drills/mine',
    );
    return res.data ?? const {};
  }

  Future<List<Map<String, Object?>>> listContractorJobs(String farmId) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/crews/contractor-jobs',
    );
    return (res.data ?? const [])
        .whereType<Map>()
        .map((e) => Map<String, Object?>.from(e))
        .toList();
  }

  Future<Map<String, Object?>> getContractorJob(String farmId, String jobId) async {
    final res = await _dio.get<Map<String, dynamic>>(
      '/farms/$farmId/crews/contractor-jobs/$jobId',
    );
    return Map<String, Object?>.from(res.data ?? const {});
  }

  Future<Map<String, Object?>> signOffContractorJob(
    String farmId,
    String jobId,
    Map<String, Object?> body,
    String idempotencyKey,
  ) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '/farms/$farmId/crews/contractor-jobs/$jobId/sign-off',
      data: body,
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return Map<String, Object?>.from(res.data ?? const {});
  }
}

class AuthSessionResult {
  const AuthSessionResult({
    required this.accessToken,
    required this.refreshToken,
    required this.expiresIn,
    required this.userId,
  });

  factory AuthSessionResult.fromJson(Map<String, dynamic> json) =>
      AuthSessionResult(
        accessToken: json['accessToken'] as String,
        refreshToken: json['refreshToken'] as String? ?? '',
        expiresIn: (json['expiresIn'] as num?)?.toInt() ?? 3600,
        userId: json['userId'] as String,
      );

  final String accessToken;
  final String refreshToken;
  final int expiresIn;
  final String userId;
}
