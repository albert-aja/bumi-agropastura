import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/db/local_database.dart';
import '../../core/format.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../work/field_work_controller.dart';
import 'ops_forms.dart';
import 'ops_labels.dart';

/// The vaccination due list from the last sync, readable offline. Dates and states are the server's;
/// the phone works out none.
class VaccinationDueScreen extends ConsumerStatefulWidget {
  const VaccinationDueScreen({super.key});

  @override
  ConsumerState<VaccinationDueScreen> createState() => _VaccinationDueScreenState();
}

class _VaccinationDueScreenState extends ConsumerState<VaccinationDueScreen> {
  final Set<String> _selected = <String>{};

  static String _rowKey(Map<String, Object?> row) =>
      '${row['disease']}:${row['animalId'] ?? row['groupId']}';

  static bool _actionable(Map<String, Object?> row) {
    final state = '${row['state']}';
    return state != 'UP_TO_DATE' && state != 'POSTPONED';
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final due = work.vaccinationDue;
    final active = due?['activeDiseases'] as List<Object?>? ?? const [];
    final rows = (due?['rows'] as List<Object?>? ?? const [])
        .map((e) => Map<String, Object?>.from(e! as Map))
        .toList();
    final actionableKeys = rows.where(_actionable).map(_rowKey).toSet();
    final allSelected =
        actionableKeys.isNotEmpty && actionableKeys.every(_selected.contains);
    final notice = due == null
        ? l10n.vaccinationNotDownloaded
        : active.isEmpty
        ? l10n.vaccinationNoSchedule
        : rows.isEmpty
        ? l10n.vaccinationNoAnimals
        : null;

    return Scaffold(
      appBar: AppBar(
        title: Text(l10n.alertTitleVaccinationDue),
        actions: [
          if (actionableKeys.isNotEmpty)
            TextButton(
              onPressed: () => setState(() {
                if (allSelected) {
                  _selected.clear();
                } else {
                  _selected
                    ..clear()
                    ..addAll(actionableKeys);
                }
              }),
              child: Text(
                allSelected
                    ? l10n.vaccinationClearSelection
                    : l10n.vaccinationSelectAll,
              ),
            ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: ref.read(fieldWorkProvider.notifier).sync,
        child: ListView.builder(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.all(AppSpace.screen),
          itemCount: 1 + (notice == null ? rows.length : 1),
          itemBuilder: (context, i) {
            if (i == 0) {
              return due == null
                  ? const SizedBox.shrink()
                  : _header(context, l10n, due, _selected.length);
            }
            if (notice != null) {
              return EmptyState(icon: Icons.vaccines_outlined, message: notice);
            }
            final row = rows[i - 1];
            final key = _rowKey(row);
            return _DueRow(
              row,
              work.records,
              selected: _selected.contains(key),
              onToggle: _actionable(row)
                  ? (checked) => setState(() {
                        if (checked) {
                          _selected.add(key);
                        } else {
                          _selected.remove(key);
                        }
                      })
                  : null,
            );
          },
        ),
      ),
    );
  }

  Widget _header(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> due,
    int selectedCount,
  ) {
    final synced = DateTime.tryParse('${due['syncedAt']}')?.toLocal();
    final time = synced == null
        ? null
        : MaterialLocalizations.of(
            context,
          ).formatTimeOfDay(TimeOfDay.fromDateTime(synced), alwaysUse24HourFormat: true);
    final shortfall = due['shortfallDoses'] as num?;
    final required = due['requiredDoses'] as num?;
    return Padding(
      padding: const EdgeInsets.only(bottom: AppSpace.gap),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (due['asOf'] case final String asOf)
            Text(
              l10n.vaccinationAsOf(formatDay(l10n.localeName, asOf)),
              style: Theme.of(context).textTheme.titleSmall,
            ),
          Text(
            synced == null
                ? l10n.syncNeverSynced
                : l10n.syncLastSynced('${formatDay(l10n.localeName, synced.toIso8601String())} $time'),
            style: TextStyle(color: context.colors.secondary),
          ),
          if (selectedCount > 0 ||
              (required != null && required > 0) ||
              (shortfall != null && shortfall > 0)) ...[
            const SizedBox(height: 6),
            Wrap(
              spacing: 8,
              runSpacing: 6,
              children: [
                if (selectedCount > 0)
                  StatusChip(
                    label: l10n.vaccinationSelectedCount(selectedCount),
                    tone: Tone.info,
                  ),
                if (required != null && required > 0)
                  StatusChip(
                    label: l10n.vaccinationDemandBadge(
                      formatNumber(l10n.localeName, required),
                    ),
                    tone: Tone.info,
                  ),
                if (shortfall != null && shortfall > 0)
                  StatusChip(
                    label: l10n.vaccinationShortfallBadge(
                      formatNumber(l10n.localeName, shortfall),
                    ),
                    tone: Tone.warning,
                  ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _DueRow extends StatelessWidget {
  const _DueRow(
    this.row,
    this.records, {
    required this.selected,
    this.onToggle,
  });

  final Map<String, Object?> row;
  final List<SyncRecord> records;
  final bool selected;
  final ValueChanged<bool>? onToggle;

  (String, Tone) _state(AppLocalizations l10n) => switch (row['state']) {
    'OVERDUE' => (l10n.vaccinationOverdue, Tone.critical),
    'PARTLY_DONE' => (l10n.vaccinationPartlyDone, Tone.warning),
    'DUE_SOON' => (l10n.vaccinationDueSoon, Tone.warning),
    'POSTPONED' => (l10n.vaccinationPostponed, Tone.info),
    'UP_TO_DATE' => (l10n.vaccinationUpToDate, Tone.ok),
    _ => (l10n.vaccinationUnknown, Tone.neutral),
  };

  /// Why the date is missing or uncertain, or null.
  String? _reason(AppLocalizations l10n) => switch (row['missing']) {
    'birthDate' => l10n.vaccinationNoBirthDate,
    'dam' => l10n.vaccinationNoDam,
    'history' => l10n.vaccinationNoHistory,
    // the server gives untagged heads no date when only some of them have a known history
    null =>
      row['dueOn'] == null && row['animalId'] == null ? l10n.vaccinationSomeUnknown : null,
    _ => l10n.vaccinationFactsMissing,
  };

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final (stateLabel, tone) = _state(l10n);
    final reason = _reason(l10n);
    final needed = row['needed'] as num? ?? 0;
    String day(Object? iso) => formatDay(l10n.localeName, '$iso');
    String count(Object? n) => formatNumber(l10n.localeName, n as num? ?? 0);

    return BumiCard(
      accentColor: tone.color(context),
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              if (onToggle != null)
                Checkbox(
                  value: selected,
                  onChanged: (v) => onToggle?.call(v ?? false),
                ),
              Expanded(
                child: Text(
                  '${row['tag'] ?? l10n.vaccinationUntagged} · ${row['groupName']}',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
            ],
          ),
          Text(opsOptionLabel(l10n, '${row['disease']}')),
          if (row['dose'] case final String dose)
            Text('${l10n.opsFieldDose}: ${opsOptionLabel(l10n, dose)}'),
          if (row['dueOn'] case final dueOn?) Text('${l10n.vaccinationDueOn}: ${day(dueOn)}'),
          if (row['postponedUntil'] case final until?)
            Text(l10n.vaccinationPostponedUntil(day(until))),
          if (needed > 0) Text(l10n.vaccinationHeads(count(row['covered']), count(needed))),
          if (reason != null) Text(reason, style: TextStyle(color: context.colors.secondary)),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 6,
            children: [
              StatusChip(label: stateLabel, tone: tone),
              if (shotWaiting(records, row))
                StatusChip(
                  label: l10n.vaccinationQueued,
                  tone: Tone.info,
                  icon: Icons.cloud_upload_outlined,
                ),
            ],
          ),
        ],
      ),
    );
  }
}
