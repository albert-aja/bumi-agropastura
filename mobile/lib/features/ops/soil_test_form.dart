import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

/// Builds a `SoilTestRequest` payload preserving `null` for blank measurements.
/// Returns `null` if all of EC_e, available N, P, K are blank/missing.
Map<String, Object?>? buildSoilTestPayload({
  required String zoneId,
  required String sampleDate,
  required TriStateReadingValue ecE,
  required TriStateReadingValue availableN,
  required TriStateReadingValue availableP,
  required TriStateReadingValue availableK,
  required TriStateReadingValue organicN,
  required String inputUnit,
  required String pkBasis,
  required TriStateReadingValue sampleDepthCm,
  required TriStateReadingValue bulkDensityGCm3,
  required String source,
  required String quality,
  String? notes,
}) {
  if (ecE.value == null &&
      availableN.value == null &&
      availableP.value == null &&
      availableK.value == null) {
    return null;
  }
  final cleanNotes = notes?.trim();
  return {
    'zoneId': zoneId,
    'sampleDate': sampleDate,
    'ecEDsM': ecE.value,
    'availableN': availableN.value,
    'availableP': availableP.value,
    'availableK': availableK.value,
    'organicN': organicN.value,
    'inputUnit': inputUnit,
    'pkBasis': pkBasis,
    'sampleDepthCm': sampleDepthCm.value,
    'bulkDensityGCm3': bulkDensityGCm3.value,
    'source': source,
    'quality': quality,
    if (cleanNotes != null && cleanNotes.isNotEmpty) 'notes': cleanNotes,
  };
}

String _todayIso() {
  final n = DateTime.now();
  return '${n.year.toString().padLeft(4, '0')}-'
      '${n.month.toString().padLeft(2, '0')}-'
      '${n.day.toString().padLeft(2, '0')}';
}

/// Supervisor+ laboratory soil test form. Blank fields stay null — never 0.
class SoilTestFormScreen extends ConsumerStatefulWidget {
  const SoilTestFormScreen({super.key, this.initialZoneId});

  final String? initialZoneId;

  @override
  ConsumerState<SoilTestFormScreen> createState() => _SoilTestFormScreenState();
}

