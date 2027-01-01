import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/utils/farm_date.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../field_coach/cara_benar_sheet.dart';
import '../field_coach/field_coach_math.dart';
import '../field_coach/mixing_ration_sheet.dart';
import '../field_coach/sop_data.dart';
import '../field_coach/visual_guides_sheet.dart';
import '../field_coach/why_flag_expander.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';
import '../../core/db/form_draft_store.dart';
import '../../widgets/ui/bumi_repeat_entry_button.dart';
import '../work/loss_photo.dart';
import '../care/care_cue.dart';
import '../care/care_cue_banner.dart';
import 'ops_forms.dart';
import 'ops_labels.dart';

class OpsScreen extends ConsumerStatefulWidget {
  const OpsScreen({
    super.key,
    required this.action,
    this.initial = const {},
    this.replaceLocalId,
    this.refusalReason,
  });

  final OpsAction action;

  /// Pre-picked zone, herd or equipment, e.g. from a QR label.
  final Map<String, String> initial;

  /// When reopening a refused queued record via Edit & resend.
  final String? replaceLocalId;
  final String? refusalReason;

  @override
  ConsumerState<OpsScreen> createState() => _OpsScreenState();
}

class _OpsScreenState extends ConsumerState<OpsScreen> with FormDraftMixin<OpsScreen> {
  final Map<String, Object?> _values = {};

  /// What the form held before the person touched it.
  Map<String, Object?> _initialValues = const {};
  bool _busy = false;
  bool _showErrors = false;

  /// What was saved last time on this form, and the answers copied from it just now.
  Map<String, Object?> _last = const {};
  List<String> _copied = const [];

  /// Photos of a death, sent once the death itself is.
  final List<CapturedPhoto> _photos = [];

  /// How often the form itself changed an answer; each time the field is rebuilt to show it.
  final Map<String, int> _resets = {};

  /// False while the dose is empty or only suggested.
  bool _doseChosen = false;

  /// True while the herd's species left no other disease to pick.
  bool _diseaseForced = false;

  @override
  void initState() {
    super.initState();
    for (final key in const [
      'zoneId',
      'groupId',
      'equipmentId',
      'toPenId',
      'lotId',
      // a refused death or birth that is sent again
      'type',
      'animalId',
      'head',
      'note',
    ]) {
      if (widget.initial[key] != null) _values[key] = widget.initial[key];
    }
    final today = farmTodayIso(
      ref.read(sessionControllerProvider).activeFarm?.timezone,
    );
    for (final key in const ['date', 'givenOn', 'bornOn']) {
      if (opsFields[widget.action]!.any((f) => f.key == key)) {
        _values[key] = today;
      }
    }
    _initialValues = Map.of(_values);
    unawaited(_loadLastEntry());
  }

  String? get _lastEntryKey {
    final farmId = ref.read(sessionControllerProvider).activeFarm?.id;
    // an entry being corrected is not filled from another one
    return farmId == null || widget.replaceLocalId != null ? null : 'ops:$farmId:${widget.action.name}';
  }

  Future<LastEntryStore?> _lastEntryStore() async {
    final userId = ref.read(sessionControllerProvider).userId;
    if (userId == null) return null;
    return LastEntryStore(await ref.read(localDatabaseProvider.future), userId);
  }

  Future<void> _loadLastEntry() async {
    final key = _lastEntryKey;
    if (key == null) return;
    try {
      final data = await (await _lastEntryStore())?.read(key);
      // not setState: reading it must not write a draft
      if (data != null && mounted) super.setState(() => _last = lastEntryDefaults(widget.action, data));
    } catch (_) {
      // A shortcut only: the form works without it.
    }
  }

  /// The saved answers that still exist and would not overwrite anything.
  Map<String, Object?> _repeatable(FieldWorkState work) {
    final copy = Map<String, Object?>.of(_last);
    // another zone or herd than the one already picked: nothing here belongs to it
    for (final (key, rows) in [('zoneId', work.zones), ('groupId', work.groups)]) {
      final saved = copy[key];
      if (saved == null) continue;
      if (isAnswered(_values[key]) && _values[key] != saved) return const {};
      if (!rows.any((r) => r['id'] == saved)) return const {};
    }
    if (!work.lines.any((l) => l['lineId'] == copy['lineId'] && l['zoneId'] == copy['zoneId'])) {
      copy.remove('lineId');
    }
    final item = copy['itemId'];
    final otherItem = isAnswered(_values['itemId']) && _values['itemId'] != item;
    final goneItem = item != null && item != unlistedFeed && !work.feedItems.any((i) => i['id'] == item);
    if (otherItem || goneItem) {
      for (final key in const ['itemId', 'item', 'quantity', 'uom']) {
        copy.remove(key);
      }
    }
    copy.removeWhere((key, _) => isAnswered(_values[key]));
    return copy;
  }

