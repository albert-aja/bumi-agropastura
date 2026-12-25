import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../core/format.dart';
import '../../l10n/app_localizations.dart';
import 'trackers.dart';

/// Polls the trackers while the map is on screen and hands them to the map through [onData]; shows the card of the
/// picked one, or that positions need a connection.
class TrackerPanel extends ConsumerStatefulWidget {
  const TrackerPanel({
    super.key,
    required this.farmId,
    required this.online,
    required this.pickedId,
    required this.onData,
    required this.onClose,
  });

  final String farmId;
  final bool online;
  final String? pickedId;
  final void Function(List<Tracker> trackers, List<Fix> trail) onData;
  final VoidCallback onClose;

  @override
  ConsumerState<TrackerPanel> createState() => _TrackerPanelState();
}

class _TrackerPanelState extends ConsumerState<TrackerPanel>
    with WidgetsBindingObserver {
  static const _every = Duration(seconds: 15);

  Timer? _timer;
  List<Tracker> _trackers = const [];
  List<Fix> _trail = const [];
  bool _foreground = true;
  bool _onScreen = true;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // a hidden tab of the shell turns tickers off
    final onScreen = TickerMode.valuesOf(context).enabled;
    if (_timer == null || onScreen != _onScreen) {
      _onScreen = onScreen;
      _restart();
    }
  }

  @override
  void didUpdateWidget(TrackerPanel old) {
    super.didUpdateWidget(old);
    if (old.farmId != widget.farmId) _trackers = const [];
    if (old.farmId != widget.farmId || old.pickedId != widget.pickedId) {
      _trail = const [];
    }
    if (old.farmId != widget.farmId ||
        old.online != widget.online ||
        old.pickedId != widget.pickedId) {
      _restart();
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _foreground = state == AppLifecycleState.resumed;
    _restart();
  }

  @override
  void dispose() {
    _timer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void _restart() {
    _timer?.cancel();
    _timer = Timer.periodic(_every, (_) => _load());
    // after the frame: onData rebuilds the map
    WidgetsBinding.instance.addPostFrameCallback((_) => _load());
    WidgetsBinding.instance.ensureVisualUpdate();
  }

  Future<void> _load() async {
    if (!mounted || !_foreground || !_onScreen) return;
    if (!widget.online) {
      // old positions would read as current ones
      setState(() => _trackers = const []);
      widget.onData(const [], const []);
      return;
    }
    final farmId = widget.farmId;
    final picked = widget.pickedId;
    final source = ref.read(trackerSourceProvider);
    try {
      final trackers = await source.load(farmId);
      List<Fix>? trail;
      if (picked != null) {
        // on its own: a refused trail (collar taken off) must not hold the markers
        try {
          trail = await source.track(farmId, picked);
        } catch (_) {}
      }
      if (!mounted || farmId != widget.farmId || picked != widget.pickedId) {
        return;
      }
      setState(() => _trackers = trackers);
      if (trail != null) _trail = trail;
      widget.onData(trackers, _trail);
    } catch (_) {
      // keep what is on screen; the next poll tries again
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final picked = _trackers
        .where((t) => t.deviceId == widget.pickedId)
        .firstOrNull;
    final Widget? content = !widget.online
        ? Text(l10n.mapTrackersOffline)
        : picked == null
        ? null
        : _card(l10n, picked);
    if (content == null) return const SizedBox.shrink();
    return Align(
      alignment: AlignmentDirectional.topStart,
      child: Card(
        margin: EdgeInsets.zero,
        child: Padding(padding: const EdgeInsets.all(12), child: content),
      ),
    );
  }

  Widget _card(AppLocalizations l10n, Tracker t) {
    final theme = Theme.of(context);
    final seen = t.latest == null
        ? l10n.mapTrackerNever
        : l10n.mapTrackerLastSeen(
            DateFormat.MMMd(l10n.localeName)
                .add_Hm()
                .format(DateTime.parse(t.latest!.ts).toLocal()),
          );
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Flexible(child: Text(t.label, style: theme.textTheme.titleMedium)),
            IconButton(
              icon: const Icon(Icons.close, size: 18),
              tooltip: MaterialLocalizations.of(context).closeButtonTooltip,
              onPressed: widget.onClose,
            ),
          ],
        ),
        Text(t.kind == 'animal' ? l10n.mapTrackerAnimal : l10n.mapTrackerTractor),
        Text(seen),
        if (t.batteryV != null) Text(
            l10n.mapTrackerBattery(formatNumber(l10n.localeName, t.batteryV!)),
          ),
        if (t.outside)
          Text(
            l10n.mapTrackerOutside,
            style: TextStyle(color: theme.colorScheme.error),
          ),
        if (t.stale && t.latest != null) Text(l10n.mapTrackerStale),
      ],
    );
  }
}
