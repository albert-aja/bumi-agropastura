import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

/// Builds a `LineAttributeRequest` payload keeping blank optional numbers as `null`.
Map<String, Object?> buildLineAttributePayload({
  required String irrigationLineId,
  required String effectiveFrom,
  required String method,
  required TriStateReadingValue wettedFraction,
  required TriStateReadingValue waterEcDsM,
  required TriStateReadingValue nominalPressureKpa,
  String? notes,
}) {
  final cleanNotes = notes?.trim();
  return {
    'irrigationLineId': irrigationLineId,
    'effectiveFrom': effectiveFrom,
    'method': method,
    'wettedFraction': wettedFraction.value,
    'waterEcDsM': waterEcDsM.value,
    'nominalPressureKpa': nominalPressureKpa.value,
    if (cleanNotes != null && cleanNotes.isNotEmpty) 'notes': cleanNotes,
  };
}

/// Builds a `PowerLimitRequest` payload converting kW to W; null if blank/non-positive.
Map<String, Object?>? buildPowerLimitPayload({
  required String effectiveFrom,
  required TriStateReadingValue maxPowerKw,
}) {
  final kw = maxPowerKw.value;
  if (kw == null || kw <= 0) return null;
  return {
    'effectiveFrom': effectiveFrom,
    'maxPowerW': kw * 1000,
  };
}

/// Builds a `PowerLoadRequest` payload converting kW to W; null if blank/non-positive.
Map<String, Object?>? buildPowerLoadPayload({
  required String pumpId,
  required String effectiveFrom,
  required TriStateReadingValue ratedPowerKw,
}) {
  final kw = ratedPowerKw.value;
  if (kw == null || kw <= 0) return null;
  return {
    'pumpId': pumpId,
    'effectiveFrom': effectiveFrom,
    'ratedPowerW': kw * 1000,
  };
}

String _todayIso() {
  final n = DateTime.now();
  return '${n.year.toString().padLeft(4, '0')}-'
      '${n.month.toString().padLeft(2, '0')}-'
      '${n.day.toString().padLeft(2, '0')}';
}

/// Manager+ versioned irrigation line attribute form.
class LineAttributeFormScreen extends ConsumerStatefulWidget {
  const LineAttributeFormScreen({super.key});

  @override
  ConsumerState<LineAttributeFormScreen> createState() =>
      _LineAttributeFormScreenState();
}

