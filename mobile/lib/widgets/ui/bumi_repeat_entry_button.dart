import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';

/// One-tap field ergonomics button that pre-fills a form with the worker's
/// last submitted values for the same form key. Enforces >= 48dp touch target.
class BumiRepeatEntryButton extends StatelessWidget {
  const BumiRepeatEntryButton({
    super.key,
    required this.onPressed,
    this.enabled = true,
  });

  final VoidCallback onPressed;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 48, minWidth: 48),
      child: OutlinedButton.icon(
        onPressed: enabled ? onPressed : null,
        icon: Icon(
          Icons.history,
          size: 20,
          color: enabled ? context.colors.brand : context.colors.muted,
        ),
        label: Text(l10n.repeatLastEntry),
      ),
    );
  }
}
