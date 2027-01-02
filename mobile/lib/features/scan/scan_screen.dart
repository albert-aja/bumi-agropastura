import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:mobile_scanner/mobile_scanner.dart';

import '../gate/gate_pass.dart';
import '../../core/format.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../farm_context/farm_context_provider.dart';
import '../ops/ops_forms.dart';
import '../ops/ops_labels.dart';
import '../work/field_work_controller.dart';
import 'ear_tag_matcher.dart';
import 'nfc_reader.dart';
import 'scan_target.dart';

/// What can be done with a scanned label or NFC tag, limited to records cached for the active farm.
/// Null when the record is unknown here or outside the caller's scopes.
({
  String name,
  List<(OpsAction?, String)> routes,
  Map<String, String> subtitles,
})? actionsFor(
  ScanTarget target,
  FieldWorkState work,
  bool Function(String scope) hasScope,
) {
  Map<String, Object?>? find(List<Map<String, Object?>> list) =>
      list.where((e) => e['id'] == target.id).firstOrNull;
  String route(OpsAction a, String key, String id) => '/ops/${a.name}?$key=$id';

  switch (target.type) {
    case 'work_order':
      final order = work.order(target.id);
      if (order == null) return null;
      return (
        name: order.title,
        routes: [(null, '/work/${target.id}')],
        subtitles: const {},
      );
    case 'equipment':
      final unit = find(work.equipment);
      if (unit == null || !hasScope('equipment')) return null;
      return (
        name: '${unit['code']} · ${unit['name']}',
        routes: [
          for (final a in equipmentActions(unit['category'] as String?))
            (a, route(a, 'equipmentId', target.id)),
        ],
        subtitles: const {},
      );
    case 'group':
      final group = find(work.groups);
      if (group == null || !hasScope('livestock')) return null;
      return (
        name: '${group['name']}',
        routes: [
          for (final a in OpsAction.values.where((a) => a.isLivestock))
            (a, route(a, 'groupId', target.id)),
        ],
        subtitles: const {},
      );
    case 'pen':
      final pen = find(work.pens);
      if (pen == null || !hasScope('livestock')) return null;
      final code = (pen['code'] as String?)?.trim() ?? '';
      final name = code.isEmpty ? '${pen['name']}' : '$code · ${pen['name']}';
      final routes = <(OpsAction?, String)>[
        (OpsAction.movement, '/ops/movement?toPenId=${target.id}'),
      ];
      final subtitles = <String, String>{};
      final penGroups = work.groups.where((g) => g['penId'] == target.id);
      for (final group in penGroups) {
        final groupId = group['id'] as String?;
        if (groupId == null) continue;
        final groupName = '${group['name']}';
        for (final a in const [
          OpsAction.feed,
          OpsAction.weight,
          OpsAction.health,
          OpsAction.output,
          OpsAction.birthDeath,
        ]) {
          final path = route(a, 'groupId', groupId);
          routes.add((a, path));
          subtitles[path] = groupName;
        }
      }
      return (name: name, routes: routes, subtitles: subtitles);
    case 'manure_lot':
      final lot = find(work.manureLots);
      if (lot == null || !hasScope('livestock')) return null;
      // Feeding a digester is the only phone action on a lot, and only for usable stock.
      final usable = lot['voided'] != true &&
          lot['held'] != true &&
          ((lot['onHand'] as num?) ?? 0) > 0 &&
          work.digesters.isNotEmpty;
      return (
        name: '${lot['lotCode']}',
        routes: [
          if (usable)
            (OpsAction.digesterFeed, route(OpsAction.digesterFeed, 'lotId', target.id)),
        ],
        subtitles: const {},
      );
    default:
      final zone = find(work.zones);
      if (zone == null || !hasScope('crop')) return null;
      return (
        name: '${zone['code']} · ${zone['name']}',
        routes: [
          for (final a in const [
            OpsAction.reading,
            OpsAction.irrigation,
            OpsAction.scouting,
            OpsAction.harvest,
            OpsAction.cropTreatment,
          ])
            (a, route(a, 'zoneId', target.id)),
        ],
        subtitles: const {},
      );
  }
}

/// Read-only facts of a scanned manure lot.
class _ManureLotCard extends ConsumerWidget {
  const _ManureLotCard({required this.id});

