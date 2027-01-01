import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';
import '../../core/sync/sync_engine.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_skeleton.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

/// Offline-capable backup-power readiness screen (record-only, zero switching).
class BackupPowerScreen extends ConsumerWidget {
  const BackupPowerScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final session = ref.watch(sessionControllerProvider);
    final work = ref.watch(fieldWorkProvider);
    final overview = work.backupPowerOverview;
    final pendingDrills = work.records
        .where((r) => r.recordType == backupPowerDrillType && r.syncStatus != 'conflict')
        .toList();

    return Scaffold(
      appBar: AppBar(title: Text(l10n.backupPowerTitle)),
      body: RefreshIndicator(
        onRefresh: () => ref.read(fieldWorkProvider.notifier).sync(),
        child: overview == null &&
                session.lastSyncedAt == null &&
                session.isOnline &&
                !session.syncFailed
            ? ListView(
                padding: const EdgeInsets.all(AppSpace.screen),
                children: [BumiCardSkeletonList(label: l10n.uiLoading)],
              )
            : BackupPowerBody(
                overview: overview,
                pendingDrillsCount: pendingDrills.length,
                pendingGeneratorIds: {
                  for (final r in pendingDrills)
                    if (r.payload['body'] is Map &&
                        (r.payload['body'] as Map)['generatorEquipmentId'] is String)
                      (r.payload['body'] as Map)['generatorEquipmentId'] as String,
                },
                onSubmitDrill: (body) =>
                    ref.read(fieldWorkProvider.notifier).queueBackupPowerDrill(body),
              ),
      ),
    );
  }
}

class BackupPowerBody extends StatelessWidget {
  const BackupPowerBody({
    super.key,
    required this.overview,
    required this.onSubmitDrill,
    this.pendingDrillsCount = 0,
    this.pendingGeneratorIds = const {},
  });

  final Map<String, Object?>? overview;
  final Future<void> Function(Map<String, Object?> body) onSubmitDrill;
  final int pendingDrillsCount;
  final Set<String> pendingGeneratorIds;

  Tone _tone(Object? status) => switch (status) {
        'ready' || 'ok' || 'pass' || 'operational' => Tone.ok,
        'critical' || 'empty' || 'failed_last' || 'fail' || 'under_repair' => Tone.critical,
        'retired' => Tone.neutral,
        _ => Tone.warning,
      };

  String _statusLabel(AppLocalizations l10n, Object? status) => switch (status) {
        'ready' => l10n.backupPowerStatusReady,
        'critical' => l10n.backupPowerStatusCritical,
        'retired' => l10n.backupPowerStatusRetired,
        _ => l10n.backupPowerStatusWarning,
      };

  String _drillLabel(AppLocalizations l10n, Object? status) => switch (status) {
        'ok' => l10n.backupPowerDrillOk,
        'due_soon' => l10n.backupPowerDrillDueSoon,
        'overdue' => l10n.backupPowerDrillOverdue,
        'issues_last' => l10n.backupPowerDrillIssues,
        'failed_last' => l10n.backupPowerDrillFailed,
        _ => l10n.backupPowerNeverDrilled,
      };

  String _assetTypeLabel(AppLocalizations l10n, Object? type) => switch (type) {
        'cold_room' => l10n.backupPowerAssetColdRoom,
        'water_unit' => l10n.backupPowerAssetWaterUnit,
        _ => l10n.backupPowerAssetPump,
      };

  String _fmtNum(BuildContext context, Object? raw, String Function(String) wrap) {
    final v = raw is num ? raw : num.tryParse('${raw ?? ''}');
    if (v == null) return '—';
    return wrap(formatNumber(AppLocalizations.of(context)!.localeName, v));
  }