class _SoilTestFormScreenState extends ConsumerState<SoilTestFormScreen> {
  late String? _zoneId = widget.initialZoneId;
  String _sampleDate = _todayIso();
  String _inputUnit = 'kg_ha';
  String _pkBasis = 'elemental';
  final String _source = 'manual';
  final String _quality = 'measured';
  TriStateReadingValue _ecE = const TriStateReadingValue.missing();
  TriStateReadingValue _n = const TriStateReadingValue.missing();
  TriStateReadingValue _p = const TriStateReadingValue.missing();
  TriStateReadingValue _k = const TriStateReadingValue.missing();
  TriStateReadingValue _orgN = const TriStateReadingValue.missing();
  TriStateReadingValue _depth = const TriStateReadingValue.missing();
  TriStateReadingValue _bulkDensity = const TriStateReadingValue.missing();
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
    final initial = DateTime.tryParse(_sampleDate) ?? now;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: now.subtract(const Duration(days: 365 * 5)),
      lastDate: now.add(const Duration(days: 1)),
    );
    if (picked != null && mounted) {
      setState(() {
        _sampleDate =
            '${picked.year.toString().padLeft(4, '0')}-'
            '${picked.month.toString().padLeft(2, '0')}-'
            '${picked.day.toString().padLeft(2, '0')}';
      });
    }
  }

  Future<void> _submit() async {
    if (_busy) return;
    final l10n = AppLocalizations.of(context)!;
    final zones = ref.read(fieldWorkProvider).zones;
    final zoneId = _zoneId ?? (zones.firstOrNull?['id'] as String?);
    if (zoneId == null) {
      setState(() => _error = l10n.soilTestBlankError);
      return;
    }
    if (_inputUnit == 'mg_kg' &&
        (_depth.value == null || _bulkDensity.value == null)) {
      setState(() => _error = l10n.soilTestMgKgMetaRequired);
      return;
    }
    final payload = buildSoilTestPayload(
      zoneId: zoneId,
      sampleDate: _sampleDate,
      ecE: _ecE,
      availableN: _n,
      availableP: _p,
      availableK: _k,
      organicN: _orgN,
      inputUnit: _inputUnit,
      pkBasis: _pkBasis,
      sampleDepthCm: _depth,
      bulkDensityGCm3: _bulkDensity,
      source: _source,
      quality: _quality,
      notes: _notesCtrl.text,
    );
    if (payload == null) {
      setState(() => _error = l10n.soilTestBlankError);
      return;
    }
    setState(() {
      _error = null;
      _busy = true;
    });
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.submitSoilTest(zoneId, payload);
    messenger.showSnackBar(SnackBar(content: Text(l10n.soilTestSaved)));
    await navigator.maybePop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final zones = ref.watch(fieldWorkProvider.select((s) => s.zones));
    final canSubmit =
        farm != null &&
        farm.isSupervisorOrAbove &&
        farm.hasScope('crop') &&
        farm.isModuleEnabled('crop_plantation');
    final unitLabel = _inputUnit == 'mg_kg'
        ? l10n.soilTestUnitMgKg
        : l10n.soilTestUnitKgHa;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.soilTestTitle)),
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
                DropdownButtonFormField<String>(
                  initialValue: zones.any((z) => z['id'] == _zoneId)
                      ? _zoneId
                      : (zones.firstOrNull?['id'] as String?),
                  decoration: InputDecoration(labelText: l10n.soilTestZoneLabel),
                  items: [
                    for (final z in zones)
                      if (z['id'] is String)
                        DropdownMenuItem(
                          value: z['id']! as String,
                          child: Text('${z['name'] ?? z['code'] ?? z['id']}'),
                        ),
                  ],
                  onChanged: (v) => setState(() => _zoneId = v),
                ),
                const SizedBox(height: AppSpace.gap),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  title: Text(l10n.soilTestDateLabel),
                  subtitle: Text(_sampleDate),
                  trailing: const Icon(Icons.calendar_today_outlined),
                  onTap: _pickDate,
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestEcLabel,
                  unit: 'dS/m',
                  value: _ecE,
                  onChanged: (v) => setState(() => _ecE = v),
                ),
                const SizedBox(height: AppSpace.gap),
                Row(
                  children: [
                    Expanded(
                      child: DropdownButtonFormField<String>(
                        initialValue: _inputUnit,
                        decoration: InputDecoration(
                          labelText: l10n.soilTestUnitLabel,
                        ),
                        items: [
                          DropdownMenuItem(
                            value: 'kg_ha',
                            child: Text(l10n.soilTestUnitKgHa),
                          ),
                          DropdownMenuItem(
                            value: 'mg_kg',
                            child: Text(l10n.soilTestUnitMgKg),
                          ),
                        ],
                        onChanged: (v) {
                          if (v != null) setState(() => _inputUnit = v);
                        },
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: DropdownButtonFormField<String>(
                        initialValue: _pkBasis,
                        decoration: InputDecoration(
                          labelText: l10n.soilTestBasisLabel,
                        ),
                        items: [
                          DropdownMenuItem(
                            value: 'elemental',
                            child: Text(l10n.soilTestBasisElemental),
                          ),
                          DropdownMenuItem(
                            value: 'oxide',
                            child: Text(l10n.soilTestBasisOxide),
                          ),
                        ],
                        onChanged: (v) {
                          if (v != null) setState(() => _pkBasis = v);
                        },
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestNLabel,
                  unit: unitLabel,
                  value: _n,
                  onChanged: (v) => setState(() => _n = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestPLabel,
                  unit: unitLabel,
                  value: _p,
                  onChanged: (v) => setState(() => _p = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestKLabel,
                  unit: unitLabel,
                  value: _k,
                  onChanged: (v) => setState(() => _k = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestOrganicNLabel,
                  unit: unitLabel,
                  value: _orgN,
                  onChanged: (v) => setState(() => _orgN = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestDepthLabel,
                  unit: 'cm',
                  value: _depth,
                  onChanged: (v) => setState(() => _depth = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TriStateNumberField(
                  label: l10n.soilTestBulkDensityLabel,
                  unit: 'g/cm³',
                  value: _bulkDensity,
                  onChanged: (v) => setState(() => _bulkDensity = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _notesCtrl,
                  maxLines: 2,
                  decoration: InputDecoration(
                    labelText: l10n.soilTestNotesLabel,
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
                  label: l10n.soilTestSubmit,
                  icon: Icons.science_outlined,
                  onPressed: _busy ? null : _submit,
                ),
              ],
            ),
    );
  }
}