  final String id;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final lot = ref
        .read(fieldWorkProvider)
        .manureLots
        .firstWhere((l) => l['id'] == id);
    final collectedOn = lot['collectedOn'] as String?;
    final onHand = lot['onHand'] as num?;
    final small = Theme.of(context).textTheme.bodySmall;
    return BumiCard(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l10n.scanManureLot, style: Theme.of(context).textTheme.titleSmall),
          if (onHand != null)
            Text(
              '${formatNumber(l10n.localeName, onHand)} ${lot['uomCode']}'
              '${collectedOn == null ? '' : ' · ${formatDay(l10n.localeName, collectedOn)}'}',
            ),
          if (lot['held'] == true) Text(l10n.scanLotHeld, style: small),
          const SizedBox(height: 8),
          SelectableText(id, style: small?.copyWith(color: context.colors.muted)),
          TextButton.icon(
            onPressed: () => Clipboard.setData(ClipboardData(text: id)),
            icon: const Icon(Icons.copy, size: 16),
            label: Text(l10n.scanCopyId),
          ),
        ],
      ),
    );
  }
}

/// Makes the camera controller; tests swap in one without a camera.
final scannerControllerFactoryProvider =
    Provider<MobileScannerController Function()>(
      (ref) => MobileScannerController.new,
    );

class ScanScreen extends ConsumerStatefulWidget {
  const ScanScreen({super.key, this.pick = false});

  /// Return the scanned text to the caller instead of acting on it.
  final bool pick;

  @override
  ConsumerState<ScanScreen> createState() => _ScanScreenState();
}

