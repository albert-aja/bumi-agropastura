import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../core/sync/sync_engine.dart' show consumptionType;
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';

double? _counted(String? s) {
  final n = double.tryParse((s ?? '').trim().replaceAll(',', '.'));
  return n != null && n >= 0 && n.isFinite ? n : null;
}

/// The request body, or null when nothing was counted or a number cannot be read.
/// An empty field means not counted and is left out; zero is sent as zero.
Map<String, Object?>? buildStockCount({
  required String id,
  required String? binId,
  required DateTime countedAt,
  required String notes,
  required List<Map<String, Object?>> sheet,
  required Map<String, String> quantities,
  required List<Map<String, String>> found,
}) {
  if (binId == null) return null;
  final lines = <Map<String, Object?>>[];
  for (final lot in sheet) {
    if (lot['binId'] != binId) continue;
    final text = (quantities[lot['lotId']] ?? '').trim();
    if (text.isEmpty) continue;
    final qty = _counted(text);
    if (qty == null) return null;
    lines.add({'lotId': lot['lotId'], 'itemId': lot['itemId'], 'foundLotCode': null, 'countedQty': qty});
  }
  for (final f in found) {
    final code = (f['code'] ?? '').trim();
    final qty = _counted(f['qty']);
    if ((f['itemId'] ?? '').isEmpty && code.isEmpty && (f['qty'] ?? '').trim().isEmpty) continue;
    if ((f['itemId'] ?? '').isEmpty || code.isEmpty || qty == null) return null;
    lines.add({'lotId': null, 'itemId': f['itemId'], 'foundLotCode': code, 'countedQty': qty});
  }
  if (lines.isEmpty) return null;
  return {
    'id': id,
    'binId': binId,
    'countedAt': countedAt.toUtc().toIso8601String(),
    'notes': notes.trim().isEmpty ? null : notes.trim(),
    'lines': lines,
  };
}

/// Counts one bin. The book quantity is never shown.
class StockCountScreen extends ConsumerStatefulWidget {
  const StockCountScreen({super.key});

  @override
  ConsumerState<StockCountScreen> createState() => _StockCountScreenState();
}

