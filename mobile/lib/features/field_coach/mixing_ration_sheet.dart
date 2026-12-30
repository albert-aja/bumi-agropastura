import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import 'field_coach_math.dart';

/// 1-tap button to open the offline Mixing or Ration Split Helper.
class FieldHelperButton extends StatelessWidget {
  const FieldHelperButton({
    super.key,
    required this.onPressed,
    this.label,
  });

  final VoidCallback onPressed;
  final String? label;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return OutlinedButton.icon(
      style: OutlinedButton.styleFrom(
        minimumSize: const Size(48, 48),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        side: BorderSide(color: context.colors.borderStrong),
        foregroundColor: context.colors.brand,
        backgroundColor: context.colors.card,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(AppRadius.button),
        ),
      ),
      onPressed: onPressed,
      icon: const Icon(Icons.calculate_outlined, size: 18),
      label: Text(
        label ?? l10n.fcHelperButton,
        style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600),
      ),
    );
  }
}

Future<void> showSprayerDilutionSheet(BuildContext context) =>
    showBumiSheet<void>(
      context,
      builder: (_) => const SprayerDilutionSheet(),
    );

Future<void> showRationSplitSheet(
  BuildContext context, {
  int? initialHeadCount,
  ValueChanged<double>? onCopyTotal,
}) => showBumiSheet<void>(
  context,
  builder: (_) => RationSplitSheet(
    initialHeadCount: initialHeadCount,
    onCopyTotal: onCopyTotal,
  ),
);

double? _parseDouble(String raw) {
  final t = raw.trim().replaceAll(',', '.');
  if (t.isEmpty) return null;
  return double.tryParse(t);
}

int? _parseInt(String raw) {
  final t = raw.trim();
  if (t.isEmpty) return null;
  return int.tryParse(t);
}

/// Offline Knapsack Sprayer Dilution Helper.
class SprayerDilutionSheet extends StatefulWidget {
  const SprayerDilutionSheet({super.key});

  @override
  State<SprayerDilutionSheet> createState() => _SprayerDilutionSheetState();
}

class _SprayerDilutionSheetState extends State<SprayerDilutionSheet> {
  final _tankVolCtrl = TextEditingController();
  final _doseCtrl = TextEditingController();
  final _tankCountCtrl = TextEditingController(text: '1');

  @override
  void dispose() {
    _tankVolCtrl.dispose();
    _doseCtrl.dispose();
    _tankCountCtrl.dispose();
    super.dispose();
  }

