import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

import '../../core/theme/app_theme.dart';
import '../../core/utils/number_parser.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../work/field_work_controller.dart';
import 'harvest_forms.dart';

class MillTicketScreen extends ConsumerStatefulWidget {
  const MillTicketScreen({super.key});

  @override
  ConsumerState<MillTicketScreen> createState() => _MillTicketScreenState();
}

class _MillTicketScreenState extends ConsumerState<MillTicketScreen> {
  String? _loadId;
  String? _millId;
  final _ticketNo = TextEditingController();
  final _gross = TextEditingController();
  final _tare = TextEditingController();
  final _deduction = TextEditingController();
  final Map<String, TextEditingController> _gradeKg = {
    for (final r in gradingReasons) r: TextEditingController(),
  };
  final Map<String, TextEditingController> _gradePct = {
    for (final r in gradingReasons) r: TextEditingController(),
  };
  CapturedPhoto? _photo;
  bool _busy = false;
  static const _uuid = Uuid();

  @override
  void dispose() {
    _ticketNo.dispose();
    _gross.dispose();
    _tare.dispose();
    _deduction.dispose();
    for (final c in _gradeKg.values) {
      c.dispose();
    }
    for (final c in _gradePct.values) {
      c.dispose();
    }
    super.dispose();
  }

  String _reasonLabel(AppLocalizations l10n, String reason) => switch (reason) {
    'unripe' => l10n.harvestGradeUnripe,
    'rotten' => l10n.harvestGradeRotten,
    'long_stalk' => l10n.harvestGradeLongStalk,
    'dirt' => l10n.harvestGradeDirt,
    'water' => l10n.harvestGradeWater,
    _ => l10n.harvestGradeOther,
  };

  bool get _swappedWeights {
    final g = parseDecimalInput(_gross.text).value;
    final t = parseDecimalInput(_tare.text).value;
    return g != null && t != null && g <= t;
  }

  Map<String, Object?>? _build() => buildMillTicket(
    id: _uuid.v4(),
    loadId: _loadId,
    millId: _millId,
    ticketNo: _ticketNo.text,
    gross: _gross.text,
    tare: _tare.text,
    deduction: _deduction.text,
    weighedAt: DateTime.now(),
    grading: {
      for (final r in gradingReasons)
        r: (kg: _gradeKg[r]!.text, percent: _gradePct[r]!.text),
    },
  );

  Future<void> _capturePhoto() async {
    final capture = ref.read(photoCaptureProvider);
    final shot = await capture();
    if (shot != null && mounted) {
      setState(() => _photo = shot);
    }
  }

  Future<void> _save() async {
    final body = _build();
    if (_busy || body == null) return;
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    final controller = ref.read(fieldWorkProvider.notifier);
    try {
      await controller.submitMillTicket(body, _photo);
      messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
      navigator.pop();
      controller.sync();
    } catch (e) {
      if (mounted) {
        setState(() => _busy = false);
        messenger.showSnackBar(
          SnackBar(content: Text(l10n.localSaveFailed)),
        );
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final loads = openLoads(work.openLoads, work.records);
    final mills = work.mills;
    final canSave = !_busy && _build() != null;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.harvestMillTicket)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          if (mills.isEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: AppSpace.gap),
              child: ErrorBanner(
                message: l10n.harvestNoMills,
                tone: Tone.warning,
              ),
            ),
          if (_swappedWeights)
            Padding(
              padding: const EdgeInsets.only(bottom: AppSpace.gap),
              child: ErrorBanner(
                message: l10n.harvestGrossMustExceedTare,
                tone: Tone.critical,
              ),
            ),
          BumiCard(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: loads.any((l) => l.id == _loadId) ? _loadId : null,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l10n.harvestTruckLoad),
                  items: [
                    for (final l in loads)
                      DropdownMenuItem(
                        value: l.id,
                        child: Text('${l.plate} · ${l.driverName}'),
                      ),
                  ],
                  onChanged: (v) => setState(() => _loadId = v),
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  initialValue: mills.any((m) => m['id'] == _millId) ? _millId : null,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l10n.harvestMill),
                  items: [
                    for (final m in mills)
                      DropdownMenuItem(
                        value: m['id']! as String,
                        child: Text(m['name']! as String),
                      ),
                  ],
                  onChanged: (v) => setState(() => _millId = v),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _ticketNo,
                  decoration: InputDecoration(labelText: l10n.harvestTicketNo),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _gross,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(labelText: l10n.harvestGrossKg),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _tare,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(labelText: l10n.harvestTareKg),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _deduction,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(labelText: l10n.harvestCutKg),
                  onChanged: (_) => setState(() {}),
                ),
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          BumiCard(
            padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
            child: ExpansionTile(
              title: Text(l10n.harvestCutDetails),
              childrenPadding: const EdgeInsets.fromLTRB(8, 0, 8, 12),
              children: [
                for (final r in gradingReasons) ...[
                  Row(
                    children: [
                      Expanded(
                        flex: 2,
                        child: TextField(
                          controller: _gradeKg[r],
                          keyboardType: const TextInputType.numberWithOptions(decimal: true),
                          decoration: InputDecoration(
                            labelText: '${_reasonLabel(l10n, r)} (kg)',
                          ),
                          onChanged: (_) => setState(() {}),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: TextField(
                          controller: _gradePct[r],
                          keyboardType: const TextInputType.numberWithOptions(decimal: true),
                          decoration: const InputDecoration(labelText: '%'),
                          onChanged: (_) => setState(() {}),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 8),
                ],
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          OutlinedButton.icon(
            onPressed: _capturePhoto,
            icon: Icon(_photo == null ? Icons.camera_alt_outlined : Icons.check_circle_outline),
            label: Text(_photo == null ? l10n.harvestAddPhoto : l10n.harvestPhotoReady),
          ),
        ],
      ),
      bottomNavigationBar: BottomActionBar(
        child: PrimaryButton(
          label: l10n.opsSave,
          onPressed: canSave ? _save : null,
        ),
      ),
    );
  }
}
