import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/photo_banner.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../work/field_work_controller.dart';
import 'ops_forms.dart';
import 'ops_labels.dart';

class OpsScreen extends ConsumerStatefulWidget {
  const OpsScreen({super.key, required this.action, this.initial = const {}});

  final OpsAction action;

  /// Pre-picked zone, herd or equipment, e.g. from a QR label.
  final Map<String, String> initial;

  @override
  ConsumerState<OpsScreen> createState() => _OpsScreenState();
}

class _OpsScreenState extends ConsumerState<OpsScreen> {
  final Map<String, Object?> _values = {};
  bool _busy = false;
  bool _showErrors = false;

  /// Withdrawal days last filled in from the schedule, and how often: a new fill rebuilds the field.
  String? _filledDays;
  int _fills = 0;

  @override
  void initState() {
    super.initState();
    for (final key in const ['zoneId', 'groupId', 'equipmentId']) {
      if (widget.initial[key] != null) _values[key] = widget.initial[key];
    }
    for (final key in const ['date', 'givenOn']) {
      if (opsFields[widget.action]!.any((f) => f.key == key)) {
        _values[key] = isoDay(DateTime.now());
      }
    }
  }

  /// Withdrawal days of the picked disease's schedule, from the last downloaded due list.
  String? _scheduledDays(FieldWorkState work) {
    final days = work.vaccinationDue?['withdrawalDays'] as Map?;
    return days?[_values['disease']]?.toString();
  }

  /// Fills in the schedule's withdrawal days, unless the user typed another number.
  void _fillWithdrawalDays(FieldWorkState work) {
    final current = _values['withdrawalDays'];
    if (isAnswered(current) && current != _filledDays) return;
    _filledDays = _scheduledDays(work);
    _values['withdrawalDays'] = _filledDays;
    _fills++;
  }

  /// Withdrawal days belong to one medicine: a shot and a treatment never share them.
  void _onTypePicked(FieldWorkState work, {required bool wasShot}) {
    final isShot = isVaccination(_values);
    if (isShot == wasShot) return;
    _values.remove('withdrawalDays');
    if (isShot) _fillWithdrawalDays(work);
  }

  Future<void> _submit() async {
    if (_busy) return;
    if (invalidFields(widget.action, _values).isNotEmpty) {
      setState(() => _showErrors = true);
      return;
    }
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.submitOp(widget.action, _values);
    messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
    navigator.pop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final errors = _showErrors
        ? invalidFields(widget.action, _values)
        : const <String>[];
    final held = work.isHeld(_values['groupId'] as String?);
    final zoneId = _values['zoneId'] as String?;
    final phiUntil = widget.action == OpsAction.harvest && zoneId != null
        ? phiHoldUntil(zones: work.zones, records: work.records, zoneId: zoneId, now: DateTime.now())
        : null;
    final isShot = widget.action == OpsAction.health && isVaccination(_values);
    final vaccineExpiry = _values['vaccineExpiresOn'] as String?;
    final vaccineExpired =
        isShot &&
        vaccineExpiry != null &&
        vaccineExpiry.compareTo(_values['givenOn']! as String) < 0;

    final fields = opsFields[widget.action]!
        .where((f) => isVisible(f, _values))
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
          key: ValueKey(field.key),
          child: _input(l10n, work, field),
        ),
        if (errors.contains(field.key))
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Text(
              field.key == 'untaggedHeads' && shotNeedsHeads(_values)
                  ? l10n.opsVaccinationNeedsHeads
                  : l10n.opsInvalid,
              style: TextStyle(color: context.colors.critical, fontSize: 13),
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

    return Scaffold(
      appBar: AppBar(title: Text(opsTitle(l10n, widget.action))),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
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
          if (held) ErrorBanner(message: l10n.opsHeld, icon: Icons.block),
          if (phiUntil != null)
            ErrorBanner(message: l10n.opsPhiHold(phiUntil), tone: Tone.warning),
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
        ],
      ),
      bottomNavigationBar: BottomActionBar(
        child: PrimaryButton(
          label: l10n.opsSave,
          onPressed: _busy ? null : _submit,
        ),
      ),
    );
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
                      setState(
                        () => _values[key] = [
                          ...picked.where((p) => p != id),
                          if (on == true) id,
                        ],
                      );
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

    Widget pick(Map<String, String> items, {ValueChanged<String?>? onPicked}) {
      if (items.isEmpty) return Text('$label: ${l10n.opsNoChoices}');
      return DropdownButtonFormField<String>(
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
          _values[field.key] = v;
          onPicked?.call(v);
        }),
      );
    }

    switch (field.kind) {
      case FieldKind.zone:
        return pick({
          for (final z in work.zones)
            z['id']! as String: '${z['code']} · ${z['name']}',
        }, onPicked: (_) => _values.remove('lineId'));
      case FieldKind.block:
        return pick({
          for (final b in work.blocks)
            b['id']! as String: '${b['code']} · ${b['name']}',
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
        }, onPicked: (_) {
          _values.remove('animalId');
          _values.remove('animalIds');
        });
      case FieldKind.animal:
        final tagged = work.taggedAnimals(_values['groupId'] as String?);
        if (tagged.isEmpty) return const SizedBox.shrink();
        return KeyedSubtree(
          key: ValueKey('animal:${_values['groupId']}'),
          child: pick({
            '': l10n.opsNoTag,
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
      case FieldKind.pen:
        return pick({
          for (final p in work.pens) p['id']! as String: p['name']! as String,
        });
      case FieldKind.choice:
        final wasShot = isVaccination(_values);
        return pick(
          {for (final o in field.options) o: opsOptionLabel(l10n, o)},
          onPicked: (_) => switch (field.key) {
            'type' => _onTypePicked(work, wasShot: wasShot),
            'disease' => _fillWithdrawalDays(work),
            _ => null,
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
              : field.key == 'withdrawalDays'
              ? ValueKey(_fills)
              : null,
          initialValue: _values[field.key] as String?,
          decoration: InputDecoration(labelText: label),
          keyboardType: const TextInputType.numberWithOptions(
            decimal: true,
            signed: true,
          ),
          onChanged: (v) => setState(
            () => _values[field.key] = v.trim().replaceAll(',', '.'),
          ),
        );
      case FieldKind.text:
        return TextFormField(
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
  OpsAction.feed || OpsAction.movement => Photos.holstein,
  OpsAction.weight || OpsAction.health => Photos.jersey,
  OpsAction.output || OpsAction.birthDeath => Photos.chickens,
  _ => null,
};
