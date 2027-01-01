import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/utils/number_parser.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../field_coach/cara_benar_sheet.dart';
import '../field_coach/sop_data.dart';
import '../field_coach/visual_guides_sheet.dart';
import '../field_coach/why_flag_expander.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';
import '../work/loss_photo.dart';
import '../../core/db/local_database.dart';
import '../care/care_cue.dart';
import '../care/care_cue_banner.dart';
import 'aqua_models.dart';

String aquaEventLabel(AppLocalizations l10n, String type) => switch (type) {
      'stocking' => l10n.aquaEventStocking,
      'sampling' => l10n.aquaEventSampling,
      'mortality' => l10n.aquaEventMortality,
      'feeding' => l10n.aquaEventFeeding,
      'treatment' => l10n.aquaEventTreatment,
      'cutting_harvest' => l10n.aquaEventCuttingHarvest,
      'full_harvest' => l10n.aquaEventFullHarvest,
      'drying_yield' => l10n.aquaEventDryingYield,
      _ => type,
    };

class AquaWaterForm extends ConsumerStatefulWidget {
  const AquaWaterForm({super.key, required this.units, this.initialUnitId});

  /// The pond picked when the form opens; a restored draft keeps its own.
  final String? initialUnitId;

  final List<WaterUnit> units;

  @override
  ConsumerState<AquaWaterForm> createState() => _AquaWaterFormState();
}

