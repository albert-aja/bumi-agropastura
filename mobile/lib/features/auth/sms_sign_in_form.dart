import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_problem.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';

/// Separators removed, a leading 0 or 62 read as Indonesia; null when unusable.
/// The server applies the same rule.
String? normalizePhone(String raw) {
  var s = raw.replaceAll(RegExp(r'[\s().-]'), '');
  if (s.startsWith('00')) {
    s = '+${s.substring(2)}';
  } else if (s.startsWith('0')) {
    s = '+62${s.substring(1)}';
  } else if (s.startsWith('62')) {
    s = '+$s';
  }
  if (s.startsWith('+620')) s = '+62${s.substring(4)}';
  return RegExp(r'^\+[1-9]\d{7,14}$').hasMatch(s) ? s : null;
}

/// Phone number, then the 6-digit code from the SMS.
class SmsSignInForm extends ConsumerStatefulWidget {
  const SmsSignInForm({super.key, this.onBusy});

  /// Told when a request starts and ends.
  final ValueChanged<bool>? onBusy;

  @override
  ConsumerState<SmsSignInForm> createState() => _SmsSignInFormState();
}

class _SmsSignInFormState extends ConsumerState<SmsSignInForm> {
  static const _resendSeconds = 60;

  final _phoneCtrl = TextEditingController();
  final _codeCtrl = TextEditingController();
  Timer? _timer;
  int _cooldown = 0;
  String? _sentTo;
  String? _error;
  bool _busy = false;

  @override
  void dispose() {
    _timer?.cancel();
    _phoneCtrl.dispose();
    _codeCtrl.dispose();
    super.dispose();
  }

  String _message(AppLocalizations l10n, Object e) {
    final status = e is DioException ? e.response?.statusCode : null;
    return switch (status) {
      401 => l10n.loginCodeInvalid,
      422 => l10n.loginPhoneInvalid,
      429 => l10n.loginCodeTooMany,
      503 => l10n.loginSmsUnavailable,
      _ => problemText(l10n, problemOf(e)),
    };
  }

  Future<void> _run(Future<void> Function() action) async {
    final l10n = AppLocalizations.of(context)!;
    setState(() {
      _busy = true;
      _error = null;
    });
    widget.onBusy?.call(true);
    try {
      await action();
    } catch (e) {
      if (mounted) setState(() => _error = _message(l10n, e));
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        widget.onBusy?.call(false);
      }
    }
  }

  Future<void> _send(String phone) => _run(() async {
    await ref.read(sessionControllerProvider.notifier).requestSmsCode(phone);
    if (!mounted) return;
    setState(() {
      _sentTo = phone;
      _codeCtrl.clear();
      _cooldown = _resendSeconds;
    });
    _timer?.cancel();
    _timer = Timer.periodic(const Duration(seconds: 1), (t) {
      if (!mounted) return;
      setState(() => _cooldown--);
      if (_cooldown <= 0) t.cancel();
    });
  });

  void _submit() {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final sentTo = _sentTo;
    if (sentTo == null) {
      final phone = normalizePhone(_phoneCtrl.text);
      if (phone == null) {
        setState(() => _error = l10n.loginPhoneInvalid);
      } else {
        _send(phone);
      }
      return;
    }
    if (_codeCtrl.text.length != 6) {
      setState(() => _error = l10n.loginCodeInvalid);
      return;
    }
    _run(() async {
      await ref
          .read(sessionControllerProvider.notifier)
          .signInWithSmsCode(phone: sentTo, code: _codeCtrl.text);
      FocusManager.instance.primaryFocus?.unfocus();
      if (mounted) context.go('/home');
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final sentTo = _sentTo;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (sentTo == null)
          TextField(
            controller: _phoneCtrl,
            enabled: !_busy,
            keyboardType: TextInputType.phone,
            autofillHints: const [AutofillHints.telephoneNumber],
            textInputAction: TextInputAction.done,
            onSubmitted: (_) => _submit(),
            decoration: InputDecoration(
              labelText: l10n.loginPhoneLabel,
              helperText: l10n.loginPhoneHint,
              helperMaxLines: 2,
              prefixIcon: const Icon(Icons.phone_outlined),
            ),
          )
        else ...[
          Text('${l10n.loginCodeSent} ($sentTo)'),
          const SizedBox(height: AppSpace.gap),
          TextField(
            controller: _codeCtrl,
            enabled: !_busy,
            keyboardType: TextInputType.number,
            autofillHints: const [AutofillHints.oneTimeCode],
            inputFormatters: [
              FilteringTextInputFormatter.digitsOnly,
              LengthLimitingTextInputFormatter(6),
            ],
            textInputAction: TextInputAction.done,
            onSubmitted: (_) => _submit(),
            decoration: InputDecoration(
              labelText: l10n.loginCodeLabel,
              prefixIcon: const Icon(Icons.sms_outlined),
            ),
          ),
        ],
        const SizedBox(height: AppSpace.gap),
        if (_error != null) ErrorBanner(message: _error!),
        PrimaryButton(
          label: sentTo == null ? l10n.loginSendCode : l10n.loginVerifyCode,
          busyLabel: !_busy
              ? null
              : sentTo == null
              ? l10n.loginSendingCode
              : l10n.loginBusy,
          onPressed: _submit,
          icon: sentTo == null ? Icons.send : Icons.login,
        ),
        if (sentTo != null) ...[
          const SizedBox(height: 8),
          TextButton(
            style: TextButton.styleFrom(minimumSize: const Size(48, 48)),
            onPressed: _busy || _cooldown > 0 ? null : () => _send(sentTo),
            child: Text(
              _cooldown > 0 ? l10n.loginResendIn(_cooldown) : l10n.loginResend,
            ),
          ),
          TextButton(
            style: TextButton.styleFrom(minimumSize: const Size(48, 48)),
            onPressed: _busy
                ? null
                : () => setState(() {
                    _sentTo = null;
                    _error = null;
                  }),
            child: Text(l10n.loginChangeNumber),
          ),
        ],
      ],
    );
  }
}
