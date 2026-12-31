import '../../widgets/ui/sheet_text_controller.dart';

import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../core/widgets/photo_banner.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_skeleton.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import 'ops_forms.dart';
import 'ops_labels.dart';

/// Offline equipment and facility lookup. Tap one to log against it.
class EquipmentScreen extends ConsumerStatefulWidget {
  const EquipmentScreen({super.key});

  @override
  ConsumerState<EquipmentScreen> createState() => _EquipmentScreenState();
}

class _EquipmentScreenState extends ConsumerState<EquipmentScreen> {
  String _query = '';

  String _status(AppLocalizations l10n, Object? status) => switch (status) {
    'under_repair' => l10n.equipmentUnderRepair,
    'retired' => l10n.equipmentRetired,
    _ => l10n.equipmentOperational,
  };

  String? _serviceIntervalLabel(
    AppLocalizations l10n,
    Map<String, Object?> unit,
  ) {
    final hours = num.tryParse('${unit['serviceIntervalHours'] ?? ''}');
    if (hours != null) {
      return l10n.equipmentServiceConfiguredHours(
        formatNumber(l10n.localeName, hours),
      );
    }
    final days = int.tryParse('${unit['serviceIntervalDays'] ?? ''}');
    return days == null ? null : l10n.equipmentServiceConfiguredDays('$days');
  }

