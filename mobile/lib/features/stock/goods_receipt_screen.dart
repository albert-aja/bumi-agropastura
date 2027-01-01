import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';

const rejectReasons = ['damaged', 'expired', 'wrong_item', 'poor_quality', 'other'];

double? _amount(String? s) {
  final text = (s ?? '').trim().replaceAll(',', '.');
  if (text.isEmpty) return 0;
  final n = double.tryParse(text);
  return n != null && n >= 0 && n.isFinite ? n : null;
}

/// The request body, or null while something is missing. Lines left empty are not sent.
Map<String, Object?>? buildGoodsReceipt({
  required String id,
  required String? orderId,
  required String deliveredOn,
  required String noteNo,
  required String notes,
  required List<Map<String, String>> lines,
}) {
  final out = <Map<String, Object?>>[];
  for (final l in lines) {
    if ((l['accepted'] ?? '').trim().isEmpty && (l['rejected'] ?? '').trim().isEmpty) continue;
    final accepted = _amount(l['accepted']);
    final rejected = _amount(l['rejected']);
    if (accepted == null || rejected == null || accepted + rejected <= 0) return null;
    final reason = l['reason'] ?? '';
    final lot = (l['lot'] ?? '').trim();
    final bin = l['bin'] ?? '';
    if (rejected > 0 && reason.isEmpty) return null;
    if (accepted > 0 && (lot.isEmpty || bin.isEmpty)) return null;
    out.add({
      'orderLineId': l['orderLineId'],
      'acceptedQty': accepted,
      'rejectedQty': rejected,
      'rejectReason': rejected > 0 ? reason : null,
      'lotCode': lot.isEmpty ? null : lot,
      'expiresOn': (l['expires'] ?? '').isEmpty ? null : l['expires'],
      'binId': bin.isEmpty ? null : bin,
    });
  }
  if (orderId == null || out.isEmpty) return null;
  return {
    'id': id,
    'orderId': orderId,
    'deliveredOn': deliveredOn,
    'deliveryNoteNo': noteNo.trim().isEmpty ? null : noteNo.trim(),
    'notes': notes.trim().isEmpty ? null : notes.trim(),
    'lines': out,
  };
}

String _day(DateTime d) =>
    '${d.year.toString().padLeft(4, '0')}-${d.month.toString().padLeft(2, '0')}-${d.day.toString().padLeft(2, '0')}';

/// Records what arrived for a purchase order. Stock changes after a supervisor confirms.
class GoodsReceiptScreen extends ConsumerStatefulWidget {
  const GoodsReceiptScreen({super.key});

  @override
  ConsumerState<GoodsReceiptScreen> createState() => _GoodsReceiptScreenState();
}

