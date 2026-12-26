import 'package:material_ui/material_ui.dart';

import '../../widgets/ui/bumi_card.dart';

export 'status_chip.dart' show Tone;

/// Every boxed block. A tone other than neutral tints the card.
class AppCard extends StatelessWidget {
  const AppCard({
    super.key,
    required this.child,
    this.tone = Tone.neutral,
    this.accentColor,
    this.onTap,
    this.padding,
  });

  final Widget child;
  final Tone tone;
  final Color? accentColor;
  final VoidCallback? onTap;
  final EdgeInsets? padding;

  @override
  Widget build(BuildContext context) => BumiCard(
    tone: tone,
    accentColor: accentColor,
    onTap: onTap,
    padding: padding,
    child: child,
  );
}
