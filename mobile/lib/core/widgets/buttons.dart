import 'package:material_ui/material_ui.dart';

import '../theme/app_colors.dart';
import '../theme/app_theme.dart';

class PrimaryButton extends StatelessWidget {
  const PrimaryButton({
    super.key,
    required this.label,
    required this.onPressed,
    this.icon,
    this.busyLabel,
  });

  final String label;
  final VoidCallback? onPressed;
  final IconData? icon;

  /// Set while the action runs: the button is off and shows a spinner with this text.
  final String? busyLabel;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: double.infinity,
    child: busyLabel != null
        ? FilledButton.icon(
            onPressed: null,
            icon: SizedBox.square(
              dimension: 18,
              child: CircularProgressIndicator(
                strokeWidth: 2.5,
                color: context.colors.brand,
              ),
            ),
            label: Text(busyLabel!, textAlign: TextAlign.center),
          )
        : icon == null
        ? FilledButton(
            onPressed: onPressed,
            child: Text(label, textAlign: TextAlign.center),
          )
        : FilledButton.icon(
            onPressed: onPressed,
            icon: Icon(icon),
            label: Text(label, textAlign: TextAlign.center),
          ),
  );
}

class SecondaryButton extends StatelessWidget {
  const SecondaryButton({
    super.key,
    required this.label,
    required this.onPressed,
    this.icon,
    this.danger = false,
  });

  final String label;
  final VoidCallback? onPressed;
  final IconData? icon;
  final bool danger;

  @override
  Widget build(BuildContext context) {
    final style = danger
        ? OutlinedButton.styleFrom(foregroundColor: context.colors.criticalDark)
        : null;
    final text = Text(label, textAlign: TextAlign.center);
    return icon == null
        ? OutlinedButton(style: style, onPressed: onPressed, child: text)
        : OutlinedButton.icon(
            style: style,
            onPressed: onPressed,
            icon: Icon(icon),
            label: text,
          );
  }
}

/// Holds the main action at the bottom of a full-screen page, above the keyboard.
class BottomActionBar extends StatelessWidget {
  const BottomActionBar({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) => Padding(
    padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
    child: SafeArea(
      top: false,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(
          AppSpace.screen,
          8,
          AppSpace.screen,
          14,
        ),
        child: child,
      ),
    ),
  );
}
