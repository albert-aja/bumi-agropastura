/// Offline WhatsApp-ready morning briefing, mirroring the web text format.
/// A section that is not cached or not in scope is null and prints
/// "Unavailable"; an empty one is left out. A missing value prints "—", never 0.
library;

import 'package:intl/intl.dart';

import '../../core/format.dart';
import '../../core/network/api_models.dart';
import '../../core/network/fire_models.dart';
import '../../core/theme/enum_formatter.dart';
import '../../l10n/app_localizations.dart';
import '../alerts/alert_text.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/work_models.dart';
import 'today_logic.dart';

class BriefingInput {
  const BriefingInput({
    required this.farmName,
    required this.date,
    this.zones,
    this.advice = const [],
    this.waterZones,
    this.alerts,
    this.overdue,
    this.missingReadingZones,
    this.missingFeedingHerds,
    this.pendingPlans,
    this.feedShortfalls,
    this.handovers,
  });

  final String farmName;

  /// Farm-local calendar date, `yyyy-MM-dd`.
  final String date;

  /// All cached zones; also resolves the zone code of an alert or work order.
  final List<Map<String, Object?>>? zones;
  final List<Map<String, Object?>> advice;

  /// Zones this account may see water advice for.
  final List<Map<String, Object?>>? waterZones;
  final List<AlertItem>? alerts;
  final List<WorkOrder>? overdue;
  final List<Map<String, Object?>>? missingReadingZones;
  final List<Map<String, Object?>>? missingFeedingHerds;

  final List<Map<String, Object?>>? pendingPlans;
  final List<Map<String, Object?>>? feedShortfalls;
  final List<Map<String, Object?>>? handovers;
}

/// What the phone has cached for [farm]. Before the first full download
/// nothing is known, so every section is null rather than empty.
BriefingInput briefingInput({
  required BootstrapFarm farm,
  required SessionState session,
  required FieldWorkState work,
  required DateTime now,
}) {
  final today = farmLocalDate(now, farm.timezone);
  final synced = session.dataAsOf != null;
  final crop = farm.isModuleEnabled('crop_plantation') || farm.isModuleEnabled('horticulture_hydroponics');
  final livestock = farm.isModuleEnabled('livestock');

  /// Module off: empty (left out). No scope or never downloaded: null.
  List<T>? section<T>(bool enabled, bool scoped, List<T> Function() build) =>
      !enabled ? <T>[] : (scoped && synced ? build() : null);

  final waterZones = section(crop, farm.hasScope('crop') && farm.hasScope('water'), () => work.zones);
  final entries = [...work.records, ...work.sent];
  final needLivestock = livestock;
  final needAqua = farm.isModuleEnabled('aquaculture');
  final feedAllowed = farm.isSupervisorOrAbove &&
      (!needLivestock || farm.hasScope('livestock')) &&
      (!needAqua || farm.hasScope('aquaculture'));

  return BriefingInput(
    farmName: farm.name,
    date: today,
    zones: synced ? work.zones : null,
    advice: work.waterAdvice,
    waterZones: waterZones,
    alerts: synced && farm.hasScope('field_ops') ? session.alerts : null,
    overdue: section(
      farm.isModuleEnabled('field_ops'),
      farm.hasScope('field_ops'),
      () => [
        for (final o in work.orders)
          if (o.isOpen && o.dueDate != null && _day(o.dueDate!).compareTo(today) < 0) o,
      ],
    ),
    missingReadingZones: waterZones == null
        ? null
        : zonesMissingReading(zones: waterZones, advice: work.waterAdvice, records: entries, today: today),
    missingFeedingHerds: section(
      livestock,
      farm.hasScope('livestock'),
      () => herdsMissingFeeding(
        groups: work.groups,
        fed: work.herdFed,
        records: entries,
        today: today,
        timezone: farm.timezone,
      ),
    ),
    pendingPlans: !crop
        ? const []
        : (synced && farm.hasScope('water') ? work.pendingPlans : null),
    feedShortfalls: !(needLivestock || needAqua)
        ? const []
        : (synced && feedAllowed ? work.feedShortfalls : null),
    handovers: synced ? work.handovers : null,
  );
}

String _day(DateTime d) => DateFormat('yyyy-MM-dd', 'en').format(d);

const _severities = ['CRITICAL', 'WARNING', 'INFO'];
const _priorityRank = {'high': 0, 'normal': 1, 'low': 2};

