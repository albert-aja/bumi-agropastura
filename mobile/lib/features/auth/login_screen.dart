import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import '../../core/config/app_config.dart';
import '../../core/widgets/outdoor_button.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

class LoginScreen extends ConsumerStatefulWidget {
  const LoginScreen({super.key});

  @override
  ConsumerState<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends ConsumerState<LoginScreen> {
  final _emailCtrl = TextEditingController();
  final _passwordCtrl = TextEditingController();
  bool _busy = false;
  String? _error;

  @override
  void dispose() {
    _emailCtrl.dispose();
    _passwordCtrl.dispose();
    super.dispose();
  }

  Future<void> _signIn() async {
    final l10n = AppLocalizations.of(context)!;
    if (!AppConfig.hasSupabaseConfig) {
      setState(() => _error = l10n.loginMissingConfig);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final res = await Supabase.instance.client.auth.signInWithPassword(
        email: _emailCtrl.text.trim(),
        password: _passwordCtrl.text,
      );
      final session = res.session;
      final user = res.user;
      if (session == null || user == null) {
        setState(() => _error = l10n.loginInvalid);
        return;
      }
      await ref
          .read(sessionControllerProvider.notifier)
          .completeOnlineSignIn(
            accessToken: session.accessToken,
            userId: user.id,
          );
      if (mounted) context.go('/home');
    } catch (_) {
      setState(() => _error = l10n.loginInvalid);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);

    return Scaffold(
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    mainAxisAlignment: MainAxisAlignment.end,
                    children: [
                      TextButton.icon(
                        onPressed: () => ref
                            .read(sessionControllerProvider.notifier)
                            .toggleLocale(),
                        icon: const Icon(Icons.language),
                        label: Text(l10n.languageToggleLabel),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  const Icon(
                    Icons.agriculture_rounded,
                    size: 56,
                    color: Color(0xFF14532D),
                  ),
                  const SizedBox(height: 12),
                  Text(
                    l10n.appTitle,
                    textAlign: TextAlign.center,
                    style: theme.textTheme.headlineMedium?.copyWith(
                      fontWeight: FontWeight.w800,
                      color: const Color(0xFF14532D),
                    ),
                  ),
                  Text(
                    l10n.appSubtitle,
                    textAlign: TextAlign.center,
                    style: theme.textTheme.titleMedium,
                  ),
                  const SizedBox(height: 28),
                  TextField(
                    controller: _emailCtrl,
                    keyboardType: TextInputType.emailAddress,
                    decoration: InputDecoration(
                      labelText: l10n.loginEmailLabel,
                      border: const OutlineInputBorder(),
                    ),
                  ),
                  const SizedBox(height: 16),
                  TextField(
                    controller: _passwordCtrl,
                    obscureText: true,
                    decoration: InputDecoration(
                      labelText: l10n.loginPasswordLabel,
                      border: const OutlineInputBorder(),
                    ),
                  ),
                  if (_error != null) ...[
                    const SizedBox(height: 12),
                    Text(
                      _error!,
                      style: const TextStyle(
                        color: Color(0xFFB91C1C),
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ],
                  const SizedBox(height: 20),
                  OutdoorButton(
                    label: l10n.loginButton,
                    onPressed: _busy ? null : _signIn,
                    icon: Icons.login,
                  ),
                  const SizedBox(height: 12),
                  TextButton.icon(
                    onPressed: () => context.push('/pin-unlock'),
                    icon: const Icon(Icons.pin_outlined),
                    label: Text(l10n.loginOfflineHint),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