class _StockCountScreenState extends ConsumerState<StockCountScreen>
    with FormDraftMixin<StockCountScreen> {
  String? _bin;
  String _notes = '';
  Map<String, String> _quantities = {};
  List<Map<String, String>> _found = [];
  bool _busy = false;

  @override
  String? get draftName => 'stockCount';

  @override
  Map<String, Object?> draftData() => {
    'bin': ?_bin,
    if (_notes.isNotEmpty) 'notes': _notes,
    if (_quantities.values.any((v) => v.isNotEmpty)) 'quantities': _quantities,
    if (_found.isNotEmpty) 'found': _found,
  };

  @override
  void applyDraft(Map<String, Object?> data) {
    _bin = data['bin'] as String?;
    _notes = data['notes'] as String? ?? '';
    _quantities = Map<String, String>.from(data['quantities'] as Map? ?? const {});
    _found = [
      for (final f in data['found'] as List? ?? const []) Map<String, String>.from(f as Map),
    ];
  }

  @override
  void resetForm() => applyDraft(const {});

  Future<void> _save() async {
    if (_busy) return;
    final work = ref.read(fieldWorkProvider);
    // Built at the moment of saving, so the count time is not the time of syncing.
    final body = buildStockCount(
      id: const Uuid().v4(),
      binId: _bin,
      countedAt: DateTime.now(),
      notes: _notes,
      sheet: work.countSheet,
      quantities: _quantities,
      found: _found,
    );
    if (body == null) return;
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    try {
      await controller.submitStockCount(body);
      await finishDraft();
      messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
      navigator.pop();
      controller.sync();
    } catch (_) {
      if (mounted) {
        setState(() => _busy = false);
        messenger.showSnackBar(SnackBar(content: Text(l10n.localSaveFailed)));
      }
    }
  }

  Widget _number(String name, String label, String value, String? suffix, ValueChanged<String> onChanged) =>
      TextFormField(
        key: Key(name),
        initialValue: value,
        decoration: InputDecoration(labelText: label, suffixText: suffix),
        keyboardType: const TextInputType.numberWithOptions(decimal: true),
        onChanged: onChanged,
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final canUse = ref.watch(sessionControllerProvider).activeFarm?.hasScope('inventory') ?? false;
    final bins = {
      for (final s in work.countSheet) s['binId']! as String: '${s['binCode']}',
    };
    final lots = work.countSheet.where((s) => s['binId'] == _bin).toList();
    final items = {
      for (final s in work.stock) s['itemId']! as String: s,
    };
    final unsentUse = work.records.any((r) => r.recordType == consumptionType && r.syncStatus == 'pending');
    final empty = lots.where((l) => (_quantities[l['lotId']] ?? '').trim().isEmpty).toList();
    final ready = !unsentUse &&
        buildStockCount(
              id: '',
              binId: _bin,
              countedAt: DateTime.now(),
              notes: _notes,
              sheet: work.countSheet,
              quantities: _quantities,
              found: _found,
            ) !=
            null;

    return UnsavedChangesGuard(
      isDirty: !_busy && draftData().isNotEmpty,
      onDiscard: finishDraft,
      child: Scaffold(
        appBar: AppBar(title: Text(l10n.countTitle)),
        body: !canUse
            ? EmptyState(icon: Icons.lock_outline, message: l10n.stockNoAccess)
            : ListView(
                key: ValueKey('count#$draftGeneration'),
                padding: const EdgeInsets.all(AppSpace.screen),
                children: [
                  if (draftRestored) DraftBanner(onClear: clearDraft),
                  if (unsentUse) ...[
                    ErrorBanner(message: l10n.countSendUseFirst, tone: Tone.warning),
                    const SizedBox(height: 12),
                  ],
                  DropdownButtonFormField<String>(
                    key: const Key('countBin'),
                    isExpanded: true,
                    decoration: InputDecoration(labelText: '${l10n.receiptBin} *'),
                    initialValue: bins.containsKey(_bin) ? _bin : null,
                    items: [
                      for (final b in bins.entries) DropdownMenuItem(value: b.key, child: Text(b.value)),
                    ],
                    onChanged: (v) => setState(() {
                      _bin = v;
                      _quantities = {};
                      draftGeneration++;
                    }),
                  ),
                  const SizedBox(height: 12),
                  for (final lot in lots)
                    BumiCard(
                      padding: const EdgeInsets.all(14),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Text('${lot['itemName']}', style: Theme.of(context).textTheme.titleMedium),
                          Text('${l10n.receiptLot}: ${lot['lotCode']}'),
                          const SizedBox(height: 8),
                          _number(
                            'count:${lot['lotId']}',
                            l10n.countCounted,
                            _quantities[lot['lotId']] ?? '',
                            lot['uomCode'] as String?,
                            (v) => setState(() => _quantities = {..._quantities, lot['lotId']! as String: v}),
                          ),
                        ],
                      ),
                    ),
                  if (_bin != null) ...[
                    for (var i = 0; i < _found.length; i++)
                      BumiCard(
                        padding: const EdgeInsets.all(14),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            DropdownButtonFormField<String>(
                              key: Key('foundItem$i'),
                              isExpanded: true,
                              decoration: InputDecoration(labelText: l10n.stockItem),
                              initialValue: items.containsKey(_found[i]['itemId']) ? _found[i]['itemId'] : null,
                              items: [
                                for (final s in items.entries)
                                  DropdownMenuItem(value: s.key, child: Text('${s.value['name']}')),
                              ],
                              onChanged: (v) => setState(() => _found[i] = {..._found[i], 'itemId': v ?? ''}),
                            ),
                            const SizedBox(height: 12),
                            TextFormField(
                              key: Key('foundCode$i'),
                              initialValue: _found[i]['code'],
                              decoration: InputDecoration(labelText: l10n.receiptLot),
                              onChanged: (v) => setState(() => _found[i] = {..._found[i], 'code': v}),
                            ),
                            const SizedBox(height: 12),
                            _number(
                              'foundQty$i',
                              l10n.countCounted,
                              _found[i]['qty'] ?? '',
                              items[_found[i]['itemId']]?['uomCode'] as String?,
                              (v) => setState(() => _found[i] = {..._found[i], 'qty': v}),
                            ),
                          ],
                        ),
                      ),
                    TextButton(
                      style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                      onPressed: () => setState(() => _found = [..._found, <String, String>{}]),
                      child: Text(l10n.countAddFound),
                    ),
                    TextFormField(
                      initialValue: _notes,
                      decoration: InputDecoration(labelText: l10n.receiptNotes),
                      onChanged: (v) => setState(() => _notes = v),
                    ),
                  ],
                  if (empty.isNotEmpty) ...[
                    const SizedBox(height: 12),
                    Text(l10n.countNotCounted),
                    for (final l in empty) Text('• ${l['itemName']} (${l['lotCode']})'),
                  ],
                ],
              ),
        bottomNavigationBar: !canUse
            ? null
            : BottomActionBar(
                child: PrimaryButton(label: l10n.opsSave, onPressed: _busy || !ready ? null : _save),
              ),
      ),
    );
  }
}