  void _openGeneratorSheet(BuildContext context, Map<String, Object?> gen) {
    final l10n = AppLocalizations.of(context)!;
    final linked = (gen['linkedAssets'] as List? ?? const [])
        .whereType<Map>()
        .map((e) => Map<String, Object?>.from(e))
        .toList();
    final retired = gen['equipmentStatus'] == 'retired';

    showBumiSheet<void>(
      context,
      builder: (sheetCtx) => BumiBottomSheet(
        title: '${gen['code']} · ${gen['name']}',
        subtitle: gen['location'] as String?,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              l10n.backupPowerLinkedAssets(linked.length),
              style: Theme.of(context).textTheme.titleSmall,
            ),
            const SizedBox(height: 8),
            if (linked.isEmpty)
              Text(
                l10n.backupPowerNoLinkedAssets,
                style: TextStyle(color: context.colors.secondary),
              )
            else
              for (final a in linked)
                Padding(
                  padding: const EdgeInsets.only(bottom: 6),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text('${a['assetCode'] ?? ''} · ${a['assetName'] ?? ''}'),
                      ),
                      Text(
                        _assetTypeLabel(l10n, a['assetType']),
                        style: TextStyle(color: context.colors.secondary),
                      ),
                    ],
                  ),
                ),
            if (!retired) ...[
              const SizedBox(height: 16),
              FilledButton.icon(
                icon: const Icon(Icons.fact_check_outlined),
                label: Text(l10n.backupPowerLogDrill),
                onPressed: () {
                  Navigator.of(sheetCtx).pop();
                  _openDrillSheet(context, gen, linked);
                },
              ),
            ],
          ],
        ),
      ),
    );
  }

  void _openDrillSheet(
    BuildContext context,
    Map<String, Object?> gen,
    List<Map<String, Object?>> linked,
  ) {
    showBumiSheet<void>(
      context,
      builder: (sheetCtx) => _DrillFormSheet(
        generator: gen,
        linkedAssets: linked,
        onSubmit: (body) async {
          await onSubmitDrill(body);
          if (sheetCtx.mounted) Navigator.of(sheetCtx).pop();
          if (context.mounted) {
            final l10n = AppLocalizations.of(context)!;
            ScaffoldMessenger.of(context)
                .showSnackBar(SnackBar(content: Text(l10n.backupPowerDrillQueued)));
          }
        },
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final generators = (overview?['generators'] as List? ?? const [])
        .whereType<Map>()
        .map((e) => Map<String, Object?>.from(e))
        .toList();
    final linkable = (overview?['linkableAssets'] as List? ?? const [])
        .whereType<Map>()
        .map((e) => Map<String, Object?>.from(e))
        .toList();
    final unlinkedCritical = linkable
        .where((a) => a['linked'] != true && a['criticalPriority'] == true)
        .toList();

    return ListView(
      padding: const EdgeInsets.all(AppSpace.screen),
      physics: const AlwaysScrollableScrollPhysics(),
      children: [
        BumiCard(
          accentColor: context.colors.warning,
          padding: const EdgeInsets.all(12),
          child: Text(
            l10n.backupPowerAdvisory,
            style: TextStyle(color: context.colors.secondary),
          ),
        ),
        if (pendingDrillsCount > 0) ...[
          const SizedBox(height: AppSpace.gap),
          StatusChip(
            label: '${l10n.backupPowerPendingDrill}: $pendingDrillsCount',
            tone: Tone.warning,
            showDot: true,
          ),
        ],
        if (unlinkedCritical.isNotEmpty) ...[
          const SizedBox(height: AppSpace.gap),
          BumiCard(
            accentColor: context.colors.critical,
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.backupPowerUnlinkedCount(unlinkedCritical.length),
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 6),
                Text(
                  unlinkedCritical
                      .map((a) => '${a['code']} · ${a['name']}')
                      .join(', '),
                  style: TextStyle(color: context.colors.secondary),
                ),
              ],
            ),
          ),
        ],
        const SizedBox(height: AppSpace.gap),
        if (generators.isEmpty)
          EmptyState(icon: Icons.bolt_outlined, message: l10n.backupPowerEmpty),
        for (final g in generators) ...[
          _buildGeneratorCard(context, l10n, g),
          const SizedBox(height: 8),
        ],
      ],
    );
  }

  Widget _buildGeneratorCard(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, Object?> g,
  ) {
    final id = g['equipmentId'] as String? ?? '';
    final linked = (g['linkedAssets'] as List? ?? const [])
        .whereType<Map>()
        .toList();
    final sharedCount = (g['sharedFuelGeneratorCount'] as num?)?.toInt() ?? 0;
    final sharedIncomplete = g['sharedPoolIncomplete'] == true;
    final overload = g['overloadWarning'] == true;
    final readiness = g['readinessStatus'];
    final drillStatus = g['drillStatus'];
    final hasPending = pendingGeneratorIds.contains(id);

    return BumiCard(
      accentColor: switch (readiness) {
        'ready' => context.colors.ok,
        'critical' => context.colors.critical,
        'retired' => context.colors.muted,
        _ => context.colors.warning,
      },
      padding: const EdgeInsets.all(14),
      onTap: () => _openGeneratorSheet(context, g),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  '${g['code']} · ${g['name']}',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
              StatusChip(
                label: _statusLabel(l10n, readiness),
                tone: _tone(readiness),
                showDot: true,
              ),
            ],
          ),
          if (g['location'] != null) ...[
            const SizedBox(height: 2),
            Text(
              '${g['location']}',
              style: TextStyle(color: context.colors.secondary),
            ),
          ],
          const SizedBox(height: 8),
          Wrap(
            spacing: 12,
            runSpacing: 4,
            children: [
              Text(
                '${l10n.backupPowerFuelLabel}: ${_fmtNum(context, g['effectiveFuelL'], l10n.backupPowerLitresValue)}',
              ),
              Text(
                '${l10n.backupPowerRuntimeLabel}: ${_fmtNum(context, g['standaloneRuntimeHours'], l10n.backupPowerHoursValue)}',
              ),
              if (sharedCount > 1)
                Text(
                  '${l10n.backupPowerSharedRuntimeLabel}: ${_fmtNum(context, g['sharedPoolRuntimeHours'], l10n.backupPowerHoursValue)}',
                ),
            ],
          ),
          if (sharedIncomplete) ...[
            const SizedBox(height: 4),
            Text(
              l10n.backupPowerSharedIncomplete,
              style: TextStyle(color: context.colors.warningDark, fontSize: 12),
            ),
          ],
          if (overload) ...[
            const SizedBox(height: 4),
            Text(
              l10n.backupPowerOverload,
              style: TextStyle(color: context.colors.criticalDark, fontSize: 12),
            ),
          ],
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 6,
            children: [
              StatusChip(
                label: _drillLabel(l10n, drillStatus),
                tone: _tone(drillStatus),
              ),
              StatusChip(
                label: l10n.backupPowerLinkedAssets(linked.length),
                tone: Tone.neutral,
              ),
              if (hasPending)
                StatusChip(
                  label: l10n.backupPowerPendingDrill,
                  tone: Tone.warning,
                ),
            ],
          ),
        ],
      ),
    );
  }
}

