import 'package:dio/dio.dart';

import '../../l10n/app_localizations.dart';

/// What really went wrong, so the message can say it.
enum ApiProblem { serverUnreachable, wrongSignIn, noPermission, tooMany, refused, unknown }

/// [signingIn]: on the sign-in screen a refusal means the e-mail or password.
ApiProblem problemOf(Object error, {bool signingIn = false}) {
  if (error is! DioException) return ApiProblem.unknown;
  final status = error.response?.statusCode;
  if (status == null || status >= 500) return ApiProblem.serverUnreachable;
  if (status == 429) return ApiProblem.tooMany;
  if (signingIn && (status == 400 || status == 401 || status == 403)) return ApiProblem.wrongSignIn;
  if (status == 401 || status == 403) return ApiProblem.noPermission;
  return ApiProblem.refused;
}

String problemText(AppLocalizations l10n, ApiProblem problem) => switch (problem) {
  ApiProblem.serverUnreachable => l10n.errServerUnreachable,
  ApiProblem.wrongSignIn => l10n.loginInvalid,
  ApiProblem.noPermission => l10n.errNoPermission,
  ApiProblem.tooMany => l10n.errTooMany,
  ApiProblem.refused || ApiProblem.unknown => l10n.errUnknown,
};
