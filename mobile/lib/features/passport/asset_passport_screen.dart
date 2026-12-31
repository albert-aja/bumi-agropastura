import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/format.dart';
import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_milestone_list.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import '../care/care_cue.dart';
import '../care/care_cue_banner.dart';
import '../care/mother_badges.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

/// Read-only Single-Page Asset Passport screen (`/passport/:type/:id`).
/// Falls back to cached local master data with an explicit offline notice when offline.
class AssetPassportScreen extends ConsumerStatefulWidget {
  const AssetPassportScreen({
    super.key,
    required this.assetType,
    required this.assetId,
  });

  final String assetType;
  final String assetId;

  @override
  ConsumerState<AssetPassportScreen> createState() =>
      _AssetPassportScreenState();
}

class _AssetPassportScreenState extends ConsumerState<AssetPassportScreen> {
  Map<String, dynamic>? _data;
  bool _loading = true;
  bool _offlineFallback = false;
  String? _error;

  static const _tabular = [FontFeature.tabularFigures()];

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final farmId = ref.read(sessionControllerProvider).activeFarmId;
    if (farmId == null || farmId.isEmpty) {
      setState(() {
        _loading = false;
        _offlineFallback = true;
      });
      return;
    }
    setState(() {
      _loading = true;
      _error = null;
      _offlineFallback = false;
    });
    try {
      final api = ref.read(sessionControllerProvider.notifier).apiClient;
      final normalized = widget.assetType == 'group' ? 'herd' : widget.assetType;
      final res = await api.fetchAssetPassport(farmId, normalized, widget.assetId);
      if (!mounted) return;
      setState(() {
        _data = res;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      final cached = _lookupCached(ref.read(fieldWorkProvider));
      setState(() {
        _loading = false;
        if (cached != null) {
          _data = cached;
          _offlineFallback = true;
        } else {
          _error = e.toString();
        }
      });
    }
  }

  Map<String, dynamic>? _lookupCached(FieldWorkState work) {
    Map<String, Object?>? find(List<Map<String, Object?>> list) =>
        list.where((e) => e['id'] == widget.assetId).firstOrNull;
    final norm = widget.assetType == 'group' ? 'herd' : widget.assetType;
    final hit = switch (norm) {
      'block' => find(work.blocks),
      'zone' => find(work.zones),
      'herd' => find(work.groups),
      'animal' => find(work.animals),
      _ => null,
    };
    final cachedCare = work.careCases
        .where((c) =>
            (norm == 'animal' && c['animalId'] == widget.assetId) ||
            (norm == 'herd' && c['groupId'] == widget.assetId))
        .map((c) => {
              'caseId': c['id'],
              'conditionName': c['conditionName'],
              'severity': c['severity'],
              'status': c['status'],
              'isolationRequired': c['isolationRequired'],
              'careInstructions': c['careInstructions'],
              'openedOn': c['openedOn'],
              'withdrawalUntilDate': c['withdrawalUntilDate'],
              'workOrderId': c['workOrderId'],
              'workOrderStatus': c['workOrderStatus'],
            })
        .toList();
    final cue = activeCues(work.careCues, DateTime.now())
        .where((c) => c.subjectId == widget.assetId && careCueTexts.containsKey(c.code))
        .firstOrNull;
    if (hit == null && cachedCare.isEmpty && cue == null) return null;
    return {
      'assetType': norm,
      'assetId': widget.assetId,
      'code': hit?['code'] ?? hit?['tag'],
      'name': hit?['name'] ?? hit?['tag'] ?? cue?.subjectLabel,
      'status': 'active',
      'activeProfileName': hit?['species'] ?? hit?['cropCode'],
      'isPlaceholder': false,
      'farmLocalTime': '',
      'lineage': const <dynamic>[],
      'recentEvents': const <dynamic>[],
      'growthCurve': const <dynamic>[],
      'activeHolds': const <dynamic>[],
      'costRollup': null,
      'linkedLots': const <dynamic>[],
      'activeCareCases': cachedCare,
      if (norm == 'animal') 'motherState': hit?['motherState'],
      'milestones': const <dynamic>[],
    };
  }

  String _typeLabel(AppLocalizations l10n, String type) => switch (type) {
    'block' => l10n.passportTypeBlock,
    'zone' => l10n.passportTypeZone,
    'animal' => l10n.passportTypeAnimal,
    'herd' || 'group' => l10n.passportTypeHerd,
    'water_unit' => l10n.passportTypeWaterUnit,
    _ => type,
  };

  String _holdLabel(AppLocalizations l10n, String? key) => switch (key) {
    'passport.hold.phi' => l10n.passportHoldPhi,
    'passport.hold.phiConflict' => l10n.passportHoldPhiConflict,
    'passport.hold.retroPhi' => l10n.passportHoldRetroPhi,
    'passport.hold.withdrawal' => l10n.passportHoldWithdrawal,
    'passport.hold.quarantine' => l10n.passportHoldQuarantine,
    'passport.hold.qa' => l10n.passportHoldQa,
    _ => l10n.passportHoldQuarantine,
  };

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colors = context.colors;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.passportTitle)),
      body: RefreshIndicator(
        onRefresh: _load,
        child: _loading
            ? const Center(child: CircularProgressIndicator())
            : _data == null
                ? ListView(
                    padding: const EdgeInsets.all(16),
                    children: [
                      BumiCard(
                        padding: const EdgeInsets.all(16),
                        child: Text(
                          _error ?? l10n.passportUnavailable,
                          style: TextStyle(fontSize: 14, color: colors.text),
                        ),
                      ),
                    ],
                  )
                : _buildBody(context, l10n, _data!),
      ),
    );
  }

  Widget _buildBody(
    BuildContext context,
    AppLocalizations l10n,
    Map<String, dynamic> data,
  ) {
    final colors = context.colors;
    final holds = (data['activeHolds'] as List?) ?? const [];
    final careCases = (data['activeCareCases'] as List?) ?? const [];
    final milestones = (data['milestones'] as List?) ?? const [];
    final curve = (data['growthCurve'] as List?) ?? const [];
    final lots = (data['linkedLots'] as List?) ?? const [];
    final events = (data['recentEvents'] as List?) ?? const [];
    final lineage = (data['lineage'] as List?) ?? const [];
    final newborns = (data['newborns'] as List?) ?? const [];
    final cost = data['costRollup'] as Map<String, dynamic>?;
    final code = (data['code'] as String?) ?? '';
    final name = (data['name'] as String?) ?? '';
    final assetType = (data['assetType'] as String?) ?? widget.assetType;
    final profileName = data['activeProfileName'] as String?;

    final work = ref.watch(fieldWorkProvider);
    final cues = activeCues(work.careCues, DateTime.now(), subjectId: widget.assetId);

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        if (_offlineFallback) ...[
          BumiCard(
            padding: const EdgeInsets.all(12),
            child: Row(
              children: [
                Icon(Icons.cloud_off, size: 18, color: colors.warning),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    l10n.passportOfflineNotice,
                    style: TextStyle(fontSize: 13, color: colors.warningDark),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
        ],
        if (careCases.isNotEmpty) ...[
          _ActiveCareBanner(careCases: careCases),
          const SizedBox(height: 12),
        ],
        if (cues.isNotEmpty || widget.assetType == 'zone') ...[
          CareCueBanner(
            cues: cues,
            asOf: work.careCuesAt,
            zone: widget.assetType == 'zone',
            spray: work.sprayInfo,
          ),
          const SizedBox(height: 12),
        ],
        if (milestones.isNotEmpty) ...[
          BumiMilestoneList(
            milestones: milestones,
            title: l10n.passportMilestonesTitle,
          ),
          const SizedBox(height: 12),
        ],
        // 1. Header & hold status
        BumiCard(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 8,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  BumiStatusBadge(
                    label: _typeLabel(l10n, assetType),
                    tone: Tone.neutral,
                  ),
                  // offline the holds are unknown, which is not the same as clear
                  if (!_offlineFallback)
                    BumiStatusBadge(
                      label: holds.isNotEmpty
                          ? l10n.passportHoldsActive(holds.length)
                          : l10n.passportClear,
                      tone: holds.isNotEmpty ? Tone.critical : Tone.ok,
                    ),
                  ...motherBadges(l10n, data['motherState']),
                ],
              ),
              const SizedBox(height: 10),
              Text(
                code.isNotEmpty ? code : (name.isNotEmpty ? name : '—'),
                style: Theme.of(context).textTheme.headlineSmall?.copyWith(
                  fontFeatures: _tabular,
                ),
              ),
              if (name.isNotEmpty && name != code)
                Text(
                  name,
                  style: TextStyle(fontSize: 14, color: colors.muted),
                ),
              if (profileName != null && profileName.isNotEmpty) ...[
                const SizedBox(height: 4),
                Text(
                  profileName,
                  style: TextStyle(fontSize: 13, color: colors.muted),
                ),
              ],
            ],
          ),
        ),
        const SizedBox(height: 12),

        // 2. Yield / Growth summary
        BumiCard(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                l10n.passportCurveTitle,
                style: Theme.of(context).textTheme.titleSmall,
              ),
              const SizedBox(height: 8),
              if (curve.length < 2)
                Text(
                  l10n.passportCurveEmpty,
                  style: TextStyle(
                    fontSize: 13,
                    color: colors.muted,
                    fontFeatures: _tabular,
                  ),
                )
              else
                Builder(
                  builder: (_) {
                    final latest = curve.last as Map<String, dynamic>;
                    final val = latest['value'] as num?;
                    final unit = (latest['unit'] as String?) ?? '';
                    final date = (latest['date'] as String?) ?? '';
                    final metric = (latest['metricLabel'] as String?) ?? '';
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          val == null
                              ? '—'
                              : '${formatNumber(l10n.localeName, val)} $unit',
                          style: Theme.of(context)
                              .textTheme
                              .titleLarge
                              ?.copyWith(fontFeatures: _tabular),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          '$metric · ${date.isEmpty ? '—' : formatDay(l10n.localeName, date)}',
                          style: TextStyle(
                            fontSize: 12,
                            color: colors.muted,
                            fontFeatures: _tabular,
                          ),
                        ),
                      ],
                    );
                  },
                ),
            ],
          ),
        ),
        const SizedBox(height: 12),

        // 3. Active Holds & Compliance
        if (!_offlineFallback) BumiCard(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                l10n.passportHoldsTitle,
                style: Theme.of(context).textTheme.titleSmall,
              ),
              const SizedBox(height: 8),
              if (holds.isEmpty)
                Text(
                  l10n.passportHoldsNone,
                  style: TextStyle(fontSize: 13, color: colors.muted),
                )
              else
                for (final raw in holds)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 6),
                    child: Text(
                      () {
                        final h = raw as Map<String, dynamic>;
                        final label = _holdLabel(l10n, h['labelKey'] as String?);
                        final detail = h['detail'] as String?;
                        final until = h['holdUntil'] as String?;
                        final parts = <String>[
                          label,
                          if (detail != null && detail.isNotEmpty) detail,
                          if (until != null && until.isNotEmpty)
                            formatDay(l10n.localeName, until),
                        ];
                        return '• ${parts.join(' · ')}';
                      }(),
                      style: TextStyle(
                        fontSize: 13,
                        color: colors.criticalDark,
                        fontFeatures: _tabular,
                      ),
                    ),
                  ),
            ],
          ),
        ),
        const SizedBox(height: 12),

        // 4. Cost Rollup (shown strictly only when backend provides it)
        if (cost != null) ...[
          BumiCard(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.passportCostTitle,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 8),
                _kvRow(
                  l10n.passportUnitCost,
                  cost['unitCostPerKg'] as num?,
                  l10n.localeName,
                  colors.muted,
                ),
                _kvRow(
                  l10n.passportTotalCost,
                  cost['totalCost'] as num?,
                  l10n.localeName,
                  colors.muted,
                ),
                _kvRow(
                  l10n.passportBreakeven,
                  cost['breakevenPricePerKg'] as num?,
                  l10n.localeName,
                  colors.muted,
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
        ],

        // 5. Linked Lots & Lineage / Events
        BumiCard(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                l10n.passportLotsTitle,
                style: Theme.of(context).textTheme.titleSmall,
              ),
              const SizedBox(height: 8),
              if (lots.isEmpty)
                Text(
                  l10n.passportLotsEmpty,
                  style: TextStyle(fontSize: 13, color: colors.muted),
                )
              else
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    for (final raw in lots)
                      BumiStatusBadge(
                        label: () {
                          final lot = raw as Map<String, dynamic>;
                          final q = lot['quantity'] as num?;
                          final uom = (lot['uomCode'] as String?) ?? '';
                          final qtyStr = q == null
                              ? '—'
                              : formatNumber(l10n.localeName, q);
                          return '${lot['lotCode']} · $qtyStr $uom'.trim();
                        }(),
                        tone: (raw as Map<String, dynamic>)['status'] ==
                                'quarantined'
                            ? Tone.critical
                            : Tone.ok,
                      ),
                  ],
                ),
            ],
          ),
        ),
        if (newborns.isNotEmpty) ...[
          const SizedBox(height: 12),
          BumiCard(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.passportNewbornsTitle,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                for (final raw in newborns.cast<Map<String, dynamic>>())
                  ListTile(
                    contentPadding: EdgeInsets.zero,
                    minTileHeight: 48,
                    title: Text('${raw['tag']}'),
                    subtitle: Text(
                      l10n.passportNewbornAge(
                        '${raw['ageDays']}',
                        formatDay(l10n.localeName, '${raw['bornOn']}'),
                      ),
                    ),
                    trailing: const Icon(Icons.chevron_right),
                    onTap: () => context.push('/passport/animal/${raw['id']}'),
                  ),
              ],
            ),
          ),
        ],
        if (lineage.isNotEmpty) ...[
          const SizedBox(height: 12),
          BumiCard(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.passportLineageTitle,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 8),
                for (final raw in lineage)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 4),
                    child: Text(
                      () {
                        final n = raw as Map<String, dynamic>;
                        final c = (n['code'] as String?) ?? '';
                        final nm = (n['name'] as String?) ?? '';
                        return '• ${n['relation']} · ${c.isNotEmpty ? c : nm}';
                      }(),
                      style: const TextStyle(fontSize: 13),
                    ),
                  ),
              ],
            ),
          ),
        ],
        if (events.isNotEmpty) ...[
          const SizedBox(height: 12),
          BumiCard(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.passportEventsTitle,
                  style: Theme.of(context).textTheme.titleSmall,
                ),
                const SizedBox(height: 8),
                for (final raw in events)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 4),
                    child: Text(
                      () {
                        final ev = raw as Map<String, dynamic>;
                        final sum = (ev['summary'] as String?) ??
                            (ev['eventType'] as String?) ??
                            '—';
                        final val = ev['valueLabel'] as String?;
                        return val != null && val.isNotEmpty
                            ? '• $sum · $val'
                            : '• $sum';
                      }(),
                      style: const TextStyle(
                        fontSize: 13,
                        fontFeatures: _tabular,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }

  Widget _kvRow(String label, num? value, String locale, Color muted) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 2),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Text(label, style: TextStyle(fontSize: 13, color: muted)),
          Text(
            value == null ? '—' : formatNumber(locale, value),
            style: const TextStyle(
              fontSize: 13,
              fontWeight: FontWeight.w600,
              fontFeatures: _tabular,
            ),
          ),
        ],
      ),
    );
  }
}

