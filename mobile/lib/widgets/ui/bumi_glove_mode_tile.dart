import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/theme_mode_provider.dart';
import '../../l10n/app_localizations.dart';

/// Toggle row for high-contrast one-hand glove mode (persisted on device).
class BumiGloveModeTile extends ConsumerWidget {
  const BumiGloveModeTile({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final enabled = ref.watch(gloveModeProvider);
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 56),
      child: SwitchListTile(
        value: enabled,
        onChanged: (next) => ref.read(gloveModeProvider.notifier).set(next),
        secondary: Icon(Icons.contrast, color: context.colors.brand),
        title: Text(l10n.gloveModeTitle),
        subtitle: Text(l10n.gloveModeSubtitle),
      ),
    );
  }
}
