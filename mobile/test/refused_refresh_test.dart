import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

class _Store implements SecureKeyValueStore {
  final data = <String, String>{};

  @override
  Future<void> deleteAll() async => data.clear();

  @override
  Future<String?> read(String key) async => data[key];

  @override
  Future<void> write(String key, String value) async => data[key] = value;
}

class _Api extends ApiClient {
  _Api(this.status) : super(tokenProvider: () async => null);
  final int? status;

  @override
  Future<Never> refreshAuth(String refreshToken) async => throw DioException(
        requestOptions: RequestOptions(),
        response: status == null ? null : Response(requestOptions: RequestOptions(), statusCode: status),
      );
}

class _Controller extends SessionController {
  _Controller(super.ref, this.status);
  final int? status;

  @override
  ApiClient get apiClient => _Api(status);
}

Future<SessionState> _refresh(int? status) async {
  final manager = OfflineSessionManager(store: _Store(), pinIterations: 100);
  await manager.saveRefreshToken('old');
  late final _Controller controller;
  final container = ProviderContainer(overrides: [
    offlineSessionManagerProvider.overrideWithValue(manager),
    sessionControllerProvider.overrideWith((ref) => controller = _Controller(ref, status)),
  ]);
  addTearDown(container.dispose);
  container.read(sessionControllerProvider);
  expect(await controller.ensureFreshToken(), isFalse);
  return container.read(sessionControllerProvider);
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('a refused sign-in refresh asks the person to sign in again', () async {
    expect((await _refresh(401)).authRefreshRequired, isTrue);
  });

  test('no signal during a refresh does not', () async {
    expect((await _refresh(null)).authRefreshRequired, isFalse);
  });
}