class _LineAttributeFormScreenState
    extends ConsumerState<LineAttributeFormScreen> {
  String? _lineId;
  String _effectiveFrom = _todayIso();
  String _method = 'drip';
  TriStateReadingValue _wetted = const TriStateReadingValue.missing();
  TriStateReadingValue _waterEc = const TriStateReadingValue.missing();
  TriStateReadingValue _pressure = const TriStateReadingValue.missing();
  final _notesCtrl = TextEditingController();
  String? _error;
  bool _busy = false;

  @override
  void dispose() {
    _notesCtrl.dispose();
    super.dispose();
  }

  Future<void> _pickDate() async {
    final now = DateTime.now();
    final initial = DateTime.tryParse(_effectiveFrom) ?? now;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: now.subtract(const Duration(days: 365 * 5)),
      lastDate: now.add(const Duration(days: 365 * 2)),
    );
    if (picked != null && mounted) {
      setState(() {
        _effectiveFrom =
            '${picked.year.toString().padLeft(4, '0')}-'
            '${picked.month.toString().padLeft(2, '0')}-'
            '${picked.day.toString().padLeft(2, '0')}';
      });
    }
  }

  Future<void> _submit() async {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final lines = ref.read(fieldWorkProvider).lines;
    final lineId = _lineId ?? (lines.firstOrNull?['id'] as String?);
    if (lineId == null) {
      setState(() => _error = l10n.lineAttrNoLines);
      return;
    }
    if (_wetted.value != null &&
        (_wetted.value! < 0.001 || _wetted.value! > 1)) {
      setState(() => _error = l10n.lineAttrWettedInvalid);
      return;
    }
    setState(() {
      _error = null;
      _busy = true;
    });
    final payload = buildLineAttributePayload(
      irrigationLineId: lineId,
      effectiveFrom: _effectiveFrom,
      method: _method,
      wettedFraction: _wetted,
      waterEcDsM: _waterEc,
      nominalPressureKpa: _pressure,
      notes: _notesCtrl.text,
    );
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.submitLineAttribute(lineId, payload);
    messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
    await navigator.maybePop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final lines = ref.watch(fieldWorkProvider.select((s) => s.lines));
    final canSubmit =
        farm != null && farm.isManagerOrAbove && farm.hasScope('water');

    return Scaffold(
      appBar: AppBar(title: Text(l10n.lineAttrTitle)),
      body: !canSubmit
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(AppSpace.screen),
                child: Text(l10n.managerToolsRoleRequired),
              ),
            )
          : ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                Text(
                  l10n.versionedEffectiveNote,
                  style: TextStyle(color: context.colors.muted, fontSize: 13),
                ),
                const SizedBox(height: AppSpace.gap),
                if (lines.isEmpty)
                  Text(l10n.lineAttrNoLines)
                else
                  DropdownButtonFormField<String>(
                    initialValue: lines.any((l) => l['id'] == _lineId)
                        ? _lineId
                        : (lines.firstOrNull?['id'] as String?),
                    decoration: InputDecoration(
                      labelText: l10n.lineAttrLineLabel,
                    ),
                    items: [
                      for (final l in lines)
                        if (l['id'] is String)
                          DropdownMenuItem(
                            value: l['id']! as String,
                            child: Text('${l['name'] ?? l['code'] ?? l['id']}'),
                          ),
                    ],
                    onChanged: (v) => setState(() => _lineId = v),
                  ),
                const SizedBox(height: AppSpace.gap),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  title: Text(l10n.lineAttrEffectiveDateLabel),
                  subtitle: Text(_effectiveFrom),
                  trailing: const Icon(Icons.calendar_today_outlined),
                  onTap: _pickDate,
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: _method,
                  decoration: InputDecoration(
                    labelText: l10n.lineAttrMethodLabel,
                  ),
                  items: [
                    DropdownMenuItem(
                      value: 'drip',
                      child: Text(l10n.lineAttrMethodDrip),
                    ),
                    DropdownMenuItem(
                      value: 'micro_sprinkler',
                      child: Text(l10n.lineAttrMethodMicroSprinkler),
                    ),
                    DropdownMenuItem(
                      value: 'sprinkler',
                      child: Text(l10n.lineAttrMethodSprinkler),
                    ),
                    DropdownMenuItem(
                      value: 'furrow',
                      child: Text(l10n.lineAttrMethodFurrow),
                    ),
                    DropdownMenuItem(
                      value: 'flood',
                      child: Text(l10n.lineAttrMethodFlood),
                    ),
                  ],
                  onChanged: (v) {
                    if (v != null) setState(() => _method = v);
                  },
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.lineAttrWettedFractionLabel,
                  unit: 'f_w',
                  value: _wetted,
                  onChanged: (v) => setState(() => _wetted = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.lineAttrWaterEcLabel,
                  unit: 'dS/m',
                  value: _waterEc,
                  onChanged: (v) => setState(() => _waterEc = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.lineAttrPressureLabel,
                  unit: 'kPa',
                  value: _pressure,
                  onChanged: (v) => setState(() => _pressure = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _notesCtrl,
                  maxLines: 2,
                  decoration: InputDecoration(
                    labelText: l10n.lineAttrNotesLabel,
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
                  label: l10n.lineAttrSubmit,
                  icon: Icons.water_outlined,
                  onPressed: _busy ? null : _submit,
                ),
              ],
            ),
    );
  }
}

/// Manager+ versioned power supply limit / pump rated load form.
class PowerLimitFormScreen extends ConsumerStatefulWidget {
  const PowerLimitFormScreen({super.key});

  @override
  ConsumerState<PowerLimitFormScreen> createState() =>
      _PowerLimitFormScreenState();
}

