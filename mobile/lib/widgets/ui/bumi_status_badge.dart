import 'package:material_ui/material_ui.dart';

import '../../core/widgets/status_chip.dart';

export '../../core/widgets/status_chip.dart' show Tone;

/// High-contrast outdoor status pill. Wraps safely at large text scales.
class BumiStatusBadge extends StatelessWidget {
  const BumiStatusBadge({
    super.key,
    required this.label,
    required this.tone,
    this.icon,
    this.showDot = false,
  });

  final String label;
  final Tone tone;
  final IconData? icon;
  final bool showDot;

  @override
  Widget build(BuildContext context) =>
      StatusChip(label: label, tone: tone, icon: icon, showDot: showDot);
}
