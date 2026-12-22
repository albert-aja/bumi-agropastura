import 'package:flutter/material.dart';

import '../../l10n/app_localizations.dart';

class TasksPlaceholderScreen extends StatelessWidget {
  const TasksPlaceholderScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.checklist_rounded, size: 56, color: Color(0xFF14532D)),
            const SizedBox(height: 12),
            Text(
              l10n.tasksTitle,
              style: Theme.of(context).textTheme.titleLarge?.copyWith(
                fontWeight: FontWeight.w800,
              ),
            ),
            const SizedBox(height: 8),
            Text(l10n.tasksPhase2Body, textAlign: TextAlign.center),
          ],
        ),
      ),
    );
  }
}