/// High-contrast read-only care banner displayed when an animal/herd has active care plans.
class _ActiveCareBanner extends StatelessWidget {
  const _ActiveCareBanner({required this.careCases});

  final List<dynamic> careCases;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colors = context.colors;
    final hasCritical = careCases.any(
      (c) => c is Map && c['severity'] == 'critical',
    );
    final accent = hasCritical ? colors.critical : colors.warningDark;
    final tint = hasCritical ? colors.criticalTint : colors.warningTint;

    return Container(
      decoration: BoxDecoration(
        color: tint,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: accent, width: 2),
      ),
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Icon(Icons.warning_amber_rounded, color: accent, size: 22),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  l10n.passportCareBanner,
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w800,
                    color: accent,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 2),
          Text(
            l10n.passportCareLabel,
            style: TextStyle(fontSize: 12, color: colors.muted),
          ),
          const SizedBox(height: 10),
          for (final raw in careCases)
            if (raw is Map) ...[
              _CareBannerItem(item: raw, l10n: l10n),
              const SizedBox(height: 8),
            ],
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton.icon(
              onPressed: () => context.push('/care-guide'),
              icon: const Icon(Icons.menu_book_outlined, size: 18),
              label: Text(l10n.passportCareGuideCta),
            ),
          ),
        ],
      ),
    );
  }
}

