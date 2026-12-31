import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../care/care_cue.dart';
import '../ops/ops_forms.dart' show zonesOfBlock;
import '../work/field_work_controller.dart';
import 'harvest_forms.dart';

class TruckLoadScreen extends ConsumerStatefulWidget {
  const TruckLoadScreen({super.key});

  @override
  ConsumerState<TruckLoadScreen> createState() => _TruckLoadScreenState();
}

class _TruckLoadScreenState extends ConsumerState<TruckLoadScreen> {
  final _plate = TextEditingController();
  final _driver = TextEditingController();
  final Map<String, TextEditingController> _zoneControllers = {};
  bool _busy = false;
  static const _uuid = Uuid();

  @override
  void dispose() {
    _plate.dispose();
    _driver.dispose();
    for (final c in _zoneControllers.values) {
      c.dispose();
    }
    super.dispose();
  }

  TextEditingController _ctrlFor(String zoneId) =>
      _zoneControllers.putIfAbsent(zoneId, TextEditingController.new);

  /// How long the oldest harvest of this zone's block has been waiting, once bunches are typed for the zone.
  List<Widget> _harvestAge(AppLocalizations l10n, FieldWorkState work, String zoneId) {
    if (_ctrlFor(zoneId).text.trim().isEmpty) return const [];
    for (final block in work.blocks) {
      final blockId = block['id'] as String?;
      final zoneIds = {for (final z in zonesOfBlock(work.blocks, blockId)) z['id']! as String};
      if (blockId == null || !zoneIds.contains(zoneId)) continue;
      final now = DateTime.now();
      final oldest = oldestUnloadedHarvest(
        blockId: blockId,
        zoneIds: zoneIds,
        cues: work.careCues,
        records: work.records,
        now: now,
      );
      if (oldest == null) return const [];
      final age = sinceHarvest({'harvestedAt': oldest.harvestedAt.toIso8601String()}, now)!;
      final target = oldest.targetHours;
      final late = target != null && now.difference(oldest.harvestedAt).inHours >= target;
      return [
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                l10n.harvestAgeOldest(age.days ? l10n.harvestAgeDays(age.value) : l10n.harvestAgeHours(age.value)),
                style: TextStyle(color: late ? context.colors.warningDark : null),
              ),
              if (target != null)
                Text(
                  late ? l10n.harvestAgeOverTarget(target) : l10n.harvestAgeTarget(target),
                  style: TextStyle(fontSize: 12, color: late ? context.colors.warningDark : context.colors.muted),
                ),
              if (oldest.placeholder)
                Text(l10n.careCuePlaceholder, style: TextStyle(fontSize: 12, color: context.colors.muted)),
            ],
          ),
        ),
      ];
    }
    return const [];
  }

  Map<String, Object?>? _build() => buildTruckLoad(
    id: _uuid.v4(),
    plate: _plate.text,
    driver: _driver.text,
    lines: {
      for (final e in _zoneControllers.entries) e.key: e.value.text,
    },
    loadedAt: DateTime.now(),
  );

  Future<void> _save() async {
    final body = _build();
    if (_busy || body == null) return;
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    final controller = ref.read(fieldWorkProvider.notifier);
    await controller.submitTruckLoad(body);
    messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
    navigator.pop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final canSave = !_busy && _build() != null;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.harvestTruckLoad)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          BumiCard(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                TextField(
                  controller: _plate,
                  decoration: InputDecoration(labelText: l10n.harvestPlate),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _driver,
                  decoration: InputDecoration(labelText: l10n.harvestDriver),
                  onChanged: (_) => setState(() {}),
                ),
              ],
            ),
          ),
          const SizedBox(height: AppSpace.gap),
          BumiCard(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  l10n.harvestBunchesPerZone,
                  style: const TextStyle(fontWeight: FontWeight.w700),
                ),
                const SizedBox(height: AppSpace.gap),
                for (final z in work.zones) ...[
                  TextField(
                    controller: _ctrlFor(z['id']! as String),
                    keyboardType: TextInputType.number,
                    decoration: InputDecoration(
                      labelText: '${z['code']} · ${z['name']}',
                    ),
                    onChanged: (_) => setState(() {}),
                  ),
                  ..._harvestAge(l10n, work, z['id']! as String),
                  const SizedBox(height: 8),
                ],
              ],
            ),
          ),
        ],
      ),
      bottomNavigationBar: BottomActionBar(
        child: PrimaryButton(
          label: l10n.opsSave,
          onPressed: canSave ? _save : null,
        ),
      ),
    );
  }
}
