import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

String _todayIso() {
  final n = DateTime.now();
  return '${n.year.toString().padLeft(4, '0')}-'
      '${n.month.toString().padLeft(2, '0')}-'
      '${n.day.toString().padLeft(2, '0')}';
}

/// Supervisor+ circular internal transfer form wired to `POST /farms/{farmId}/transfers`.
class InternalTransferFormScreen extends ConsumerStatefulWidget {
  const InternalTransferFormScreen({super.key});

  @override
  ConsumerState<InternalTransferFormScreen> createState() =>
      _InternalTransferFormScreenState();
}

class _InternalTransferFormScreenState
    extends ConsumerState<InternalTransferFormScreen> {
  String _transferDate = _todayIso();
  String _originDomain = 'crop';
  String _destDomain = 'livestock';
  String _transferKind = 'residue_to_feed';
  final _itemCtrl = TextEditingController();
  final _uomCtrl = TextEditingController();
  final _notesCtrl = TextEditingController();
  TriStateReadingValue _quantity = const TriStateReadingValue.missing();
  TriStateReadingValue _unitCost = const TriStateReadingValue.missing();
  String? _error;
  bool _busy = false;

  @override
  void dispose() {
    _itemCtrl.dispose();
    _uomCtrl.dispose();
    _notesCtrl.dispose();
    super.dispose();
  }

  Future<void> _pickDate() async {
    final now = DateTime.now();
    final initial = DateTime.tryParse(_transferDate) ?? now;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: now.subtract(const Duration(days: 365 * 2)),
      lastDate: now.add(const Duration(days: 30)),
    );
    if (picked != null && mounted) {
      setState(() {
        _transferDate =
            '${picked.year.toString().padLeft(4, '0')}-'
            '${picked.month.toString().padLeft(2, '0')}-'
            '${picked.day.toString().padLeft(2, '0')}';
      });
    }
  }

  Future<void> _submit() async {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final label = _itemCtrl.text.trim();
    final uom = _uomCtrl.text.trim();
    final qty = _quantity.value;
    if (label.isEmpty) {
      setState(() => _error = l10n.transferItemRequired);
      return;
    }
    if (qty == null || qty <= 0) {
      setState(() => _error = l10n.transferQuantityRequired);
      return;
    }
    if (uom.isEmpty) {
      setState(() => _error = l10n.transferUomRequired);
      return;
    }
    setState(() {
      _error = null;
      _busy = true;
    });
    final cleanNotes = _notesCtrl.text.trim();
    final body = <String, Object?>{
      'transferDate': _transferDate,
      'originDomain': _originDomain,
      'destDomain': _destDomain,
      'transferKind': _transferKind,
      'itemLabel': label,
      'quantity': qty,
      'uomCode': uom,
      if (_unitCost.value != null) 'unitCost': _unitCost.value,
      if (cleanNotes.isNotEmpty) 'notes': cleanNotes,
    };
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.submitInternalTransfer(body);
    messenger.showSnackBar(SnackBar(content: Text(l10n.transferSaved)));
    await navigator.maybePop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    const anyScopes = [
      'inventory',
      'crop',
      'livestock',
      'post_production',
      'fertilizer',
    ];
    final canSubmit =
        farm != null &&
        farm.isSupervisorOrAbove &&
        anyScopes.any(farm.hasScope);

    final domains = [
      DropdownMenuItem(value: 'crop', child: Text(l10n.transferDomainCrop)),
      DropdownMenuItem(
        value: 'horticulture_hydroponics',
        child: Text(l10n.transferDomainHorticulture),
      ),
      DropdownMenuItem(
        value: 'livestock',
        child: Text(l10n.transferDomainLivestock),
      ),
      DropdownMenuItem(
        value: 'post_production',
        child: Text(l10n.transferDomainPostProduction),
      ),
      DropdownMenuItem(
        value: 'inventory',
        child: Text(l10n.transferDomainInventory),
      ),
    ];

    return Scaffold(
      appBar: AppBar(title: Text(l10n.transferTitle)),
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
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  title: Text(l10n.transferDateLabel),
                  subtitle: Text(_transferDate),
                  trailing: const Icon(Icons.calendar_today_outlined),
                  onTap: _pickDate,
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: _originDomain,
                  decoration: InputDecoration(
                    labelText: l10n.transferOriginLabel,
                  ),
                  items: domains,
                  onChanged: (v) {
                    if (v != null) setState(() => _originDomain = v);
                  },
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: _destDomain,
                  decoration: InputDecoration(
                    labelText: l10n.transferDestLabel,
                  ),
                  items: domains,
                  onChanged: (v) {
                    if (v != null) setState(() => _destDomain = v);
                  },
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: _transferKind,
                  decoration: InputDecoration(
                    labelText: l10n.transferKindLabel,
                  ),
                  items: [
                    DropdownMenuItem(
                      value: 'residue_to_feed',
                      child: Text(l10n.transferKindResidueToFeed),
                    ),
                    DropdownMenuItem(
                      value: 'manure_to_soil',
                      child: Text(l10n.transferKindManureToSoil),
                    ),
                    DropdownMenuItem(
                      value: 'byproduct_to_feed',
                      child: Text(l10n.transferKindByproductToFeed),
                    ),
                    DropdownMenuItem(
                      value: 'shared_resource',
                      child: Text(l10n.transferKindSharedResource),
                    ),
                    DropdownMenuItem(
                      value: 'other',
                      child: Text(l10n.transferKindOther),
                    ),
                  ],
                  onChanged: (v) {
                    if (v != null) setState(() => _transferKind = v);
                  },
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _itemCtrl,
                  decoration: InputDecoration(
                    labelText: l10n.transferItemLabel,
                  ),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.transferQuantityLabel,
                  unit: _uomCtrl.text.trim().isEmpty
                      ? 'qty'
                      : _uomCtrl.text.trim(),
                  value: _quantity,
                  onChanged: (v) => setState(() => _quantity = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _uomCtrl,
                  decoration: InputDecoration(
                    labelText: l10n.transferUomLabel,
                  ),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.transferUnitCostLabel,
                  unit: 'IDR',
                  value: _unitCost,
                  onChanged: (v) => setState(() => _unitCost = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _notesCtrl,
                  maxLines: 2,
                  decoration: InputDecoration(
                    labelText: l10n.transferNotesLabel,
                  ),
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
                  label: l10n.transferSubmit,
                  icon: Icons.swap_horiz,
                  onPressed: _busy ? null : _submit,
                ),
              ],
            ),
    );
  }
}
