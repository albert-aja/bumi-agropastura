import 'dart:async';

import 'package:bumi_mobile/core/sync/saved_list.dart';

/// Saved lists from memory; a farm's answer can be held back.
class FakeLists extends SavedListSource {
  FakeLists({
    this.lists = const {},
    this.held = const {},
    this.loadedAt,
    this.offline = false,
    this.kept,
    this.failure,
  })
    : super(database: () async => throw StateError('not used'));

  /// Keyed by farm id.
  final Map<String, List<Map<String, Object?>>> lists;
  final Map<String, Completer<void>> held;
  final DateTime? loadedAt;
  final bool offline;

  /// The copy already on the phone, and what the next request fails with.
  final SavedList? kept;
  final Object? failure;
  int loads = 0;

  @override
  Future<SavedList> load(
    String farmId,
    String kind,
    Future<List<Map<String, Object?>>> Function() fetch,
  ) async {
    loads++;
    if (failure != null) throw failure!;
    await held[farmId]?.future;
    return SavedList(lists[farmId] ?? const [], loadedAt ?? DateTime.now(), offline: offline);
  }

  @override
  Future<SavedList?> saved(String farmId, String kind) async => kept;
}
