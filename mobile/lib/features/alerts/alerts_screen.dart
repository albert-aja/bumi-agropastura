import 'alert_text.dart';
import '../../widgets/ui/sheet_text_controller.dart';

import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/network/api_models.dart';
import '../../core/network/api_problem.dart';
import '../../core/widgets/data_as_of.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/theme/enum_formatter.dart';
import '../../core/widgets/app_card.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/headings.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_skeleton.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';
import '../field_coach/why_flag_expander.dart';
import '../work/field_work_controller.dart';
import 'alert_detail_screen.dart';
import 'alert_summary_card.dart';

enum _AlertFilter { all, critical, warning, open }

class AlertsScreen extends ConsumerStatefulWidget {
  const AlertsScreen({super.key});

  @override
  ConsumerState<AlertsScreen> createState() => _AlertsScreenState();
}

class _AlertsScreenState extends ConsumerState<AlertsScreen> {
  _AlertFilter _filter = _AlertFilter.all;

  String _statusLabel(AppLocalizations l10n, String status) => switch (status) {
    'ACKNOWLEDGED' => l10n.alertsStatusAcknowledged,
    'RESOLVED' => l10n.alertsStatusResolved,
    _ => l10n.alertsStatusOpen,
  };

  /// Side by side; stacked vertically at large text scale so words stay whole.
  Widget _actions(BuildContext context, List<Widget> buttons) {
    if (MediaQuery.textScalerOf(context).scale(1) > 1.2) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final (i, b) in buttons.indexed) ...[
            if (i > 0) const SizedBox(height: 8),
            b,
          ],
        ],
      );
    }
    return Row(
      children: [
        for (final (i, b) in buttons.indexed) ...[
          if (i > 0) const SizedBox(width: 8),
          Expanded(child: b),
        ],
      ],
    );
  }

  Future<void> _showResolveSheet(BuildContext context, AlertItem alert) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = TextEditingController();
    String? error;

    final reason = await showBumiSheet<String>(
      context,
      builder: (ctx) => SheetTextController(
        controller: ctrl,
        child: StatefulBuilder(
          builder: (ctx, setLocalState) => BumiBottomSheet(
            title: l10n.alertsResolveDialogTitle,
            subtitle: formatEnumLabel(l10n, alert.code),
            footer: _actions(ctx, [
              TextButton(
                onPressed: () => Navigator.of(ctx).pop(),
                child: Text(l10n.commonCancel),
              ),
              FilledButton(
                onPressed: () {
                  final text = ctrl.text.trim();
                  if (text.isEmpty) {
                    setLocalState(
                      () => error = l10n.alertsResolveReasonRequired,
                    );
                    return;
                  }
                  Navigator.of(ctx).pop(text);
                },
                child: Text(l10n.alertsActionSubmit),
              ),
            ]),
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

  /// A failed action says why; the alert stays as it was.
  Future<void> _act(Future<void> Function() action) async {
    try {
      await action();
    } catch (e) {
      if (!mounted) return;
      final l10n = AppLocalizations.of(context)!;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(problemText(l10n, problemOf(e)))));
    }
  }

  Future<void> _showAckSheet(BuildContext context, AlertItem alert) async {
    final l10n = AppLocalizations.of(context)!;
    final ctrl = TextEditingController();
    final note = await showBumiSheet<String>(
      context,
      builder: (ctx) => SheetTextController(
        controller: ctrl,
        child: BumiBottomSheet(
          title: l10n.alertsAckDialogTitle,
          subtitle: formatEnumLabel(l10n, alert.code),
          footer: _actions(ctx, [
            TextButton(
              onPressed: () => Navigator.of(ctx).pop(),
              child: Text(l10n.commonCancel),
            ),
            FilledButton(
              onPressed: () => Navigator.of(ctx).pop(ctrl.text.trim()),
              child: Text(l10n.alertsActionSubmit),
            ),
          ]),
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

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final state = ref.watch(sessionControllerProvider);
    final zones = ref.watch(fieldWorkProvider.select((s) => s.zones));
    final canAct = state.activeFarm?.isSupervisorOrAbove ?? false;

    final all = state.alerts;
    final criticalCount = all.where((a) => a.severity == 'CRITICAL').length;
    final warningCount = all.where((a) => a.severity == 'WARNING').length;
    final openCount = all.where((a) => a.status == 'OPEN').length;

    final filtered = switch (_filter) {
      _AlertFilter.all => all,
      _AlertFilter.critical =>
        all.where((a) => a.severity == 'CRITICAL').toList(),
      _AlertFilter.warning =>
        all.where((a) => a.severity == 'WARNING').toList(),
      _AlertFilter.open => all.where((a) => a.status == 'OPEN').toList(),
    };

    String zoneLabel(String? zoneId) {
      if (zoneId == null) return l10n.alertsFarmWide;
      final hit = zones.where((z) => z['id'] == zoneId).firstOrNull;
      return '${hit?['name'] ?? hit?['code'] ?? zoneId}';
    }

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      children: [
        PageTitle(l10n.alertsTitle),
        DataAsOf(state.dataAsOf),
        SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: Row(
            children: [
              for (final (f, label, count) in [
                (_AlertFilter.all, l10n.alertsFilterAll, all.length),
                (
                  _AlertFilter.critical,
                  l10n.alertsFilterCritical,
                  criticalCount,
                ),
                (_AlertFilter.warning, l10n.alertsFilterWarning, warningCount),
                (_AlertFilter.open, l10n.alertsFilterOpen, openCount),
              ]) ...[
                ChoiceChip(
                  materialTapTargetSize: MaterialTapTargetSize.padded,
                  label: Text('$label ($count)'),
                  selected: _filter == f,
                  onSelected: (_) => setState(() => _filter = f),
                ),
                const SizedBox(width: 8),
              ],
            ],
          ),
        ),
        const SizedBox(height: AppSpace.gap),
        if (state.hasUnconfirmedValues)
          AppCard(
            tone: Tone.warning,
            accentColor: context.colors.warning,
            child: Text(l10n.alertsUnconfirmedNote),
          ),
        if (!canAct)
          AppCard(
            tone: Tone.info,
            accentColor: context.colors.water,
            child: Text(l10n.alertsViewOnlyNote),
          ),
        if (state.lastSyncedAt == null && all.isEmpty && state.isOnline && !state.syncFailed)
          BumiCardSkeletonList(label: l10n.uiLoading)
        else if (filtered.isEmpty)
          EmptyState(icon: Icons.notifications_none, message: l10n.alertsEmpty)
        else
          ...filtered.map((alert) {
            final tone = severityTone(alert.severity);
            final info = describeEnum(l10n, alert.code);
            return BumiCard(
              accentColor: tone.color(context),
              onTap: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => AlertDetailScreen(alert: alert),
                ),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      StatusChip(
                        label: severityLabel(l10n, alert.severity),
                        tone: tone,
                      ),
                      const SizedBox(width: 8),
                      if (alert.occurrenceCount > 1)
                        BumiStatusBadge(
                          label: l10n.alertsOccurrences(alert.occurrenceCount),
                          tone: Tone.neutral,
                        ),
                      const Spacer(),
                      Text(
                        _statusLabel(l10n, alert.status),
                        style: TextStyle(
                          color: context.colors.muted,
                          fontSize: 12,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  Row(
                    children: [
                      Icon(info.icon, size: 19, color: tone.textColor(context)),
                      const SizedBox(width: 6),
                      Expanded(
                        child: Text(
                          info.label,
                          style: Theme.of(context).textTheme.titleMedium,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 6),
                  Wrap(
                    spacing: 8,
                    runSpacing: 4,
                    children: [
                      BumiStatusBadge(
                        label: zoneLabel(alert.zoneId),
                        tone: Tone.brand,
                        icon: alert.zoneId == null
                            ? Icons.landscape_outlined
                            : Icons.grid_view_outlined,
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
                  const SizedBox(height: 8),
                  Text(
                    alertText(l10n, alert),
                    style: TextStyle(color: context.colors.secondary),
                  ),
                  WhyFlagExpander(code: alert.code),
                  const SizedBox(height: AppSpace.gap),
                  if (canAct && state.isOnline)
                    _actions(context, [
                      if (alert.status == 'OPEN')
                        SecondaryButton(
                          label: l10n.alertsAcknowledge,
                          onPressed: () => _showAckSheet(context, alert),
                        ),
                      PrimaryButton(
                        label: l10n.alertsResolve,
                        onPressed: () => _showResolveSheet(context, alert),
                      ),
                    ])
                  else if (canAct && !state.isOnline)
                    Text(
                      l10n.alertsOfflineActionHint,
                      style: TextStyle(
                        color: context.colors.muted,
                        fontSize: 12,
                      ),
                    )
                  else
                    SecondaryButton(
                      label: l10n.alertsReportIssueAction,
                      icon: Icons.report_problem_outlined,
                      onPressed: () => context.push('/report?kind=report'),
                    ),
                ],
              ),
            );
          }),
      ],
    );
  }
}