class _GoodsReceiptScreenState extends ConsumerState<GoodsReceiptScreen>
    with FormDraftMixin<GoodsReceiptScreen> {
  String? _order;
  String? _date;
  String _noteNo = '';
  String _notes = '';
  List<Map<String, String>> _lines = [];
  List<CapturedPhoto> _photos = [];
  bool _busy = false;

  String get _deliveredOn => _date ?? _day(DateTime.now());

  @override
  String? get draftName => 'goodsReceipt';

  @override
  Map<String, Object?> draftData() => {
    'order': ?_order,
    'date': ?_date,
    if (_noteNo.isNotEmpty) 'noteNo': _noteNo,
    if (_notes.isNotEmpty) 'notes': _notes,
    if (_order != null) 'lines': _lines,
    if (_photos.isNotEmpty) 'photos': [for (final p in _photos) encodePhoto(p)],
  };

  @override
  void applyDraft(Map<String, Object?> data) {
    _order = data['order'] as String?;
    _date = data['date'] as String?;
    _noteNo = data['noteNo'] as String? ?? '';
    _notes = data['notes'] as String? ?? '';
    _lines = [
      for (final l in data['lines'] as List? ?? const [])
        Map<String, String>.from(l as Map),
    ];
    _photos = [
      for (final p in data['photos'] as List? ?? const [])
        if (decodePhoto(p) case final photo?) photo,
    ];
  }

  @override
  void resetForm() => applyDraft(const {});

  @override
  void applyRecoveredPhoto(CapturedPhoto photo) => _photos = [..._photos, photo];

  List<Map<String, Object?>> _orderLines(Map<String, Object?>? order) => [
    for (final l in order?['lines'] as List? ?? const [])
      Map<String, Object?>.from(l as Map),
  ];

  void _pickOrder(String? id) {
    final order = ref.read(fieldWorkProvider).stockOrders.where((o) => o['id'] == id).firstOrNull;
    setState(() {
      _order = id;
      _lines = [
        for (final l in _orderLines(order)) {'orderLineId': l['id']! as String},
      ];
      draftGeneration++;
    });
  }

  Future<void> _pickDate(String current, ValueChanged<String> onPicked) async {
    final picked = await showDatePicker(
      context: context,
      initialDate: DateTime.tryParse(current) ?? DateTime.now(),
      firstDate: DateTime(2020),
      lastDate: DateTime(2100),
    );
    if (picked != null && mounted) onPicked(_day(picked));
  }

  Future<void> _addPhoto() async {
    final shot = await captureDraftPhoto();
    if (shot != null && mounted) setState(() => _photos = [..._photos, shot]);
  }

  Future<void> _save(Map<String, Object?> body) async {
    if (_busy) return;
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    try {
      await controller.submitGoodsReceipt(body, _photos);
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

  String _reasonLabel(AppLocalizations l10n, String reason) => switch (reason) {
    'damaged' => l10n.receiptReasonDamaged,
    'expired' => l10n.receiptReasonExpired,
    'wrong_item' => l10n.receiptReasonWrongItem,
    'poor_quality' => l10n.receiptReasonPoorQuality,
    _ => l10n.receiptReasonOther,
  };

  Widget _text(
    String name,
    String label,
    String value,
    ValueChanged<String> onChanged, {
    bool number = false,
    String? suffix,
  }) => Padding(
    padding: const EdgeInsets.only(top: 12),
    child: TextFormField(
      key: Key(name),
      initialValue: value,
      decoration: InputDecoration(labelText: label, suffixText: suffix),
      keyboardType: number ? const TextInputType.numberWithOptions(decimal: true) : null,
      onChanged: onChanged,
    ),
  );

  Widget _lineCard(
    AppLocalizations l10n,
    int i,
    Map<String, Object?> ordered,
    List<Map<String, Object?>> bins,
  ) {
    final line = _lines[i];
    final unit = ordered['uomCode'] as String? ?? '';
    void set(String key, String value) => setState(() => _lines[i] = {..._lines[i], key: value});
    return BumiCard(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('${ordered['itemName']}', style: Theme.of(context).textTheme.titleMedium),
          Text(l10n.receiptOutstanding('${ordered['outstandingQty']} $unit')),
          _text('accepted$i', l10n.receiptAccepted, line['accepted'] ?? '', (v) => set('accepted', v), number: true, suffix: unit),
          _text('rejected$i', l10n.receiptRejected, line['rejected'] ?? '', (v) => set('rejected', v), number: true, suffix: unit),
          if ((_amount(line['rejected']) ?? 0) > 0) ...[
            const SizedBox(height: 12),
            DropdownButtonFormField<String>(
              key: Key('reason$i'),
              isExpanded: true,
              decoration: InputDecoration(labelText: '${l10n.receiptReason} *'),
              initialValue: rejectReasons.contains(line['reason']) ? line['reason'] : null,
              items: [
                for (final r in rejectReasons) DropdownMenuItem(value: r, child: Text(_reasonLabel(l10n, r))),
              ],
              onChanged: (v) => set('reason', v ?? ''),
            ),
          ],
          _text('lot$i', l10n.receiptLot, line['lot'] ?? '', (v) => set('lot', v)),
          const SizedBox(height: 12),
          OutlinedButton(
            key: Key('expires$i'),
            style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
            onPressed: () => _pickDate(line['expires'] ?? '', (v) => set('expires', v)),
            child: Text('${l10n.receiptExpires}: ${line['expires'] ?? '—'}'),
          ),
          const SizedBox(height: 12),
          DropdownButtonFormField<String>(
            key: Key('bin$i'),
            isExpanded: true,
            decoration: InputDecoration(labelText: l10n.receiptBin),
            initialValue: bins.any((b) => b['id'] == line['bin']) ? line['bin'] : null,
            items: [
              for (final b in bins) DropdownMenuItem(value: b['id']! as String, child: Text('${b['code']}')),
            ],
            onChanged: (v) => set('bin', v ?? ''),
          ),
          TextButton(
            style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
            onPressed: () => setState(() {
              _lines = [..._lines]..insert(i + 1, {'orderLineId': line['orderLineId']!});
              draftGeneration++;
            }),
            child: Text(l10n.receiptAddLot),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final canUse = ref.watch(sessionControllerProvider).activeFarm?.hasScope('inventory') ?? false;
    final order = work.stockOrders.where((o) => o['id'] == _order).firstOrNull;
    final ordered = {for (final l in _orderLines(order)) l['id']! as String: l};
    final body = order == null
        ? null
        : buildGoodsReceipt(
            id: const Uuid().v4(),
            orderId: _order,
            deliveredOn: _deliveredOn,
            noteNo: _noteNo,
            notes: _notes,
            lines: _lines.where((l) => ordered.containsKey(l['orderLineId'])).toList(),
          );

    return UnsavedChangesGuard(
      isDirty: !_busy && draftData().isNotEmpty,
      onDiscard: finishDraft,
      child: Scaffold(
        appBar: AppBar(title: Text(l10n.receiptTitle)),
        body: !canUse
            ? EmptyState(icon: Icons.lock_outline, message: l10n.stockNoAccess)
            : ListView(
                key: ValueKey('receipt#$draftGeneration'),
                padding: const EdgeInsets.all(AppSpace.screen),
                children: [
                  if (draftRestored) DraftBanner(onClear: clearDraft),
                  DropdownButtonFormField<String>(
                    key: const Key('receiptOrder'),
                    isExpanded: true,
                    decoration: InputDecoration(labelText: '${l10n.receiptOrder} *'),
                    initialValue: order == null ? null : _order,
                    items: [
                      for (final o in work.stockOrders)
                        DropdownMenuItem(
                          value: o['id']! as String,
                          child: Text('${o['orderCode']} · ${o['supplierName']}'),
                        ),
                    ],
                    onChanged: _pickOrder,
                  ),
                  const SizedBox(height: 12),
                  OutlinedButton(
                    style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                    onPressed: () => _pickDate(_deliveredOn, (v) => setState(() => _date = v)),
                    child: Text('${l10n.receiptDate}: $_deliveredOn'),
                  ),
                  _text('noteNo', l10n.receiptNoteNo, _noteNo, (v) => setState(() => _noteNo = v)),
                  for (var i = 0; i < _lines.length; i++)
                    if (ordered[_lines[i]['orderLineId']] case final line?) _lineCard(l10n, i, line, work.bins),
                  _text('notes', l10n.receiptNotes, _notes, (v) => setState(() => _notes = v)),
                  const SizedBox(height: 12),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: [
                      for (final p in _photos)
                        Image.file(File(p.path), width: 72, height: 72, fit: BoxFit.cover,
                            errorBuilder: (_, _, _) => const Icon(Icons.image_not_supported_outlined, size: 48)),
                    ],
                  ),
                  if (_photos.length < 5)
                    OutlinedButton.icon(
                      style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                      onPressed: _addPhoto,
                      icon: const Icon(Icons.photo_camera_outlined),
                      label: Text(l10n.receiptAddPhoto),
                    ),
                  if (_photos.isEmpty) Text(l10n.receiptNoPhotoHint),
                ],
              ),
        bottomNavigationBar: !canUse
            ? null
            : BottomActionBar(
                child: PrimaryButton(
                  label: l10n.opsSave,
                  onPressed: _busy || body == null ? null : () => _save(body),
                ),
              ),
      ),
    );
  }
}
