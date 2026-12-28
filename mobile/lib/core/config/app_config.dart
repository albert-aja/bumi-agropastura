/// Build-time configuration injected via `--dart-define`.
class AppConfig {
  const AppConfig._();

  static const String apiBaseUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: 'http://10.0.2.2:8080/api/v1',
  );

  static const int offlineShiftGraceHours = int.fromEnvironment(
    'OFFLINE_SHIFT_GRACE_HOURS',
    defaultValue: 72,
  );

  /// A release build must talk to a real server over https.
  static bool releaseUrlOk(String url) {
    final uri = Uri.tryParse(url);
    return uri != null && uri.scheme == 'https' && uri.host.isNotEmpty;
  }
}
