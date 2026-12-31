import 'dart:async';

import 'package:dio/dio.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/photo_banner.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';
import 'sensor_detail_screen.dart';
import 'sensor_text.dart';
import 'sensors_repository.dart';

/// What each place on the farm measures now. View only: places are set up on the web.
class SensorsScreen extends ConsumerStatefulWidget {
  const SensorsScreen({super.key});

  @override
  ConsumerState<SensorsScreen> createState() => _SensorsScreenState();
}

class _SensorsScreenState extends ConsumerState<SensorsScreen> with WidgetsBindingObserver {
  SensorSnapshot? _snapshot;
  Object? _error;

  /// The saved list is on screen while the first request is still out.
  bool _updating = false;

  /// Only the newest request may change the screen; a slow older one finishes unheard.
  int _request = 0;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _timer = Timer.periodic(const Duration(seconds: 60), (_) => _refresh());
    WidgetsBinding.instance.addPostFrameCallback((_) => _load());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _timer?.cancel();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _refresh();
  }

  /// Redraw first, so values that aged while nothing ran lose their colour before the request returns.
  void _refresh() {
    setState(() {});
    _load();
  }

  Future<void> _load() async {
    final farmId = ref.read(sessionControllerProvider).activeFarm?.id;
    if (farmId == null) return;
    final request = ++_request;
    bool overtaken() => !mounted || request != _request;
    final source = ref.read(sensorsSourceProvider);
    if (_snapshot == null) {
      SensorSnapshot? kept;
      try {
        kept = await source.saved(farmId);
      } catch (_) {
        // nothing readable on this phone: the request below is still worth making
      }
      if (overtaken()) return;
      if (kept != null) {
        setState(() {
          _snapshot = kept;
          _updating = true;
        });
      }
    }
    try {
      final snapshot = await source.load(farmId);
      if (overtaken()) return;
      setState(() {
        _snapshot = snapshot;
        _updating = false;
        _error = null;
      });
    } catch (e) {
      if (!overtaken()) setState(() => _error = e);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider.select((s) => s.activeFarm));
    final devices = farm != null && farm.isModuleEnabled('water_iot') && farm.hasScope('sensors');
    return Scaffold(
      appBar: AppBar(
        title: Text(l10n.sensorsTitle),
        actions: [
          if (devices)
            IconButton(
              tooltip: l10n.deviceHealthTitle,
              icon: const Icon(Icons.router_outlined),
              onPressed: () => context.push('/sensors/devices'),
            ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _load,
        child: ListView(
          padding: const EdgeInsets.all(AppSpace.screen),
          physics: const AlwaysScrollableScrollPhysics(),
          children: [
            const PhotoStrip(Photos.sensor),
            ..._content(l10n),
          ],
        ),
      ),
    );
  }

  List<Widget> _content(AppLocalizations l10n) {
    final snapshot = _snapshot;
    final retry = TextButton(onPressed: _load, child: Text(l10n.sensorRetry));
    final error = _error;
    if (error != null) {
      final expired = error is DioException && error.response?.statusCode == 401;
      return [ErrorBanner(message: expired ? l10n.sensorSignInAgain : l10n.sensorsLoadFailed), retry];
    }
    if (snapshot == null) return const [Center(child: CircularProgressIndicator())];
    final loadedAt = snapshot.loadedAt;
    if (loadedAt == null) return [ErrorBanner(message: l10n.sensorsNothingSaved), retry];

    final now = DateTime.now();
    final places = expirePlaces(snapshot.places, loadedAt, now);
    final locale = Localizations.localeOf(context).toLanguageTag();
    final savedAt = DateFormat.MMMd(locale).add_Hm().format(loadedAt.toLocal());
    return [
      if (_updating) ErrorBanner(tone: Tone.info, icon: Icons.sync, message: l10n.sensorsUpdating(savedAt)),
      if (snapshot.offline)
        ErrorBanner(
          tone: Tone.warning,
          message: l10n.sensorsOfflineSaved(savedAt),
        ),
      if (places.isEmpty) EmptyState(icon: Icons.sensors_off, message: l10n.sensorsEmpty),
      for (final group in placeGroups)
        ..._group(l10n, group, places.where((p) => p['targetType'] == group).toList(), now),
    ];
  }

  static const _rank = {'critical': 0, 'warning': 1, 'ok': 2, 'none': 3};

  List<Widget> _group(AppLocalizations l10n, String group, List<Map<String, Object?>> places, DateTime now) {
    if (places.isEmpty) return const [];
    places.sort((a, b) {
      final byLevel = _rank[a['level']]!.compareTo(_rank[b['level']]!);
      return byLevel != 0 ? byLevel : (a['name']! as String).compareTo(b['name']! as String);
    });
    return [
      Padding(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Text(placeGroupLabel(l10n, group), style: Theme.of(context).textTheme.titleMedium),
      ),
      for (final p in places) _card(l10n, p, now),
    ];
  }

  Widget _card(AppLocalizations l10n, Map<String, Object?> place, DateTime now) {
    final readings = [
      for (final r in place['readings']! as List) Map<String, Object?>.from(r as Map),
    ];
    final level = place['level']! as String;
    final status = level != 'none'
        ? levelLabel(l10n, level)
        : place['sensors'] == 0
        ? l10n.sensorNone
        : place['missing'] == true || readings.every((r) => r['stale'] == true)
        ? l10n.sensorNoData
        : null;
    final muted = Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted);

    final farmId = ref.read(sessionControllerProvider).activeFarm?.id;
    return BumiCard(
      margin: const EdgeInsets.only(bottom: 10),
      onTap: readings.isEmpty || farmId == null
          ? null
          : () => Navigator.of(context).push(MaterialPageRoute<void>(
              builder: (_) => SensorDetailScreen(farmId: farmId, place: place),
            )),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // the badge drops under the name when both do not fit, rather than squeezing it away
          SizedBox(
            width: double.infinity,
            child: Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 8,
              runSpacing: 4,
              children: [
                Text(place['name']! as String, style: Theme.of(context).textTheme.titleSmall),
                if (status != null) BumiStatusBadge(label: status, tone: levelTone(level)),
              ],
            ),
          ),
          for (final r in readings)
            Padding(
              padding: const EdgeInsets.only(top: 6),
              child: Wrap(
                alignment: WrapAlignment.spaceBetween,
                crossAxisAlignment: WrapCrossAlignment.center,
                spacing: 8,
                children: [
                  Text(channelLabel(l10n, r['channel']! as String), style: r['stale'] == true ? muted : null),
                  Wrap(
                    spacing: 6,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      Text(readingText(l10n, r), style: r['stale'] == true ? muted : null),
                      if (r['stale'] == true)
                        Text(ageText(l10n, DateTime.parse(r['ts']! as String), now), style: muted),
                      if (r['level'] == 'warning' || r['level'] == 'critical')
                        BumiStatusBadge(
                          label: levelLabel(l10n, r['level']! as String),
                          tone: levelTone(r['level']! as String),
                        ),
                    ],
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}
