import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_problem.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

/// The person's own name, editable while there is a connection.
class DisplayNameCard extends StatelessWidget {
  const DisplayNameCard({super.key, required this.name, required this.online});

  final String? name;
  final bool online;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return BumiCard(
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.profileDisplayName,
                  style: TextStyle(color: context.colors.muted, fontSize: 12),
                ),
                Text(
                  name ?? l10n.profileNameEmpty,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                if (!online)
                  Text(
                    l10n.profileNameOffline,
                    style: TextStyle(
                      color: context.colors.secondary,
                      fontSize: 13,
                    ),
                  ),
              ],
            ),
          ),
          IconButton(
            tooltip: l10n.profileNameEdit,
            icon: const Icon(Icons.edit_outlined),
            constraints: const BoxConstraints(minWidth: 48, minHeight: 48),
            onPressed: !online
                ? null
                : () => showModalBottomSheet<void>(
                    context: context,
                    isScrollControlled: true,
                    useSafeArea: true,
                    builder: (_) => _DisplayNameSheet(initial: name ?? ''),
                  ),
          ),
        ],
      ),
    );
  }
}

class _DisplayNameSheet extends ConsumerStatefulWidget {
  const _DisplayNameSheet({required this.initial});

  final String initial;

  @override
  ConsumerState<_DisplayNameSheet> createState() => _DisplayNameSheetState();
}

class _DisplayNameSheetState extends ConsumerState<_DisplayNameSheet> {
  late final _ctrl = TextEditingController(text: widget.initial);
  String? _error;
  bool _busy = false;

  @override
  void dispose() {
    _ctrl.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final name = _ctrl.text.trim();
    if (name.isEmpty || name.runes.length > 80) {
      setState(() => _error = l10n.profileNameInvalid);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    final messenger = ScaffoldMessenger.maybeOf(context);
    try {
      await ref
          .read(sessionControllerProvider.notifier)
          .updateDisplayName(name);
      if (!mounted) return;
      Navigator.of(context).pop();
      messenger?.showSnackBar(SnackBar(content: Text(l10n.profileNameSaved)));
    } catch (e) {
      if (mounted) {
        setState(() {
          _busy = false;
          _error = problemText(l10n, problemOf(e));
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Padding(
      padding: EdgeInsets.fromLTRB(
        AppSpace.screen,
        AppSpace.screen,
        AppSpace.screen,
        AppSpace.screen + MediaQuery.viewInsetsOf(context).bottom,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.profileNameEdit,
            style: Theme.of(context).textTheme.titleLarge,
          ),
          const SizedBox(height: AppSpace.gap),
          TextField(
            controller: _ctrl,
            autofocus: true,
            textCapitalization: TextCapitalization.words,
            textInputAction: TextInputAction.done,
            onSubmitted: (_) => _save(),
            decoration: InputDecoration(labelText: l10n.profileDisplayName),
          ),
          const SizedBox(height: AppSpace.gap),
          if (_error != null) ErrorBanner(message: _error!),
          PrimaryButton(
            label: l10n.opsSave,
            onPressed: _busy ? null : _save,
            icon: Icons.check,
          ),
        ],
      ),
    );
  }
}
