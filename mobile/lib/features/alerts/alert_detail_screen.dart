import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../widgets/ui/sheet_text_controller.dart';

import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';
import '../../core/network/api_models.dart';
import '../../core/network/api_problem.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';
import '../field_coach/why_flag_expander.dart';
import '../map/farm_geo.dart';
import '../tasks/create_work_order_screen.dart';
import '../work/field_work_controller.dart';
import 'alert_summary_card.dart';
import 'alert_text.dart';

/// Maps an alert severity to the backend work-order priority (`low|normal|high`).
String workOrderPriorityForAlert(String severity) => switch (severity) {
  'CRITICAL' => 'high',
  'WARNING' => 'normal',
  _ => 'low',
};

class AlertDetailScreen extends ConsumerStatefulWidget {
  const AlertDetailScreen({
    super.key,
    required this.alert,
    this.transitionsLoader,
  });

  final AlertItem alert;

  /// Optional override for loading status transitions (used in widget tests).
  final Future<List<AlertTransitionItem>> Function(
    String farmId,
    String alertId,
  )?
  transitionsLoader;

  @override
  ConsumerState<AlertDetailScreen> createState() => _AlertDetailScreenState();
}

class _AlertDetailScreenState extends ConsumerState<AlertDetailScreen> {
  List<AlertTransitionItem>? _transitions;
  bool _loadingHistory = false;
  bool _historyOffline = false;
  bool _historyFailed = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _loadTransitions());
  }

  Future<void> _loadTransitions() async {
    final session = ref.read(sessionControllerProvider);
    final farm = session.activeFarm;
    if (farm == null) return;
    if (!session.isOnline && widget.transitionsLoader == null) {
      if (mounted) {
        setState(() {
          _historyOffline = true;
          _loadingHistory = false;
        });
      }
      return;
    }
    setState(() {
      _loadingHistory = true;
      _historyOffline = false;
      _historyFailed = false;
    });
    try {
      final items = widget.transitionsLoader != null
          ? await widget.transitionsLoader!(farm.id, widget.alert.id)
          : await ref
                .read(sessionControllerProvider.notifier)
                .apiClient
                .alertTransitions(farm.id, widget.alert.id);
      if (mounted) {
        setState(() {
          _transitions = items;
          _loadingHistory = false;
        });
      }
    } catch (_) {
      if (mounted) {
        setState(() {
          _historyFailed = true;
          _loadingHistory = false;
        });
      }
    }
  }

  AlertItem _currentAlert(SessionState state) =>
      state.alerts.where((a) => a.id == widget.alert.id).firstOrNull ??
      widget.alert;

  String _statusLabel(AppLocalizations l10n, String status) => switch (status) {
    'ACKNOWLEDGED' => l10n.alertsStatusAcknowledged,
    'RESOLVED' => l10n.alertsStatusResolved,
    _ => l10n.alertsStatusOpen,
  };

  Future<void> _act(Future<void> Function() action) async {
    try {
      await action();
      await _loadTransitions();
    } catch (e) {
      if (!mounted) return;
      final l10n = AppLocalizations.of(context)!;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(problemText(l10n, problemOf(e)))));
    }
  }

  Future<void> _showAckSheet(AlertItem alert) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = TextEditingController();
    final note = await showBumiSheet<String>(
      context,
      builder: (ctx) => SheetTextController(
        controller: ctrl,
        child: BumiBottomSheet(
          title: l10n.alertsAckDialogTitle,
          subtitle: formatEnumLabel(l10n, alert.code),
          footer: Row(
            children: [
              Expanded(
                child: TextButton(
                  onPressed: () => Navigator.of(ctx).pop(),
                  child: Text(l10n.commonCancel),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: FilledButton(
                  onPressed: () => Navigator.of(ctx).pop(ctrl.text.trim()),
                  child: Text(l10n.alertsActionSubmit),
                ),
              ),
            ],
          ),
          child: TextField(
            controller: ctrl,
            maxLines: 2,
            decoration: InputDecoration(labelText: l10n.alertsAckNoteLabel),
          ),
        ),
      ),
    );
    if (note != null && mounted) {
      await _act(
        () => ref
            .read(sessionControllerProvider.notifier)
            .acknowledgeAlert(alert.id, reason: note),
      );
    }
  }

  Future<void> _showResolveSheet(AlertItem alert) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = TextEditingController();
    String? error;
    final reason = await showBumiSheet<String>(
      context,
      builder: (ctx) => SheetTextController(
        controller: ctrl,
        child: StatefulBuilder(
          builder: (ctx, setLocal) => BumiBottomSheet(
            title: l10n.alertsResolveDialogTitle,
            subtitle: formatEnumLabel(l10n, alert.code),
            footer: Row(
              children: [
                Expanded(
                  child: TextButton(
                    onPressed: () => Navigator.of(ctx).pop(),
                    child: Text(l10n.commonCancel),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: FilledButton(
                    onPressed: () {
                      final text = ctrl.text.trim();
                      if (text.isEmpty) {
                        setLocal(
                          () => error = l10n.alertsResolveReasonRequired,
                        );
                        return;
                      }
                      Navigator.of(ctx).pop(text);
                    },
                    child: Text(l10n.alertsActionSubmit),
                  ),
                ),
              ],
            ),
            child: TextField(
              controller: ctrl,
              maxLines: 3,
              decoration: InputDecoration(
                labelText: l10n.alertsResolveReasonLabel,
                errorText: error,
              ),
            ),
          ),
        ),
      ),
    );
    if (reason != null && mounted) {
      await _act(
        () => ref
            .read(sessionControllerProvider.notifier)
            .resolveAlert(alert.id, reason: reason),
      );
    }
  }

  void _openCreateWorkOrder(
    BuildContext context,
    AppLocalizations l10n,
    AlertItem alert,
  ) {
    final info = describeEnum(l10n, alert.code);
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => CreateWorkOrderScreen(
          initialTitle: info.label,
          initialDescription: alertText(l10n, alert),
          initialPriority: workOrderPriorityForAlert(alert.severity),
          initialZoneId: alert.zoneId,
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final work = ref.watch(fieldWorkProvider);
    final alert = _currentAlert(state);
    final farm = state.activeFarm;
    final canAct = farm?.isSupervisorOrAbove ?? false;
    final canCreateWorkOrder =
        farm != null &&
        farm.isSupervisorOrAbove &&
        farm.isModuleEnabled('field_ops') &&
        farm.hasScope('field_ops');
    final tone = severityTone(alert.severity);
    final info = describeEnum(l10n, alert.code);

    String zoneLabel() {
      if (alert.zoneId == null) return l10n.alertsFarmWide;
      final hit = work.zones.where((z) => z['id'] == alert.zoneId).firstOrNull;
      return '${hit?['name'] ?? hit?['code'] ?? alert.zoneId}';
    }

    // Check cached farm geometry for mini-map preview fallback / coordinates.
    Map<String, Object?>? matchedFeature;
    final features =
        (work.mapFeatures?['features'] as List<dynamic>?) ?? const [];
    if (alert.zoneId != null) {
      for (final f in features) {
        if (f is Map) {
          final props = f['properties'];
          if (props is Map &&
              (props['id'] == alert.zoneId ||
                  props['zoneId'] == alert.zoneId)) {
            matchedFeature = f.cast<String, Object?>();
            break;
          }
        }
      }
    }
    final bounds = matchedFeature != null
        ? geoBoundsOfFeature(matchedFeature)
        : null;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.alertDetailTitle)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          BumiCard(
            accentColor: tone.color(context),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Wrap(
                  spacing: 8,
                  runSpacing: 6,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    StatusChip(
                      label: severityLabel(l10n, alert.severity),
                      tone: tone,
                    ),
                    BumiStatusBadge(
                      label: _statusLabel(l10n, alert.status),
                      tone: alert.status == 'RESOLVED' ? Tone.ok : Tone.neutral,
                    ),
                    if (alert.occurrenceCount > 1)
                      BumiStatusBadge(
                        label: l10n.alertsOccurrences(alert.occurrenceCount),
                        tone: Tone.neutral,
                      ),
                  ],
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    Icon(info.icon, size: 22, color: tone.textColor(context)),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        info.label,
                        style: Theme.of(context).textTheme.titleLarge,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  alertText(l10n, alert),
                  style: TextStyle(color: context.colors.secondary),
                ),
                const SizedBox(height: 12),
                Wrap(
                  spacing: 8,
                  runSpacing: 6,
                  children: [
                    BumiStatusBadge(
                      label: zoneLabel(),
                      tone: Tone.brand,
                      icon: alert.zoneId == null
                          ? Icons.landscape_outlined
                          : Icons.grid_view_outlined,
                    ),
                    if (alert.firstSeenDate != null)
                      BumiStatusBadge(
                        label: l10n.alertDetailFirstSeen(
                          formatDay(l10n.localeName, alert.firstSeenDate!),
                        ),
                        tone: Tone.neutral,
                        icon: Icons.event_outlined,
                      ),
                    if (alert.lastSeenDate != null)
                      BumiStatusBadge(
                        label: l10n.alertsLastSeen(
                          formatDay(l10n.localeName, alert.lastSeenDate!),
                        ),
                        tone: Tone.neutral,
                        icon: Icons.schedule,
                      ),
                  ],
                ),
                WhyFlagExpander(code: alert.code),
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          // Compact tap-to-open map location card (graceful offline/no-geometry fallback).
          BumiCard(
            onTap: () => context.go('/map'),
            accentColor: context.colors.water,
            child: Row(
              children: [
                Icon(Icons.map_outlined, size: 28, color: context.colors.water),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        zoneLabel(),
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                      const SizedBox(height: 2),
                      Text(
                        bounds != null
                            ? '${((bounds.south + bounds.north) / 2).toStringAsFixed(5)}, '
                                  '${((bounds.west + bounds.east) / 2).toStringAsFixed(5)}'
                            : l10n.alertDetailMapFallback,
                        style: TextStyle(
                          color: context.colors.muted,
                          fontSize: 12,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        l10n.alertDetailMapTapHint,
                        style: TextStyle(
                          color: context.colors.infoDark,
                          fontSize: 12,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ],
                  ),
                ),
                const Icon(Icons.chevron_right),
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          BumiCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.alertDetailHistoryTitle,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                const SizedBox(height: 8),
                if (_loadingHistory)
                  const Padding(
                    padding: EdgeInsets.symmetric(vertical: 12),
                    child: Center(child: CircularProgressIndicator()),
                  )
                else if (_historyOffline)
                  Text(
                    l10n.alertDetailHistoryOffline,
                    style: TextStyle(color: context.colors.muted),
                  )
                else if (_historyFailed)
                  Row(
                    children: [
                      Expanded(
                        child: Text(
                          l10n.alertDetailHistoryError,
                          style: TextStyle(color: context.colors.muted),
                        ),
                      ),
                      TextButton(
                        onPressed: _loadTransitions,
                        child: Text(l10n.commonRetry),
                      ),
                    ],
                  )
                else if (_transitions == null || _transitions!.isEmpty)
                  Text(
                    l10n.alertDetailHistoryEmpty,
                    style: TextStyle(color: context.colors.muted),
                  )
                else
                  for (final t in _transitions!)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 10),
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Padding(
                            padding: const EdgeInsets.only(top: 4),
                            child: Icon(
                              Icons.circle,
                              size: 8,
                              color: context.colors.sage,
                            ),
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  t.fromStatus == null
                                      ? '${l10n.alertDetailHistoryInitial} → ${_statusLabel(l10n, t.toStatus)}'
                                      : '${_statusLabel(l10n, t.fromStatus!)} → ${_statusLabel(l10n, t.toStatus)}',
                                  style: const TextStyle(
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                                if (t.createdAt != null)
                                  Text(
                                    t.createdAt!.toLocal().toString().substring(
                                      0,
                                      16,
                                    ),
                                    style: TextStyle(
                                      color: context.colors.muted,
                                      fontSize: 12,
                                    ),
                                  ),
                                if (t.reason != null &&
                                    t.reason!.trim().isNotEmpty)
                                  Padding(
                                    padding: const EdgeInsets.only(top: 2),
                                    child: Text(
                                      t.reason!,
                                      style: TextStyle(
                                        color: context.colors.secondary,
                                      ),
                                    ),
                                  ),
                              ],
                            ),
                          ),
                        ],
                      ),
                    ),
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          if (canCreateWorkOrder) ...[
            PrimaryButton(
              label: l10n.alertDetailCreateWorkOrder,
              icon: Icons.add_task_outlined,
              onPressed: () => _openCreateWorkOrder(context, l10n, alert),
            ),
            const SizedBox(height: 8),
          ],
          if (canAct && state.isOnline && alert.status != 'RESOLVED')
            Row(
              children: [
                if (alert.status == 'OPEN') ...[
                  Expanded(
                    child: SecondaryButton(
                      label: l10n.alertsAcknowledge,
                      onPressed: () => _showAckSheet(alert),
                    ),
                  ),
                  const SizedBox(width: 8),
                ],
                Expanded(
                  child: PrimaryButton(
                    label: l10n.alertsResolve,
                    onPressed: () => _showResolveSheet(alert),
                  ),
                ),
              ],
            )
          else if (canAct && !state.isOnline && alert.status != 'RESOLVED')
            Text(
              l10n.alertsOfflineActionHint,
              style: TextStyle(color: context.colors.muted, fontSize: 12),
            ),
        ],
      ),
    );
  }
}
