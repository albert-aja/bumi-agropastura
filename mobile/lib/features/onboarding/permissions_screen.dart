import 'dart:async';
import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../l10n/app_localizations.dart';
import 'permission_gateway.dart';

/// Shown once after the first sign-in. Nothing here is required: the app works
/// without any of these permissions.
class PermissionsScreen extends ConsumerStatefulWidget {
  const PermissionsScreen({super.key});

  @override
  ConsumerState<PermissionsScreen> createState() => _PermissionsScreenState();
}

class _PermissionsScreenState extends ConsumerState<PermissionsScreen>
    with WidgetsBindingObserver {
  final _states = <AppPermission, PermissionState>{};
  bool _asking = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_refresh());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  /// Back from the system settings, a permission may have changed.
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) unawaited(_refresh());
  }

  Future<void> _refresh() async {
    final gateway = ref.read(permissionGatewayProvider);
    for (final p in AppPermission.values) {
      try {
        final now = await gateway.status(p);
        if (!mounted) return;
        // Android reports a permanent refusal only in the answer to a request
        if (now == PermissionState.denied &&
            _states[p] == PermissionState.permanentlyDenied) {
          continue;
        }
        setState(() => _states[p] = now);
      } catch (_) {
        // an unknown state keeps the Allow button
      }
    }
  }

  Future<void> _ask(Iterable<AppPermission> permissions) async {
    if (_asking) return;
    setState(() => _asking = true);
    final gateway = ref.read(permissionGatewayProvider);
    // one system prompt at a time
    for (final p in permissions.toList()) {
      try {
        final result = await gateway.request(p);
        if (!mounted) return;
        setState(() => _states[p] = result);
      } catch (_) {}
    }
    if (mounted) setState(() => _asking = false);
  }

  Future<void> _remember() async {
    try {
      await ref.read(primerStoreProvider).markDone();
    } catch (_) {
      // it is offered again next time
    }
  }

  Future<void> _leave() async {
    await _remember();
    if (!mounted) return;
    context.canPop() ? context.pop() : context.go('/home');
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final askable = AppPermission.values.where(
      (p) =>
          _states[p] != PermissionState.granted &&
          _states[p] != PermissionState.permanentlyDenied,
    );

    return PopScope(
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) unawaited(_remember());
      },
      child: Scaffold(
        backgroundColor: context.colors.page,
        body: SafeArea(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Expanded(
                child: ListView(
                  padding: const EdgeInsets.all(AppSpace.screen),
                  children: [
                    const SizedBox(height: 8),
                    Text(l10n.permTitle, style: text.headlineSmall),
                    const SizedBox(height: 8),
                    Text(l10n.permIntro),
                    const SizedBox(height: AppSpace.section),
                    for (final p in AppPermission.values)
                      _PermissionCard(
                        permission: p,
                        state: _states[p],
                        onAllow: _asking ? null : () => _ask([p]),
                        onSettings: () =>
                            ref.read(permissionGatewayProvider).openSettings(),
                      ),
                  ],
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(
                  AppSpace.screen,
                  8,
                  AppSpace.screen,
                  8,
                ),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    PrimaryButton(
                      label: askable.isEmpty
                          ? l10n.permContinue
                          : l10n.permAllowAll,
                      onPressed: _asking
                          ? null
                          : askable.isEmpty
                          ? _leave
                          : () => _ask(askable),
                    ),
                    if (askable.isNotEmpty)
                      TextButton(
                        style: TextButton.styleFrom(
                          minimumSize: const Size.fromHeight(48),
                        ),
                        onPressed: _leave,
                        child: Text(l10n.permSkip),
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _PermissionCard extends StatelessWidget {
  const _PermissionCard({
    required this.permission,
    required this.state,
    required this.onAllow,
    required this.onSettings,
  });

  final AppPermission permission;
  final PermissionState? state;
  final VoidCallback? onAllow;
  final VoidCallback onSettings;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final (icon, title, body) = switch (permission) {
      AppPermission.camera => (
        Icons.photo_camera_outlined,
        l10n.permCameraTitle,
        l10n.permCameraBody,
      ),
      AppPermission.photos => (
        Icons.photo_library_outlined,
        l10n.permPhotosTitle,
        l10n.permPhotosBody,
      ),
      AppPermission.location => (
        Icons.location_on_outlined,
        l10n.permLocationTitle,
        l10n.permLocationBody,
      ),
      AppPermission.notifications => (
        Icons.notifications_active_outlined,
        l10n.permNotificationsTitle,
        l10n.permNotificationsBody,
      ),
    };
    final buttonStyle = OutlinedButton.styleFrom(minimumSize: const Size(48, 48));

    return Container(
      margin: const EdgeInsets.only(bottom: AppSpace.gap),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: context.colors.card,
        borderRadius: BorderRadius.circular(AppRadius.card),
        border: Border.all(color: context.colors.border),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _Illustration(icon: icon),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, style: text.titleSmall),
                const SizedBox(height: 4),
                Text(body, style: text.bodySmall),
                const SizedBox(height: 8),
                switch (state) {
                  PermissionState.granted => Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(Icons.check_circle, color: context.colors.ok),
                      const SizedBox(width: 6),
                      Text(
                        l10n.permAllowed,
                        style: TextStyle(
                          color: context.colors.okDark,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ],
                  ),
                  PermissionState.permanentlyDenied => OutlinedButton.icon(
                    style: buttonStyle,
                    onPressed: onSettings,
                    icon: const Icon(Icons.settings_outlined),
                    label: Text(l10n.permOpenSettings),
                  ),
                  _ => OutlinedButton(
                    style: buttonStyle,
                    onPressed: onAllow,
                    child: Text(l10n.permAllow),
                  ),
                },
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// A flat vector scene: warm circle, sage field furrows and sun, green linework.
class _Illustration extends StatelessWidget {
  const _Illustration({required this.icon});

  final IconData icon;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: CustomPaint(
      size: const Size.square(64),
      painter: _ScenePainter(
        ground: context.colors.warningTint,
        accent: context.colors.sage,
        sun: context.colors.sun,
      ),
      child: SizedBox.square(
        dimension: 64,
        child: Center(
          child: Icon(icon, size: 30, color: context.colors.brand),
        ),
      ),
    ),
  );
}

class _ScenePainter extends CustomPainter {
  const _ScenePainter({
    required this.ground,
    required this.accent,
    required this.sun,
  });

  final Color ground;
  final Color accent;
  final Color sun;

  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width;
    final centre = size.center(Offset.zero);
    canvas.drawCircle(centre, w / 2, Paint()..color = ground);
    canvas.drawCircle(Offset(w * .77, w * .22), w * .08, Paint()..color = sun);
    final furrow = Paint()
      ..color = accent
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.round
      ..strokeWidth = 2.5;
    for (final radius in [w * .34, w * .43]) {
      canvas.drawArc(
        Rect.fromCircle(center: centre, radius: radius),
        math.pi * .2,
        math.pi * .6,
        false,
        furrow,
      );
    }
  }

  @override
  bool shouldRepaint(_ScenePainter old) =>
      old.ground != ground || old.accent != accent || old.sun != sun;
}
