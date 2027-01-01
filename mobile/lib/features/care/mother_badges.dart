import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_status_badge.dart';

/// Pregnant, lactating, dry and mated-not-checked badges of an animal's `motherState`, as sent by the server
/// and kept with the cached animal list. Null draws nothing.
List<Widget> motherBadges(AppLocalizations l10n, Object? motherState) {
  if (motherState is! Map) return const [];
  return [
    if (motherState['pregnant'] == true) BumiStatusBadge(label: l10n.motherPregnant, tone: Tone.info),
    if (motherState['lactating'] == true) BumiStatusBadge(label: l10n.motherLactating, tone: Tone.info),
    if (motherState['dry'] == true) BumiStatusBadge(label: l10n.motherDry, tone: Tone.neutral),
    if (motherState['matedUnchecked'] == true)
      BumiStatusBadge(label: l10n.motherMatedUnchecked, tone: Tone.warning),
  ];
}