class _CareBannerItem extends StatelessWidget {
  const _CareBannerItem({required this.item, required this.l10n});

  final Map<dynamic, dynamic> item;
  final AppLocalizations l10n;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final condition = (item['conditionName'] as String?) ?? '—';
    final severity = (item['severity'] as String?) ?? 'mild';
    final status = (item['status'] as String?) ?? 'active';
    final isolation = item['isolationRequired'] == true;
    final instructions = (item['careInstructions'] as String?) ?? '—';
    final openedOn = item['openedOn'] as String?;
    final withdrawalUntil = item['withdrawalUntilDate'] as String?;
    final workOrderId = item['workOrderId'] as String?;
    final (sevLabel, sevTone) = switch (severity) {
      'critical' => (l10n.needsCareSeverityCritical, Tone.critical),
      'moderate' => (l10n.needsCareSeverityModerate, Tone.warning),
      _ => (l10n.needsCareSeverityMild, Tone.neutral),
    };
    final statusLabel = status == 'recovering'
        ? l10n.needsCareStatusRecovering
        : l10n.needsCareStatusActive;

    return Container(
      padding: const EdgeInsets.all(10),
      decoration: BoxDecoration(
        color: colors.card,
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: colors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: 6,
            runSpacing: 6,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(
                condition,
                style: TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w700,
                  color: colors.text,
                ),
              ),
              BumiStatusBadge(label: sevLabel, tone: sevTone),
              BumiStatusBadge(label: statusLabel, tone: Tone.info),
            ],
          ),
          if (isolation || withdrawalUntil != null || openedOn != null) ...[
            const SizedBox(height: 6),
            Wrap(
              spacing: 6,
              runSpacing: 6,
              children: [
                if (isolation)
                  BumiStatusBadge(
                    label: l10n.needsCareIsolation,
                    tone: Tone.critical,
                  ),
                if (withdrawalUntil != null && withdrawalUntil.isNotEmpty)
                  BumiStatusBadge(
                    label: l10n.needsCareWithdrawalUntil(withdrawalUntil),
                    tone: Tone.warning,
                  ),
                if (openedOn != null && openedOn.isNotEmpty)
                  Text(
                    l10n.passportCareOpenedOn(openedOn),
                    style: TextStyle(fontSize: 12, color: colors.muted),
                  ),
              ],
            ),
          ],
          const SizedBox(height: 8),
          Text(
            instructions,
            style: TextStyle(fontSize: 14, color: colors.text, height: 1.35),
          ),
          if (workOrderId != null && workOrderId.isNotEmpty) ...[
            const SizedBox(height: 8),
            OutlinedButton.icon(
              onPressed: () => context.push('/work/$workOrderId'),
              icon: const Icon(Icons.assignment_outlined, size: 18),
              label: Text(l10n.passportCareOpenWorkOrder),
            ),
          ],
        ],
      ),
    );
  }
}
