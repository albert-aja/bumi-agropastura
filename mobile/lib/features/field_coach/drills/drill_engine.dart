/// Pure, offline-first scoring and progress merge engine for 60-second
/// Field Drills. Zero UI, DB, or network dependencies.
library;

/// Result of a single completed drill attempt.
class DrillResult {
  const DrillResult({
    required this.drillId,
    required this.score,
    required this.totalQuestions,
    required this.badgeEarned,
  });

  final String drillId;
  final int score;
  final int totalQuestions;
  final bool badgeEarned;
}

/// Persisted per-user progress for a single drill.
class DrillProgress {
  const DrillProgress({
    required this.drillId,
    required this.bestScore,
    required this.totalQuestions,
    required this.passed,
    this.completedAt,
  });

  final String drillId;
  final int bestScore;
  final int totalQuestions;
  final bool passed;
  final DateTime? completedAt;

  Map<String, Object?> toJson() => {
    'drillId': drillId,
    'bestScore': bestScore,
    'totalQuestions': totalQuestions,
    'passed': passed,
    'completedAt': completedAt?.toUtc().toIso8601String(),
  };

  factory DrillProgress.fromJson(Map<String, Object?> json) => DrillProgress(
    drillId: json['drillId'] as String? ?? '',
    bestScore: (json['bestScore'] as num?)?.toInt() ?? 0,
    totalQuestions: (json['totalQuestions'] as num?)?.toInt() ?? 3,
    passed: json['passed'] as bool? ?? false,
    completedAt: json['completedAt'] is String
        ? DateTime.tryParse(json['completedAt']! as String)
        : null,
  );
}

/// Evaluates [selectedAnswers] against [correctIndices].
/// A drill is passed (`badgeEarned = true`) only when all questions are
/// answered correctly (`score == totalQuestions`).
DrillResult evaluateDrill({
  required String drillId,
  required List<int> correctIndices,
  required List<int?> selectedAnswers,
}) {
  final total = correctIndices.length;
  var score = 0;
  for (var i = 0; i < total && i < selectedAnswers.length; i++) {
    if (selectedAnswers[i] == correctIndices[i]) {
      score++;
    }
  }
  return DrillResult(
    drillId: drillId,
    score: score,
    totalQuestions: total,
    badgeEarned: total > 0 && score == total,
  );
}

/// Merges a new [result] into [previous] without ever lowering `bestScore`
/// or revoking an already-earned badge.
DrillProgress mergeDrillProgress({
  DrillProgress? previous,
  required DrillResult result,
  DateTime? now,
}) {
  final prevBest = previous?.bestScore ?? 0;
  final prevPassed = previous?.passed ?? false;
  return DrillProgress(
    drillId: result.drillId,
    bestScore: result.score > prevBest ? result.score : prevBest,
    totalQuestions: result.totalQuestions,
    passed: prevPassed || result.badgeEarned,
    completedAt: (now ?? DateTime.now()).toUtc(),
  );
}

/// Counts how many drills in [catalogIds] have `passed == true`.
int countEarnedBadges(
  Map<String, DrillProgress> progressByDrill,
  Iterable<String> catalogIds,
) {
  var count = 0;
  for (final id in catalogIds) {
    if (progressByDrill[id]?.passed == true) {
      count++;
    }
  }
  return count;
}