  void _repeatLast(Map<String, Object?> copy) => setState(() {
    _values.addAll(copy);
    _copied = copy.keys.toList();
    draftGeneration++;
  });

  /// Takes back only what was copied.
  void _clearCopied() => setState(() {
    for (final key in _copied) {
      if (_initialValues.containsKey(key)) {
        _values[key] = _initialValues[key];
      } else {
        _values.remove(key);
      }
    }
    _copied = const [];
    draftGeneration++;
  });

  /// Farm-scoped crash-safe drafts for field-entered forms.
  @override
  String? get draftName {
    final farmId = ref.read(sessionControllerProvider).activeFarm?.id ?? 'none';
    return switch (widget.action) {
      OpsAction.reading ||
      OpsAction.irrigation ||
      OpsAction.feed ||
      OpsAction.palmHarvest ||
      OpsAction.cropTreatment ||
      OpsAction.health ||
      OpsAction.headEvent ||
      OpsAction.birth ||
      OpsAction.birthDeath ||
      OpsAction.scouting =>
        'ops:$farmId:${widget.action.name}:${widget.initial['zoneId'] ?? widget.initial['groupId'] ?? ''}'
            // an entry being corrected keeps its own draft, so an older one cannot mix into it
            '${widget.replaceLocalId == null ? '' : ':${widget.replaceLocalId}'}',
      _ => null,
    };
  }

  @override
  Map<String, Object?> draftData() {
    final data = <String, Object?>{};
    for (final e in _values.entries) {
      var v = e.value;
      if (v is TriStateReadingValue) v = encodeTriState(v);
      // an untouched default (today's date, a pre-picked zone) is not worth keeping
      if (v == null || v == '' || (v is List && v.isEmpty) || v == _initialValues[e.key]) continue;
      data[e.key] = v;
    }
    if (_photos.isNotEmpty) data['photos'] = [for (final p in _photos) encodePhoto(p)];
    return data;
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    _photos
      ..clear()
      ..addAll([for (final p in data['photos'] as List? ?? const []) ?decodePhoto(p)]);
    for (final e in data.entries) {
      if (e.key == 'photos') continue;
      final v = e.value;
      _values[e.key] = v is Map
          ? decodeTriState(v)
          : v is List
          ? v.cast<String>()
          : v;
    }
    _doseChosen = data.containsKey('dose');
  }

  @override
  void resetForm() {
    _values
      ..clear()
      ..addAll(_initialValues);
    _photos.clear();
    _doseChosen = false;
    _showErrors = false;
  }

  @override
  void applyRecoveredPhoto(CapturedPhoto photo) => _photos.add(photo);

  bool get _isDeathEntry => widget.action == OpsAction.birthDeath && _values['type'] == 'mortality';

