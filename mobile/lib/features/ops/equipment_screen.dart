import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/list_row_card.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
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

  void _actions(Map<String, Object?> unit) {
    final l10n = AppLocalizations.of(context)!;
    final router = GoRouter.of(context);
    showAppSheet<void>(
      context,
      builder: (sheet) => ListView(
        shrinkWrap: true,
        children: [
          for (final action in equipmentActions(unit['category'] as String?))
            ListTile(
              minVerticalPadding: 14,
              title: Text(opsTitle(l10n, action)),
              onTap: () {
                Navigator.of(sheet).pop();
                router.push('/ops/${action.name}?equipmentId=${unit['id']}');
              },
            ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final q = _query.trim().toLowerCase();
    final units = ref
        .watch(fieldWorkProvider)
        .equipment
        .where((e) => '${e['code']} ${e['name']} ${e['location'] ?? ''}'.toLowerCase().contains(q))
        .toList();

    return Scaffold(
      appBar: AppBar(title: Text(l10n.actionEquipment)),
      body: RefreshIndicator(
        onRefresh: () => ref.read(fieldWorkProvider.notifier).sync(),
        child: ListView(
          padding: const EdgeInsets.all(AppSpace.screen),
          physics: const AlwaysScrollableScrollPhysics(),
          children: [
            TextField(
              decoration: InputDecoration(
                labelText: l10n.equipmentSearch,
                prefixIcon: const Icon(Icons.search),
              ),
              onChanged: (v) => setState(() => _query = v),
            ),
            const SizedBox(height: 8),
            if (units.isEmpty) EmptyState(icon: Icons.agriculture_outlined, message: l10n.equipmentEmpty),
            for (final e in units)
              AppCard(
                onTap: e['status'] == 'retired' ? null : () => _actions(e),
                child: Row(
                  children: [
                    const IconBadge(Icons.agriculture_outlined),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('${e['code']} · ${e['name']}', style: Theme.of(context).textTheme.titleMedium),
                          Text(
                            [
                              if (e['engineHours'] != null) l10n.equipmentHours('${e['engineHours']}'),
                              if (e['location'] != null) '${e['location']}',
                            ].join(' · '),
                            style: const TextStyle(color: AppColors.muted),
                          ),
                          const SizedBox(height: 6),
                          StatusChip(
                            label: _status(l10n, e['status']),
                            tone: switch (e['status']) {
                              'under_repair' => Tone.warning,
                              'retired' => Tone.neutral,
                              _ => Tone.ok,
                            },
                          ),
                        ],
                      ),
                    ),
                    if (e['status'] != 'retired') const Icon(Icons.chevron_right),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }
}
