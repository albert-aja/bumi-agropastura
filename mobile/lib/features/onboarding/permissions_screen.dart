import 'dart:async';
import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import 'permission_gateway.dart';

/// Shown once after the first sign-in, one permission per slide. Nothing here is
/// required: the app works without any of these permissions.
class PermissionsScreen extends ConsumerStatefulWidget {
  const PermissionsScreen({super.key});

  @override
  ConsumerState<PermissionsScreen> createState() => _PermissionsScreenState();
}

class _PermissionsScreenState extends ConsumerState<PermissionsScreen>
    with WidgetsBindingObserver {
  final _states = <AppPermission, PermissionState>{};
  final _pages = PageController();
  int _page = 0;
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
    _pages.dispose();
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

  static const _slides = AppPermission.values;

  /// Asks for the slide's permission and moves on, unless only Settings can grant it now.
  Future<void> _ask(int page) async {
    if (_asking) return;
    setState(() => _asking = true);
    PermissionState? result;
    try {
      result = await ref.read(permissionGatewayProvider).request(_slides[page]);
    } catch (_) {
      // the phone could not ask; the slide stays as it was
    }
    if (!mounted) return;
    setState(() {
      _asking = false;
      if (result != null) _states[_slides[page]] = result;
    });
    // a swipe while the system prompt was up already moved them
    if (result != null && result != PermissionState.permanentlyDenied && page == _page) await _next();
  }

  Future<void> _next() async {
    if (_page >= _slides.length - 1) return _leave();
    await _pages.nextPage(duration: const Duration(milliseconds: 320), curve: Curves.easeInOutCubic);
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
    final state = _states[_slides[_page]];
    final granted = state == PermissionState.granted;
    final last = _page == _slides.length - 1;
    final (label, action) = switch (state) {
      PermissionState.granted => (last ? l10n.permGetStarted : l10n.permNext, _next),
      PermissionState.permanentlyDenied => (
        l10n.permOpenSettings,
        () => ref.read(permissionGatewayProvider).openSettings(),
      ),
      _ => (l10n.permAllow, () => _ask(_page)),
    };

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
              Align(
                alignment: AlignmentDirectional.centerEnd,
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 8),
                  child: TextButton(
                    style: TextButton.styleFrom(minimumSize: const Size(64, 48)),
                    onPressed: _leave,
                    child: Text(l10n.permSkipAll),
                  ),
                ),
              ),
              Expanded(
                child: PageView(
                  controller: _pages,
                  onPageChanged: (page) => setState(() => _page = page),
                  children: [
                    for (final p in _slides) _Slide(permission: p, granted: _states[p] == PermissionState.granted),
                  ],
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(AppSpace.screen, 8, AppSpace.screen, 8),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    _Dots(count: _slides.length, current: _page),
                    const SizedBox(height: AppSpace.section),
                    PrimaryButton(label: label, onPressed: _asking ? null : action),
                    // keeps its room when hidden, so the main button does not jump
                    Visibility(
                      visible: !granted,
                      maintainSize: true,
                      maintainAnimation: true,
                      maintainState: true,
                      child: TextButton(
                        style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                        onPressed: _asking ? null : _next,
                        child: Text(l10n.permSkip),
                      ),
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

class _Slide extends StatelessWidget {
  const _Slide({required this.permission, required this.granted});

  final AppPermission permission;
  final bool granted;

  Widget _picture(BuildContext context, double size) {
    final name = switch (permission) {
      AppPermission.camera => 'camera',
      AppPermission.photos => 'gallery',
      AppPermission.location => 'gps',
      AppPermission.notifications => 'notification',
    };
    return Image.asset(
      'assets/onboarding/$name.png',
      width: size,
      height: size,
      // the files are far larger than the slot; decode only what is shown
      cacheWidth: math.max(1, (size * MediaQuery.devicePixelRatioOf(context)).round()),
      excludeFromSemantics: true,
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final (title, body) = switch (permission) {
      AppPermission.camera => (l10n.permCameraTitle, l10n.permCameraBody),
      AppPermission.photos => (l10n.permPhotosTitle, l10n.permPhotosBody),
      AppPermission.location => (l10n.permLocationTitle, l10n.permLocationBody),
      AppPermission.notifications => (l10n.permNotificationsTitle, l10n.permNotificationsBody),
    };

    // centred when there is room, scrolls on a small phone or with large text
    return LayoutBuilder(
      builder: (context, box) => SingleChildScrollView(
        padding: const EdgeInsets.symmetric(horizontal: AppSpace.screen * 2),
        child: ConstrainedBox(
          constraints: BoxConstraints(minHeight: box.maxHeight),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              _picture(context, math.min(box.maxWidth * .8, box.maxHeight * .55)),
              const SizedBox(height: 28),
              Text(title, textAlign: TextAlign.center, style: BumiTheme.editorialHeadline(context)),
              const SizedBox(height: 12),
              Text(body, textAlign: TextAlign.center, style: text.bodyLarge?.copyWith(color: context.colors.secondary)),
              const SizedBox(height: 16),
              // the same height with or without the badge, so slides line up
              Visibility(
                visible: granted,
                maintainSize: true,
                maintainAnimation: true,
                maintainState: true,
                child: StatusChip(label: l10n.permAllowed, tone: Tone.ok),
              ),
              const SizedBox(height: 8),
            ],
          ),
        ),
      ),
    );
  }
}

/// The active step is a pill, the others dots.
class _Dots extends StatelessWidget {
  const _Dots({required this.count, required this.current});

  final int count;
  final int current;

  @override
  Widget build(BuildContext context) => Semantics(
    label: AppLocalizations.of(context)!.permStep(current + 1, count),
    child: Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        for (var i = 0; i < count; i++)
          AnimatedContainer(
            key: ValueKey('perm-dot-$i'),
            duration: const Duration(milliseconds: 250),
            margin: const EdgeInsets.symmetric(horizontal: 4),
            width: i == current ? 24 : 8,
            height: 8,
            decoration: BoxDecoration(
              color: i == current ? context.colors.brand : context.colors.borderStrong,
              borderRadius: BorderRadius.circular(AppRadius.pill),
            ),
          ),
      ],
    ),
  );
}
