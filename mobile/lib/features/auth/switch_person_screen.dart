import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/auth/offline_session_manager.dart';
import '../../core/theme/app_colors.dart';
import '../../core/widgets/dialogs.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

/// Hands a shared phone to another crew member by their own PIN. Works without a connection.
class SwitchPersonScreen extends ConsumerStatefulWidget {
  const SwitchPersonScreen({super.key});

  @override
  ConsumerState<SwitchPersonScreen> createState() => _SwitchPersonScreenState();
}

class _SwitchPersonScreenState extends ConsumerState<SwitchPersonScreen> {
  late Future<List<CrewProfile>> _crew = _load();

  Future<List<CrewProfile>> _load() async {
    final me = ref.read(sessionControllerProvider).userId;
    final all = await ref.read(offlineSessionManagerProvider).listCrewProfiles();
    return [for (final p in all) if (p.userId != me) p];
  }

  Future<void> _take(CrewProfile person) async {
    final l10n = AppLocalizations.of(context)!;
    final session = ref.read(sessionControllerProvider.notifier);
    final router = GoRouter.of(context);
    final messenger = ScaffoldMessenger.of(context);
    final pin = await showDialog<String>(context: context, builder: (_) => _PinDialog(name: person.displayName));
    if (pin == null) return;
    if (await session.switchCrew(person.userId, pin)) {
      router.go('/home');
      return;
    }
    messenger.showSnackBar(SnackBar(content: Text(l10n.switchPersonFailed)));
    // a profile with too many wrong tries is gone from the list
    if (mounted) setState(() => _crew = _load());
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(l10n.switchPersonTitle)),
      body: FutureBuilder<List<CrewProfile>>(
        future: _crew,
        builder: (context, snapshot) {
          final crew = snapshot.data;
          if (crew == null) return const SizedBox.shrink();
          return ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Text(
                crew.isEmpty ? l10n.switchPersonEmpty : l10n.switchPersonHint,
                style: TextStyle(color: context.colors.muted),
              ),
              const SizedBox(height: 8),
              for (final person in crew)
                Card(
                  child: ListTile(
                    leading: const Icon(Icons.person_outline),
                    title: Text(person.displayName),
                    onTap: () => _take(person),
                  ),
                ),
              const SizedBox(height: 12),
              OutlinedButton.icon(
                onPressed: () => context.push('/login?add=1'),
                icon: const Icon(Icons.person_add_alt),
                label: Text(l10n.switchPersonAdd),
              ),
            ],
          );
        },
      ),
    );
  }
}

class _PinDialog extends StatefulWidget {
  const _PinDialog({required this.name});

  final String name;

  @override
  State<_PinDialog> createState() => _PinDialogState();
}

class _PinDialogState extends State<_PinDialog> {
  final _pin = TextEditingController();

  @override
  void dispose() {
    _pin.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return AppDialog(
      title: widget.name,
      content: TextField(
        controller: _pin,
        autofocus: true,
        obscureText: true,
        keyboardType: TextInputType.number,
        maxLength: 6,
        decoration: InputDecoration(labelText: l10n.pinLabel),
        onChanged: (_) => setState(() {}),
        onSubmitted: (_) => Navigator.pop(context, _pin.text),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: Text(l10n.commonCancel)),
        FilledButton(
          onPressed: OfflineSessionManager.isValidPinEntry(_pin.text) ? () => Navigator.pop(context, _pin.text) : null,
          child: Text(l10n.switchPersonTitle),
        ),
      ],
    );
  }
}
