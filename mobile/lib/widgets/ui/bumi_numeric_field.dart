import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/utils/number_parser.dart';
import '../../core/widgets/tri_state_number_field.dart'
    show TriStateReadingValue;
import '../../l10n/app_localizations.dart';
import 'bumi_card.dart';
import 'bumi_status_badge.dart';

/// Outdoor-friendly numeric input enforcing Zero-vs-Missing scientific integrity.
/// Blank stays `value == null` & `quality == 'missing'` — NEVER coerced to `0`.
class BumiNumericField extends StatefulWidget {
  const BumiNumericField({
    super.key,
    required this.label,
    required this.unit,
    required this.value,
    required this.onChanged,
    this.showSourceBadge = true,
  });

  final String label;
  final String unit;
  final TriStateReadingValue value;
  final ValueChanged<TriStateReadingValue> onChanged;
  final bool showSourceBadge;

  @override
  State<BumiNumericField> createState() => _BumiNumericFieldState();
}

class _BumiNumericFieldState extends State<BumiNumericField> {
  late final TextEditingController _controller;
  late String _quality;
  bool _invalid = false;

  @override
  void initState() {
    super.initState();
    _quality = widget.value.isMissing ? 'measured' : widget.value.quality;
    _controller = TextEditingController(
      text: widget.value.value?.toString() ?? '',
    );
  }

  @override
  void didUpdateWidget(covariant BumiNumericField oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.value.isMissing && _controller.text.isNotEmpty) {
      _controller.clear();
    } else if (!widget.value.isMissing &&
        double.tryParse(_controller.text.replaceAll(',', '.')) !=
            widget.value.value) {
      _controller.text = widget.value.value.toString();
      _quality = widget.value.quality;
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _emitFromText(String raw) {
    final parsed = parseDecimalInput(raw);
    if (parsed.isEmpty) {
      if (_invalid) setState(() => _invalid = false);
      widget.onChanged(const TriStateReadingValue.missing());
      return;
    }
    if (parsed.isInvalid) {
      if (!_invalid) setState(() => _invalid = true);
      widget.onChanged(const TriStateReadingValue.missing());
      return;
    }
    if (_invalid) setState(() => _invalid = false);
    widget.onChanged(
      TriStateReadingValue.recorded(parsed.value!, quality: _quality),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final missing = widget.value.isMissing;
    final isObservedZero = !missing && widget.value.value == 0;
    final title = widget.unit.isEmpty
        ? widget.label
        : '${widget.label} (${widget.unit})';

    return BumiCard(
      padding: const EdgeInsets.all(14),
      accentColor: missing ? context.colors.warning : context.colors.ok,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: Text(
                  title,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
              const SizedBox(width: 8),
              // not flexible: the label takes the rest, so the pill ends at the right edge
              ConstrainedBox(
                constraints: BoxConstraints(
                  maxWidth: MediaQuery.sizeOf(context).width * .45,
                ),
                child: BumiStatusBadge(
                  label: missing
                      ? l10n.numericStatusMissing
                      : l10n.numericStatusRecorded,
                  tone: missing ? Tone.warning : Tone.ok,
                  showDot: true,
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          TextField(
            controller: _controller,
            keyboardType: const TextInputType.numberWithOptions(
              decimal: true,
              signed: true,
            ),
            style: const TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w600,
              fontFeatures: [FontFeature.tabularFigures()],
            ),
            decoration: InputDecoration(
              hintText: l10n.triStateValueHint,
              helperText: missing
                  ? l10n.triStateMissingHelper
                  : isObservedZero
                  ? l10n.numericObservedZeroHint
                  : null,
              suffixText: widget.unit.isEmpty ? null : widget.unit,
            ),
            onChanged: _emitFromText,
          ),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 6,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              if (!missing) ...[
                for (final (quality, label) in [
                  ('measured', l10n.triStateMeasured),
                  ('estimated', l10n.triStateEstimated),
                ])
                  ChoiceChip(
                    materialTapTargetSize: MaterialTapTargetSize.padded,
                    label: Text(label),
                    selected: _quality == quality,
                    onSelected: (_) {
                      setState(() => _quality = quality);
                      _emitFromText(_controller.text);
                    },
                  ),
                if (widget.showSourceBadge)
                  BumiStatusBadge(
                    label: l10n.numericSourceManual,
                    tone: Tone.neutral,
                    icon: Icons.edit_outlined,
                  ),
              ],
              ChoiceChip(
                materialTapTargetSize: MaterialTapTargetSize.padded,
                label: Text(
                  l10n.triStateMissing,
                  overflow: TextOverflow.ellipsis,
                ),
                selected: missing,
                onSelected: (selected) {
                  if (selected) {
                    _controller.clear();
                    widget.onChanged(const TriStateReadingValue.missing());
                  }
                },
              ),
            ],
          ),
        ],
      ),
    );
  }
}
