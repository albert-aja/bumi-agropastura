import 'package:flutter/material.dart';

import '../../l10n/app_localizations.dart';

/// Explicit tri-state reading value preserving scientific data quality.
/// Blank / missing MUST stay `value == null` & `quality == 'missing'` — NEVER 0.
class TriStateReadingValue {
  const TriStateReadingValue.missing()
      : value = null,
        quality = 'missing';

  const TriStateReadingValue.recorded(
    double this.value, {
    this.quality = 'measured',
  });

  final double? value;
  final String quality; // missing | measured | estimated

  bool get isMissing => value == null && quality == 'missing';

  @override
  bool operator ==(Object other) =>
      other is TriStateReadingValue &&
      other.value == value &&
      other.quality == quality;

  @override
  int get hashCode => Object.hash(value, quality);
}

/// Outdoor-friendly numeric input that explicitly distinguishes
/// "not recorded (missing)" from an observed `0`.
class TriStateNumberField extends StatefulWidget {
  const TriStateNumberField({
    super.key,
    required this.label,
    required this.unit,
    required this.value,
    required this.onChanged,
  });

  final String label;
  final String unit;
  final TriStateReadingValue value;
  final ValueChanged<TriStateReadingValue> onChanged;

  @override
  State<TriStateNumberField> createState() => _TriStateNumberFieldState();
}

class _TriStateNumberFieldState extends State<TriStateNumberField> {
  late final TextEditingController _controller;
  late String _quality;

  @override
  void initState() {
    super.initState();
    _quality = widget.value.isMissing ? 'measured' : widget.value.quality;
    _controller = TextEditingController(
      text: widget.value.value?.toString() ?? '',
    );
  }

  @override
  void didUpdateWidget(covariant TriStateNumberField oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.value.isMissing && _controller.text.isNotEmpty) {
      _controller.clear();
    } else if (!widget.value.isMissing &&
        double.tryParse(_controller.text) != widget.value.value) {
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
    final trimmed = raw.trim();
    if (trimmed.isEmpty) {
      widget.onChanged(const TriStateReadingValue.missing());
      return;
    }
    final parsed = double.tryParse(trimmed);
    if (parsed != null) {
      widget.onChanged(TriStateReadingValue.recorded(parsed, quality: _quality));
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final missing = widget.value.isMissing;

    return Card(
      margin: const EdgeInsets.symmetric(vertical: 6),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    '${widget.label} (${widget.unit})',
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                ChoiceChip(
                  label: Text(l10n.triStateMissing),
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
            const SizedBox(height: 8),
            TextField(
              controller: _controller,
              keyboardType: const TextInputType.numberWithOptions(
                decimal: true,
                signed: true,
              ),
              decoration: InputDecoration(
                hintText: l10n.triStateValueHint,
                helperText: missing ? l10n.triStateMissingHelper : null,
                border: const OutlineInputBorder(),
                suffixText: widget.unit,
              ),
              onChanged: _emitFromText,
            ),
            if (!missing) ...[
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                children: [
                  ChoiceChip(
                    label: Text(l10n.triStateMeasured),
                    selected: _quality == 'measured',
                    onSelected: (_) {
                      setState(() => _quality = 'measured');
                      _emitFromText(_controller.text);
                    },
                  ),
                  ChoiceChip(
                    label: Text(l10n.triStateEstimated),
                    selected: _quality == 'estimated',
                    onSelected: (_) {
                      setState(() => _quality = 'estimated');
                      _emitFromText(_controller.text);
                    },
                  ),
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }
}
