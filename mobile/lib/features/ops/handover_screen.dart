import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../core/sync/sync_engine.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';
import 'signature_pad.dart';

const _rejectReasons = ['damaged', 'expired', 'wrong_item', 'poor_quality', 'other'];

double? _number(String? s) {
  final n = double.tryParse((s ?? '').trim().replaceAll(',', '.'));
  return n != null && n >= 0 && n.isFinite ? n : null;
}

/// The request body, or null while something is missing. A blank rejected count or weight is
/// sent as null: nobody counted it, which is not the same as zero.
Map<String, Object?>? buildHandoverReceipt({
  required String id,
  required String deliveryNoteId,
  required String receivedAt,
  required String receiverName,
  required String receivedWeight,
  required String? signatureClientId,
  required String? photoClientId,
  required String noPhotoReason,
  required List<Map<String, String>> lines,
}) {
  final reason = noPhotoReason.trim();
  if (receiverName.trim().isEmpty || signatureClientId == null || lines.isEmpty) return null;
  if (photoClientId == null && reason.isEmpty) return null;
  final weight = _number(receivedWeight);
  if (receivedWeight.trim().isNotEmpty && weight == null) return null;
  final out = <Map<String, Object?>>[];
  for (final l in lines) {
    final accepted = _number(l['accepted']);
    final rejectedText = (l['rejected'] ?? '').trim();
    final rejected = _number(rejectedText);
    if (accepted == null || (rejectedText.isNotEmpty && rejected == null)) return null;
    final why = l['reason'] ?? '';
    if ((rejected ?? 0) > 0 && why.isEmpty) return null;
    out.add({
      'sheetLineId': l['sheetLineId'],
      'acceptedQty': accepted,
      'rejectedQty': rejected,
      'rejectReason': (rejected ?? 0) > 0 ? why : null,
    });
  }
  return {
    'id': id,
    'deliveryNoteId': deliveryNoteId,
    'receivedAt': receivedAt,
    'receiverName': receiverName.trim(),
    'receivedWeightKg': weight,
    'signatureClientId': signatureClientId,
    'photoClientId': photoClientId,
    'noPhotoReason': photoClientId == null ? reason : null,
    'lines': out,
  };
}

/// Each file with the attachment id the receipt promised for it.
List<(String, CapturedPhoto)> handoverUploads(
  Map<String, Object?> body,
  CapturedPhoto signature,
  CapturedPhoto? photo,
) => [
  (body['signatureClientId']! as String, signature),
  if (photo != null) (body['photoClientId']! as String, photo),
];

/// Records what the buyer took over, signed on this phone. Works offline.
class HandoverScreen extends ConsumerStatefulWidget {
  const HandoverScreen({super.key});

  @override
  ConsumerState<HandoverScreen> createState() => _HandoverScreenState();
}

