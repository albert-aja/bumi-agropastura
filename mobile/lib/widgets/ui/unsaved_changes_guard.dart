import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';

/// Shared unsaved-changes Back guard for field forms.
/// When [isDirty] is true, pressing Back prompts a localized confirmation dialog
/// before popping so accidental taps never silently drop half-typed field input.
class UnsavedChangesGuard extends StatelessWidget {
  const UnsavedChangesGuard({
    super.key,
    required this.isDirty,
    required this.child,
  });

  final bool isDirty;
  final Widget child;

  Future<bool> _confirmDiscard(BuildContext context) async {
    final l10n = AppLocalizations.of(context)!;
    final discard = await showDialog<bool>(
      context: context,
      builder: (dialog) => AlertDialog(
        title: Text(l10n.unsavedTitle),
        content: Text(l10n.unsavedBody),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialog).pop(false),
            child: Text(l10n.unsavedStay),
          ),
          TextButton(
            style: TextButton.styleFrom(foregroundColor: context.colors.criticalDark),
            onPressed: () => Navigator.of(dialog).pop(true),
            child: Text(l10n.unsavedDiscard),
          ),
        ],
      ),
    );
    return discard ?? false;
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: !isDirty,
      onPopInvokedWithResult: (didPop, _) async {
        if (didPop) return;
        final navigator = Navigator.of(context);
        if (await _confirmDiscard(context) && navigator.mounted) {
          navigator.pop();
        }
      },
      child: child,
    );
  }
}