String formatMorningBriefing(AppLocalizations l10n, BriefingInput input) {
  final locale = l10n.localeName;
  String num_(num v, {int? digits}) =>
      digits == null ? formatNumber(locale, v) : formatNumber(locale, v, digits: digits);
  String mm(Object? v) => v is num ? '${num_(v)} mm' : '—';
  String date(String iso) {
    final parsed = DateTime.tryParse(iso);
    return parsed == null ? '—' : DateFormat('d MMM yyyy', locale).format(parsed);
  }

  final codes = {for (final z in input.zones ?? const []) z['id']: '${z['code'] ?? z['name'] ?? ''}'};
  String zoneCode(Map<String, Object?> z) => '${z['code'] ?? z['name'] ?? ''}';

  final open = input.alerts?.where((a) => a.status != 'RESOLVED').toList()
    ?..sort((a, b) {
      final bySeverity = _severities.indexOf(a.severity).compareTo(_severities.indexOf(b.severity));
      if (bySeverity != 0) return bySeverity;
      final byStatus = (a.status == 'OPEN' ? 0 : 1) - (b.status == 'OPEN' ? 0 : 1);
      if (byStatus != 0) return byStatus;
      return (b.lastSeenDate ?? '').compareTo(a.lastSeenDate ?? '');
    });

  final advice = {for (final a in input.advice) a['id']: a};
  final waterZones = input.waterZones;
  // with no recommendation at all, "no zone needs water" would be a guess
  final waterKnown = waterZones != null && waterZones.any((z) => advice[z['id']]?['recommendedMm'] is num);
  final thirsty = waterZones == null || (waterZones.isNotEmpty && !waterKnown)
      ? null
      : [
          for (final z in waterZones)
            if (advice[z['id']]?['recommendedMm'] case final num r when r > 0) z,
        ];
  final noMoisture = [
    for (final z in waterZones ?? const <Map<String, Object?>>[])
      if (advice[z['id']]?['moistureMm'] is! num) z,
  ];

  final overdue = input.overdue == null
      ? null
      : (input.overdue!.toList()
          ..sort((a, b) {
            final byPriority = (_priorityRank[a.priority] ?? 1) - (_priorityRank[b.priority] ?? 1);
            return byPriority != 0 ? byPriority : a.dueDate!.compareTo(b.dueDate!);
          }));

  final missingZones = input.missingReadingZones;
  final missingHerds = input.missingFeedingHerds;
  final missing = [
    if (open == null) l10n.briefingAlertsUnavailable,
    if (noMoisture.isNotEmpty)
      l10n.briefingMissingMoisture(num_(noMoisture.length, digits: 0), noMoisture.map(zoneCode).join(', ')),
    if (missingZones == null) l10n.briefingMissingReading('—', l10n.briefingUnavailable),
    if (missingHerds == null) l10n.briefingMissingFeeding('—', l10n.briefingUnavailable),
    if (missingZones != null && missingZones.isNotEmpty)
      l10n.briefingMissingReading(num_(missingZones.length, digits: 0), missingZones.map(zoneCode).join(', ')),
    if (missingHerds != null && missingHerds.isNotEmpty)
      l10n.briefingMissingFeeding(
        num_(missingHerds.length, digits: 0),
        missingHerds.map((g) => '${g['name'] ?? g['code'] ?? ''}').join(', '),
      ),
  ];

  final lines = [
    '*${l10n.briefingTitle}* — ${input.farmName.trim().isEmpty ? '—' : input.farmName.trim()}',
    date(input.date),
    '',
    '- ${l10n.briefingZones(input.zones == null ? '—' : num_(input.zones!.length, digits: 0))}',
    '- ${l10n.briefingWater(waterKnown ? num_(thirsty!.length, digits: 0) : '—')}',
    '- ${l10n.briefingOpenAlerts(open == null ? '—' : num_(open.length, digits: 0))}',
  ];

  final extras = [thirsty, overdue, input.pendingPlans, input.feedShortfalls, input.handovers];
  if (open != null && open.isEmpty && missing.isEmpty && extras.every((x) => x != null && x.isEmpty)) {
    lines.addAll(['', l10n.briefingAllClear, '', '_${l10n.briefingFooter}_']);
    return lines.join('\n');
  }

  lines.addAll(['', '*${l10n.briefingAlertsHeading}*']);
  if (open == null) {
    lines.add('- ${l10n.briefingAlertsUnavailable}');
  } else if (open.isEmpty) {
    lines.add('- ${l10n.briefingNoAlerts}');
  } else {
    // an unknown severity is listed last rather than dropped
    final severities = {..._severities, ...open.map((a) => a.severity)};
    for (final severity in severities) {
      final group = open.where((a) => a.severity == severity).toList();
      if (group.isEmpty) continue;
      final label = switch (severity) {
        'CRITICAL' => l10n.briefingSeverityCritical,
        'WARNING' => l10n.briefingSeverityWarning,
        'INFO' => l10n.briefingSeverityInfo,
        _ => formatEnumLabel(l10n, severity),
      };
      lines.add('*$label* (${num_(group.length, digits: 0)})');
      for (final a in group) {
        final title = formatEnumLabel(l10n, a.code);
        final detail = alertText(l10n, a);
        final body = detail.isNotEmpty && detail != title ? '$title: $detail' : title;
        final code = codes[a.zoneId];
        lines.add(code == null ? '- $body' : '- $code — $body');
      }
    }
  }

  void section(String heading, List<String>? rows) {
    if (rows != null && rows.isEmpty) return;
    lines.addAll(['', '*$heading*']);
    lines.addAll((rows ?? [l10n.briefingUnavailable]).map((r) => '- $r'));
  }

  section(l10n.briefingZonesHeading, thirsty == null
      ? null
      : [
          for (final z in thirsty)
            l10n.briefingZoneLine(
              z['cropCode'] == null ? zoneCode(z) : '${zoneCode(z)} (${formatEnumLabel(l10n, z['cropCode'] as String)})',
              mm(advice[z['id']]?['recommendedMm']),
              mm(advice[z['id']]?['moistureMm']),
            ),
        ]);
  String planStatusLabel(Object? raw) => switch (raw?.toString()) {
        'suggested' => l10n.briefingPlanStatusSuggested,
        'pending_approval' => l10n.briefingPlanStatusPending,
        final s? when s.isNotEmpty => formatEnumLabel(l10n, s),
        _ => '—',
      };

  String shiftLabel(Object? raw) => switch (raw?.toString()) {
        'morning' => l10n.briefingShiftMorning,
        'afternoon' => l10n.briefingShiftAfternoon,
        'night' => l10n.briefingShiftNight,
        'daily' => l10n.briefingShiftDaily,
        final s? when s.isNotEmpty => formatEnumLabel(l10n, s),
        _ => '—',
      };

  String domainLabel(Object? raw) => switch (raw?.toString()) {
        'all' => l10n.briefingDomainAll,
        'crop' => l10n.briefingDomainCrop,
        'livestock' => l10n.briefingDomainLivestock,
        'aquaculture' => l10n.briefingDomainAquaculture,
        'water' => l10n.briefingDomainWater,
        'inventory' => l10n.briefingDomainInventory,
        'equipment' => l10n.briefingDomainEquipment,
        'field_ops' => l10n.briefingDomainFieldOps,
        final s? when s.isNotEmpty => formatEnumLabel(l10n, s),
        _ => '—',
      };

  section(l10n.briefingPlansHeading, input.pendingPlans == null
      ? null
      : [
          for (final p in input.pendingPlans!)
            l10n.briefingPlanLine(
              codes[p['zoneId']] ?? '${p['zoneCode'] ?? p['zoneName'] ?? '—'}',
              date('${p['planDate'] ?? ''}'),
              mm(p['plannedDepthMm']),
              planStatusLabel(p['status']),
            ),
        ]);
  section(l10n.briefingOverdueHeading, overdue == null
      ? null
      : [
          for (final o in overdue)
            l10n.briefingOverdueLine(
              codes[o.zoneId] == null ? o.title : '${o.title} (${codes[o.zoneId]})',
              date(_day(o.dueDate!)),
              o.priority,
            ),
        ]);
  section(l10n.briefingFeedHeading, input.feedShortfalls == null
      ? null
      : [
          for (final f in input.feedShortfalls!)
            l10n.briefingFeedLine(
              () {
                final name = '${f['name'] ?? ''}'.trim();
                final code = '${f['code'] ?? ''}'.trim();
                if (name.isNotEmpty && code.isNotEmpty && name != code) return '$name ($code)';
                if (code.isNotEmpty) return code;
                if (name.isNotEmpty) return name;
                return '—';
              }(),
              f['requestedKg'] is num ? '${num_(f['requestedKg'] as num)} kg' : '—',
              f['issuedKg'] is num ? '${num_(f['issuedKg'] as num)} kg' : '—',
            ),
        ]);
  section(l10n.briefingHandoverHeading, input.handovers == null
      ? null
      : [
          for (final h in input.handovers!) ...[
            [
              shiftLabel(h['shiftLabel']),
              domainLabel(h['domain']),
              () {
                final who = '${h['recordedByName'] ?? ''}'.trim();
                return who.isEmpty ? l10n.briefingUnnamed : who;
              }(),
              () {
                final created = '${h['createdAt'] ?? ''}';
                return created.length >= 10 ? date(created.substring(0, 10)) : '—';
              }(),
            ].join(', '),
            '${h['note'] ?? '—'}',
          ],
        ]);
  section(l10n.briefingMissingHeading, missing);

  lines.addAll(['', '_${l10n.briefingFooter}_']);
  return lines.join('\n');
}
