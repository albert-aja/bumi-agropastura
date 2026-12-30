import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/network/api_client.dart';
import '../../core/sync/saved_list_view.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import 'farm_context_provider.dart';

/// Comparing needs something to compare, and is a supervisor's job.
bool canCompareFarms(SessionState s) =>
    s.farms.length > 1 && (s.activeFarm?.isSupervisorOrAbove ?? false);

/// The same figures for every farm this person can open, side by side as cards.
class FarmCompareScreen extends ConsumerStatefulWidget {
  const FarmCompareScreen({super.key});

  @override
  ConsumerState<FarmCompareScreen> createState() => _FarmCompareScreenState();
}

class _FarmCompareScreenState extends ConsumerState<FarmCompareScreen> with SavedListView {
  /// The list spans farms, so it is saved under no single one.
  @override
  String? listOwner(SessionState session) => canCompareFarms(session) ? 'all' : null;

  @override
  String get listKind => 'farm_benchmark';

  @override
  Future<List<Map<String, Object?>>> fetchList(ApiClient api, String owner) => api.farmsBenchmark();

  @override
  String loadFailed(AppLocalizations l10n) => l10n.compareLoadFailed;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    watchOwner();
    final allowed = ref.watch(sessionControllerProvider.select(canCompareFarms));
    final children = <Widget>[];
    if (allowed && listStatus(l10n, children, empty: l10n.farmNoAccess)) {
      // the saved copy spans farms, so one this person has since lost is left out here
      final mine = {for (final f in ref.read(sessionControllerProvider).farms) f.id};
      final farms = list!.items.where((f) => mine.contains(f['farmId'])).toList()
        ..sort((a, b) => '${a['farmName']}'.toLowerCase().compareTo('${b['farmName']}'.toLowerCase()));
      children.addAll([for (final f in farms) _card(l10n, f)]);
    }
    return Scaffold(
      appBar: AppBar(title: Text(l10n.compareFarmsTitle)),
      body: RefreshIndicator(
        onRefresh: loadList,
        child: ListView(
          padding: const EdgeInsets.all(AppSpace.screen),
          physics: const AlwaysScrollableScrollPhysics(),
          children: children,
        ),
      ),
    );
  }

  Widget _card(AppLocalizations l10n, Map<String, Object?> f) {
    final number = NumberFormat('0.##', l10n.localeName);
    String figure(String key, [String unit = '']) {
      final value = f[key] as num?;
      return value == null ? '—' : '${number.format(value)}$unit';
    }

    return BumiCard(
      margin: const EdgeInsets.only(bottom: AppSpace.gap),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('${f['farmName']}', style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 8),
          for (final (label, value) in [
            (l10n.mapDetailAlerts, figure('activeAlerts')),
            (l10n.compareAlertsPer100Ha, figure('alertsPer100Ha')),
            (l10n.compareWaterStress, figure('waterStressPct', '%')),
            (l10n.compareSilentSensors, figure('sensorStalenessPct', '%')),
            (l10n.compareCompleteness, figure('completenessPct', '%')),
          ])
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 3),
              child: Row(
                children: [
                  Expanded(child: Text(label, style: TextStyle(color: context.colors.secondary))),
                  const SizedBox(width: 12),
                  Text(value, style: const TextStyle(fontWeight: FontWeight.w700)),
                ],
              ),
            ),
        ],
      ),
    );
  }
}
