import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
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
