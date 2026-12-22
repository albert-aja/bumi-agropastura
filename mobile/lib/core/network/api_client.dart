import 'package:dio/dio.dart';

import '../config/app_config.dart';
import 'api_models.dart';

/// Thin REST client wrapping `/api/v1`.
/// Always sends `X-Client-Platform: mobile` and Bearer JWT when available.
/// Never duplicates authoritative backend calculations or RBAC checks.
class ApiClient {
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

  Future<List<AlertItem>> alerts(
    String farmId, {
    bool includeResolved = false,
    String? updatedSince,
  }) async {
    final res = await _dio.get<List<dynamic>>(
      '/farms/$farmId/alerts',
      queryParameters: {
        'includeResolved': includeResolved,
        'updatedSince': ?updatedSince,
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
}
