import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/theme_mode_provider.dart';
import '../../l10n/app_localizations.dart';

/// Reminder shown while glove mode is on, with a one-tap way out.
class GloveModeBanner extends ConsumerWidget {
  const GloveModeBanner({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!ref.watch(gloveModeProvider)) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    return Material(
      color: context.colors.infoTint,
      child: Padding(
        padding: const EdgeInsets.only(left: 12, right: 4),
        child: Row(
          children: [
            Icon(Icons.contrast, size: 18, color: context.colors.infoDark),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                l10n.gloveModeActive,
                style: TextStyle(color: context.colors.infoDark, fontWeight: FontWeight.w700),
              ),
            ),
            TextButton(
              style: TextButton.styleFrom(minimumSize: const Size(64, 48)),
              onPressed: () => ref.read(gloveModeProvider.notifier).set(false),
              child: Text(l10n.gloveModeTurnOff),
            ),
          ],
        ),
      ),
    );
  }
}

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
