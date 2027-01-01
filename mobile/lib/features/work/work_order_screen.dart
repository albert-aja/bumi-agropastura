import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/photo_viewer.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../farm_context/farm_context_provider.dart';
import '../care/care_cue.dart';
import '../care/care_cue_banner.dart';
import 'field_work_controller.dart';
import 'work_list.dart';

class WorkOrderScreen extends ConsumerStatefulWidget {
  const WorkOrderScreen({super.key, required this.orderId});

  final String orderId;

  @override
  ConsumerState<WorkOrderScreen> createState() => _WorkOrderScreenState();
}

class _WorkOrderScreenState extends ConsumerState<WorkOrderScreen> {
  final _note = TextEditingController();
  bool _busy = false;

  @override
  void dispose() {
    _note.dispose();
    super.dispose();
  }

  /// Queues one action (ignoring double taps), then tries to sync in the background.
  Future<void> _run(Future<void> Function(FieldWorkController c) action) async {
    if (_busy) return;
    setState(() => _busy = true);
    final controller = ref.read(fieldWorkProvider.notifier);
    try {
      await action(controller);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
    controller.sync();
  }

  Future<void> _addPhoto() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    try {
      final photo = await ref.read(photoCaptureProvider)();
      if (photo == null) return;
      await _run((c) => c.queuePhoto('work_order', widget.orderId, photo));
    } catch (_) {
      messenger.showSnackBar(SnackBar(content: Text(l10n.photoFailed)));
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final userId = ref.watch(sessionControllerProvider.select((s) => s.userId));
    final farm = ref.watch(
      sessionControllerProvider.select((s) => s.activeFarm),
    );
    final order = work.order(widget.orderId);

    if (order == null) {
      return Scaffold(
        appBar: AppBar(title: Text(l10n.workDetailTitle)),
        body: EmptyState(icon: Icons.search_off, message: l10n.workNotFound),
      );
    }

    final allowed =
        order.isMine(userId) || (farm?.isSupervisorOrAbove ?? false);
    final editable = allowed && order.status == 'in_progress';
    final canConsume =
        (farm?.isModuleEnabled('inventory') ?? false) &&
        (farm?.hasScope('inventory') ?? false);
    final attachments = work.attachments
        .where((a) => a.subjectId == order.id)
        .toList();
    final statusTone = order.status == 'in_progress'
        ? Tone.warning
        : order.status == 'completed'
        ? Tone.ok
        : Tone.neutral;
    final accent = order.isOverdue(DateTime.now())
        ? context.colors.critical
        : order.status == 'in_progress'
        ? context.colors.warning
        : order.status == 'completed'
        ? context.colors.ok
        : context.colors.sage;
    final zoneName = order.zoneId == null
        ? null
        : work.zones.where((z) => z['id'] == order.zoneId).firstOrNull?['name']
              as String?;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.workDetailTitle)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          if (order.zoneId != null) ...[
            CareCueBanner(
              cues: activeCues(
                work.careCues,
                DateTime.now(),
                subjectId: order.zoneId,
                serverAsOf: work.careCuesAt,
                fetchedAt: work.careCuesFetchedAt,
              ),
              asOf: work.careCuesAt,
              fetchedAt: work.careCuesFetchedAt,
              zone: true,
              spray: work.sprayInfo,
            ),
            const SizedBox(height: AppSpace.gap),
          ],
          BumiCard(
            accentColor: accent,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  order.title,
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
                const SizedBox(height: 10),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: [
                    BumiStatusBadge(
                      label: workStatusLabel(l10n, order.status),
                      tone: statusTone,
                      showDot: true,
                    ),
                    if (zoneName != null && zoneName.isNotEmpty)
                      BumiStatusBadge(
                        label: zoneName,
                        tone: Tone.brand,
                        icon: Icons.grid_view_outlined,
                      ),
                    if (order.priority == 'high')
                      BumiStatusBadge(
                        label: l10n.workPriorityHigh,
                        tone: Tone.critical,
                      ),
                  ],
                ),
                if (order.startedAt != null || order.completedAt != null) ...[
                  const SizedBox(height: 10),
                  if (order.startedAt != null)
                    Text(
                      l10n.workStartedAt(_time(context, order.startedAt!)),
                      style: TextStyle(
                        color: context.colors.secondary,
                        fontSize: 13,
                      ),
                    ),
                  if (order.completedAt != null)
                    Text(
                      l10n.workCompletedAt(_time(context, order.completedAt!)),
                      style: TextStyle(
                        color: context.colors.secondary,
                        fontSize: 13,
                      ),
                    ),
                ],
                if (order.description != null) ...[
                  const SizedBox(height: 10),
                  Text(
                    order.description!,
                    style: TextStyle(color: context.colors.secondary),
                  ),
                ],
              ],
            ),
          ),
          if (!allowed)
            ErrorBanner(
              message: l10n.workNotYours,
              tone: Tone.info,
              icon: Icons.info_outline,
            ),
          if (order.checklist.isNotEmpty) ...[
            Padding(
              padding: const EdgeInsets.only(top: 4, bottom: 8),
              child: Text(
                l10n.workChecklist,
                style: Theme.of(context).textTheme.titleMedium,
              ),
            ),
            BumiCard(
              padding: const EdgeInsets.symmetric(vertical: 4),
              child: Column(
                children: [
                  for (final (idx, item) in order.checklist.indexed) ...[
                    if (idx > 0) const Divider(height: 1),
                    CheckboxListTile(
                      value: item.done,
                      title: Text(item.label),
                      subtitle: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            item.required
                                ? l10n.workRequiredTag
                                : l10n.workOptional,
                            style: TextStyle(
                              color: item.required
                                  ? context.colors.brand
                                  : context.colors.muted,
                              fontSize: 12,
                            ),
                          ),
                          if (item.watchOut case final hint?)
                            Row(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Icon(
                                  Icons.warning_amber_outlined,
                                  size: 14,
                                  color: context.colors.warningDark,
                                ),
                                const SizedBox(width: 4),
                                Expanded(
                                  child: Text(
                                    l10n.workWatchOut(hint),
                                    style: TextStyle(
                                      color: context.colors.warningDark,
                                      fontSize: 12,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                        ],
                      ),
                      controlAffinity: ListTileControlAffinity.leading,
                      onChanged: editable && !_busy
                          ? (v) => _run(
                              (c) => c.setItem(order.id, item.id, v ?? false),
                            )
                          : null,
                    ),
                  ],
                ],
              ),
            ),
          ],
          if (allowed)
            BumiCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (editable) ...[
                    TextField(
                      controller: _note,
                      maxLength: 2000,
                      maxLines: 3,
                      decoration: InputDecoration(
                        labelText: l10n.workNoteLabel,
                      ),
                    ),
                    const SizedBox(height: 10),
                  ],
                  SecondaryButton(
                    label: l10n.photoAdd,
                    icon: Icons.photo_camera_outlined,
                    onPressed: _busy ? null : _addPhoto,
                  ),
                  if (farm != null && order.photos.isNotEmpty) ...[
                    const SizedBox(height: 10),
                    Text(
                      l10n.photoSent,
                      style: TextStyle(
                        color: context.colors.secondary,
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 8),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: [
                        for (var i = 0; i < order.photos.length; i++)
                          PhotoThumb(
                            photos: [for (final ph in order.photos) RemotePhoto(farm.id, ph.id)],
                            index: i,
                          ),
                      ],
                    ),
                  ],
                  if (attachments.isNotEmpty) ...[
                    const SizedBox(height: 10),
                    Text(
                      l10n.photoQueued(attachments.length),
                      style: TextStyle(
                        color: context.colors.secondary,
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 8),
                    SizedBox(
                      height: 88,
                      child: ListView.separated(
                        scrollDirection: Axis.horizontal,
                        itemCount: attachments.length,
                        separatorBuilder: (_, _) => const SizedBox(width: 8),
                        itemBuilder: (_, idx) {
                          final a = attachments[idx];
                          final rejected = a.status == 'rejected';
                          return Stack(
                            children: [
                              PhotoThumb(
                                photos: [for (final q in attachments) LocalPhoto(q.filePath)],
                                index: idx,
                              ),
                              Positioned(
                                left: 4,
                                bottom: 4,
                                right: 4,
                                child: IgnorePointer(child: Container(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 4,
                                    vertical: 2,
                                  ),
                                  decoration: BoxDecoration(
                                    color: rejected
                                        ? context.colors.criticalTint
                                        : context.colors.warningTint,
                                    borderRadius: BorderRadius.circular(6),
                                  ),
                                  child: Text(
                                    rejected
                                        ? l10n.photoRejectedBadge
                                        : l10n.photoUploadingBadge,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    textAlign: TextAlign.center,
                                    style: TextStyle(
                                      fontSize: 12,
                                      fontWeight: FontWeight.w700,
                                      color: rejected
                                          ? context.colors.criticalDark
                                          : context.colors.warningDark,
                                    ),
                                  ),
                                ),
                              )),
                            ],
                          );
                        },
                      ),
                    ),
                  ],
                  if (canConsume) ...[
                    const SizedBox(height: 8),
                    SecondaryButton(
                      label: l10n.workQuickConsume,
                      icon: Icons.output_outlined,
                      onPressed: () => context.push('/stock/use'),
                    ),
                  ],
                  const SizedBox(height: 8),
                  SecondaryButton(
                    label: l10n.actionIssueReport,
                    icon: Icons.report_problem_outlined,
                    onPressed: () => context.push(
                      '/report?kind=report&workOrderId=${order.id}',
                    ),
                  ),
                ],
              ),
            ),
        ],
      ),
      bottomNavigationBar: allowed && order.status == 'assigned'
          ? BottomActionBar(
              child: PrimaryButton(
                label: l10n.workStart,
                icon: Icons.play_arrow,
                onPressed: _busy ? null : () => _run((c) => c.start(order.id)),
              ),
            )
          : editable
          ? BottomActionBar(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (!order.requiredDone)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(
                        l10n.workRequiredOpen,
                        style: TextStyle(
                          color: context.colors.warningDark,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                  PrimaryButton(
                    label: l10n.workComplete,
                    icon: Icons.check,
                    onPressed: order.requiredDone && !_busy
                        ? () => _run((c) => c.complete(order.id, _note.text))
                        : null,
                  ),
                ],
              ),
            )
          : null,
    );
  }

  String _time(BuildContext context, DateTime t) {
    final local = t.toLocal();
    final time = MaterialLocalizations.of(context).formatTimeOfDay(
      TimeOfDay.fromDateTime(local),
      alwaysUse24HourFormat: true,
    );
    return '${shortDate(context, local)} $time';
  }
}
