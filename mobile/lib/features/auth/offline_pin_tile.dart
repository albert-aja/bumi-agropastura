import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/auth/biometric_service.dart';
import '../../core/auth/offline_session_manager.dart';
import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

/// Bumped when a PIN is saved, so every place that shows PIN state reads it again.
final pinRevisionProvider = StateProvider<int>((ref) => 0);

/// The one PIN setup flow; true when a PIN was saved.
Future<bool> showPinSetupDialog(BuildContext context, WidgetRef ref) async {
  final saved = await showDialog<bool>(
    context: context,
    builder: (_) => const _PinSetupDialog(),
  );
  if (saved != true || !context.mounted) return false;
  ref.read(pinRevisionProvider.notifier).state++;
  return true;
}

/// Shows whether the offline shift PIN exists and lets the user set it.
class OfflinePinTile extends ConsumerStatefulWidget {
  const OfflinePinTile({super.key});

  @override
  ConsumerState<OfflinePinTile> createState() => _OfflinePinTileState();
}

class _OfflinePinTileState extends ConsumerState<OfflinePinTile> {
  late Future<bool> _hasPin = _load();
  bool _bioAvailable = false;
  bool _bioOn = false;

  @override
  void initState() {
    super.initState();
    _loadBiometric();
  }

  Future<void> _loadBiometric() async {
    final on = await ref.read(offlineSessionManagerProvider).biometricEnabled();
    final avail = await ref.read(biometricServiceProvider).isAvailable();
    if (mounted) {
      setState(() {
        _bioOn = on;
        _bioAvailable = avail;
      });
    }
  }

  /// Turning on needs one successful scan, so a wrong finger cannot enrol it.
  Future<void> _toggleBiometric(bool want) async {
    final l10n = AppLocalizations.of(context)!;
    final mgr = ref.read(offlineSessionManagerProvider);
    if (want) {
      final ok = await ref
          .read(biometricServiceProvider)
          .authenticate(l10n.biometricPrompt);
      if (!ok) return;
    }
    await mgr.setBiometricEnabled(want);
    if (mounted) setState(() => _bioOn = want);
  }

  Future<bool> _load() => ref.read(offlineSessionManagerProvider).hasPin();

  Future<void> _set() async {
    await showPinSetupDialog(context, ref);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    ref.listen(pinRevisionProvider, (_, _) {
      setState(() {
        _hasPin = _load();
      });
      unawaited(_loadBiometric());
    });
    return FutureBuilder<bool>(
      future: _hasPin,
      builder: (_, snap) {
        final has = snap.data == true;
        return Column(
          children: [
            Row(
              children: [
                Icon(
                  has ? Icons.lock_outline : Icons.lock_open_outlined,
                  color: has ? context.colors.ok : context.colors.muted,
                  size: 20,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    has
                        ? l10n.profileOfflinePinReady
                        : l10n.profileOfflinePinNotSet,
                  ),
                ),
                TextButton(
                  onPressed: _set,
                  child: Text(has ? l10n.pinChange : l10n.pinSet),
                ),
              ],
            ),
            if (has && _bioAvailable)
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                dense: true,
                secondary: const Icon(Icons.fingerprint),
                title: Text(l10n.biometricToggleTitle),
                subtitle: Text(l10n.biometricToggleSubtitle),
                value: _bioOn,
                onChanged: _toggleBiometric,
              ),
          ],
        );
      },
    );
  }
}

class _PinSetupDialog extends ConsumerStatefulWidget {
  const _PinSetupDialog();

  @override
  ConsumerState<_PinSetupDialog> createState() => _PinSetupDialogState();
}

class _PinSetupDialogState extends ConsumerState<_PinSetupDialog> {
  final _pin = TextEditingController();
  final _confirm = TextEditingController();
  String? _error;

  @override
  void dispose() {
    _pin.dispose();
    _confirm.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final l10n = AppLocalizations.of(context)!;
    final pin = _pin.text.trim();
    if (!OfflineSessionManager.isValidPin(pin)) {
      setState(() => _error = l10n.pinNewLength);
      return;
    }
    if (pin != _confirm.text.trim()) {
      setState(() => _error = l10n.pinMismatch);
      return;
    }
    await ref.read(offlineSessionManagerProvider).setPin(pin);
    // the PIN is saved; the crew list follows without holding the dialog
    unawaited(ref.read(sessionControllerProvider.notifier).rememberForCrew());
    if (mounted) Navigator.of(context).pop(true);
  }

  Widget _field(TextEditingController controller, String label) => TextField(
    controller: controller,
    keyboardType: TextInputType.number,
    obscureText: true,
    maxLength: 6,
    decoration: InputDecoration(labelText: label),
  );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return AlertDialog(
      title: Text(l10n.pinSetupTitle),
      scrollable: true,
      content: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l10n.pinSetupSubtitle),
          const SizedBox(height: 12),
          _field(_pin, l10n.pinLabel),
          _field(_confirm, l10n.pinConfirmLabel),
          if (_error != null)
            Text(_error!, style: TextStyle(color: context.colors.criticalDark)),
        ],
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(false),
          child: Text(l10n.logoutCancel),
        ),
        FilledButton(onPressed: _save, child: Text(l10n.pinSaveButton)),
      ],
    );
  }
}
