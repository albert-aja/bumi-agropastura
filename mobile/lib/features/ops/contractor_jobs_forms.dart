/// Pure validation and payload builders for contractor (borongan) progress entries.
library;

/// Returns null when any required field is missing or invalid.
/// Blank [completedQuantityText] stays absent so missing quantities are never coerced to 0.
Map<String, Object?>? buildContractorProgress({
  required String id,
  required String progressDate,
  required String progressPctText,
  String completedQuantityText = '',
  required String note,
}) {
  final cleanDate = progressDate.trim();
  final cleanNote = note.trim();
  if (cleanDate.isEmpty || cleanNote.isEmpty) return null;

  final pct = double.tryParse(progressPctText.trim());
  if (pct == null || pct < 0 || pct > 100) return null;

  final rawQty = completedQuantityText.trim();
  double? completedQty;
  if (rawQty.isNotEmpty) {
    completedQty = double.tryParse(rawQty);
    if (completedQty == null || completedQty < 0) return null;
  }

  return {
    'id': id,
    'progressDate': cleanDate,
    'progressPct': pct,
    'completedQuantity': ?completedQty,
    'note': cleanNote,
  };
}

