import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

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
    showModalBottomSheet<void>(
      context: context,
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
          padding: const EdgeInsets.all(16),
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
            if (units.isEmpty) Text(l10n.equipmentEmpty),
            for (final e in units)
              Card(
                child: ListTile(
                  title: Text('${e['code']} · ${e['name']}'),
                  subtitle: Text([
                    _status(l10n, e['status']),
                    if (e['engineHours'] != null) l10n.equipmentHours('${e['engineHours']}'),
                    if (e['location'] != null) '${e['location']}',
                  ].join(' · ')),
                  trailing: const Icon(Icons.chevron_right),
                  onTap: e['status'] == 'retired' ? null : () => _actions(e),
                ),
              ),
          ],
        ),
      ),
    );
  }
}
