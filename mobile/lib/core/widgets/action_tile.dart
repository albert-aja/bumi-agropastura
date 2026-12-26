import 'package:material_ui/material_ui.dart';

import '../../widgets/ui/bumi_quick_action_button.dart';
import 'status_chip.dart';

class ActionTile extends StatelessWidget {
  const ActionTile({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
    this.tone = Tone.ok,
  });

  final Tone tone;
  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => BumiQuickActionButton(
    icon: icon,
    label: label,
    onTap: onTap,
    tone: tone,
  );
}
