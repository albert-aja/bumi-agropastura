import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/network/api_client.dart';
import '../../core/sync/saved_list_view.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';

/// Service due first, then silent, then fine.
int deviceRank(Map<String, Object?> d) => d['batteryServiceDue'] == true
    ? 0
    : d['stale'] == true || d['lastSeenAt'] == null
    ? 1
    : 2;

/// A saved "reporting" older than this would be a guess.
const _trust = Duration(minutes: 3);

/// Which devices need a visit. View only: devices are managed on the web.
class DeviceHealthScreen extends ConsumerStatefulWidget {
  const DeviceHealthScreen({super.key});

  @override
  ConsumerState<DeviceHealthScreen> createState() => _DeviceHealthScreenState();
}

class _DeviceHealthScreenState extends ConsumerState<DeviceHealthScreen> with SavedListView {
  @override
  String? listOwner(SessionState session) {
    final farm = session.activeFarm;
    return farm != null && farm.isModuleEnabled('water_iot') && farm.hasScope('sensors') ? farm.id : null;
  }

  @override
  String get listKind => 'device_health';

  @override
  Future<List<Map<String, Object?>>> fetchList(ApiClient api, String owner) => api.deviceHealth(owner);

  @override
  String loadFailed(AppLocalizations l10n) => l10n.sensorsLoadFailed;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    watchOwner();
    final allowed = ref.watch(sessionControllerProvider.select(listOwner)) != null;
    final children = <Widget>[];
    if (allowed && listStatus(l10n, children, empty: l10n.deviceHealthEmpty)) {
      final devices = [...list!.items]
        ..sort((a, b) {
          final byRank = deviceRank(a).compareTo(deviceRank(b));
          return byRank != 0 ? byRank : '${a['serial']}'.compareTo('${b['serial']}');
        });
      final recent = DateTime.now().difference(list!.loadedAt!) <= _trust;
      children.addAll([for (final d in devices) _card(l10n, d, recent)]);
    }
    return Scaffold(
      appBar: AppBar(title: Text(l10n.deviceHealthTitle)),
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

  Widget _card(AppLocalizations l10n, Map<String, Object?> d, bool recent) {
    final seen = DateTime.tryParse('${d['lastSeenAt']}');
    final volts = d['lastBatteryV'] as num?;
    final days = d['batteryRunwayDays'] as num?;
    final place = (d['attachment'] as Map?)?['targetName'] as String?;
    final battery = [
      if (volts != null) '${NumberFormat('0.##', l10n.localeName).format(volts)} V',
      if (days != null) l10n.deviceBatteryDays(days.floor()),
    ].join(' · ');
    final muted = TextStyle(color: context.colors.secondary, fontSize: 12);
    final badges = [
      if (d['batteryServiceDue'] == true) (l10n.deviceServiceDue, Tone.critical),
      if (seen == null)
        (l10n.deviceNeverSeen, Tone.warning)
      else if (d['stale'] == true)
        (l10n.deviceSilent, Tone.warning)
      else if (d['batteryServiceDue'] != true && recent)
        (l10n.deviceReporting, Tone.ok),
      if (d['simulated'] == true) (l10n.deviceSimulated, Tone.info),
    ];

    return BumiCard(
      margin: const EdgeInsets.only(bottom: AppSpace.gap),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('${d['serial']}', style: Theme.of(context).textTheme.titleMedium),
          if (place != null) Text(place, style: muted),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 6,
            children: [for (final (label, tone) in badges) BumiStatusBadge(label: label, tone: tone)],
          ),
          const SizedBox(height: 8),
          Text(battery.isEmpty ? '—' : battery, style: muted),
          if (seen != null)
            Text(
              l10n.dataAsOf(DateFormat('d MMM HH:mm', l10n.localeName).format(seen.toLocal())),
              style: muted,
            ),
        ],
      ),
    );
  }
}
