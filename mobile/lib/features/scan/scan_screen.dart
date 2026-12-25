import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:mobile_scanner/mobile_scanner.dart';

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
import 'scan_target.dart';

/// What can be done with a scanned label, limited to records cached for the active farm.
/// Null when the record is unknown here.
({String name, List<(OpsAction?, String)> routes})? actionsFor(
  ScanTarget target,
  FieldWorkState work,
  bool Function(String scope) hasScope,
) {
  Map<String, Object?>? find(List<Map<String, Object?>> list) =>
      list.where((e) => e['id'] == target.id).firstOrNull;
  String route(OpsAction a, String key) => '/ops/${a.name}?$key=${target.id}';

  switch (target.type) {
    case 'work_order':
      final order = work.order(target.id);
      if (order == null) return null;
      return (name: order.title, routes: [(null, '/work/${target.id}')]);
    case 'equipment':
      final unit = find(work.equipment);
      if (unit == null || !hasScope('equipment')) return null;
      return (
        name: '${unit['code']} · ${unit['name']}',
        routes: [
          for (final a in equipmentActions(unit['category'] as String?))
            (a, route(a, 'equipmentId')),
        ],
      );
    case 'group':
      final group = find(work.groups);
      if (group == null || !hasScope('livestock')) return null;
      return (
        name: '${group['name']}',
        routes: [
          for (final a in OpsAction.values.where((a) => a.isLivestock))
            (a, route(a, 'groupId')),
        ],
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
            (a, route(a, 'zoneId')),
        ],
      );
  }
}

class ScanScreen extends ConsumerStatefulWidget {
  const ScanScreen({super.key});

  @override
  ConsumerState<ScanScreen> createState() => _ScanScreenState();
}

class _ScanScreenState extends ConsumerState<ScanScreen> {
  bool _handling = false;

  Future<void> _found(String? raw) async {
    if (_handling) return;
    _handling = true;
    final l10n = AppLocalizations.of(context)!;
    final router = GoRouter.of(context);
    final messenger = ScaffoldMessenger.of(context);
    final target = ScanTarget.parse(raw);
    final farm = ref.read(sessionControllerProvider).activeFarm;
    final result = target == null
        ? null
        : actionsFor(
            target,
            ref.read(fieldWorkProvider),
            (s) => farm?.hasScope(s) ?? false,
          );

    if (result == null) {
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
            for (final (action, path) in result.routes)
              BumiCard(
                padding: const EdgeInsets.all(14),
                onTap: () => Navigator.of(sheet).pop(path),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        opsTitle(l10n, action!),
                        style: Theme.of(context).textTheme.titleSmall,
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

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(l10n.actionScan)),
      body: Stack(
        fit: StackFit.expand,
        children: [
          MobileScanner(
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
          Positioned(
            left: 24,
            right: 24,
            bottom: 36,
            child: SafeArea(
              top: false,
              child: Center(
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 10,
                  ),
                  decoration: BoxDecoration(
                    color: context.colors.brand.withValues(alpha: 0.9),
                    borderRadius: BorderRadius.circular(AppRadius.pill),
                  ),
                  child: Text(
                    l10n.scanHint,
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      color: context.colors.onDark,
                      fontWeight: FontWeight.w600,
                      fontSize: 13,
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