  void _pickTankPreset(int liters) {
    setState(() {
      _tankVolCtrl.text = '$liters';
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final tankVol = _parseDouble(_tankVolCtrl.text);
    final dose = _parseDouble(_doseCtrl.text);
    final count = _parseInt(_tankCountCtrl.text);
    final result = calculateSprayerDilution(
      tankVolumeL: tankVol,
      dosePerLiterMl: dose,
      tankCount: count,
    );

    return BumiBottomSheet(
      title: l10n.fcSprayCalcTitle,
      subtitle: l10n.fcSprayCalcSubtitle,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final preset in [15, 16, 20])
                ChoiceChip(
                  label: Text(
                    '$preset L',
                    style: const TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      fontFeatures: BumiTheme.tabularFigures,
                    ),
                  ),
                  selected: tankVol == preset.toDouble(),
                  onSelected: (_) => _pickTankPreset(preset),
                ),
            ],
          ),
          const SizedBox(height: AppSpace.gap),
          TextField(
            controller: _tankVolCtrl,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: l10n.fcSprayTankVol),
            style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
            onChanged: (_) => setState(() {}),
          ),
          const SizedBox(height: AppSpace.gap),
          TextField(
            controller: _doseCtrl,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: l10n.fcSprayDosePerL),
            style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
            onChanged: (_) => setState(() {}),
          ),
          const SizedBox(height: AppSpace.gap),
          TextField(
            controller: _tankCountCtrl,
            keyboardType: TextInputType.number,
            decoration: InputDecoration(labelText: l10n.fcSprayTankCount),
            style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
            onChanged: (_) => setState(() {}),
          ),
          const SizedBox(height: AppSpace.gap),
          BumiCard(
            tone: result == null ? Tone.neutral : Tone.brand,
            child: Column(
              children: [
                _ResultRow(
                  label: l10n.fcSprayMlPerTank,
                  value: result == null
                      ? '—'
                      : '${formatCoachNumber(result.mlPerTank)} ml',
                ),
                const SizedBox(height: 8),
                _ResultRow(
                  label: l10n.fcSprayTotalMix,
                  value: result == null
                      ? '—'
                      : '${formatCoachNumber(result.totalMixMl)} ml / ${formatCoachNumber(result.totalMixL)} L',
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Offline Livestock Ration Split Helper (headcount or total kg).
class RationSplitSheet extends StatefulWidget {
  const RationSplitSheet({
    super.key,
    this.initialHeadCount,
    this.onCopyTotal,
  });

  final int? initialHeadCount;
  final ValueChanged<double>? onCopyTotal;

  @override
  State<RationSplitSheet> createState() => _RationSplitSheetState();
}

class _RationSplitSheetState extends State<RationSplitSheet> {
  bool _byHead = true;
  late final TextEditingController _headCtrl;
  final _kgPerHeadCtrl = TextEditingController();
  final _totalKgCtrl = TextEditingController();
  final _foragePctCtrl = TextEditingController(text: '70');

  @override
  void initState() {
    super.initState();
    _headCtrl = TextEditingController(
      text: widget.initialHeadCount != null && widget.initialHeadCount! > 0
          ? '${widget.initialHeadCount}'
          : '',
    );
  }

  @override
  void dispose() {
    _headCtrl.dispose();
    _kgPerHeadCtrl.dispose();
    _totalKgCtrl.dispose();
    _foragePctCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final foragePct = _parseDouble(_foragePctCtrl.text);
    final result = _byHead
        ? calculateRationByHead(
            headCount: _parseInt(_headCtrl.text),
            kgPerHead: _parseDouble(_kgPerHeadCtrl.text),
            foragePct: foragePct,
          )
        : calculateRationFromTotal(
            totalKg: _parseDouble(_totalKgCtrl.text),
            foragePct: foragePct,
          );

    return BumiBottomSheet(
      title: l10n.fcRationCalcTitle,
      subtitle: l10n.fcRationCalcSubtitle,
      footer: widget.onCopyTotal == null
          ? null
          : FilledButton.icon(
              onPressed: result == null
                  ? null
                  : () {
                      widget.onCopyTotal!(result.totalKg);
                      Navigator.of(context).pop();
                    },
              icon: const Icon(Icons.content_copy, size: 18),
              label: Text(l10n.fcCopyTotalToForm),
            ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              ChoiceChip(
                label: Text(l10n.fcRationModeHead),
                selected: _byHead,
                onSelected: (_) => setState(() => _byHead = true),
              ),
              ChoiceChip(
                label: Text(l10n.fcRationModeTotal),
                selected: !_byHead,
                onSelected: (_) => setState(() => _byHead = false),
              ),
            ],
          ),
          const SizedBox(height: AppSpace.gap),
          if (_byHead) ...[
            TextField(
              controller: _headCtrl,
              keyboardType: TextInputType.number,
              decoration: InputDecoration(labelText: l10n.fcRationHeadCount),
              style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
              onChanged: (_) => setState(() {}),
            ),
            const SizedBox(height: AppSpace.gap),
            TextField(
              controller: _kgPerHeadCtrl,
              keyboardType:
                  const TextInputType.numberWithOptions(decimal: true),
              decoration: InputDecoration(labelText: l10n.fcRationKgPerHead),
              style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
              onChanged: (_) => setState(() {}),
            ),
          ] else ...[
            TextField(
              controller: _totalKgCtrl,
              keyboardType:
                  const TextInputType.numberWithOptions(decimal: true),
              decoration: InputDecoration(labelText: l10n.fcRationTotalInput),
              style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
              onChanged: (_) => setState(() {}),
            ),
          ],
          const SizedBox(height: AppSpace.gap),
          TextField(
            controller: _foragePctCtrl,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: l10n.fcRationForagePct),
            style: const TextStyle(fontFeatures: BumiTheme.tabularFigures),
            onChanged: (_) => setState(() {}),
          ),
          const SizedBox(height: AppSpace.gap),
          BumiCard(
            tone: result == null ? Tone.neutral : Tone.brand,
            child: Column(
              children: [
                _ResultRow(
                  label: l10n.fcRationTotalOut,
                  value: result == null
                      ? '—'
                      : '${formatCoachNumber(result.totalKg)} kg',
                ),
                const SizedBox(height: 8),
                _ResultRow(
                  label: l10n.fcRationForageOut,
                  value: result == null
                      ? '—'
                      : '${formatCoachNumber(result.forageKg)} kg',
                ),
                const SizedBox(height: 8),
                _ResultRow(
                  label: l10n.fcRationConcOut,
                  value: result == null
                      ? '—'
                      : '${formatCoachNumber(result.concentrateKg)} kg',
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _ResultRow extends StatelessWidget {
  const _ResultRow({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(
          child: Text(
            label,
            style: TextStyle(fontSize: 13, color: context.colors.secondary),
          ),
        ),
        const SizedBox(width: 8),
        Flexible(
          child: Text(
            value,
            textAlign: TextAlign.end,
            style: TextStyle(
              fontSize: 15,
              fontWeight: FontWeight.w700,
              color: context.colors.text,
              fontFeatures: BumiTheme.tabularFigures,
            ),
          ),
        ),
      ],
    );
  }
}