  Future<void> _editServiceInterval(Map<String, Object?> unit) async {
    final l10n = AppLocalizations.of(context)!;
    final hours = num.tryParse('${unit['serviceIntervalHours'] ?? ''}');
    final days = int.tryParse('${unit['serviceIntervalDays'] ?? ''}');
    final controller = TextEditingController(
      text: hours?.toString() ?? days?.toString() ?? '',
    );
    final formKey = GlobalKey<FormState>();
    var cadence = hours != null
        ? 'hours'
        : days != null
        ? 'days'
        : 'none';
    final canUseHours = unit['category'] != 'facility';
    final result = await showDialog<(String, String?)>(
      context: context,
      builder: (dialogContext) => SheetTextController(
        controller: controller,
        child: StatefulBuilder(
          builder: (dialogContext, setDialogState) => AlertDialog(
            title: Text(l10n.equipmentServiceSettings),
            content: Form(
              key: formKey,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  DropdownButtonFormField<String>(
                    initialValue: cadence,
                    decoration: InputDecoration(
                      labelText: l10n.equipmentServiceInterval,
                    ),
                    items: [
                      if (canUseHours)
                        DropdownMenuItem(
                          value: 'hours',
                          child: Text(l10n.equipmentServiceHoursOption),
                        ),
                      DropdownMenuItem(
                        value: 'days',
                        child: Text(l10n.equipmentServiceDaysOption),
                      ),
                      DropdownMenuItem(
                        value: 'none',
                        child: Text(l10n.equipmentServiceNoInterval),
                      ),
                    ],
                    onChanged: (value) {
                      if (value != null) setDialogState(() => cadence = value);
                    },
                  ),
                  if (cadence != 'none') ...[
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: controller,
                      keyboardType: TextInputType.numberWithOptions(
                        decimal: cadence == 'hours',
                      ),
                      decoration: InputDecoration(
                        labelText: cadence == 'hours'
                            ? l10n.equipmentServiceHoursOption
                            : l10n.equipmentServiceDaysOption,
                      ),
                      validator: (value) {
                        final number = num.tryParse(value?.trim() ?? '');
                        if (number == null || !number.isFinite || number <= 0) {
                          return l10n.equipmentServiceInvalidInterval;
                        }
                        if (cadence == 'days' &&
                            number != number.roundToDouble()) {
                          return l10n.equipmentServiceInvalidInterval;
                        }
                        if (cadence == 'hours' &&
                            number * 10 != (number * 10).roundToDouble()) {
                          return l10n.equipmentServiceInvalidInterval;
                        }
                        return null;
                      },
                    ),
                  ],
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.of(dialogContext).pop(),
                child: Text(l10n.commonCancel),
              ),
              FilledButton(
                onPressed: () {
                  if (cadence != 'none' && !formKey.currentState!.validate()) {
                    return;
                  }
                  Navigator.of(dialogContext).pop((cadence, controller.text));
                },
                child: Text(l10n.equipmentServiceSave),
              ),
            ],
          ),
        ),
      ),
    );
    if (result == null || !mounted) return;
    await ref
        .read(fieldWorkProvider.notifier)
        .setEquipmentServiceInterval(
          unit['id']! as String,
          intervalHours: result.$1 == 'hours' ? num.parse(result.$2!) : null,
          intervalDays: result.$1 == 'days' ? int.parse(result.$2!) : null,
        );
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(l10n.equipmentServiceSaved)));
  }

  void _actions(Map<String, Object?> unit) {
    final l10n = AppLocalizations.of(context)!;
    final router = GoRouter.of(context);
    final role = ref.read(sessionControllerProvider).activeFarm?.role;
    final canConfigureService = const {
      'supervisor',
      'manager',
      'owner',
    }.contains(role);
    showBumiSheet<void>(
      context,
      builder: (sheet) => BumiBottomSheet(
        title: '${unit['code']} · ${unit['name']}',
        subtitle: unit['location'] as String?,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final action in equipmentActions(unit['category'] as String?))
              BumiCard(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 14,
                ),
                onTap: () {
                  Navigator.of(sheet).pop();
                  router.push('/ops/${action.name}?equipmentId=${unit['id']}');
                },
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        opsTitle(l10n, action),
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                    ),
                    Icon(Icons.chevron_right, color: context.colors.muted),
                  ],
                ),
              ),
            if (canConfigureService)
              BumiCard(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 14,
                ),
                onTap: () {
                  Navigator.of(sheet).pop();
                  _editServiceInterval(unit);
                },
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        l10n.equipmentServiceSettings,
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
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final lastSyncedAt = ref.watch(sessionControllerProvider).lastSyncedAt;
    final q = _query.trim().toLowerCase();
    final allEquipment = ref.watch(fieldWorkProvider).equipment;
    final units = allEquipment
        .where(
          (e) => '${e['code']} ${e['name']} ${e['location'] ?? ''}'
              .toLowerCase()
              .contains(q),
        )
        .toList();

    return Scaffold(
      appBar: AppBar(
        title: Text(l10n.actionEquipment),
        actions: [
          IconButton(
            tooltip: l10n.backupPowerTitle,
            icon: const Icon(Icons.bolt_outlined),
            onPressed: () => context.push('/backup-power'),
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: () => ref.read(fieldWorkProvider.notifier).sync(),
        child: ListView(
          padding: const EdgeInsets.all(AppSpace.screen),
          physics: const AlwaysScrollableScrollPhysics(),
          children: [
            const PhotoStrip(Photos.tractor),
            TextField(
              decoration: InputDecoration(
                labelText: l10n.equipmentSearch,
                prefixIcon: const Icon(Icons.search),
              ),
              onChanged: (v) => setState(() => _query = v),
            ),
            const SizedBox(height: AppSpace.gap),
            if (lastSyncedAt == null && allEquipment.isEmpty && ref.watch(sessionControllerProvider).isOnline && !ref.watch(sessionControllerProvider).syncFailed)
              BumiCardSkeletonList(label: l10n.uiLoading)
            else if (units.isEmpty)
              EmptyState(
                icon: Icons.agriculture_outlined,
                message: l10n.equipmentEmpty,
              ),
            for (final e in units)
              BumiCard(
                accentColor: switch (e['status']) {
                  'under_repair' => context.colors.warning,
                  'retired' => context.colors.muted,
                  _ => context.colors.ok,
                },
                padding: const EdgeInsets.all(14),
                onTap: e['status'] == 'retired' ? null : () => _actions(e),
                child: Row(
                  children: [
                    IconBadge(
                      Icons.agriculture_outlined,
                      tone: switch (e['status']) {
                        'under_repair' => Tone.warning,
                        'retired' => Tone.neutral,
                        _ => Tone.ok,
                      },
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            '${e['code']} · ${e['name']}',
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                          if (_serviceIntervalLabel(l10n, e)
                              case final intervalLabel?)
                            Text(
                              intervalLabel,
                              style: TextStyle(color: context.colors.secondary),
                            ),
                          Text(
                            [
                              if (e['engineHours'] != null)
                                l10n.equipmentHours(
                                  formatNumber(
                                    l10n.localeName,
                                    num.tryParse('${e['engineHours']}') ?? 0,
                                  ),
                                ),
                              if (e['location'] != null) '${e['location']}',
                            ].join(' · '),
                            style: TextStyle(color: context.colors.secondary),
                          ),
                          const SizedBox(height: 6),
                          StatusChip(
                            label: _status(l10n, e['status']),
                            showDot: true,
                            tone: switch (e['status']) {
                              'under_repair' => Tone.warning,
                              'retired' => Tone.neutral,
                              _ => Tone.ok,
                            },
                          ),
                        ],
                      ),
                    ),
                    if (e['status'] != 'retired')
                      Icon(Icons.chevron_right, color: context.colors.muted),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }
}