class _PowerLimitFormScreenState extends ConsumerState<PowerLimitFormScreen> {
  bool _isPumpLoad = false;
  String? _supplyId;
  String? _pumpId;
  String _effectiveFrom = _todayIso();
  TriStateReadingValue _kw = const TriStateReadingValue.missing();
  List<Map<String, Object?>> _supplies = const [];
  List<Map<String, Object?>> _pumps = const [];
  bool _loading = true;
  String? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _load());
  }

  Future<void> _load() async {
    final session = ref.read(sessionControllerProvider);
    final farm = session.activeFarm;
    if (farm == null || !session.isOnline) {
      if (mounted) setState(() => _loading = false);
      return;
    }
    try {
      final api = ref.read(sessionControllerProvider.notifier).apiClient;
      final supplies = await api.powerSupplies(farm.id);
      final pumps = await api.pumps(farm.id);
      if (mounted) {
        setState(() {
          _supplies = supplies;
          _pumps = pumps;
          _supplyId ??= _supplies.firstOrNull?['id'] as String?;
          _pumpId ??= _pumps.firstOrNull?['id'] as String?;
          _loading = false;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _pickDate() async {
    final now = DateTime.now();
    final initial = DateTime.tryParse(_effectiveFrom) ?? now;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: now.subtract(const Duration(days: 365 * 5)),
      lastDate: now.add(const Duration(days: 365 * 2)),
    );
    if (picked != null && mounted) {
      setState(() {
        _effectiveFrom =
            '${picked.year.toString().padLeft(4, '0')}-'
            '${picked.month.toString().padLeft(2, '0')}-'
            '${picked.day.toString().padLeft(2, '0')}';
      });
    }
  }

  Future<void> _submit() async {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final supplyId = _supplyId ?? (_supplies.firstOrNull?['id'] as String?);
    if (supplyId == null) {
      setState(() => _error = l10n.powerLimitNoSupplies);
      return;
    }
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);

    if (_isPumpLoad) {
      final pumpId = _pumpId ?? (_pumps.firstOrNull?['id'] as String?);
      if (pumpId == null) {
        setState(() => _error = l10n.powerLimitNoPumps);
        return;
      }
      final payload = buildPowerLoadPayload(
        pumpId: pumpId,
        effectiveFrom: _effectiveFrom,
        ratedPowerKw: _kw,
      );
      if (payload == null) {
        setState(() => _error = l10n.powerLimitKwRequired);
        return;
      }
      setState(() {
        _error = null;
        _busy = true;
      });
      await controller.submitPowerLoad(supplyId, payload);
    } else {
      final payload = buildPowerLimitPayload(
        effectiveFrom: _effectiveFrom,
        maxPowerKw: _kw,
      );
      if (payload == null) {
        setState(() => _error = l10n.powerLimitKwRequired);
        return;
      }
      setState(() {
        _error = null;
        _busy = true;
      });
      await controller.submitPowerLimit(supplyId, payload);
    }
    messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
    await navigator.maybePop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final canSubmit =
        farm != null && farm.isManagerOrAbove && farm.hasScope('water');

    return Scaffold(
      appBar: AppBar(title: Text(l10n.powerLimitTitle)),
      body: !canSubmit
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(AppSpace.screen),
                child: Text(l10n.managerToolsRoleRequired),
              ),
            )
          : _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                Text(
                  l10n.versionedEffectiveNote,
                  style: TextStyle(color: context.colors.muted, fontSize: 13),
                ),
                const SizedBox(height: AppSpace.gap),
                SegmentedButton<bool>(
                  segments: [
                    ButtonSegment(
                      value: false,
                      label: Text(l10n.powerLimitModeSupply),
                    ),
                    ButtonSegment(
                      value: true,
                      label: Text(l10n.powerLimitModePump),
                    ),
                  ],
                  selected: {_isPumpLoad},
                  onSelectionChanged: (sel) =>
                      setState(() => _isPumpLoad = sel.first),
                ),
                const SizedBox(height: AppSpace.gap),
                if (_supplies.isEmpty)
                  Text(
                    l10n.powerLimitOfflineHint,
                    style: TextStyle(color: context.colors.muted),
                  )
                else
                  DropdownButtonFormField<String>(
                    initialValue: _supplies.any((s) => s['id'] == _supplyId)
                        ? _supplyId
                        : (_supplies.firstOrNull?['id'] as String?),
                    decoration: InputDecoration(
                      labelText: l10n.powerLimitSupplyLabel,
                    ),
                    items: [
                      for (final s in _supplies)
                        if (s['id'] is String)
                          DropdownMenuItem(
                            value: s['id']! as String,
                            child: Text('${s['name'] ?? s['code'] ?? s['id']}'),
                          ),
                    ],
                    onChanged: (v) => setState(() => _supplyId = v),
                  ),
                if (_isPumpLoad && _pumps.isNotEmpty) ...[
                  const SizedBox(height: AppSpace.gap),
                  DropdownButtonFormField<String>(
                    initialValue: _pumps.any((p) => p['id'] == _pumpId)
                        ? _pumpId
                        : (_pumps.firstOrNull?['id'] as String?),
                    decoration: InputDecoration(
                      labelText: l10n.powerLimitPumpLabel,
                    ),
                    items: [
                      for (final p in _pumps)
                        if (p['id'] is String)
                          DropdownMenuItem(
                            value: p['id']! as String,
                            child: Text('${p['name'] ?? p['code'] ?? p['id']}'),
                          ),
                    ],
                    onChanged: (v) => setState(() => _pumpId = v),
                  ),
                ],
                const SizedBox(height: AppSpace.gap),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  title: Text(l10n.powerLimitEffectiveDateLabel),
                  subtitle: Text(_effectiveFrom),
                  trailing: const Icon(Icons.calendar_today_outlined),
                  onTap: _pickDate,
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: _isPumpLoad
                      ? l10n.powerLimitRatedKwLabel
                      : l10n.powerLimitMaxKwLabel,
                  unit: 'kW',
                  value: _kw,
                  onChanged: (v) => setState(() => _kw = v),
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
                  label: l10n.powerLimitSubmit,
                  icon: Icons.bolt_outlined,
                  onPressed: _busy ? null : _submit,
                ),
              ],
            ),
    );
  }
}
