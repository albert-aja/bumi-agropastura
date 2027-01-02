import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import 'offline_pin_tile.dart';

/// Who closed the card. Kept in memory: it comes back on the next app start,
/// or for another person on a shared phone.
final _dismissedByProvider = StateProvider<String?>((ref) => null);

final _hasPinProvider = FutureProvider.autoDispose<bool>((ref) {
  ref.watch(pinRevisionProvider);
  ref.watch(sessionControllerProvider.select((s) => s.userId));
  return ref.read(offlineSessionManagerProvider).hasPin();
});

/// Says why a Shift PIN helps, for someone who has none yet.
class ShiftPinNudge extends ConsumerWidget {
  const ShiftPinNudge({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final userId = ref.watch(sessionControllerProvider.select((s) => s.userId));
    // unknown or unreadable counts as "has one": no nagging on a guess
    final hasPin = ref.watch(_hasPinProvider).valueOrNull ?? true;
    if (hasPin || ref.watch(_dismissedByProvider) == (userId ?? '')) {
      return const SizedBox.shrink();
    }
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    return Container(
      margin: const EdgeInsets.fromLTRB(AppSpace.screen, 8, AppSpace.screen, 0),
      padding: const EdgeInsets.fromLTRB(12, 10, 12, 4),
      decoration: BoxDecoration(
        color: context.colors.brandSoft,
        borderRadius: BorderRadius.circular(AppRadius.card),
        border: Border.all(color: context.colors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Icon(Icons.pin_outlined, color: context.colors.brand),
              const SizedBox(width: 8),
              Expanded(
                child: Text(l10n.pinNudgeTitle, style: text.titleSmall),
              ),
            ],
          ),
          const SizedBox(height: 4),
          Text(l10n.pinNudgeBody, style: text.bodySmall),
          OverflowBar(
            alignment: MainAxisAlignment.end,
            spacing: 8,
            children: [
              TextButton(
                style: TextButton.styleFrom(minimumSize: const Size(48, 48)),
                onPressed: () => ref.read(_dismissedByProvider.notifier).state =
                    userId ?? '',
                child: Text(l10n.pinNudgeDismiss),
              ),
              FilledButton(
                style: FilledButton.styleFrom(minimumSize: const Size(48, 48)),
                onPressed: () => showPinSetupDialog(context, ref),
                child: Text(l10n.pinSet),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
