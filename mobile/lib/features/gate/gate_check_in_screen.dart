import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../scan/scan_target.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';
import 'gate_pass.dart';

String gateCategoryLabel(AppLocalizations l10n, String code) => switch (code) {
  'feed_truck' => l10n.gateCategoryFeedTruck,
  'buyer' => l10n.gateCategoryBuyer,
  'contractor' => l10n.gateCategoryContractor,
  'vet' => l10n.gateCategoryVet,
  'visitor' => l10n.gateCategoryVisitor,
  _ => l10n.gateCategoryOther,
};

String gateRiskLabel(AppLocalizations l10n, String code) => switch (code) {
  'PMK' => l10n.gateRiskPmk,
  'ASF' => l10n.gateRiskAsf,
  'WSSV' => l10n.gateRiskWssv,
  _ => l10n.gateRiskGeneral,
};

/// Records an arrival at the gate, online or not.
class GateCheckInScreen extends ConsumerStatefulWidget {
  const GateCheckInScreen({super.key, this.scanned});

  /// A pass already read by the scanner.
  final String? scanned;

  @override
  ConsumerState<GateCheckInScreen> createState() => _GateCheckInScreenState();
}

class _GateCheckInScreenState extends ConsumerState<GateCheckInScreen>
    with FormDraftMixin<GateCheckInScreen> {
  static const _uuid = Uuid();

  final _text = {
    for (final key in const [
      'visitorName', 'organizationName', 'vehiclePlate', 'gateCode', 'gateName',
      'priorFarmVisited', 'disinfectionMethod', 'notes',
    ])
      key: TextEditingController(),
  };
  String _category = 'visitor';
  bool _wheelDip = false;
  final Set<String> _risks = {};
  String? _reference;
  bool _busy = false;

  /// When a restored entry was typed: they arrived then, not when it is saved.
  DateTime? _restoredAt;

  @override
  void initState() {
    super.initState();
    final scanned = widget.scanned;
    if (scanned != null) {
      // A new scan is a new arrival, so it replaces a saved draft.
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _handleScan(scanned);
      });
    }
  }

  @override
  void dispose() {
    for (final c in _text.values) {
      c.dispose();
    }
    super.dispose();
  }

  @override
  String? get draftName => 'gateCheckIn';

  @override
  Map<String, Object?> draftData() {
    final data = <String, Object?>{
      for (final e in _text.entries)
        if (e.value.text.isNotEmpty) e.key: e.value.text,
      if (_category != 'visitor') 'category': _category,
      if (_wheelDip) 'wheelDip': true,
      if (_risks.isNotEmpty) 'risks': _risks.toList(),
      'reference': ?_reference,
    };
    if (data.isEmpty) return data;
    return {...data, 'at': (_restoredAt ?? DateTime.now()).toUtc().toIso8601String()};
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    for (final e in _text.entries) {
      e.value.text = data[e.key] as String? ?? '';
    }
    final category = data['category'];
    _category = gateCategories.contains(category) ? category! as String : 'visitor';
    _wheelDip = data['wheelDip'] == true;
    _risks
      ..clear()
      ..addAll((data['risks'] as List? ?? const []).whereType<String>());
    _reference = data['reference'] as String?;
    _restoredAt = DateTime.tryParse(data['at'] as String? ?? '');
  }

  @override
  void resetForm() => applyDraft(const {});

  @override
  void forgetRestored() => _restoredAt = null;

  Future<void> _scan() async {
    final raw = await context.push<String>('/scan?pick=1');
    if (raw != null && mounted) await _handleScan(raw);
  }

  Future<void> _handleScan(String raw) async {
    final l10n = AppLocalizations.of(context)!;
    final asset = ScanTarget.parse(raw);
    if (asset != null) {
      await _offerAsset(asset, raw.trim());
      return;
    }
    final pass = GatePass.parse(raw);
    final farm = ref.read(sessionControllerProvider).activeFarm;
    if (pass == null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(l10n.gateScanUnreadable)));
      return;
    }
    if (farm == null || pass.isForAnotherFarm(farm.id)) {
      await showDialog<void>(
        context: context,
        builder: (dialog) => AlertDialog(
          title: Text(l10n.gateWrongFarmTitle),
          content: Text(l10n.gateWrongFarmBody),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialog).pop(),
              child: Text(MaterialLocalizations.of(dialog).okButtonLabel),
            ),
          ],
        ),
      );
      return;
    }
    setState(() {
      // A bare plate may be typed into a half-filled form; a full pass starts the arrival over.
      if (pass.reference != null) resetForm();
      if (pass.plate != null) _text['vehiclePlate']!.text = pass.plate!;
      if (pass.organizationName != null) _text['organizationName']!.text = pass.organizationName!;
      if (pass.gateCode != null) _text['gateCode']!.text = pass.gateCode!;
      if (pass.category != null) _category = pass.category!;
      if (pass.riskFocus.isNotEmpty) {
        _risks
          ..clear()
          ..addAll(pass.riskFocus);
      }
      _reference = pass.reference ?? _reference;
      // The guard confirms this by looking, never the pass.
      _wheelDip = false;
      draftGeneration++;
    });
  }

  Future<void> _offerAsset(ScanTarget asset, String raw) async {
    final l10n = AppLocalizations.of(context)!;
    final choice = await showDialog<String>(
      context: context,
      builder: (dialog) => AlertDialog(
        title: Text(l10n.gateAssetTitle),
        content: Text(l10n.gateAssetBody),
        actions: [
          if (asset.supportsPassport)
            TextButton(
              onPressed: () => Navigator.of(dialog).pop('passport'),
              child: Text(l10n.passportViewAction),
            ),
          TextButton(
            onPressed: () => Navigator.of(dialog).pop('attach'),
            child: Text(l10n.gateAttachReference),
          ),
        ],
      ),
    );
    if (!mounted) return;
    if (choice == 'attach') setState(() => _reference = raw);
    if (choice == 'passport') await context.push('/passport/${asset.passportType}/${asset.id}');
  }

  bool get _complete =>
      _text['visitorName']!.text.trim().isNotEmpty || _text['vehiclePlate']!.text.trim().isNotEmpty;

  Future<void> _save() async {
    if (_busy || !_complete) return;
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    final controller = ref.read(fieldWorkProvider.notifier);
    String? value(String key) {
      final text = _text[key]!.text.trim();
      return text.isEmpty ? null : text;
    }

    final body = <String, Object?>{
      'id': _uuid.v4(),
      for (final key in _text.keys) key: value(key),
      'visitorCategory': _category,
      'wheelDipVerified': _wheelDip,
      'riskFocus': _risks.isEmpty ? null : _risks.toList(),
      'qrPayloadRef': _reference,
      'checkedInAt': (_restoredAt ?? DateTime.now()).toUtc().toIso8601String(),
      'sourceClient': 'mobile',
    };
    setState(() => _busy = true);
    try {
      await controller.submitGateCheckIn(body);
      await finishDraft();
      messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
      navigator.pop();
      controller.sync();
    } catch (_) {
      if (mounted) {
        setState(() => _busy = false);
        messenger.showSnackBar(SnackBar(content: Text(l10n.localSaveFailed)));
      }
    }
  }

  Widget _field(String key, String label, int max) => Padding(
    padding: const EdgeInsets.only(bottom: AppSpace.gap),
    child: TextField(
      key: ValueKey('gate-$key'),
      controller: _text[key],
      maxLength: max,
      textCapitalization: key == 'vehiclePlate'
          ? TextCapitalization.characters
          : TextCapitalization.sentences,
      decoration: InputDecoration(labelText: label, counterText: ''),
      onChanged: (_) => setState(() {}),
    ),
  );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final appBar = AppBar(title: Text(l10n.gateTitle));
    if (!canUseGate(farm)) {
      return Scaffold(appBar: appBar, body: Center(child: Text(l10n.gateUnavailable)));
    }

    return UnsavedChangesGuard(
      isDirty: !_busy && draftData().isNotEmpty,
      onDiscard: finishDraft,
      child: Scaffold(
        appBar: appBar,
        body: ListView(
          padding: const EdgeInsets.all(AppSpace.screen),
          children: [
            if (draftRestored) DraftBanner(onClear: clearDraft),
            Text(l10n.gateAdvisory, style: TextStyle(color: context.colors.muted)),
            const SizedBox(height: AppSpace.gap),
            OutlinedButton.icon(
              onPressed: _scan,
              icon: const Icon(Icons.qr_code_scanner),
              label: Text(l10n.gateScanPass),
            ),
            const SizedBox(height: AppSpace.gap),
            BumiCard(
              padding: const EdgeInsets.all(14),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  _field('vehiclePlate', l10n.gatePlate, 20),
                  _field('visitorName', l10n.gateVisitorName, 120),
                  DropdownButtonFormField<String>(
                    key: ValueKey('gate-category-$draftGeneration'),
                    initialValue: _category,
                    isExpanded: true,
                    decoration: InputDecoration(labelText: l10n.gateCategory),
                    items: [
                      for (final c in gateCategories)
                        DropdownMenuItem(value: c, child: Text(gateCategoryLabel(l10n, c))),
                    ],
                    onChanged: (v) => setState(() => _category = v ?? _category),
                  ),
                  const SizedBox(height: AppSpace.gap),
                  _field('organizationName', l10n.gateOrganization, 160),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.gateWheelDip),
                    value: _wheelDip,
                    onChanged: (v) => setState(() => _wheelDip = v),
                  ),
                  _field('disinfectionMethod', l10n.gateDisinfection, 120),
                  _field('priorFarmVisited', l10n.gatePriorFarm, 160),
                  Text(l10n.gateRisk),
                  Wrap(
                    spacing: 8,
                    children: [
                      for (final risk in gateRisks)
                        FilterChip(
                          label: Text(gateRiskLabel(l10n, risk)),
                          selected: _risks.contains(risk),
                          onSelected: (on) => setState(() => on ? _risks.add(risk) : _risks.remove(risk)),
                        ),
                    ],
                  ),
                  const SizedBox(height: AppSpace.gap),
                  _field('gateCode', l10n.gateCode, 60),
                  _field('gateName', l10n.gateName, 120),
                  _field('notes', l10n.gateNotes, 1000),
                  if (_reference != null)
                    Text(l10n.gateReferenceAttached, style: TextStyle(color: context.colors.muted)),
                ],
              ),
            ),
          ],
        ),
        bottomNavigationBar: BottomActionBar(
          child: PrimaryButton(
            label: l10n.gateCheckIn,
            onPressed: !_busy && _complete ? _save : null,
          ),
        ),
      ),
    );
  }
}
