import 'package:material_ui/material_ui.dart';

import '../../widgets/ui/bumi_empty_state.dart';
import '../theme/app_theme.dart';
import 'app_card.dart';

class EmptyState extends StatelessWidget {
  const EmptyState({
    super.key,
    required this.icon,
    required this.message,
    this.actionLabel,
    this.onAction,
  });

  final IconData icon;
  final String message;
  final String? actionLabel;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) => BumiEmptyState(
    icon: icon,
    message: message,
    actionLabel: actionLabel,
    onAction: onAction,
  );
}

class ErrorBanner extends StatelessWidget {
  const ErrorBanner({
    super.key,
    required this.message,
    this.tone = Tone.critical,
    this.icon = Icons.warning_amber_rounded,
  });

  final String message;
  final Tone tone;
  final IconData icon;

  @override
  Widget build(BuildContext context) => AppCard(
    tone: tone,
    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
    child: Row(
      children: [
        Icon(icon, color: tone.textColor(context), size: 20),
        const SizedBox(width: AppSpace.gap),
        Expanded(
          child: Text(
            message,
            style: TextStyle(
              color: tone.textColor(context),
              fontWeight: FontWeight.w500,
            ),
          ),
        ),
      ],
    ),
  );
}

class LoadingState extends StatelessWidget {
  const LoadingState({super.key});

  @override
  Widget build(BuildContext context) =>
      const Center(child: CircularProgressIndicator());
}