class _DrillFormSheet extends StatefulWidget {
  const _DrillFormSheet({
    required this.generator,
    required this.linkedAssets,
    required this.onSubmit,
  });

  final Map<String, Object?> generator;
  final List<Map<String, Object?>> linkedAssets;
  final Future<void> Function(Map<String, Object?> body) onSubmit;

  @override
  State<_DrillFormSheet> createState() => _DrillFormSheetState();
}

class _DrillFormSheetState extends State<_DrillFormSheet> {
  final _formKey = GlobalKey<FormState>();
  final _transferSec = TextEditingController();
  final _durationMin = TextEditingController();
  final _loadKw = TextEditingController();
  final _fuelBefore = TextEditingController();
  final _fuelAfter = TextEditingController();
  final _issues = TextEditingController();
  final _notes = TextEditingController();

  String _outcome = 'pass';
  late Set<String> _selectedKeys;
  String? _error;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _selectedKeys = {
      for (final a in widget.linkedAssets) '${a['assetType']}:${a['assetId']}',
    };
  }

  @override
  void dispose() {
    _transferSec.dispose();
    _durationMin.dispose();
    _loadKw.dispose();
    _fuelBefore.dispose();
    _fuelAfter.dispose();
    _issues.dispose();
    _notes.dispose();
    super.dispose();
  }

  num? _optNum(TextEditingController c) {
    final s = c.text.trim();
    if (s.isEmpty) return null;
    return num.tryParse(s);
  }

  int? _optInt(TextEditingController c) => _optNum(c)?.toInt();

  Future<void> _submit() async {
    final l10n = AppLocalizations.of(context)!;
    if (!_formKey.currentState!.validate()) return;

    final before = _optNum(_fuelBefore);
    final after = _optNum(_fuelAfter);
    if (before != null && after != null && after > before) {
      setState(() => _error = l10n.backupPowerFuelOrderError);
      return;
    }
    final issuesText = _issues.text.trim();
    if (_outcome != 'pass' && issuesText.isEmpty) {
      setState(() => _error = l10n.backupPowerIssuesRequired);
      return;
    }

    setState(() {
      _saving = true;
      _error = null;
    });
    final testedAssets = [
      for (final a in widget.linkedAssets)
        if (_selectedKeys.contains('${a['assetType']}:${a['assetId']}'))
          {
            'assetType': a['assetType'],
            'assetId': a['assetId'],
            'code': a['assetCode'],
            'name': a['assetName'],
          },
    ];
    try {
      await widget.onSubmit({
        'generatorEquipmentId': widget.generator['equipmentId'],
        'drillAt': DateTime.now().toUtc().toIso8601String(),
        'outcome': _outcome,
        'transferTimeSec': _optInt(_transferSec),
        'durationMin': _optInt(_durationMin),
        'loadTestedKw': _optNum(_loadKw),
        'fuelLevelBeforeL': before,
        'fuelLevelAfterL': after,
        'testedAssets': testedAssets,
        'issuesFound': issuesText.isEmpty ? null : issuesText,
        'notes': _notes.text.trim().isEmpty ? null : _notes.text.trim(),
      });
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return BumiBottomSheet(
      title: l10n.backupPowerLogDrill,
      subtitle: '${widget.generator['code']} · ${widget.generator['name']}',
      child: Form(
        key: _formKey,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (_error != null) ...[
              Text(_error!, style: TextStyle(color: context.colors.criticalDark)),
              const SizedBox(height: 8),
            ],
            DropdownButtonFormField<String>(
              initialValue: _outcome,
              decoration: InputDecoration(labelText: l10n.backupPowerLastDrill),
              items: [
                DropdownMenuItem(value: 'pass', child: Text(l10n.backupPowerOutcomePass)),
                DropdownMenuItem(
                  value: 'pass_with_issues',
                  child: Text(l10n.backupPowerOutcomeIssues),
                ),
                DropdownMenuItem(value: 'fail', child: Text(l10n.backupPowerOutcomeFail)),
              ],
              onChanged: (v) {
                if (v != null) setState(() => _outcome = v);
              },
            ),
            const SizedBox(height: 10),
            TextFormField(
              controller: _transferSec,
              keyboardType: TextInputType.number,
              decoration: InputDecoration(labelText: l10n.backupPowerTransferSec),
            ),
            const SizedBox(height: 10),
            TextFormField(
              controller: _durationMin,
              keyboardType: TextInputType.number,
              decoration: InputDecoration(labelText: l10n.backupPowerDurationMin),
            ),
            const SizedBox(height: 10),
            TextFormField(
              controller: _loadKw,
              keyboardType: const TextInputType.numberWithOptions(decimal: true),
              decoration: InputDecoration(labelText: l10n.backupPowerLoadKw),
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                Expanded(
                  child: TextFormField(
                    controller: _fuelBefore,
                    keyboardType: const TextInputType.numberWithOptions(decimal: true),
                    decoration: InputDecoration(labelText: l10n.backupPowerFuelBefore),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: TextFormField(
                    controller: _fuelAfter,
                    keyboardType: const TextInputType.numberWithOptions(decimal: true),
                    decoration: InputDecoration(labelText: l10n.backupPowerFuelAfter),
                  ),
                ),
              ],
            ),
            if (widget.linkedAssets.isNotEmpty) ...[
              const SizedBox(height: 12),
              Text(
                l10n.backupPowerTestedAssets,
                style: Theme.of(context).textTheme.labelLarge,
              ),
              const SizedBox(height: 6),
              Wrap(
                spacing: 6,
                runSpacing: 4,
                children: [
                  for (final a in widget.linkedAssets)
                    FilterChip(
                      label: Text('${a['assetCode'] ?? ''}'),
                      selected: _selectedKeys.contains('${a['assetType']}:${a['assetId']}'),
                      onSelected: (selected) {
                        final key = '${a['assetType']}:${a['assetId']}';
                        setState(() {
                          if (selected) {
                            _selectedKeys.add(key);
                          } else {
                            _selectedKeys.remove(key);
                          }
                        });
                      },
                    ),
                ],
              ),
            ],
            const SizedBox(height: 10),
            TextFormField(
              controller: _issues,
              maxLines: 2,
              decoration: InputDecoration(labelText: l10n.backupPowerIssuesFound),
              validator: (v) {
                if (_outcome != 'pass' && (v == null || v.trim().isEmpty)) {
                  return l10n.backupPowerIssuesRequired;
                }
                return null;
              },
            ),
            const SizedBox(height: 10),
            TextFormField(
              controller: _notes,
              maxLines: 2,
              decoration: InputDecoration(labelText: l10n.backupPowerNotes),
            ),
            const SizedBox(height: 16),
            FilledButton(
              onPressed: _saving ? null : _submit,
              child: Text(l10n.backupPowerSaveDrill),
            ),
          ],
        ),
      ),
    );
  }
}

