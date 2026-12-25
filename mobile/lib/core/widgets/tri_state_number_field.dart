import 'package:material_ui/material_ui.dart';

import '../../widgets/ui/bumi_numeric_field.dart';

/// Explicit tri-state reading value preserving scientific data quality.
/// Blank / missing MUST stay `value == null` & `quality == 'missing'` — NEVER 0.
class TriStateReadingValue {
  const TriStateReadingValue.missing() : value = null, quality = 'missing';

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
class TriStateNumberField extends StatelessWidget {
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
  Widget build(BuildContext context) => BumiNumericField(
    label: label,
    unit: unit,
    value: value,
    onChanged: onChanged,
  );
}
