import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/offline_session_manager.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_lang_toggle.dart';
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
    if (!await mgr.hasPin()) {
      if (mounted) setState(() => _error = l10n.pinNotSet);
      return;
    }
    final allowed = await mgr.canUnlockOffline(DateTime.now());
    if (!allowed) {
      setState(() => _error = l10n.pinGraceExpired);
      return;
    }
    final ok = await mgr.verifyPin(pin);
    if (!ok) {
      final stillSet = await mgr.hasPin();
      _pinCtrl.clear();
      if (mounted) {
        setState(() => _error = stillSet ? l10n.pinWrong : l10n.pinLockedOut);
      }
      return;
    }
    await ref.read(sessionControllerProvider.notifier).completeOfflineUnlock();
    if (mounted) context.go('/home');
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final locale = ref.watch(sessionControllerProvider.select((s) => s.locale));

    return Scaffold(
      appBar: AppBar(
        actions: [
          Padding(
            padding: const EdgeInsets.only(right: AppSpace.screen),
            child: BumiLangToggle(
              locale: locale,
              onToggle: () =>
                  ref.read(sessionControllerProvider.notifier).toggleLocale(),
            ),
          ),
        ],
      ),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(AppSpace.screen),
          child: BumiCard(
            padding: const EdgeInsets.all(20),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const Center(
                  child: IconBadge(
                    Icons.lock_outline,
                    tone: Tone.brand,
                    size: 56,
                  ),
                ),
                const SizedBox(height: 14),
                Text(
                  l10n.pinUnlockTitle,
                  textAlign: TextAlign.center,
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
                const SizedBox(height: 6),
                Text(
                  l10n.pinUnlockSubtitle,
                  textAlign: TextAlign.center,
                  style: TextStyle(color: context.colors.secondary),
                ),
                const SizedBox(height: 22),
                TextField(
                  controller: _pinCtrl,
                  keyboardType: TextInputType.number,
                  obscureText: true,
                  maxLength: 6,
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    fontSize: 22,
                    fontWeight: FontWeight.w700,
                    letterSpacing: 8,
                    fontFeatures: [FontFeature.tabularFigures()],
                  ),
                  decoration: InputDecoration(labelText: l10n.pinLabel),
                  onSubmitted: (_) => _unlock(),
                ),
                const SizedBox(height: AppSpace.gap),
                if (_error != null) ErrorBanner(message: _error!),
                PrimaryButton(
                  label: l10n.pinUnlockButton,
                  onPressed: _unlock,
                  icon: Icons.lock_open_rounded,
                ),
                const SizedBox(height: 8),
                TextButton(
                  onPressed: () => context.go('/login'),
                  child: Text(l10n.pinUseEmail),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
