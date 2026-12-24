import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/offline_session_manager.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

class OfflinePinScreen extends ConsumerStatefulWidget {
  const OfflinePinScreen({super.key});

  @override
  ConsumerState<OfflinePinScreen> createState() => _OfflinePinScreenState();
}

class _OfflinePinScreenState extends ConsumerState<OfflinePinScreen> {
  final _pinCtrl = TextEditingController();
  String? _error;

  @override
  void dispose() {
    _pinCtrl.dispose();
    super.dispose();
  }

  Future<void> _unlock() async {
    final l10n = AppLocalizations.of(context)!;
    final mgr = ref.read(offlineSessionManagerProvider);
    final pin = _pinCtrl.text.trim();
    if (!OfflineSessionManager.isValidPin(pin)) {
      setState(() => _error = l10n.pinInvalidLength);
      return;
    }
    final allowed = await mgr.canUnlockOffline(DateTime.now());
    if (!allowed) {
      setState(() => _error = l10n.pinGraceExpired);
      return;
    }
    final ok = await mgr.verifyPin(pin);
    if (!ok) {
      setState(() => _error = l10n.pinWrong);
      return;
    }
    await ref.read(sessionControllerProvider.notifier).completeOfflineUnlock();
    if (mounted) context.go('/home');
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    return Scaffold(
      appBar: AppBar(),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(AppSpace.screen),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Center(child: IconBadge(Icons.lock_outline)),
              const SizedBox(height: AppSpace.gap),
              Text(
                l10n.pinUnlockTitle,
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.headlineSmall,
              ),
              Text(
                l10n.pinUnlockSubtitle,
                textAlign: TextAlign.center,
                style: const TextStyle(color: AppColors.muted),
              ),
              const SizedBox(height: 24),
              TextField(
                controller: _pinCtrl,
                keyboardType: TextInputType.number,
                obscureText: true,
                maxLength: 6,
                decoration: InputDecoration(labelText: l10n.pinLabel),
              ),
              const SizedBox(height: AppSpace.gap),
              if (_error != null) ErrorBanner(message: _error!),
              PrimaryButton(label: l10n.pinUnlockButton, onPressed: _unlock, icon: Icons.lock_open_rounded),
            ],
          ),
        ),
      ),
    );
  }
}
