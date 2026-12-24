import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import '../../core/config/app_config.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/states.dart';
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

    return Scaffold(
      backgroundColor: AppColors.brand,
      body: LayoutBuilder(
        builder: (context, box) => SingleChildScrollView(
          child: PhotoBanner(
            photo: Photos.paddy,
            top: .7,
            bottom: .5,
            child: ConstrainedBox(
              constraints: BoxConstraints(
                minHeight: box.maxHeight,
                minWidth: box.maxWidth,
              ),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SafeArea(
                    bottom: false,
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(24, 24, 24, 40),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Container(
                            padding: const EdgeInsets.all(10),
                            decoration: BoxDecoration(
                              color: AppColors.card,
                              borderRadius: BorderRadius.circular(
                                AppRadius.card,
                              ),
                            ),
                            child: Image.asset(
                              'assets/logo.png',
                              height: 76,
                              semanticLabel: l10n.appTitle,
                            ),
                          ),
                          const SizedBox(height: 22),
                          Text(
                            l10n.loginHeadline,
                            style: Theme.of(context).textTheme.headlineLarge
                                ?.copyWith(
                                  color: AppColors.card,
                                  fontWeight: FontWeight.w700,
                                  height: 1.15,
                                ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  Container(
                    decoration: const BoxDecoration(
                      color: AppColors.page,
                      borderRadius: BorderRadius.vertical(
                        top: Radius.circular(30),
                      ),
                    ),
                    padding: const EdgeInsets.all(AppSpace.screen),
                    child: SafeArea(
                      top: false,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Text(
                            l10n.appSubtitle,
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                          const SizedBox(height: AppSpace.gap),
                          TextField(
                            controller: _emailCtrl,
                            keyboardType: TextInputType.emailAddress,
                            decoration: InputDecoration(
                              labelText: l10n.loginEmailLabel,
                            ),
                          ),
                          const SizedBox(height: AppSpace.gap),
                          TextField(
                            controller: _passwordCtrl,
                            obscureText: true,
                            decoration: InputDecoration(
                              labelText: l10n.loginPasswordLabel,
                            ),
                          ),
                          const SizedBox(height: AppSpace.gap),
                          if (_error != null) ErrorBanner(message: _error!),
                          PrimaryButton(
                            label: l10n.loginButton,
                            onPressed: _busy ? null : _signIn,
                            icon: Icons.login,
                          ),
                          const SizedBox(height: 4),
                          TextButton.icon(
                            onPressed: () => context.push('/pin-unlock'),
                            icon: const Icon(Icons.pin_outlined),
                            label: Text(
                              l10n.loginOfflineHint,
                              textAlign: TextAlign.center,
                            ),
                          ),
                          TextButton.icon(
                            onPressed: () => ref
                                .read(sessionControllerProvider.notifier)
                                .toggleLocale(),
                            icon: const Icon(Icons.language),
                            label: Text(l10n.languageToggleLabel),
                          ),
                        ],
                      ),
                    ),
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