  Future<void> _takePhoto() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    try {
      final photo = await captureDraftPhoto();
      if (photo != null && mounted) setState(() => _photos.add(photo));
    } catch (_) {
      messenger.showSnackBar(SnackBar(content: Text(l10n.photoFailed)));
    }
  }

  /// Withdrawal days of the picked disease's schedule, from the last downloaded due list.
  String? _scheduledDays(FieldWorkState work) {
    final days = work.vaccinationDue?['withdrawalDays'] as Map?;
    return days?[_values['disease']]?.toString();
  }

  /// Changes an answer from code and makes its field show it.
  void _reset(String key, [String? value]) {
    if (_values[key] == value) return;
    _values[key] = value;
    _resets[key] = (_resets[key] ?? 0) + 1;
  }

  /// Withdrawal days belong to one medicine: a shot and a treatment never share them.
  void _onTypePicked(FieldWorkState work, String? before) {
    final isShot = isVaccination(_values);
    if (isShot == (before == 'vaccination')) return;
    _reset('withdrawalDays', isShot ? _scheduledDays(work) : null);
  }

  /// Another disease means another vaccine: what was entered for the old one is dropped.
  void _onDiseasePicked(FieldWorkState work, String? before) {
    if (before == _values['disease']) return;
    if (before == null) {
      if (!isAnswered(_values['withdrawalDays'])) {
        _reset('withdrawalDays', _scheduledDays(work));
      }
      return;
    }
    _reset('withdrawalDays', _scheduledDays(work));
    _reset('item');
    _reset('batchNo');
    _reset('vaccineExpiresOn');
    _doseChosen = false;
    _reset('dose');
  }

  List<String> _options(FieldWorkState work, OpsField field) => choiceOptions(
    field,
    _values,
    species: work.groups
        .where((g) => g['id'] == _values['groupId'])
        .firstOrNull?['species'] as String?,
    singleDose: work.vaccinationDue?['singleDose'] as List? ?? const [],
  );

  /// Drops answers of a vaccination that are no longer offered, after a pick or a sync, and preselects the disease
  /// when only one is left. Runs before the fields are built, so they never hold an answer that is not in the list.
  void _settleShot(FieldWorkState work) {
    if (widget.action != OpsAction.health || !isVaccination(_values)) return;
    List<String> offered(String key) =>
        _options(work, opsFields[widget.action]!.firstWhere((f) => f.key == key));

    final diseases = offered('disease');
    final forced = diseases.length == 1;
    final gone = _values['disease'] != null && !diseases.contains(_values['disease']);
    if (forced || _diseaseForced || gone) {
      final before = _values['disease'] as String?;
      // back at a herd with a choice, the user picks again
      _reset('disease', forced ? diseases.single : null);
      _onDiseasePicked(work, before);
    }
    _diseaseForced = forced;

    if (_values['dose'] != null && !offered('dose').contains(_values['dose'])) {
      _doseChosen = false;
      _reset('dose');
    }
  }

  /// Keeps the dose in step with the server's next dose until the user picks one.
  void _suggestDose() {
    if (!isVaccination(_values) || _doseChosen) return;
    final work = ref.read(fieldWorkProvider);
    _reset('dose', suggestedDose(work.vaccinationDue, work.records, _values));
  }

  Future<void> _submit() async {
    if (_busy) return;
    final work = ref.read(fieldWorkProvider);
    final bad = [
      ...invalidFields(widget.action, _values),
      if (widget.action == OpsAction.palmHarvest && palmZoneMissing(work.blocks, _values)) 'zoneId',
    ];
    if (bad.isNotEmpty) {
      setState(() => _showErrors = true);
      return;
    }
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    final bodyValues = Map<String, Object?>.from(_values);
    if (widget.action == OpsAction.palmHarvest) {
      final bZones = zonesOfBlock(work.blocks, bodyValues['blockId'] as String?);
      if (bZones.length == 1) {
        bodyValues['zoneId'] = bZones.single['id'];
      }
    }
    try {
      // a photo taken before the type was changed to birth has no death to go to
      var photoLost = !_isDeathEntry && _photos.isNotEmpty;
      final lotCode = await controller.submitOp(
        widget.action,
        bodyValues,
        photos: _isDeathEntry ? _photos : const [],
        replaceLocalId: widget.replaceLocalId,
        onPhotoFailed: () => photoLost = true,
      );
      if (widget.replaceLocalId != null) {
        await controller.discardRecord(widget.replaceLocalId!, keepPhotos: true);
      }
      await finishDraft();
      await _rememberEntry(bodyValues);
      messenger.showSnackBar(
        SnackBar(
          content: Text(
            photoLost
                ? l10n.lossPhotoNotSaved
                : lotCode == null
                ? l10n.opsSaved
                : l10n.opsSavedWithLot(lotCode),
          ),
        ),
      );
      navigator.pop();
      controller.sync();
    } catch (_) {
      if (mounted) {
        setState(() => _busy = false);
        messenger.showSnackBar(SnackBar(content: Text(l10n.localSaveFailed)));
      }
    }
  }

  Future<void> _rememberEntry(Map<String, Object?> values) async {
    final key = _lastEntryKey;
    final defaults = lastEntryDefaults(widget.action, values);
    if (key == null || defaults.isEmpty || !mounted) return;
    try {
      await (await _lastEntryStore())?.save(key, defaults);
    } catch (_) {
      // The entry is saved either way.
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    _settleShot(work);
    final errors = _showErrors
        ? [
            ...invalidFields(widget.action, _values),
            if (widget.action == OpsAction.palmHarvest && palmZoneMissing(work.blocks, _values)) 'zoneId',
          ]
        : const <String>[];
    final held = work.isHeld(_values['groupId'] as String?);
    final selectedGroup = work.groups
        .where((g) => g['id'] == _values['groupId'])
        .firstOrNull;
    final zoneId = _values['zoneId'] as String?;
    final selectedZone = work.zones
        .where((z) => z['id'] == zoneId)
        .firstOrNull;
    // A block with one zone fills it in on save, so its sprays apply already.
    final blockZones = widget.action == OpsAction.palmHarvest
        ? zonesOfBlock(work.blocks, _values['blockId'] as String?)
        : const <Map<String, Object?>>[];
    final cueZoneId = zoneId ?? (blockZones.length == 1 ? blockZones.single['id'] as String? : null);
    final phiUntil = widget.action == OpsAction.harvest && zoneId != null
        ? phiHoldUntil(zones: work.zones, records: work.records, zoneId: zoneId, now: DateTime.now())
        : null;
    final isShot = widget.action == OpsAction.health && isNamedShot(_values);
    final vaccineExpiry = _values['vaccineExpiresOn'] as String?;
    final vaccineExpired =
        isShot &&
        vaccineExpiry != null &&
        vaccineExpiry.compareTo(_values['givenOn']! as String) < 0;

    final fields = opsFields[widget.action]!
        .where((f) => isVisible(f, _values))
        .where((f) => !(widget.action == OpsAction.palmHarvest &&
            f.key == 'zoneId' &&
            zonesOfBlock(work.blocks, _values['blockId'] as String?).length <= 1))
        .toList();
    final contextFields = fields
        .where((f) => f.kind != FieldKind.measure)
        .toList();
    final measureFields = fields
        .where((f) => f.kind == FieldKind.measure)
        .toList();

    Widget buildField(OpsField field) => Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        KeyedSubtree(
          key: ValueKey(draftGeneration == 0 ? field.key : '${field.key}#$draftGeneration'),
          child: _input(l10n, work, field),
        ),
        if (errors.contains(field.key))
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Text(
              field.key == 'untaggedHeads' && shotNeedsHeads(_values)
                  ? l10n.opsVaccinationNeedsHeads
                  : l10n.opsInvalid,
              style: TextStyle(color: context.colors.criticalDark, fontSize: 13),
            ),
          ),
        if (field.key == 'withdrawalDays' &&
            isShot &&
            _scheduledDays(work) != null &&
            !isAnswered(_values['withdrawalDays']))
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: ErrorBanner(
              message: l10n.opsVaccinationNoHold,
              tone: Tone.warning,
            ),
          ),
      ],
    );

    final dirty = !_busy && draftData().isNotEmpty;
    return UnsavedChangesGuard(
      isDirty: dirty,
      onDiscard: finishDraft,
      child: Scaffold(
      appBar: AppBar(title: Text(opsTitle(l10n, widget.action))),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          if (cueZoneId != null)
            CareCueBanner(
              cues: [
                for (final c in activeCues(
                  work.careCues,
                  DateTime.now(),
                  subjectId: cueZoneId,
                  serverAsOf: work.careCuesAt,
                  fetchedAt: work.careCuesFetchedAt,
                ))
                  // the crop stage note is about spraying
                  if (c.code != criticalStage || widget.action == OpsAction.cropTreatment) c,
              ],
              asOf: work.careCuesAt,
              fetchedAt: work.careCuesFetchedAt,
              zone: true,
              spray: work.sprayInfo,
            ),
          if (widget.action == OpsAction.palmHarvest && _values['blockId'] != null)
            CareCueBanner(
              cues: [
                for (final c in activeCues(work.careCues, DateTime.now(), subjectId: _values['blockId'] as String))
                  if (treeCareCodes.contains(c.code)) c,
              ],
              asOf: work.careCuesAt,
            ),
          if (widget.action == OpsAction.feed && _values['groupId'] != null)
            CareCueBanner(
              cues: [
                for (final c in activeCues(work.careCues, DateTime.now(), subjectId: _values['groupId'] as String))
                  if (const {holdFeed, newArrivalWatch, postWeaningWatch}.contains(c.code)) c,
              ],
              asOf: work.careCuesAt,
            ),
          if (draftRestored) DraftBanner(onClear: clearDraft),
          if (_copied.isNotEmpty)
            DraftBanner(
              message: l10n.repeatCopied(
                {for (final key in _copied) opsFieldLabel(l10n, widget.action, key)}.join(', '),
              ),
              onClear: _clearCopied,
            )
          else if (_repeatable(work) case final copy when copy.isNotEmpty)
            BumiRepeatEntryButton(onPressed: () => _repeatLast(copy)),
          if (_photo(widget.action) case final photo?) PhotoStrip(photo),
          if (widget.action == OpsAction.reading)
            BumiCard(
              tone: Tone.info,
              accentColor: context.colors.water,
              child: Text(l10n.opsReadingReplaces),
            ),
          if (widget.action == OpsAction.palmHarvest)
            BumiCard(
              tone: Tone.brand,
              accentColor: context.colors.sage,
              child: Text(l10n.opsPalmHarvestHint),
            ),
          if (widget.action == OpsAction.irrigation)
            BumiCard(
              tone: Tone.info,
              accentColor: context.colors.water,
              child: Row(
                children: [
                  Icon(Icons.opacity_outlined, color: context.colors.infoDark),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      l10n.irrigationActualBanner,
                      style: TextStyle(
                        color: context.colors.infoDark,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          if (widget.action == OpsAction.irrigationPlan)
            BumiCard(
              tone: Tone.brand,
              accentColor: context.colors.sage,
              child: Row(
                children: [
                  Icon(Icons.schedule_outlined, color: context.colors.brand),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      l10n.irrigationPlanBanner,
                      style: TextStyle(
                        color: context.colors.brand,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          if (held) ...[
            ErrorBanner(message: l10n.opsHeld, icon: Icons.block),
            const WhyFlagExpander(code: 'WITHDRAWAL_HOLD_ACTIVE'),
          ],
          if (phiUntil != null) ...[
            ErrorBanner(message: l10n.opsPhiHold(phiUntil), tone: Tone.warning),
            const WhyFlagExpander(code: 'PHI_HOLD_ACTIVE'),
          ],
          if (_coachActions(
                context,
                l10n,
                selectedGroup,
                selectedZone,
              ) case final coachWidgets
              when coachWidgets.isNotEmpty) ...[
            Wrap(spacing: 8, runSpacing: 8, children: coachWidgets),
            const SizedBox(height: AppSpace.gap),
          ],
          if (isShot)
            BumiCard(
              tone: Tone.info,
              accentColor: context.colors.water,
              child: Text(l10n.opsVaccinationHoldHint),
            ),
          if (vaccineExpired)
            ErrorBanner(message: l10n.opsVaccineExpired, tone: Tone.warning),
          if (contextFields.isNotEmpty)
            BumiCard(
              padding: const EdgeInsets.all(14),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (final (idx, field) in contextFields.indexed) ...[
                    if (idx > 0) const SizedBox(height: AppSpace.gap),
                    buildField(field),
                  ],
                ],
              ),
            ),
          for (final field in measureFields) buildField(field),
          if (_isDeathEntry) ...[
            const SizedBox(height: AppSpace.gap),
            LossPhotoField(
              photos: _photos,
              hint: work.lossRuleOn('cattle_death') &&
                  const {'cattle', 'buffalo'}.contains(selectedGroup?['species']),
              onAdd: _busy ? null : _takePhoto,
              onRemove: (photo) => setState(() => _photos.remove(photo)),
            ),
          ],
        ],
      ),
      bottomNavigationBar: BottomActionBar(
        child: PrimaryButton(
          label: l10n.opsSave,
          onPressed: _busy ||
                  (widget.action == OpsAction.gasLog &&
                      !isAnswered(_values['gasM3']) &&
                      !isAnswered(_values['electricityKwh']))
              ? null
              : _submit,
        ),
      ),
      ),
    );
  }

  List<Widget> _coachActions(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?>? selectedGroup,
    Map<String, Object?>? selectedZone,
  ) {
    return switch (widget.action) {
      OpsAction.feed => [
          FieldCoachChip(
            topic: FieldCoachTopic.feeding,
            species: selectedGroup?['species'] as String?,
            purpose: selectedGroup?['purpose'] as String?,
          ),
          FieldHelperButton(
            onPressed: () => showRationSplitSheet(
              context,
              initialHeadCount: (selectedGroup?['headCount'] as num?)?.toInt(),
              onCopyTotal: (totalKg) {
                setState(() => _reset('quantity', formatCoachNumber(totalKg)));
                ScaffoldMessenger.of(context).showSnackBar(
                  SnackBar(content: Text(l10n.fcCopiedTotal)),
                );
              },
            ),
          ),
        ],
      OpsAction.cropTreatment => [
          const FieldCoachChip(topic: FieldCoachTopic.spraying),
          FieldHelperButton(
            onPressed: () => showSprayerDilutionSheet(context),
          ),
        ],
      OpsAction.weight || OpsAction.health => [
          VisualGuideButton(
            label: l10n.fcGuideBcsButton,
            onPressed: () => showBcsGuideSheet(context),
          ),
        ],
      OpsAction.harvest => [
          const FieldCoachChip(topic: FieldCoachTopic.harvest),
          if (postHarvestTopicForCrop(selectedZone?['cropCode'] as String?)
              case final topic?)
            FieldCoachChip(
              topic: topic,
              label: getSopGuide(l10n, topic).title,
            ),
        ],
      OpsAction.palmHarvest => [
          const FieldCoachChip(topic: FieldCoachTopic.palmHarvest),
          VisualGuideButton(
            label: l10n.fcGuidePalmButton,
            onPressed: () => showPalmFraksiGuideSheet(context),
          ),
        ],
      _ => const [],
    };
  }

  ButtonStyle get _pickerStyle => OutlinedButton.styleFrom(
    alignment: AlignmentDirectional.centerStart,
    shape: RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(AppRadius.input),
    ),
  );

  void _pickAnimals(
    String key,
    String title,
    List<Map<String, Object?>> animals,
  ) {
    showBumiSheet<void>(
      context,
      builder: (_) => StatefulBuilder(
        builder: (_, setSheetState) {
          final picked = _values[key] as List<String>? ?? const [];
          return BumiBottomSheet(
            title: title,
            child: Column(
              children: [
                for (final a in animals)
                  CheckboxListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(a['tag']! as String),
                    value: picked.contains(a['id']),
                    onChanged: (on) {
                      final id = a['id']! as String;
                      setState(() {
                        _values[key] = [
                          ...picked.where((p) => p != id),
                          if (on == true) id,
                        ];
                        _suggestDose();
                      });
                      setSheetState(() {});
                    },
                  ),
              ],
            ),
          );
        },
      ),
    );
  }

  Widget _input(AppLocalizations l10n, FieldWorkState work, OpsField field) {
    final name = opsFieldLabel(l10n, widget.action, field.key);
    final label = field.required ? '$name *' : name;

    // onPicked gets the answer from before
    Widget pick(Map<String, String> items, {ValueChanged<String?>? onPicked}) {
      if (items.isEmpty) {
        final needsZone = field.key == 'lineId' && _values['zoneId'] == null;
        return Text('$label: ${needsZone ? l10n.opsPickZoneFirst : l10n.opsNoChoices}');
      }
      return DropdownButtonFormField<String>(
        key: ValueKey(_resets[field.key]),
        isExpanded: true,
        decoration: InputDecoration(labelText: label),
        initialValue: items.containsKey(_values[field.key])
            ? _values[field.key] as String
            : null,
        items: [
          for (final e in items.entries)
            DropdownMenuItem(value: e.key, child: Text(e.value)),
        ],
        onChanged: (v) => setState(() {
          final before = _values[field.key] as String?;
          _values[field.key] = v;
          onPicked?.call(before);
          _suggestDose();
        }),
      );
    }

    switch (field.kind) {
      case FieldKind.zone:
        if (widget.action == OpsAction.palmHarvest) {
          final bZones = zonesOfBlock(work.blocks, _values['blockId'] as String?);
          return KeyedSubtree(
            key: ValueKey('palmZone:${_values['blockId']}'),
            child: pick({
              for (final z in bZones)
                z['id']! as String: '${z['code']} · ${z['name']}',
            }),
          );
        }
        return pick({
          for (final z in work.zones)
            z['id']! as String: '${z['code']} · ${z['name']}',
        }, onPicked: (_) => _values.remove('lineId'));
      case FieldKind.block:
        return pick({
          for (final b in work.blocks)
            b['id']! as String: '${b['code']} · ${b['name']}',
        }, onPicked: (before) {
          if (before == _values['blockId']) return;
          final bZones = zonesOfBlock(work.blocks, _values['blockId'] as String?);
          _reset('zoneId', bZones.length == 1 ? bZones.single['id'] as String? : null);
        });
      case FieldKind.line:
        return KeyedSubtree(
          key: ValueKey('line:${_values['zoneId']}'),
          child: pick({
            if (!field.required) '': l10n.irrigationNoLine,
            for (final l in work.lines)
              if (l['zoneId'] == _values['zoneId'])
                l['lineId']! as String: '${l['code']} · ${l['name']}',
          }),
        );
      case FieldKind.group:
        return pick({
          for (final g in work.groups)
            g['id']! as String: '${g['name']} (${g['headCount']})',
        }, onPicked: (before) {
          if (before == _values['groupId']) return;
          _values.remove('animalId');
          _values.remove('animalIds');
          _reset('untaggedHeads');
        });
      case FieldKind.animal:
        var tagged = work.taggedAnimals(_values['groupId'] as String?);
        if (widget.action == OpsAction.birth) {
          if (field.key == 'damId') {
            tagged = tagged.where((a) => a['sex'] == 'female').toList();
          } else if (field.key == 'sireId') {
            tagged = work.animals
                .where((a) => a['status'] == 'active' && a['sex'] == 'male')
                .toList();
          }
        }
        if (tagged.isEmpty) return const SizedBox.shrink();
        return KeyedSubtree(
          key: ValueKey('animal:${field.key}:${_values['groupId']}'),
          child: pick({
            if (!field.required) '': l10n.opsNoTag,
            for (final a in tagged) a['id']! as String: a['tag']! as String,
          }),
        );
      case FieldKind.animals:
        final picked = _values[field.key] as List<String>? ?? const [];
        final tagged = {
          for (final a in work.taggedAnimals(_values['groupId'] as String?))
            a['id'],
        };
        // a picked animal stays listed if a sync takes it out of the herd
        final animals = [
          for (final a in work.animals)
            if (tagged.contains(a['id']) || picked.contains(a['id'])) a,
        ];
        if (animals.isEmpty) return const SizedBox.shrink();
        return OutlinedButton.icon(
          style: _pickerStyle,
          icon: const Icon(Icons.sell_outlined),
          label: Text(picked.isEmpty ? label : '$label: ${picked.length}'),
          onPressed: () => _pickAnimals(field.key, label, animals),
        );
      case FieldKind.equipment:
        return pick({
          for (final e in work.equipment)
            if (e['status'] != 'retired' &&
                equipmentActions(
                  e['category'] as String?,
                ).contains(widget.action))
              e['id']! as String: '${e['code']} · ${e['name']}',
        });
      case FieldKind.sprayItem:
        if (work.sprayItems.isEmpty) return const SizedBox.shrink();
        final sprayMap = <String, String>{
          for (final item in work.sprayItems)
            item['id']! as String:
                '${item['code']} · ${item['name']}${item['defaultPhiDays'] != null ? ' (PHI ${item['defaultPhiDays']}d)' : ''}',
          unlistedSpray: l10n.opsSprayNotInList,
        };
        final reentryAt = computeReentryAllowedAt(DateTime.now(), _values['reiHours']);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            DropdownButtonFormField<String>(
              key: ValueKey(_resets[field.key]),
              initialValue: _values[field.key] as String?,
              decoration: InputDecoration(labelText: label),
              isExpanded: true,
              items: [
                for (final entry in sprayMap.entries)
                  DropdownMenuItem(value: entry.key, child: Text(entry.value)),
              ],
              onChanged: (v) {
                setState(() {
                  _values['inventoryItemId'] = v;
                  if (v == null || v == unlistedSpray) {
                    _values.remove('productVersionId');
                    _values.remove('uomCode');
                    _reset('phiDays');
                    _reset('reiHours');
                  } else {
                    final picked = work.sprayItems.where((i) => i['id'] == v).firstOrNull;
                    if (picked != null) {
                      _values['productVersionId'] = picked['cropProtectionVersionId'];
                      _values['uomCode'] = picked['uomCode'];
                      _reset('productName', (picked['cropProtectionProductName'] ?? picked['name']) as String?);
                      _reset('phiDays', picked['defaultPhiDays']?.toString());
                      _reset('reiHours', picked['defaultReiHours']?.toString());
                    }
                  }
                });
              },
            ),
            if (reentryAt != null) ...[
              const SizedBox(height: 8),
              Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: context.colors.warningTint,
                  borderRadius: BorderRadius.circular(AppRadius.input),
                  border: Border.all(color: context.colors.warning),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      l10n.opsReiWarningTitle,
                      style: TextStyle(fontWeight: FontWeight.w700, color: context.colors.warningDark),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      l10n.opsReiWarningBody(
                        '${reentryAt.toLocal().year}-${reentryAt.toLocal().month.toString().padLeft(2, '0')}-${reentryAt.toLocal().day.toString().padLeft(2, '0')} '
                        '${reentryAt.toLocal().hour.toString().padLeft(2, '0')}:${reentryAt.toLocal().minute.toString().padLeft(2, '0')}',
                      ),
                      style: TextStyle(color: context.colors.text),
                    ),
                  ],
                ),
              ),
            ],
          ],
        );
      case FieldKind.feedItem:
        if (work.feedItems.isEmpty) return const SizedBox.shrink();
        final feedMap = <String, String>{
          for (final item in work.feedItems)
            item['id']! as String: '${item['code']} · ${item['name']} (${item['uomCode']})',
          unlistedFeed: l10n.opsFeedNotInList,
        };
        return DropdownButtonFormField<String>(
          key: ValueKey(_resets[field.key]),
          initialValue: _values[field.key] as String?,
          decoration: InputDecoration(labelText: label),
          isExpanded: true,
          items: [
            for (final entry in feedMap.entries)
              DropdownMenuItem(value: entry.key, child: Text(entry.value)),
          ],
          onChanged: (v) {
            setState(() {
              _values['itemId'] = v;
              if (v == null || v == unlistedFeed) {
                _reset('item');
                _reset('uom');
              } else {
                final picked = work.feedItems.where((i) => i['id'] == v).firstOrNull;
                _values['item'] = picked?['name'] as String?;
                _values['uom'] = picked?['uomCode'] as String?;
              }
            });
          },
        );
      case FieldKind.pen:
        return pick({
          for (final p in work.pens) p['id']! as String: p['name']! as String,
        });
      case FieldKind.digester:
        return pick({
          for (final d in work.digesters)
            d['id']! as String:
                '${d['code']} · ${d['name']}${d['retiredOn'] != null ? ' (${l10n.opsDigesterRetired})' : ''}',
        });
      case FieldKind.manureLot:
        final usable = [
          for (final l in work.manureLots)
            if (l['voided'] != true &&
                l['held'] != true &&
                ((l['onHand'] as num?) ?? 0) > 0)
              l,
        ];
        if (usable.isEmpty) {
          return Text('$label: ${l10n.opsManureNoLots}');
        }
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            pick({
              for (final l in usable)
                l['id']! as String:
                    '${l['lotCode']} · ${l['onHand']} ${l['uomCode']}',
            }),
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: Text(
                l10n.opsManureAsOfSync,
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ),
          ],
        );
      case FieldKind.choice:
        return pick(
          {for (final o in _options(work, field)) o: opsOptionLabel(l10n, o)},
          onPicked: (before) {
            if (field.key == 'type') _onTypePicked(work, before);
            if (field.key == 'disease') _onDiseasePicked(work, before);
            if (field.key == 'dose') _doseChosen = true;
          },
        );
      case FieldKind.date:
        final isExpiry = field.key == 'vaccineExpiresOn';
        final isGivenOn = field.key == 'givenOn';
        final day = _values[field.key] as String?;
        final button = OutlinedButton.icon(
          style: _pickerStyle,
          icon: const Icon(Icons.event),
          label: Text(day == null ? name : '$name: $day'),
          onPressed: () async {
            final now = DateTime.now();
            final picked = await showDatePicker(
              context: context,
              initialDate: day == null ? now : DateTime.parse(day),
              firstDate: isExpiry || isGivenOn
                  ? DateTime(now.year - 5)
                  : now.subtract(const Duration(days: 60)),
              lastDate: isExpiry
                  ? DateTime(now.year + 10, 12, 31)
                  : isGivenOn
                  ? now
                  : now.add(const Duration(days: 60)),
            );
            if (picked != null && mounted) {
              setState(() => _values[field.key] = isoDay(picked));
            }
          },
        );
        if (!isExpiry || day == null) return button;
        return Row(
          children: [
            Expanded(child: button),
            IconButton(
              tooltip: l10n.opsClearDate,
              icon: const Icon(Icons.clear),
              onPressed: () => setState(() => _values.remove(field.key)),
            ),
          ],
        );
      case FieldKind.measure:
        return TriStateNumberField(
          label: label,
          unit: '',
          value:
              _values[field.key] as TriStateReadingValue? ??
              const TriStateReadingValue.missing(),
          onChanged: (v) => setState(() => _values[field.key] = v),
        );
      case FieldKind.time:
        final value = _values[field.key] as String?;
        return Row(
          children: [
            Expanded(
              child: OutlinedButton.icon(
                icon: const Icon(Icons.schedule),
                label: Text(value == null ? label : '$label: $value'),
                onPressed: () async {
                  final picked = await showTimePicker(
                    context: context,
                    initialTime: value == null
                        ? TimeOfDay.now()
                        : TimeOfDay(
                            hour: int.parse(value.substring(0, 2)),
                            minute: int.parse(value.substring(3, 5)),
                          ),
                  );
                  if (picked != null && mounted) {
                    setState(() => _values[field.key] =
                        '${picked.hour.toString().padLeft(2, '0')}:'
                        '${picked.minute.toString().padLeft(2, '0')}');
                  }
                },
              ),
            ),
            if (value != null)
              IconButton(
                tooltip: widget.action == OpsAction.irrigationPlan
                    ? l10n.irrigationClearTime
                    : l10n.irrigationClearActualTime,
                icon: const Icon(Icons.clear),
                onPressed: () => setState(() {
                  _values.remove(field.key);
                  if (widget.action == OpsAction.irrigationPlan) {
                    _values.remove('durationMin');
                  }
                }),
              ),
          ],
        );
      case FieldKind.number || FieldKind.whole:
        return TextFormField(
          key: field.key == 'durationMin' && widget.action == OpsAction.irrigationPlan
              ? ValueKey(_values.containsKey('startTime'))
              : ValueKey(_resets[field.key]),
          initialValue: _values[field.key] as String?,
          decoration: InputDecoration(labelText: label),
          keyboardType: const TextInputType.numberWithOptions(
            decimal: true,
            signed: true,
          ),
          onChanged: (v) => setState(() {
            _values[field.key] = v.trim().replaceAll(',', '.');
            _suggestDose();
          }),
        );
      case FieldKind.text:
        return TextFormField(
          key: ValueKey(_resets[field.key]),
          // the field is rebuilt when another answer adds fields above it
          initialValue: _values[field.key] as String?,
          decoration: InputDecoration(labelText: label),
          maxLength: switch (field.key) {
            'note' || 'notes' => 2000,
            'batchNo' => 100,
            'givenBy' => 120,
            _ => 200,
          },
          minLines: 1,
          maxLines: field.key.startsWith('note') ? 4 : 1,
          onChanged: (v) => setState(() => _values[field.key] = v),
        );
    }
  }
}

/// The farm photo above a form. Maintenance and fault forms also serve
/// facilities, so they have none.
String? _photo(OpsAction action) => switch (action) {
  OpsAction.reading => Photos.soil,
  OpsAction.irrigation => Photos.sprinkler,
  OpsAction.irrigationPlan => Photos.dripLine,
  OpsAction.palmHarvest => Photos.palmFruit,
  OpsAction.engineHours || OpsAction.fuel => Photos.tractor,
  OpsAction.scouting => Photos.seedlings,
  OpsAction.harvest => Photos.vegetables,
  OpsAction.feed || OpsAction.movement || OpsAction.manure => Photos.holstein,
  OpsAction.weight || OpsAction.health => Photos.jersey,
  OpsAction.output || OpsAction.birthDeath => Photos.chickens,
  OpsAction.digesterFeed || OpsAction.gasLog => Photos.holstein,
  _ => null,
};
