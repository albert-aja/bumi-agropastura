import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

final _plansProvider = FutureProvider.autoDispose
    .family<List<Map<String, Object?>>, String>(
      (ref, farmId) => ref
          .watch(sessionControllerProvider.notifier)
          .apiClient
          .irrigationPlans(farmId),
    );

class IrrigationPlansScreen extends ConsumerWidget {
  const IrrigationPlansScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final session = ref.watch(sessionControllerProvider);
    final farm = session.activeFarm;
    return Scaffold(
      appBar: AppBar(title: Text(l10n.irrigationUpcoming)),
      body: farm == null || !farm.hasScope('crop')
          ? EmptyState(
              icon: Icons.lock_outline,
              message: l10n.irrigationNoAccess,
            )
          : !session.isOnline
          ? EmptyState(
              icon: Icons.cloud_off,
              message: l10n.irrigationNeedsOnline,
            )
          : _PlanList(
              key: ValueKey(farm.id),
              farmId: farm.id,
              canCancel: farm.isSupervisorOrAbove,
            ),
    );
  }
}

class _PlanList extends ConsumerStatefulWidget {
  const _PlanList({super.key, required this.farmId, required this.canCancel});

  final String farmId;
  final bool canCancel;

  @override
  ConsumerState<_PlanList> createState() => _PlanListState();
}

class _PlanListState extends ConsumerState<_PlanList> {
  bool _busy = false;
  String? _cancelError;

  Future<void> _cancel(String id, AppLocalizations l10n) async {
    if (_busy) return;
    var draft = '';
    final reason = await showDialog<String>(
      context: context,
      builder: (dialog) => StatefulBuilder(
        builder: (_, setDialogState) => AppDialog(
          title: l10n.irrigationCancelPlan,
          content: TextField(
            decoration: InputDecoration(labelText: l10n.irrigationCancelReason),
            maxLength: 500,
            onChanged: (text) => setDialogState(() => draft = text.trim()),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialog).pop(),
              child: Text(l10n.commonCancel),
            ),
            TextButton(
              onPressed: draft.isEmpty
                  ? null
                  : () => Navigator.of(dialog).pop(draft),
              child: Text(l10n.irrigationCancelPlan),
            ),
          ],
        ),
      ),
    );
    if (!mounted || reason == null) return;
    final session = ref.read(sessionControllerProvider);
    if (session.activeFarmId != widget.farmId ||
        session.activeFarm?.isSupervisorOrAbove != true) {
      setState(() => _cancelError = l10n.irrigationNoAccess);
      return;
    }
    if (!session.isOnline) {
      setState(() => _cancelError = l10n.irrigationNeedsOnline);
      return;
    }
    setState(() {
      _busy = true;
      _cancelError = null;
    });
    try {
      await ref
          .read(sessionControllerProvider.notifier)
          .apiClient
          .cancelIrrigationPlan(widget.farmId, id, reason);
      if (mounted) ref.invalidate(_plansProvider(widget.farmId));
    } on DioException {
      if (mounted) setState(() => _cancelError = l10n.irrigationCancelFailed);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final provider = _plansProvider(widget.farmId);
    final work = ref.watch(fieldWorkProvider);
    return ref
        .watch(provider)
        .when(
          loading: () => const LoadingState(),
          error: (_, _) => EmptyState(
            icon: Icons.warning_amber,
            message: l10n.irrigationLoadFailed,
            actionLabel: l10n.commonRetry,
            onAction: () => ref.invalidate(provider),
          ),
          data: (plans) => RefreshIndicator(
            onRefresh: () async {
              ref.invalidate(provider);
              await ref
                  .read(provider.future)
                  .then<void>((_) {}, onError: (Object _) {});
            },
            child: ListView(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                if (_cancelError case final error?) ErrorBanner(message: error),
                if (plans.isEmpty)
                  EmptyState(
                    icon: Icons.calendar_month_outlined,
                    message: l10n.irrigationEmpty,
                  ),
                for (final plan in plans)
                  Padding(
                    padding: const EdgeInsets.only(bottom: AppSpace.gap),
                    child: _card(plan, work, l10n),
                  ),
              ],
            ),
          ),
        );
  }

  Widget _card(
    Map<String, Object?> plan,
    FieldWorkState work,
    AppLocalizations l10n,
  ) {
    final zoneId = plan['zoneId'];
    final lineId = plan['irrigationLineId'];
    final zone = work.zones.where((z) => z['id'] == zoneId).firstOrNull;
    final line = work.lines
        .where((l) => l['zoneId'] == zoneId && l['lineId'] == lineId)
        .firstOrNull;
    final start = plan['startTime'];
    final depth = formatNumber(l10n.localeName, plan['plannedDepthMm'] as num);
    return BumiCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            '${zone?['name'] ?? zoneId}',
            style: Theme.of(context).textTheme.titleMedium,
          ),
          Text(
            '${l10n.opsFieldLineId}: ${line?['name'] ?? lineId ?? l10n.irrigationNoLine}',
          ),
          Text('${l10n.opsFieldDate}: ${plan['planDate']}'),
          Text('${l10n.opsFieldStartTime}: ${start ?? l10n.irrigationNoTime}'),
          Text('${l10n.opsFieldPlannedDepthMm}: $depth'),
          if (widget.canCancel)
            TextButton(
              onPressed: _busy
                  ? null
                  : () => _cancel(plan['id'] as String, l10n),
              child: Text(l10n.irrigationCancelPlan),
            ),
        ],
      ),
    );
  }
}
