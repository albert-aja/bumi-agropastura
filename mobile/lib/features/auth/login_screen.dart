import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/network/api_problem.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/bumi_logo.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_lang_toggle.dart';
import '../farm_context/farm_context_provider.dart';
import 'sms_sign_in_form.dart';

class LoginScreen extends ConsumerStatefulWidget {
  const LoginScreen({super.key});

  @override
  ConsumerState<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends ConsumerState<LoginScreen> {
  final _emailCtrl = TextEditingController();
  final _passwordCtrl = TextEditingController();
  bool _busy = false;
  bool _smsBusy = false;
  bool _obscurePassword = true;
  String? _error;
  bool _usePhone = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _offerPinUnlock());
  }

  /// A crew member who closed the app without signal starts on the PIN screen.
  Future<void> _offerPinUnlock() async {
    if (!mounted || ref.read(startupPinOfferedProvider)) return;
    // adding a crew member: somebody is signed in already
    if (GoRouterState.of(context).uri.queryParameters['add'] == '1') return;
    ref.read(startupPinOfferedProvider.notifier).state = true;
    var allowed = false;
    try {
      allowed = await ref
          .read(offlineSessionManagerProvider)
          .canUnlockOffline(DateTime.now());
    } catch (_) {
      // Unreadable secure storage leaves the normal sign-in.
    }
    if (allowed && mounted) context.go('/pin-unlock');
  }

  @override
  void dispose() {
    _emailCtrl.dispose();
    _passwordCtrl.dispose();
    super.dispose();
  }

  Future<void> _signIn() async {
    final l10n = AppLocalizations.of(context)!;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(sessionControllerProvider.notifier)
          .signInWithPassword(
            email: _emailCtrl.text.trim(),
            password: _passwordCtrl.text,
          );
      // before leaving: the keyboard must not stay over the next screen
      FocusManager.instance.primaryFocus?.unfocus();
      if (mounted) context.go('/home');
    } catch (e) {
      if (mounted) {
        setState(() => _error = problemText(l10n, problemOf(e, signingIn: true)));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final locale = ref.watch(sessionControllerProvider.select((s) => s.locale));
    // The Scaffold already shrinks by the keyboard height; this only adds room under the form.
    final keyboardOpen = MediaQuery.viewInsetsOf(context).bottom > 0;
    // leaving the screen or switching method would drop a sign-in in flight
    final locked = _busy || _smsBusy;

    return Scaffold(
      backgroundColor: context.colors.side,
      resizeToAvoidBottomInset: true,
      body: LayoutBuilder(
        builder: (context, box) => SingleChildScrollView(
          keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
          child: PhotoBanner(
            photo: Photos.paddy,
            top: .65,
            bottom: .75,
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
                      padding: const EdgeInsets.fromLTRB(20, 16, 20, 32),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Row(
                            crossAxisAlignment: CrossAxisAlignment.center,
                            children: [
                              Container(
                                padding: const EdgeInsets.all(6),
                                decoration: BoxDecoration(
                                  color: context.colors.card,
                                  borderRadius: BorderRadius.circular(14),
                                ),
                                child: const BumiLogo(height: 44),
                              ),
                              const SizedBox(width: 12),
                              Expanded(
                                child: Text(
                                  l10n.appTitle,
                                  style: Theme.of(context).textTheme.titleMedium
                                      ?.copyWith(color: context.colors.onDark),
                                ),
                              ),
                              const SizedBox(width: 8),
                              BumiLangToggle(
                                locale: locale,
                                dark: true,
                                onToggle: () => ref
                                    .read(sessionControllerProvider.notifier)
                                    .toggleLocale(),
                              ),
                            ],
                          ),
                          const SizedBox(height: 28),
                          Text(
                            l10n.loginHeadline,
                            style: BumiTheme.editorialHeadline(context),
                          ),
                        ],
                      ),
                    ),
                  ),
                  Container(
                    decoration: BoxDecoration(
                      color: context.colors.page,
                      borderRadius: BorderRadius.vertical(
                        top: Radius.circular(28),
                      ),
                    ),
                    padding: EdgeInsets.fromLTRB(20, 22, 20, keyboardOpen ? 40 : 16),
                    child: SafeArea(
                      top: false,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Text(
                            l10n.appSubtitle,
                            style: Theme.of(context).textTheme.titleLarge,
                          ),
                          const SizedBox(height: 14),
                          SegmentedButton<bool>(
                            segments: [
                              ButtonSegment(
                                value: false,
                                label: Text(l10n.loginMethodEmail),
                              ),
                              ButtonSegment(
                                value: true,
                                label: Text(l10n.loginMethodPhone),
                              ),
                            ],
                            selected: {_usePhone},
                            showSelectedIcon: false,
                            style: const ButtonStyle(
                              minimumSize: WidgetStatePropertyAll(Size(48, 48)),
                            ),
                            onSelectionChanged: locked
                                ? null
                                : (s) => setState(() {
                                    _usePhone = s.first;
                                    _error = null;
                                  }),
                          ),
                          const SizedBox(height: AppSpace.gap),
                          if (_usePhone)
                            SmsSignInForm(
                              onBusy: (busy) {
                                if (mounted) setState(() => _smsBusy = busy);
                              },
                            )
                          else ...[
                            TextField(
                              controller: _emailCtrl,
                              scrollPadding: const EdgeInsets.only(bottom: 120),
                              enabled: !_busy,
                              keyboardType: TextInputType.emailAddress,
                              textInputAction: TextInputAction.next,
                              decoration: InputDecoration(
                                labelText: l10n.loginEmailLabel,
                                prefixIcon: const Icon(Icons.mail_outline),
                              ),
                            ),
                            const SizedBox(height: AppSpace.gap),
                            TextField(
                              controller: _passwordCtrl,
                              scrollPadding: const EdgeInsets.only(bottom: 120),
                              enabled: !_busy,
                              obscureText: _obscurePassword,
                              textInputAction: TextInputAction.done,
                              onSubmitted: (_) {
                                if (!_busy) _signIn();
                              },
                              decoration: InputDecoration(
                                labelText: l10n.loginPasswordLabel,
                                prefixIcon: const Icon(Icons.lock_outline),
                                suffixIcon: IconButton(
                                  tooltip: _obscurePassword
                                      ? l10n.profilePasswordShow
                                      : l10n.profilePasswordHide,
                                  icon: Icon(
                                    _obscurePassword
                                        ? Icons.visibility_outlined
                                        : Icons.visibility_off_outlined,
                                  ),
                                  onPressed: () => setState(
                                    () => _obscurePassword = !_obscurePassword,
                                  ),
                                ),
                              ),
                            ),
                            const SizedBox(height: AppSpace.gap),
                            if (_error != null) ErrorBanner(message: _error!),
                            PrimaryButton(
                              label: l10n.loginButton,
                              busyLabel: _busy ? l10n.loginBusy : null,
                              onPressed: _signIn,
                              icon: Icons.login,
                            ),
                          ],
                          const SizedBox(height: 8),
                          TextButton.icon(
                            onPressed: locked ? null : () => context.push('/pin-unlock'),
                            icon: const Icon(Icons.pin_outlined),
                            label: Text(
                              l10n.loginOfflineHint,
                              textAlign: TextAlign.center,
                            ),
                          ),
                          TextButton.icon(
                            onPressed: locked
                                ? null
                                : () => context.push('/switch-person'),
                            icon: const Icon(Icons.switch_account_outlined),
                            label: Text(l10n.switchPersonTitle),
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
