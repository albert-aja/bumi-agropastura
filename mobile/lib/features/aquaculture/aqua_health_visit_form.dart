import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';
import 'aqua_models.dart';

String aquaHealthVisitTypeLabel(AppLocalizations l10n, String type) =>
    switch (type) {
      'routine_check' => l10n.aquaHealthRoutineCheck,
      'mortality_investigation' => l10n.aquaHealthMortality,
      'water_incident' => l10n.aquaHealthWaterIncident,
      'treatment_followup' => l10n.aquaHealthTreatmentFollowup,
      'biosecurity' => l10n.aquaHealthBiosecurity,
      _ => l10n.aquaHealthOther,
    };

int? _parseOptionalInt(String text) {
  final trimmed = text.trim();
  if (trimmed.isEmpty) return null;
  return int.tryParse(trimmed);
}

class AquaHealthVisitForm extends ConsumerStatefulWidget {
  const AquaHealthVisitForm({
    super.key,
    required this.units,
    required this.cohorts,
  });

  final List<WaterUnit> units;
  final List<AquaCohort> cohorts;

  @override
  ConsumerState<AquaHealthVisitForm> createState() =>
      _AquaHealthVisitFormState();
}

class _AquaHealthVisitFormState extends ConsumerState<AquaHealthVisitForm> {
  String? _unitId;
  String? _cohortId;
  String _visitType = aquaHealthVisitTypes.first;
  final _visitorCtrl = TextEditingController();
  final _observationsCtrl = TextEditingController();
  final _notesCtrl = TextEditingController();
  final _actionsCtrl = TextEditingController();
  final _withdrawalCtrl = TextEditingController();
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _unitId = widget.units.firstOrNull?.id;
  }

  @override
  void dispose() {
    _visitorCtrl.dispose();
    _observationsCtrl.dispose();
    _notesCtrl.dispose();
    _actionsCtrl.dispose();
    _withdrawalCtrl.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final l10n = AppLocalizations.of(context)!;
    final unitId = _unitId;
    final visitor = _visitorCtrl.text.trim();
    if (unitId == null || visitor.isEmpty) return;

    final withdrawal = _parseOptionalInt(_withdrawalCtrl.text);
    if (withdrawal != null && (withdrawal < 0 || withdrawal > 3650)) {
      return;
    }

    final observations = _observationsCtrl.text.trim();
    final notes = _notesCtrl.text.trim();
    final actions = _actionsCtrl.text.trim();

    setState(() => _saving = true);
    try {
      final body = <String, Object?>{
        if (_cohortId != null) 'cohortId': _cohortId,
        'visitedAt': DateTime.now().toUtc().toIso8601String(),
        'visitorName': visitor,
        'visitType': _visitType,
        if (observations.isNotEmpty) 'observations': observations,
        if (notes.isNotEmpty) 'nonDiagnosticNotes': notes,
        if (actions.isNotEmpty) 'recommendedActions': actions,
        'treatmentWithdrawalDays': ?withdrawal,
      };
      await ref
          .read(fieldWorkProvider.notifier)
          .queueAquaHealthVisit(unitId, body);
      if (!mounted) return;
      setState(() {
        _visitorCtrl.clear();
        _observationsCtrl.clear();
        _notesCtrl.clear();
        _actionsCtrl.clear();
        _withdrawalCtrl.clear();
        _cohortId = null;
      });
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(l10n.aquaHealthSaved)),
      );
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    if (widget.units.isEmpty) {
      return ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [Text(l10n.aquaNoUnits)],
      );
    }
    final unitCohorts =
        widget.cohorts.where((c) => c.waterUnitId == _unitId).toList();

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        Text(l10n.aquaHealthHint),
        const SizedBox(height: AppSpace.section),
        DropdownButtonFormField<String>(
          initialValue: _unitId,
          decoration: InputDecoration(labelText: l10n.aquaWaterUnit),
          items: [
            for (final u in widget.units)
              DropdownMenuItem(value: u.id, child: Text('${u.code} · ${u.name}')),
          ],
          onChanged: (v) => setState(() {
            _unitId = v;
            _cohortId = null;
          }),
        ),
        const SizedBox(height: AppSpace.gap),
        DropdownButtonFormField<String?>(
          initialValue: _cohortId,
          decoration: InputDecoration(labelText: l10n.aquaHealthCohort),
          items: [
            DropdownMenuItem<String?>(
              value: null,
              child: Text(l10n.aquaHealthNone),
            ),
            for (final c in unitCohorts)
              DropdownMenuItem<String?>(value: c.id, child: Text(c.code)),
          ],
          onChanged: (v) => setState(() => _cohortId = v),
        ),
        const SizedBox(height: AppSpace.gap),
        TextFormField(
          controller: _visitorCtrl,
          decoration: InputDecoration(labelText: l10n.aquaHealthVisitor),
        ),
        const SizedBox(height: AppSpace.gap),
        DropdownButtonFormField<String>(
          initialValue: _visitType,
          decoration: InputDecoration(labelText: l10n.aquaHealthVisitType),
          items: [
            for (final t in aquaHealthVisitTypes)
              DropdownMenuItem(
                value: t,
                child: Text(aquaHealthVisitTypeLabel(l10n, t)),
              ),
          ],
          onChanged: (v) {
            if (v != null) setState(() => _visitType = v);
          },
        ),
        const SizedBox(height: AppSpace.gap),
        TextFormField(
          controller: _withdrawalCtrl,
          keyboardType: TextInputType.number,
          decoration: InputDecoration(labelText: l10n.aquaHealthWithdrawalDays),
        ),
        const SizedBox(height: AppSpace.gap),
        TextFormField(
          controller: _observationsCtrl,
          maxLines: 2,
          decoration: InputDecoration(labelText: l10n.aquaHealthObservations),
        ),
        const SizedBox(height: AppSpace.gap),
        TextFormField(
          controller: _notesCtrl,
          maxLines: 2,
          decoration: InputDecoration(labelText: l10n.aquaHealthNotes),
        ),
        const SizedBox(height: AppSpace.gap),
        TextFormField(
          controller: _actionsCtrl,
          maxLines: 2,
          decoration: InputDecoration(labelText: l10n.aquaHealthActions),
        ),
        const SizedBox(height: AppSpace.section),
        FilledButton(
          onPressed: _saving ? null : _save,
          child: Text(l10n.aquaHealthSave),
        ),
      ],
    );
  }
}
