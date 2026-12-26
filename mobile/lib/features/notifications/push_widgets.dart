import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/push/push_service.dart';
import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';

/// Profile row for fire messages: switch when allowed, hint when not.
class PushTile extends ConsumerStatefulWidget {
  const PushTile({super.key});

  @override
  ConsumerState<PushTile> createState() => _PushTileState();
}

class _PushTileState extends ConsumerState<PushTile> {
  @override
  void initState() {
    super.initState();
    final push = ref.read(pushControllerProvider.notifier);
    push.start().then((ok) {
      if (ok && ref.read(pushControllerProvider).permission == PushPermission.granted) {
        push.loadFirePref();
      }
    });
  }

  Future<void> _toggle(bool on) async {
    final saved = await ref.read(pushControllerProvider.notifier).setFire(on);
    if (!saved && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(AppLocalizations.of(context)!.pushSaveFailed)),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final push = ref.watch(pushControllerProvider);
    final theme = Theme.of(context).textTheme;
    final granted = push.available && push.permission == PushPermission.granted;
    final hint = !push.available
        ? l10n.pushUnavailable
        : push.permission == PushPermission.denied
        ? l10n.pushDenied
        : l10n.pushFireMessagesHint;
    return Row(
      children: [
        Icon(
          granted ? Icons.notifications_active_outlined : Icons.notifications_off_outlined,
          color: granted ? context.colors.sage : context.colors.muted,
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(l10n.pushFireMessages, style: theme.titleSmall),
              Text(hint, style: theme.bodySmall),
            ],
          ),
        ),
        if (granted)
          Switch(value: push.fireOn ?? true, onChanged: push.fireOn == null ? null : _toggle)
        else if (push.available)
          TextButton(
            onPressed: ref.read(pushControllerProvider.notifier).enable,
            child: Text(l10n.pushAllow),
          ),
      ],
    );
  }
}

/// Asks for message permission the first time the fire watch screen opens.
class AskPushOnce extends ConsumerStatefulWidget {
  const AskPushOnce({super.key});

  @override
  ConsumerState<AskPushOnce> createState() => _AskPushOnceState();
}

class _AskPushOnceState extends ConsumerState<AskPushOnce> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) ref.read(pushControllerProvider.notifier).askOnce();
    });
  }

  @override
  Widget build(BuildContext context) => const SizedBox.shrink();
}

/// Starts push once the app is up and routes incoming fire messages.
class PushListener extends ConsumerStatefulWidget {
  const PushListener({
    super.key,
    required this.messengerKey,
    required this.onOpenFire,
    required this.onSync,
    required this.child,
  });

  final GlobalKey<ScaffoldMessengerState> messengerKey;
  final void Function(String? farmId) onOpenFire;
  final VoidCallback onSync;
  final Widget child;

  @override
  ConsumerState<PushListener> createState() => _PushListenerState();
}

class _PushListenerState extends ConsumerState<PushListener> {
  @override
  void initState() {
    super.initState();
    ref
        .read(pushControllerProvider.notifier)
        .start(onForeground: _foreground, onOpened: _opened);
  }

  void _opened(PushMessage m) {
    if (m.isFire) widget.onOpenFire(m.farmId);
  }

  void _foreground(PushMessage m) {
    if (!m.isFire) return;
    widget.onSync();
    final messenger = widget.messengerKey.currentState;
    final ctx = widget.messengerKey.currentContext;
    if (messenger == null || ctx == null) return;
    final l10n = AppLocalizations.of(ctx)!;
    messenger.showSnackBar(
      SnackBar(
        content: Text(m.body ?? m.title ?? l10n.pushFireBanner),
        duration: const Duration(seconds: 8),
        action: SnackBarAction(label: l10n.pushOpen, onPressed: () => _opened(m)),
      ),
    );
  }

  @override
  Widget build(BuildContext context) => widget.child;
}