class _ScanScreenState extends ConsumerState<ScanScreen>
    with WidgetsBindingObserver {
  late final MobileScannerController _camera =
      ref.read(scannerControllerFactoryProvider)();
  bool _handling = false;
  bool _nfcReady = false;
  NfcReader? _nfc;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_initNfc());
  }

  /// The scanner widget leaves the lifecycle of a given controller to its owner.
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (!_camera.value.hasCameraPermission) return;
    if (state == AppLifecycleState.resumed) {
      unawaited(_camera.start());
    } else if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.hidden) {
      unawaited(_camera.stop());
    }
  }

  Future<void> _initNfc() async {
    final reader = ref.read(nfcReaderProvider);
    _nfc = reader;
    if (!await reader.isAvailable()) return;
    if (!mounted) return;
    setState(() => _nfcReady = true);
    await reader.start((raw) {
      if (mounted) unawaited(_found(raw));
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    unawaited(_nfc?.stop());
    unawaited(_camera.dispose());
    super.dispose();
  }

  Future<void> _found(String? raw) async {
    if (_handling) return;
    _handling = true;
    if (widget.pick) {
      if (raw == null) {
        _handling = false;
        return;
      }
      GoRouter.of(context).pop(raw);
      return;
    }
    final l10n = AppLocalizations.of(context)!;
    final router = GoRouter.of(context);
    final messenger = ScaffoldMessenger.of(context);
    final target = ScanTarget.parse(raw);
    final farm = ref.read(sessionControllerProvider).activeFarm;
    // A gate pass opens the check-in form; nothing is sent until the guard saves it.
    if (target == null && canUseGate(farm) && GatePass.structured(raw) != null) {
      router.pushReplacement('/gate', extra: raw);
      _handling = false;
      return;
    }
    final result = target == null
        ? null
        : actionsFor(
            target,
            ref.read(fieldWorkProvider),
            (s) => farm?.hasScope(s) ?? false,
          );

    if (result == null) {
      if (target != null && target.supportsPassport) {
        router.pushReplacement('/passport/${target.passportType}/${target.id}');
        _handling = false;
        return;
      }
      messenger.showSnackBar(
        SnackBar(
          content: Text(target == null ? l10n.scanNotBumi : l10n.scanUnknown),
        ),
      );
      await Future<void>.delayed(const Duration(seconds: 2));
      _handling = false;
      return;
    }
    if (result.routes case [(null, final path)]) {
      router.pushReplacement(path);
      return;
    }
    final path = await showBumiSheet<String>(
      context,
      builder: (sheet) => BumiBottomSheet(
        title: result.name,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (target!.supportsPassport)
              BumiCard(
                padding: const EdgeInsets.all(14),
                onTap: () => Navigator.of(sheet).pop(
                  '/passport/${target.passportType}/${target.id}',
                ),
                child: Row(
                  children: [
                    Icon(Icons.badge_outlined, color: context.colors.brand),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Text(
                        l10n.passportViewAction,
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                    ),
                    Icon(Icons.chevron_right, color: context.colors.muted),
                  ],
                ),
              ),
            if (_nfcReady &&
                const {'owner', 'manager', 'supervisor'}.contains(farm?.role))
              BumiCard(
                padding: const EdgeInsets.all(14),
                onTap: () {
                  Navigator.of(sheet).pop();
                  unawaited(_writeNfcTag(
                    'bumi://v1/${target.type}/${target.id}',
                    result.name,
                  ));
                },
                child: Row(
                  children: [
                    Icon(Icons.nfc, color: context.colors.brand),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Text(
                        l10n.nfcWriteAction,
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                    ),
                    Icon(Icons.chevron_right, color: context.colors.muted),
                  ],
                ),
              ),
            if (target.type == 'manure_lot') _ManureLotCard(id: target.id),
            for (final (action, path) in result.routes)
              BumiCard(
                padding: const EdgeInsets.all(14),
                onTap: () => Navigator.of(sheet).pop(path),
                child: Row(
                  children: [
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            opsTitle(l10n, action!),
                            style: Theme.of(context).textTheme.titleSmall,
                          ),
                          if (result.subtitles[path] case final sub?)
                            Text(
                              sub,
                              style: Theme.of(context).textTheme.bodySmall
                                  ?.copyWith(color: context.colors.muted),
                            ),
                        ],
                      ),
                    ),
                    Icon(Icons.chevron_right, color: context.colors.muted),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
    if (path != null) router.pushReplacement(path);
    _handling = false;
  }

  Future<void> _writeNfcTag(String uri, String label) async {
    final l10n = AppLocalizations.of(context)!;
    final reader = _nfc ?? ref.read(nfcReaderProvider);
    final messenger = ScaffoldMessenger.of(context);
    messenger.showSnackBar(SnackBar(content: Text(l10n.nfcWritePrompt(label))));
    final outcome = await reader!.writeUri(uri);
    if (!mounted) return;
    final message = switch (outcome) {
      NfcWriteResult.written => l10n.nfcWriteSuccess(label),
      NfcWriteResult.readOnly => l10n.nfcWriteReadOnly,
      NfcWriteResult.tooSmall => l10n.nfcWriteTooSmall,
      NfcWriteResult.unavailable => l10n.nfcWriteUnavailable,
      NfcWriteResult.cancelled => l10n.nfcWriteCancelled,
      NfcWriteResult.failed => l10n.nfcWriteFailed,
    };
    messenger.showSnackBar(SnackBar(content: Text(message)));
    if (_nfcReady) {
      await reader.start((raw) {
        if (mounted) unawaited(_found(raw));
      });
    }
  }

  Future<void> _openEarTagLookup() async {
    final l10n = AppLocalizations.of(context)!;
    final router = GoRouter.of(context);
    final work = ref.read(fieldWorkProvider);
    // no controller: one disposed here would still be in use while the sheet slides out
    var query = '';
    var matches = const <EarTagMatch>[];
    final targetPath = await showBumiSheet<String>(
      context,
      builder: (sheet) => StatefulBuilder(
        builder: (ctx, setSheetState) => BumiBottomSheet(
          title: l10n.earTagLookup,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              TextField(
                autofocus: true,
                textCapitalization: TextCapitalization.characters,
                decoration: InputDecoration(
                  hintText: l10n.earTagHint,
                  prefixIcon: const Icon(Icons.tag),
                ),
                onChanged: (value) => setSheetState(() {
                  query = value;
                  matches = matchEarTags(value, work.groups, animals: work.animals);
                }),
              ),
              const SizedBox(height: 12),
              if (query.trim().isNotEmpty && matches.isEmpty)
                Text(
                  l10n.earTagEmpty,
                  style: Theme.of(ctx)
                      .textTheme
                      .bodyMedium
                      ?.copyWith(color: ctx.colors.muted),
                ),
              for (final m in matches.take(8))
                BumiCard(
                  padding: const EdgeInsets.all(14),
                  onTap: () => Navigator.of(sheet).pop(
                    m.isGroup
                        ? '/ops/weight?groupId=${m.id}'
                        : '/passport/animal/${m.id}',
                  ),
                  child: Row(
                    children: [
                      Icon(
                        m.isGroup ? Icons.groups_outlined : Icons.pets_outlined,
                        color: ctx.colors.brand,
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Text(
                          m.label,
                          style: Theme.of(ctx).textTheme.titleSmall,
                        ),
                      ),
                      Icon(Icons.chevron_right, color: ctx.colors.muted),
                    ],
                  ),
                ),
            ],
          ),
        ),
      ),
    );
    if (targetPath != null && mounted) router.pushReplacement(targetPath);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(
        title: Text(l10n.actionScan),
        actions: [
          IconButton(
            constraints: const BoxConstraints(minWidth: 48, minHeight: 48),
            icon: const Icon(Icons.tag),
            tooltip: l10n.earTagLookup,
            onPressed: _openEarTagLookup,
          ),
        ],
      ),
      body: Stack(
        fit: StackFit.expand,
        children: [
          MobileScanner(
            controller: _camera,
            // continuous autofocus is the camera default; a tap refocuses
            tapToFocus: true,
            onDetect: (capture) =>
                _found(capture.barcodes.firstOrNull?.rawValue),
            errorBuilder: (_, _) => ColoredBox(
              color: context.colors.page,
              child: EmptyState(
                icon: Icons.no_photography_outlined,
                message: l10n.scanNoCamera,
              ),
            ),
          ),
          IgnorePointer(
            child: Center(
              child: Container(
                width: 228,
                height: 228,
                decoration: BoxDecoration(
                  border: Border.all(color: context.colors.onDark, width: 3),
                  borderRadius: BorderRadius.circular(20),
                ),
              ),
            ),
          ),
          if (_nfcReady)
            Positioned(
              top: 16,
              left: 0,
              right: 0,
              child: Center(
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 6,
                  ),
                  decoration: BoxDecoration(
                    color: context.colors.brand.withValues(alpha: 0.9),
                    borderRadius: BorderRadius.circular(AppRadius.pill),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(Icons.nfc, size: 16, color: context.colors.onDark),
                      const SizedBox(width: 6),
                      Text(
                        l10n.scanNfcReady,
                        style: TextStyle(
                          color: context.colors.onDark,
                          fontWeight: FontWeight.w600,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          Positioned(
            left: 24,
            right: 24,
            bottom: 36,
            child: SafeArea(
              top: false,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  _TorchButton(camera: _camera),
                  const SizedBox(height: AppSpace.gap),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 16,
                      vertical: 10,
                    ),
                    decoration: BoxDecoration(
                      color: context.colors.brand.withValues(alpha: 0.9),
                      borderRadius: BorderRadius.circular(AppRadius.pill),
                    ),
                    child: Text(
                      _nfcReady ? l10n.scanHintWithNfc : l10n.scanHint,
                      textAlign: TextAlign.center,
                      style: TextStyle(
                        color: context.colors.onDark,
                        fontWeight: FontWeight.w600,
                        fontSize: 13,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// Flashlight switch for dim barns and gates; absent when the phone has no torch.
class _TorchButton extends StatelessWidget {
  const _TorchButton({required this.camera});

  final MobileScannerController camera;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return ValueListenableBuilder<MobileScannerState>(
      valueListenable: camera,
      builder: (context, state, _) {
        if (state.torchState == TorchState.unavailable) {
          return const SizedBox.shrink();
        }
        final on = state.torchState == TorchState.on;
        return IconButton.filled(
          constraints: const BoxConstraints(minWidth: 56, minHeight: 56),
          style: IconButton.styleFrom(
            backgroundColor: on ? context.colors.sun : context.colors.brand,
            foregroundColor: on ? context.colors.side : context.colors.onDark,
          ),
          isSelected: on,
          tooltip: on ? l10n.scanTorchOff : l10n.scanTorchOn,
          icon: Icon(on ? Icons.flash_on : Icons.flash_off),
          onPressed: () => camera.toggleTorch(),
        );
      },
    );
  }
}
