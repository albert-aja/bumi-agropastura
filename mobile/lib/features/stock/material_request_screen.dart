import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

/// Supervisor+ material / stock reservation request (queued offline with Idempotency-Key).
class MaterialRequestScreen extends ConsumerStatefulWidget {
  const MaterialRequestScreen({super.key, this.itemId});

  final String? itemId;

  @override
  ConsumerState<MaterialRequestScreen> createState() =>
      _MaterialRequestScreenState();
}

class _MaterialRequestScreenState extends ConsumerState<MaterialRequestScreen> {
  late String? _itemId = widget.itemId;
  String _refType = 'work_order';
  String? _refId;
  TriStateReadingValue _quantity = const TriStateReadingValue.missing();
  String? _neededBy;
  String? _error;
  bool _busy = false;

  Future<void> _pickDate() async {
    final now = DateTime.now();
    final initial = _neededBy != null
        ? DateTime.tryParse(_neededBy!) ?? now
        : now;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: now.subtract(const Duration(days: 7)),
      lastDate: now.add(const Duration(days: 365)),
    );
    if (picked != null && mounted) {
      setState(() {
        _neededBy =
            '${picked.year.toString().padLeft(4, '0')}-'
            '${picked.month.toString().padLeft(2, '0')}-'
            '${picked.day.toString().padLeft(2, '0')}';
      });
    }
  }

  Future<void> _submit() async {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final qty = _quantity.value;
    if (_itemId == null || _refId == null || qty == null || qty <= 0) {
      setState(() => _error = l10n.matReqQuantityRequired);
      return;
    }
    setState(() {
      _error = null;
      _busy = true;
    });
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.requestReservation(
      itemId: _itemId!,
      quantity: qty,
      referenceType: _refType,
      referenceId: _refId!,
      neededBy: _neededBy,
    );
    messenger.showSnackBar(SnackBar(content: Text(l10n.matReqSaved)));
    await navigator.maybePop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final work = ref.watch(fieldWorkProvider);
    final canSubmit =
        farm != null && farm.isSupervisorOrAbove && farm.hasScope('inventory');

    final targets = switch (_refType) {
      'zone' => {
        for (final z in work.zones)
          if (z['id'] is String)
            z['id']! as String: '${z['name'] ?? z['code'] ?? z['id']}',
      },
      'herd' => {
        for (final g in work.groups)
          if (g['id'] is String)
            g['id']! as String: '${g['name'] ?? g['code'] ?? g['id']}',
      },
      'equipment' => {
        for (final e in work.equipment)
          if (e['id'] is String)
            e['id']! as String: '${e['name'] ?? e['code'] ?? e['id']}',
      },
      _ => {
        for (final o in work.orders) o.id: o.title,
      },
    };

    final selectedItem = work.stock
        .where((s) => s['itemId'] == _itemId)
        .firstOrNull;
    final uom = selectedItem?['uomCode']?.toString() ?? '';

    return Scaffold(
      appBar: AppBar(title: Text(l10n.matReqTitle)),
      body: !canSubmit
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(AppSpace.screen),
                child: Text(l10n.supervisorToolsRoleRequired),
              ),
            )
          : ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                DropdownButtonFormField<String>(
                  initialValue: work.stock.any((s) => s['itemId'] == _itemId)
                      ? _itemId
                      : (work.stock.firstOrNull?['itemId'] as String?),
                  decoration: InputDecoration(
                    labelText: l10n.matReqItemLabel,
                  ),
                  items: [
                    for (final s in work.stock)
                      if (s['itemId'] is String)
                        DropdownMenuItem(
                          value: s['itemId']! as String,
                          child: Text('${s['name'] ?? s['code']}'),
                        ),
                  ],
                  onChanged: (v) => setState(() => _itemId = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.matReqQuantityLabel,
                  unit: uom.isEmpty ? 'qty' : uom,
                  value: _quantity,
                  onChanged: (v) => setState(() => _quantity = v),
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: _refType,
                  decoration: InputDecoration(
                    labelText: l10n.matReqRefTypeLabel,
                  ),
                  items: [
                    DropdownMenuItem(
                      value: 'work_order',
                      child: Text(l10n.stockWorkOrder),
                    ),
                    DropdownMenuItem(
                      value: 'zone',
                      child: Text(l10n.opsFieldZoneId),
                    ),
                    DropdownMenuItem(
                      value: 'herd',
                      child: Text(l10n.opsFieldGroupId),
                    ),
                    DropdownMenuItem(
                      value: 'equipment',
                      child: Text(l10n.woCreateTargetEquipment),
                    ),
                  ],
                  onChanged: (v) {
                    if (v != null) {
                      setState(() {
                        _refType = v;
                        _refId = null;
                      });
                    }
                  },
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: targets.containsKey(_refId)
                      ? _refId
                      : targets.keys.firstOrNull,
                  decoration: InputDecoration(
                    labelText: l10n.matReqRefIdLabel,
                  ),
                  items: [
                    for (final e in targets.entries)
                      DropdownMenuItem(value: e.key, child: Text(e.value)),
                  ],
                  onChanged: (v) => setState(() => _refId = v),
                ),
                const SizedBox(height: AppSpace.gap),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  title: Text(l10n.matReqNeededByLabel),
                  subtitle: Text(_neededBy ?? l10n.fieldMissingDash),
                  trailing: const Icon(Icons.calendar_today_outlined),
                  onTap: _pickDate,
                ),
                if (_error != null) ...[
                  const SizedBox(height: 12),
                  Text(
                    _error!,
                    style: TextStyle(
                      color: context.colors.criticalDark,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ],
                const SizedBox(height: 20),
                PrimaryButton(
                  label: l10n.matReqSubmit,
                  icon: Icons.bookmark_add_outlined,
                  onPressed: _busy
                      ? null
                      : () {
                          _itemId ??=
                              work.stock.firstOrNull?['itemId'] as String?;
                          _refId ??= targets.keys.firstOrNull;
                          _submit();
                        },
                ),
              ],
            ),
    );
  }
}
