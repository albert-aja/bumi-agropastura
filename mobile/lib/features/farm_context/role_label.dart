import '../../l10n/app_localizations.dart';

/// The name of a farm role, in the app's language.
String roleLabel(AppLocalizations l10n, String role) => switch (role) {
  'owner' => l10n.roleOwner,
  'manager' => l10n.roleManager,
  'supervisor' => l10n.roleSupervisor,
  'vet' => l10n.roleVet,
  'agronomist' => l10n.roleAgronomist,
  _ => l10n.roleFieldOperator,
};
