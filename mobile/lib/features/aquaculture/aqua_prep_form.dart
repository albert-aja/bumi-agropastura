import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';
import 'aqua_models.dart';

String aquaPrepActivityLabel(AppLocalizations l10n, String type) =>
    switch (type) {
      'drying' => l10n.aquaPrepDrying,
      'liming' => l10n.aquaPrepLiming,
      'water_exchange' => l10n.aquaPrepWaterExchange,
      'fertilizing' => l10n.aquaPrepFertilizing,
      'disinfection' => l10n.aquaPrepDisinfection,
      _ => l10n.aquaPrepOther,
    };

double? _parseOptionalDouble(String text) {
  final trimmed = text.trim();
  if (trimmed.isEmpty) return null;
  return double.tryParse(trimmed.replaceAll(',', '.'));
}

class AquaPrepLogForm extends ConsumerStatefulWidget {
  const AquaPrepLogForm({
    super.key,
    required this.units,
    required this.cohorts,
  });

  final List<WaterUnit> units;
  final List<AquaCohort> cohorts;

  @override
  ConsumerState<AquaPrepLogForm> createState() => _AquaPrepLogFormState();
}

class _AquaPrepLogFormState extends ConsumerState<AquaPrepLogForm>
    with FormDraftMixin<AquaPrepLogForm> {
  String? _unitId;
  String _activityType = aquaPrepActivityTypes.first;
  String? _previousCohortId;
  String? _nextCohortId;
  final _quantityCtrl = TextEditingController();
  final _uomCtrl = TextEditingController();
  final _exchangePctCtrl = TextEditingController();
  final _notesCtrl = TextEditingController();
  bool _saving = false;

  /// When a restored preparation was typed: it was done then, not when it is saved.
  DateTime? _restoredAt;

  DateTime get _performedAt => _restoredAt ?? DateTime.now();

  Map<String, TextEditingController> get _textInputs => {
    'quantity': _quantityCtrl,
    'uom': _uomCtrl,
    'exchangePct': _exchangePctCtrl,
    'notes': _notesCtrl,
  };

  @override
  String? get draftName => 'aquaPrep';

  @override
  Map<String, Object?> draftData() {
    final values = <String, Object?>{
      for (final e in _textInputs.entries)
        if (e.value.text.isNotEmpty) e.key: e.value.text,
      'previousCohortId': ?_previousCohortId,
      'nextCohortId': ?_nextCohortId,
    };
    if (values.isEmpty) return values;
    return {
      ...values,
      'unitId': _unitId,
      'activityType': _activityType,
      'at': _performedAt.toUtc().toIso8601String(),
    };
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    _unitId = widget.units.any((u) => u.id == data['unitId'])
        ? data['unitId'] as String
        : widget.units.firstOrNull?.id;
    final type = data['activityType'];
    _activityType = aquaPrepActivityTypes.contains(type)
        ? type! as String
        : aquaPrepActivityTypes.first;
    // only a cohort of the restored pond can be picked
    String? cohort(Object? id) =>
        widget.cohorts.any((c) => c.id == id && c.waterUnitId == _unitId) ? id! as String : null;
    _previousCohortId = cohort(data['previousCohortId']);
    _nextCohortId = cohort(data['nextCohortId']);
    _restoredAt = DateTime.tryParse(data['at'] as String? ?? '');
    for (final e in _textInputs.entries) {
      e.value.text = data[e.key] as String? ?? '';
    }
  }

  @override
  void resetForm() => applyDraft(const {});

  @override
  void forgetRestored() => _restoredAt = null;

  @override
  void initState() {
    super.initState();
    _unitId = widget.units.firstOrNull?.id;
  }

  @override
  void dispose() {
    _quantityCtrl.dispose();
    _uomCtrl.dispose();
    _exchangePctCtrl.dispose();
    _notesCtrl.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final l10n = AppLocalizations.of(context)!;
    final unitId = _unitId;
    if (unitId == null) return;

    final qty = _parseOptionalDouble(_quantityCtrl.text);
    final pct = _parseOptionalDouble(_exchangePctCtrl.text);
    final uom = _uomCtrl.text.trim();
    final notes = _notesCtrl.text.trim();

    if (pct != null && (pct < 0 || pct > 100)) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(l10n.aquaPrepExchangePctInvalid)),
      );
      return;
    }

    setState(() => _saving = true);
    try {
      final body = <String, Object?>{
        'activityType': _activityType,
        'performedAt': _performedAt.toUtc().toIso8601String(),
        'previousCohortId': ?_previousCohortId,
        'nextCohortId': ?_nextCohortId,
        'quantity': ?qty,
        if (uom.isNotEmpty) 'uom': uom,
        'waterExchangePct': ?pct,
        if (notes.isNotEmpty) 'notes': notes,
      };
      await ref.read(fieldWorkProvider.notifier).queueAquaPrepLog(unitId, body);
      // before the check: leaving the tab meanwhile must not keep a queued entry as a draft
      await dropDraft();
      if (!mounted) return;
      setState(() {
        _quantityCtrl.clear();
        _uomCtrl.clear();
        _exchangePctCtrl.clear();
        _notesCtrl.clear();
        _previousCohortId = null;
        _nextCohortId = null;
        _restoredAt = null;
      });
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(l10n.aquaSavedQueued)));
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    if (widget.units.isEmpty) {
      return Padding(
        padding: const EdgeInsets.all(AppSpace.screen),
        child: Text(l10n.aquaNoUnits),
      );
    }
    final unitCohorts = widget.cohorts
        .where((c) => c.waterUnitId == _unitId)
        .toList();

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        if (draftRestored) DraftBanner(onClear: clearDraft),
        Text(
          l10n.aquaPrepHint,
          style: Theme.of(context).textTheme.bodySmall,
        ),
        const SizedBox(height: AppSpace.gap),
        DropdownButtonFormField<String>(
          key: ValueKey('unit#$draftGeneration'),
          initialValue: _unitId,
          decoration: InputDecoration(labelText: l10n.aquaWaterUnit),
          items: [
            for (final u in widget.units)
              DropdownMenuItem(value: u.id, child: Text('${u.code} · ${u.name}')),
          ],
          onChanged: (v) => setState(() {
            _unitId = v;
            _previousCohortId = null;
            _nextCohortId = null;
          }),
        ),
        const SizedBox(height: 12),
        DropdownButtonFormField<String>(
          key: ValueKey('activity#$draftGeneration'),
          initialValue: _activityType,
          decoration: InputDecoration(labelText: l10n.aquaPrepActivity),
          items: [
            for (final a in aquaPrepActivityTypes)
              DropdownMenuItem(
                value: a,
                child: Text(aquaPrepActivityLabel(l10n, a)),
              ),
          ],
          onChanged: (v) {
            if (v != null) setState(() => _activityType = v);
          },
        ),
        const SizedBox(height: 12),
        DropdownButtonFormField<String?>(
          key: ValueKey('previous#$draftGeneration'),
          initialValue: _previousCohortId,
          decoration: InputDecoration(labelText: l10n.aquaPrepPreviousCohort),
          items: [
            DropdownMenuItem<String?>(
              value: null,
              child: Text(l10n.aquaPrepNoneCohort),
            ),
            for (final c in unitCohorts)
              DropdownMenuItem<String?>(value: c.id, child: Text(c.code)),
          ],
          onChanged: (v) => setState(() => _previousCohortId = v),
        ),
        const SizedBox(height: 12),
        DropdownButtonFormField<String?>(
          key: ValueKey('next#$draftGeneration'),
          initialValue: _nextCohortId,
          decoration: InputDecoration(labelText: l10n.aquaPrepNextCohort),
          items: [
            DropdownMenuItem<String?>(
              value: null,
              child: Text(l10n.aquaPrepNoneCohort),
            ),
            for (final c in unitCohorts)
              DropdownMenuItem<String?>(value: c.id, child: Text(c.code)),
          ],
          onChanged: (v) => setState(() => _nextCohortId = v),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _quantityCtrl,
          onChanged: (_) => saveDraft(),
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: l10n.aquaPrepQuantity),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _uomCtrl,
          onChanged: (_) => saveDraft(),
          maxLength: 32,
          decoration: InputDecoration(labelText: l10n.aquaPrepUom),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _exchangePctCtrl,
          onChanged: (_) => saveDraft(),
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: l10n.aquaPrepExchangePct),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _notesCtrl,
          onChanged: (_) => saveDraft(),
          maxLength: 2000,
          maxLines: 3,
          decoration: InputDecoration(labelText: l10n.aquaNotes),
        ),
        const SizedBox(height: 16),
        FilledButton(
          onPressed: _saving || _unitId == null ? null : _save,
          child: Text(l10n.opsSave),
        ),
      ],
    );
  }
}
