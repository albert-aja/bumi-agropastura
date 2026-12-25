import '../../core/network/api_models.dart';
import '../../l10n/app_localizations.dart';

/// The alert's sentence in the user's language where we can build it, else the server's text.
String alertText(AppLocalizations l10n, AlertItem alert) {
  if (alert.code == 'PADDOCK_EXIT') {
    final tag = alert.details?['animalTag'];
    final paddock = alert.details?['paddockName'];
    if (tag is String && paddock is String) {
      return l10n.alertPaddockExit(tag, paddock);
    }
  }
  return alert.message;
}