class _HandoverScreenState extends ConsumerState<HandoverScreen>
    with FormDraftMixin<HandoverScreen> {
  String? _note;
  String _receiver = '';
  String _weight = '';
  String _noPhotoReason = '';
  Map<String, Map<String, String>> _lines = {};
  CapturedPhoto? _signature;
  CapturedPhoto? _photo;
  bool _busy = false;
  // kept for the whole form, so a retry sends the same ids
  var _ids = _newIds();

  static ({String receipt, String signature, String photo}) _newIds() =>
      (receipt: const Uuid().v4(), signature: const Uuid().v4(), photo: const Uuid().v4());

  @override
  String? get draftName => 'handoverReceipt';

  @override
  Map<String, Object?> draftData() => {
    'note': ?_note,
    if (_receiver.isNotEmpty) 'receiver': _receiver,
    if (_weight.isNotEmpty) 'weight': _weight,
    if (_noPhotoReason.isNotEmpty) 'noPhotoReason': _noPhotoReason,
    if (_lines.isNotEmpty) 'lines': _lines,
    if (_signature case final s?) 'signature': encodePhoto(s),
    if (_photo case final p?) 'photo': encodePhoto(p),
  };

  @override
  void applyDraft(Map<String, Object?> data) {
    _note = data['note'] as String?;
    _receiver = data['receiver'] as String? ?? '';
    _weight = data['weight'] as String? ?? '';
    _noPhotoReason = data['noPhotoReason'] as String? ?? '';
    _lines = {
      for (final e in (data['lines'] as Map? ?? const {}).entries)
        e.key as String: Map<String, String>.from(e.value as Map),
    };
    final signature = data['signature'];
    _signature = signature == null ? null : decodePhoto(signature);
    final photo = data['photo'];
    _photo = photo == null ? null : decodePhoto(photo);
  }

  @override
  void resetForm() {
    applyDraft(const {});
    _ids = _newIds();
  }

  @override
  void applyRecoveredPhoto(CapturedPhoto photo) => _photo = photo;

  Future<void> _addPhoto() async {
    final shot = await captureDraftPhoto();
    if (shot != null && mounted) setState(() => _photo = shot);
  }

  Future<void> _save(Map<String, Object?> body) async {
    if (_busy) return;
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    try {
      await controller.submitHandoverReceipt(body, _signature!, _photo);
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

  Widget _field(String name, String label, String value, ValueChanged<String> onChanged,
          {bool number = false, String? suffix}) =>
      Padding(
        padding: const EdgeInsets.only(top: 12),
        child: TextFormField(
          key: Key(name),
          initialValue: value,
          decoration: InputDecoration(labelText: label, suffixText: suffix),
          keyboardType: number ? const TextInputType.numberWithOptions(decimal: true) : null,
          onChanged: (v) => setState(() => onChanged(v)),
        ),
      );

  Widget _lineCard(AppLocalizations l10n, Map<String, Object?> sent) {
    final id = sent['id']! as String;
    final line = _lines[id] ?? const <String, String>{};
    final unit = sent['uomCode'] as String? ?? '';
    void set(String key, String value) => _lines = {..._lines, id: {...line, key: value}};
    return BumiCard(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('${sent['lotCode'] ?? sent['groupCode']}', style: Theme.of(context).textTheme.titleMedium),
          Text('${l10n.handoverSent}: ${sent['quantity']} $unit'),
          _field('accepted-$id', l10n.receiptAccepted, line['accepted'] ?? '', (v) => set('accepted', v), number: true, suffix: unit),
          _field('rejected-$id', l10n.receiptRejected, line['rejected'] ?? '', (v) => set('rejected', v), number: true, suffix: unit),
          if ((_number(line['rejected']) ?? 0) > 0) ...[
            const SizedBox(height: 12),
            DropdownButtonFormField<String>(
              key: Key('reason-$id'),
              isExpanded: true,
              decoration: InputDecoration(labelText: '${l10n.receiptReason} *'),
              initialValue: _rejectReasons.contains(line['reason']) ? line['reason'] : null,
              items: [
                for (final r in _rejectReasons) DropdownMenuItem(value: r, child: Text(_reasonLabel(l10n, r))),
              ],
              onChanged: (v) => setState(() => set('reason', v ?? '')),
            ),
          ],
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final canUse = (farm?.hasScope('commerce') ?? false) && (farm?.isModuleEnabled('commerce_b2b') ?? false);
    // a note with a receipt already waiting on this phone is not offered again
    final queued = {
      for (final r in work.records)
        if (r.recordType == handoverReceiptType) (r.payload['body'] as Map?)?['deliveryNoteId'],
    };
    final notes = work.deliveryNotes.where((n) => !queued.contains(n['id'])).toList();
    final note = notes.where((n) => n['id'] == _note).firstOrNull;
    final sent = [for (final l in note?['lines'] as List? ?? const []) Map<String, Object?>.from(l as Map)];
    final signed = _signature != null && File(_signature!.path).existsSync();
    final body = note == null
        ? null
        : buildHandoverReceipt(
            id: _ids.receipt,
            deliveryNoteId: _note!,
            receivedAt: DateTime.now().toUtc().toIso8601String(),
            receiverName: _receiver,
            receivedWeight: _weight,
            signatureClientId: signed ? _ids.signature : null,
            photoClientId: _photo == null ? null : _ids.photo,
            noPhotoReason: _noPhotoReason,
            lines: [
              for (final l in sent) {...?_lines[l['id']], 'sheetLineId': l['id']! as String},
            ],
          );

    return UnsavedChangesGuard(
      isDirty: !_busy && draftData().isNotEmpty,
      onDiscard: finishDraft,
      child: Scaffold(
        appBar: AppBar(title: Text(l10n.handoverTitle)),
        body: !canUse
            ? EmptyState(icon: Icons.lock_outline, message: l10n.handoverNoAccess)
            : notes.isEmpty
            ? EmptyState(icon: Icons.local_shipping_outlined, message: l10n.handoverEmpty)
            : ListView(
                key: ValueKey('handover#$draftGeneration'),
                padding: const EdgeInsets.all(AppSpace.screen),
                children: [
                  if (draftRestored) DraftBanner(onClear: clearDraft),
                  DropdownButtonFormField<String>(
                    key: const Key('handoverNote'),
                    isExpanded: true,
                    decoration: InputDecoration(labelText: '${l10n.handoverPickNote} *'),
                    initialValue: note == null ? null : _note,
                    items: [
                      for (final n in notes)
                        DropdownMenuItem(value: n['id']! as String, child: Text('${n['noteNo']} · ${n['buyerName']}')),
                    ],
                    onChanged: (v) => setState(() {
                      _note = v;
                      _lines = {};
                      draftGeneration++;
                    }),
                  ),
                  if (note != null) ...[
                    for (final l in sent) _lineCard(l10n, l),
                    _field('receiver', '${l10n.handoverReceiver} *', _receiver, (v) => _receiver = v),
                    _field('weight', l10n.handoverWeight, _weight, (v) => _weight = v, number: true),
                    const SizedBox(height: 12),
                    Text('${l10n.handoverSignature} *'),
                    if (signed) Image.file(File(_signature!.path), height: 80, errorBuilder: (_, _, _) => const SizedBox.shrink()),
                    SignaturePad(onChanged: (s) => setState(() => _signature = s)),
                    if (_photo case final p?)
                      Image.file(File(p.path), height: 120,
                          errorBuilder: (_, _, _) => const Icon(Icons.image_not_supported_outlined, size: 48)),
                    OutlinedButton.icon(
                      style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                      onPressed: _addPhoto,
                      icon: const Icon(Icons.photo_camera_outlined),
                      label: Text(l10n.handoverPhoto),
                    ),
                    if (_photo == null)
                      _field('noPhotoReason', l10n.handoverNoPhotoReason, _noPhotoReason, (v) => _noPhotoReason = v),
                  ],
                ],
              ),
        bottomNavigationBar: !canUse || notes.isEmpty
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