class _AquaWaterFormState extends ConsumerState<AquaWaterForm>
    with FormDraftMixin<AquaWaterForm> {
  String? _unitId;
  TriStateReadingValue _tempC = const TriStateReadingValue.missing();
  TriStateReadingValue _doMgL = const TriStateReadingValue.missing();
  TriStateReadingValue _ph = const TriStateReadingValue.missing();
  TriStateReadingValue _salinityPsu = const TriStateReadingValue.missing();
  TriStateReadingValue _nh3MgL = const TriStateReadingValue.missing();
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _unitId = widget.units.any((u) => u.id == widget.initialUnitId)
        ? widget.initialUnitId
        : widget.units.firstOrNull?.id;
  }

  @override
  String? get draftName => 'aquaReading';

  @override
  Map<String, Object?> draftData() {
    final values = <String, Object?>{
      'tempC': ?encodeTriState(_tempC),
      'doMgL': ?encodeTriState(_doMgL),
      'ph': ?encodeTriState(_ph),
      'salinityPsu': ?encodeTriState(_salinityPsu),
      'nh3MgL': ?encodeTriState(_nh3MgL),
    };
    return values.isEmpty ? values : {...values, 'unitId': _unitId};
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    if (widget.units.any((u) => u.id == data['unitId'])) _unitId = data['unitId'] as String;
    _tempC = decodeTriState(data['tempC']);
    _doMgL = decodeTriState(data['doMgL']);
    _ph = decodeTriState(data['ph']);
    _salinityPsu = decodeTriState(data['salinityPsu']);
    _nh3MgL = decodeTriState(data['nh3MgL']);
  }

  @override
  void resetForm() {
    _unitId = widget.units.firstOrNull?.id;
    applyDraft(const {});
  }

  Future<void> _save() async {
    final l10n = AppLocalizations.of(context)!;
    final unitId = _unitId;
    if (unitId == null) return;

    final allMissing = isAllWaterMeasurementsMissing(
      tempC: _tempC,
      doMgL: _doMgL,
      ph: _ph,
      salinityPsu: _salinityPsu,
      nh3MgL: _nh3MgL,
    );
    if (allMissing) {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: Text(l10n.aquaNothingMeasuredTitle),
          content: Text(l10n.aquaNothingMeasuredBody),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(ctx).pop(false),
              child: Text(l10n.commonCancel),
            ),
            FilledButton(
              onPressed: () => Navigator.of(ctx).pop(true),
              child: Text(l10n.opsSave),
            ),
          ],
        ),
      );
      if (confirmed != true) return;
    }

    setState(() => _saving = true);
    try {
      final body = buildWaterReadingBody(
        readingAt: DateTime.now(),
        tempC: _tempC,
        doMgL: _doMgL,
        ph: _ph,
        salinityPsu: _salinityPsu,
        nh3MgL: _nh3MgL,
      );
      await ref
          .read(fieldWorkProvider.notifier)
          .queueAquaReading(unitId, body);
      if (!mounted) return;
      setState(() {
        _tempC = const TriStateReadingValue.missing();
        _doMgL = const TriStateReadingValue.missing();
        _ph = const TriStateReadingValue.missing();
        _salinityPsu = const TriStateReadingValue.missing();
        _nh3MgL = const TriStateReadingValue.missing();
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
    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        if (draftRestored) DraftBanner(onClear: clearDraft),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            const FieldCoachChip(topic: FieldCoachTopic.waterReading),
            VisualGuideButton(
              label: l10n.fcGuidePondButton,
              onPressed: () => showPondWaterGuideSheet(context),
            ),
          ],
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
          onChanged: (v) => setState(() => _unitId = v),
        ),
        const SizedBox(height: 12),
        TriStateNumberField(
          key: ValueKey('tempC#$draftGeneration'),
          label: l10n.aquaTemp,
          unit: '°C',
          value: _tempC,
          onChanged: (v) => setState(() => _tempC = v),
        ),
        const SizedBox(height: 8),
        TriStateNumberField(
          key: ValueKey('doMgL#$draftGeneration'),
          label: l10n.aquaDo,
          unit: 'mg/L',
          value: _doMgL,
          onChanged: (v) => setState(() => _doMgL = v),
        ),
        const SizedBox(height: 8),
        TriStateNumberField(
          key: ValueKey('ph#$draftGeneration'),
          label: l10n.aquaPh,
          unit: 'pH',
          value: _ph,
          onChanged: (v) => setState(() => _ph = v),
        ),
        const SizedBox(height: 8),
        TriStateNumberField(
          key: ValueKey('salinityPsu#$draftGeneration'),
          label: l10n.aquaSalinity,
          unit: 'psu',
          value: _salinityPsu,
          onChanged: (v) => setState(() => _salinityPsu = v),
        ),
        const SizedBox(height: 8),
        TriStateNumberField(
          key: ValueKey('nh3MgL#$draftGeneration'),
          label: l10n.aquaNh3,
          unit: 'mg/L',
          value: _nh3MgL,
          onChanged: (v) => setState(() => _nh3MgL = v),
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

class AquaEventForm extends ConsumerStatefulWidget {
  const AquaEventForm({super.key, required this.cohorts});

  final List<AquaCohort> cohorts;

  @override
  ConsumerState<AquaEventForm> createState() => _AquaEventFormState();
}

class _AquaEventFormState extends ConsumerState<AquaEventForm>
    with FormDraftMixin<AquaEventForm> {
  String? _cohortId;
  String? _eventType;
  String? _feedItemId;
  final _countCtrl = TextEditingController();
  final _weightCtrl = TextEditingController();
  final _avgWeightCtrl = TextEditingController();
  final _moistureCtrl = TextEditingController();
  final _withdrawalCtrl = TextEditingController();
  final _notesCtrl = TextEditingController();
  bool _saving = false;

  /// Photos of a mortality, sent once the event itself is.
  final List<CapturedPhoto> _photos = [];

  /// The camera is open: the draft must keep the cohort and type even with nothing typed.
  bool _takingPhoto = false;

  @override
  void initState() {
    super.initState();
    final first = widget.cohorts.firstOrNull;
    _cohortId = first?.id;
    _eventType = first == null ? null : eventTypesForCohort(first).firstOrNull;
    for (final c in _textInputs.values) {
      c.addListener(saveDraft);
    }
  }

  Map<String, TextEditingController> get _textInputs => {
    'count': _countCtrl,
    'weight': _weightCtrl,
    'avgWeight': _avgWeightCtrl,
    'moisture': _moistureCtrl,
    'withdrawal': _withdrawalCtrl,
    'notes': _notesCtrl,
  };

  @override
  String? get draftName => 'aquaEvent';

  @override
  Map<String, Object?> draftData() {
    final values = <String, Object?>{
      for (final e in _textInputs.entries)
        if (e.value.text.isNotEmpty) e.key: e.value.text,
      'feedItemId': ?_feedItemId,
      if (_photos.isNotEmpty) 'photos': [for (final p in _photos) encodePhoto(p)],
    };
    return values.isEmpty && !_takingPhoto ? values : {...values, 'cohortId': _cohortId, 'eventType': _eventType};
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    if (widget.cohorts.any((c) => c.id == data['cohortId'])) {
      _cohortId = data['cohortId'] as String;
      _eventType = data['eventType'] as String?;
    }
    _feedItemId = data['feedItemId'] as String?;
    _photos
      ..clear()
      ..addAll([for (final p in data['photos'] as List? ?? const []) ?decodePhoto(p)]);
    for (final e in _textInputs.entries) {
      e.value.text = data[e.key] as String? ?? '';
    }
  }

  @override
  void resetForm() => applyDraft(const {});

  @override
  void applyRecoveredPhoto(CapturedPhoto photo) => _photos.add(photo);

  Future<void> _takePhoto() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    setState(() => _takingPhoto = true);
    try {
      final photo = await captureDraftPhoto();
      if (photo != null && mounted) _photos.add(photo);
    } catch (_) {
      messenger.showSnackBar(SnackBar(content: Text(l10n.photoFailed)));
    } finally {
      if (mounted) setState(() => _takingPhoto = false);
    }
  }

  @override
  void dispose() {
    _countCtrl.dispose();
    _weightCtrl.dispose();
    _avgWeightCtrl.dispose();
    _moistureCtrl.dispose();
    _withdrawalCtrl.dispose();
    _notesCtrl.dispose();
    super.dispose();
  }

  AquaCohort? get _selectedCohort =>
      widget.cohorts.where((c) => c.id == _cohortId).firstOrNull;

  /// Whether a reading of this pond taken after the one behind [cues] has not reached the server yet.
  bool _newerReadingWaiting(List<SyncRecord> records, String unitId, List<CareCue> cues) => records.any((r) {
    if (r.recordType != 'aqua_reading' || r.payload['group'] != unitId) return false;
    if (r.syncStatus == 'synced' || r.syncStatus == 'conflict') return false;
    final body = r.payload['body'];
    final at = body is Map ? DateTime.tryParse('${body['readingAt']}') : null;
    return at != null && cues.every((c) => at.isAfter(c.showFrom));
  });

  void _recordWater(String unitId) {
    final l10n = AppLocalizations.of(context)!;
    final units = ref.read(fieldWorkProvider).waterUnits.map(WaterUnit.fromJson).toList();
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => Scaffold(
          appBar: AppBar(title: Text(l10n.aquaTabWater)),
          body: AquaWaterForm(units: units, initialUnitId: unitId),
        ),
      ),
    );
  }

  Future<void> _save() async {
    final l10n = AppLocalizations.of(context)!;
    final cohort = _selectedCohort;
    final type = _eventType;
    if (cohort == null || type == null) return;
    if (isEventTypeDisabled(cohort, type)) return;

    final countParsed = parseIntInput(_countCtrl.text);
    final weightParsed = parseDecimalInput(_weightCtrl.text);
    final avgWeightParsed = parseDecimalInput(_avgWeightCtrl.text);
    final moistureParsed = parseDecimalInput(_moistureCtrl.text);
    final withdrawalParsed = parseIntInput(_withdrawalCtrl.text);
    if (countParsed.isInvalid ||
        weightParsed.isInvalid ||
        avgWeightParsed.isInvalid ||
        moistureParsed.isInvalid ||
        withdrawalParsed.isInvalid) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(l10n.numericInvalidError)),
      );
      return;
    }

    setState(() => _saving = true);
    try {
      final body = buildCohortEventBody(
        eventAt: DateTime.now(),
        eventType: type,
        countQty: countParsed.value,
        weightKg: weightParsed.value,
        avgWeightG: avgWeightParsed.value,
        moisturePct: moistureParsed.value,
        withdrawalDays: withdrawalParsed.value,
        notes: _notesCtrl.text,
        itemId: type == 'feeding' ? _feedItemId : null,
      );
      final photosSaved = await ref
          .read(fieldWorkProvider.notifier)
          .queueAquaEvent(
            cohort.id,
            body,
            holdOnRefusal: shouldHoldAquaEventOnRefusal(type),
            photos: type == 'mortality' ? _photos : const [],
          );
      if (!mounted) return;
      _countCtrl.clear();
      _weightCtrl.clear();
      _avgWeightCtrl.clear();
      _moistureCtrl.clear();
      _withdrawalCtrl.clear();
      _notesCtrl.clear();
      setState(() {
        _feedItemId = null;
        // a photo taken before the type was changed waits for the next mortality entry
        if (type == 'mortality') _photos.clear();
      });
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(photosSaved ? l10n.aquaSavedQueued : l10n.lossPhotoNotSaved)),
      );
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    if (widget.cohorts.isEmpty) {
      return Padding(
        padding: const EdgeInsets.all(AppSpace.screen),
        child: Text(l10n.aquaNoCohorts),
      );
    }
    final cohort = _selectedCohort ?? widget.cohorts.first;
    final allowedTypes = eventTypesForCohort(cohort);
    final selectedType = allowedTypes.contains(_eventType)
        ? _eventType!
        : allowedTypes.first;
    final harvestBlocked = isEventTypeDisabled(cohort, selectedType);
    final work = ref.watch(fieldWorkProvider);
    final pondCues = selectedType == 'feeding'
        ? [
            // The pond's water check, and the cues of the selected cohort only.
            // Matched on each cue's own subject: not every cohort cue names its pond.
            for (final c in activeCues(work.careCues, DateTime.now()))
              if ((c.code == pondWaterCheck && c.subjectId == cohort.waterUnitId) ||
                  (c.subjectId == cohort.id && c.code != gradeSizes))
                c,
          ]
        : const <CareCue>[];
    final feedItems = work
        .feedItems
        .where((i) => i['uomCode'] == 'kg' && i['id'] is String)
        .toList();

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        if (pondCues.isNotEmpty) ...[
          CareCueBanner(
            cues: pondCues,
            asOf: work.careCuesAt,
            footer: [
              if (pondCues.any((c) => c.code == pondWaterCheck)) ...[
                if (_newerReadingWaiting(
                    work.records, cohort.waterUnitId, [for (final c in pondCues) if (c.code == pondWaterCheck) c]))
                  Text(l10n.careCueNewerReading),
                TextButton.icon(
                  style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
                  icon: const Icon(Icons.water_drop_outlined),
                  label: Text(l10n.careCueRecordWater),
                  onPressed: () => _recordWater(cohort.waterUnitId),
                ),
              ],
            ],
          ),
          const SizedBox(height: AppSpace.gap),
        ],
        if (draftRestored) DraftBanner(onClear: clearDraft),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            const FieldCoachChip(topic: FieldCoachTopic.waterReading),
            VisualGuideButton(
              label: l10n.fcGuidePondButton,
              onPressed: () => showPondWaterGuideSheet(context),
            ),
          ],
        ),
        const SizedBox(height: AppSpace.gap),
        DropdownButtonFormField<String>(
          key: ValueKey('cohort#$draftGeneration'),
          initialValue: cohort.id,
          decoration: InputDecoration(labelText: l10n.aquaCohort),
          items: [
            for (final c in widget.cohorts)
              DropdownMenuItem(
                value: c.id,
                child: Text('${c.code} · ${c.profileCode} (${c.waterUnitCode})'),
              ),
          ],
          onChanged: (v) {
            if (v == null) return;
            final next = widget.cohorts.firstWhere((c) => c.id == v);
            final types = eventTypesForCohort(next);
            setState(() {
              _cohortId = v;
              _eventType = types.contains(_eventType) ? _eventType : types.first;
            });
          },
        ),
        if (cohort.withdrawalActive && cohort.withdrawalUntilDate != null) ...[
          const SizedBox(height: 8),
          Container(
            padding: const EdgeInsets.all(10),
            decoration: BoxDecoration(
              color: Theme.of(context).extension<AppColors>()!.warningTint,
              borderRadius: BorderRadius.circular(8),
            ),
            child: Text(
              l10n.aquaWithdrawalUntil(cohort.withdrawalUntilDate!),
              style: TextStyle(
                color: Theme.of(context).extension<AppColors>()!.warningDark,
              ),
            ),
          ),
          const WhyFlagExpander(code: 'WITHDRAWAL_HOLD_ACTIVE'),
        ],
        const SizedBox(height: 12),
        DropdownButtonFormField<String>(
          key: ValueKey('type#$draftGeneration'),
          initialValue: selectedType,
          decoration: InputDecoration(labelText: l10n.aquaEventType),
          items: [
            for (final t in allowedTypes)
              DropdownMenuItem(
                value: t,
                enabled: !isEventTypeDisabled(cohort, t),
                child: Text(aquaEventLabel(l10n, t)),
              ),
          ],
          onChanged: (v) => setState(() => _eventType = v),
        ),
        const SizedBox(height: 12),
        if (selectedType == 'feeding') ...[
          DropdownButtonFormField<String?>(
            key: ValueKey('feed#$draftGeneration'),
            initialValue: feedItems.any((i) => i['id'] == _feedItemId)
                ? _feedItemId
                : null,
            decoration: InputDecoration(labelText: l10n.aquaFeedItem),
            items: [
              DropdownMenuItem<String?>(
                value: null,
                child: Text(l10n.aquaFeedNotInList),
              ),
              for (final item in feedItems)
                DropdownMenuItem<String?>(
                  value: item['id'] as String,
                  child: Text('${item['code'] ?? ''} · ${item['name'] ?? ''}'),
                ),
            ],
            onChanged: (v) => setState(() => _feedItemId = v),
          ),
          const SizedBox(height: 12),
        ],
        if (selectedType == 'stocking' ||
            selectedType == 'mortality' ||
            aquaHarvestTypes.contains(selectedType))
          TextField(
            controller: _countCtrl,
            keyboardType: TextInputType.number,
            decoration: InputDecoration(labelText: l10n.aquaCountQty),
          ),
        if (selectedType != 'sampling' && selectedType != 'treatment')
          TextField(
            controller: _weightCtrl,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: l10n.aquaWeightKg),
          ),
        if (selectedType == 'sampling')
          TextField(
            controller: _avgWeightCtrl,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: l10n.aquaAvgWeightG),
          ),
        if (selectedType == 'drying_yield')
          TextField(
            controller: _moistureCtrl,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: l10n.aquaMoisturePct),
          ),
        if (selectedType == 'treatment')
          TextField(
            controller: _withdrawalCtrl,
            keyboardType: TextInputType.number,
            decoration: InputDecoration(labelText: l10n.aquaWithdrawalDays),
          ),
        TextField(
          controller: _notesCtrl,
          maxLines: 2,
          decoration: InputDecoration(labelText: l10n.aquaNotes),
        ),
        if (selectedType == 'mortality') ...[
          const SizedBox(height: 12),
          LossPhotoField(
            photos: _photos,
            hint: ref.watch(fieldWorkProvider).lossRuleOn('pond_mortality'),
            onAdd: _saving ? null : _takePhoto,
            onRemove: (photo) => setState(() => _photos.remove(photo)),
          ),
        ],
        const SizedBox(height: 16),
        FilledButton(
          onPressed: _saving || harvestBlocked ? null : _save,
          child: Text(l10n.opsSave),
        ),
      ],
    );
  }
}
