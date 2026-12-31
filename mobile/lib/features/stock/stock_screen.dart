import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../core/widgets/photo_banner.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_skeleton.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';
import 'goods_receipt_screen.dart';
import 'material_request_screen.dart';
import 'stock_count_screen.dart';
import 'stock_logic.dart';

bool _canUse(WidgetRef ref) =>
    ref.watch(sessionControllerProvider).activeFarm?.hasScope('inventory') ??
    false;

/// Offline warehouse stock, as last downloaded. Tap an item to record what was used.
class StockScreen extends ConsumerStatefulWidget {
  const StockScreen({super.key});

  @override
  ConsumerState<StockScreen> createState() => _StockScreenState();
}

class _StockScreenState extends ConsumerState<StockScreen> {
  String _query = '';

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final lastSyncedAt = ref.watch(sessionControllerProvider).lastSyncedAt;
    final canUse = _canUse(ref);
    final canReserve =
        (ref.watch(sessionControllerProvider).activeFarm?.isSupervisorOrAbove ??
            false) &&
        canUse;
    final q = _query.trim().toLowerCase();
    final items = work.stock
        .where((s) => '${s['code']} ${s['name']}'.toLowerCase().contains(q))
        .toList();

    return Scaffold(
      appBar: AppBar(
        title: Text(l10n.actionStockLookup),
        actions: [
          if (canReserve)
            IconButton(
              tooltip: l10n.matReqTitle,
              icon: const Icon(Icons.bookmark_add_outlined),
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => const MaterialRequestScreen(),
                ),
              ),
            ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          const PhotoStrip(Photos.sacks),
          if (canUse && work.countSheet.isNotEmpty) ...[
            OutlinedButton.icon(
              style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
              icon: const Icon(Icons.fact_check_outlined),
              label: Text(l10n.countTitle),
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(builder: (_) => const StockCountScreen()),
              ),
            ),
            const SizedBox(height: 8),
          ],
          if (canUse && work.stockOrders.isNotEmpty) ...[
            OutlinedButton.icon(
              style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
              icon: const Icon(Icons.local_shipping_outlined),
              label: Text(l10n.receiptTitle),
              onPressed: () => Navigator.of(context).push(
                MaterialPageRoute<void>(builder: (_) => const GoodsReceiptScreen()),
              ),
            ),
            const SizedBox(height: 8),
          ],
          TextField(
            decoration: InputDecoration(
              labelText: l10n.stockSearch,
              prefixIcon: const Icon(Icons.search),
            ),
            onChanged: (v) => setState(() => _query = v),
          ),
          const SizedBox(height: 8),
          if (lastSyncedAt == null && work.stock.isEmpty && ref.watch(sessionControllerProvider).isOnline && !ref.watch(sessionControllerProvider).syncFailed)
            BumiCardSkeletonList(label: l10n.uiLoading)
          else if (items.isEmpty)
            EmptyState(
              icon: Icons.inventory_2_outlined,
              message: l10n.stockEmpty,
            ),
          for (final s in items)
            _StockTile(
              item: s,
              queued: queuedQuantity(work.records, s['itemId']! as String),
              onTap: canUse
                  ? () => Navigator.of(context).push(
                      MaterialPageRoute<void>(
                        builder: (_) =>
                            StockUseScreen(itemId: s['itemId']! as String),
                      ),
                    )
                  : null,
            ),
        ],
      ),
    );
  }
}

class _StockTile extends StatelessWidget {
  const _StockTile({required this.item, required this.queued, this.onTap});

  final Map<String, Object?> item;
  final num queued;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final uom = '${item['uomCode']}';
    String qty(String key) => formatQuantity(l10n.localeName, item[key]);
    final expired = (item['expired'] as num?) ?? 0;

    return BumiCard(
      onTap: onTap,
      accentColor: expired > 0
          ? context.colors.critical
          : queued > 0
          ? context.colors.warning
          : context.colors.sage,
      padding: const EdgeInsets.all(14),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  '${item['name']}',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                Text(
                  '${item['code']}\n${l10n.stockBalance(qty('available'), qty('onHand'), uom)}',
                  style: TextStyle(color: context.colors.muted),
                ),
                if (expired > 0 || queued > 0) ...[
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 6,
                    runSpacing: 6,
                    children: [
                      if (expired > 0)
                        StatusChip(
                          label: l10n.stockExpired(qty('expired'), uom),
                          tone: Tone.critical,
                        ),
                      if (queued > 0)
                        StatusChip(
                          label: l10n.stockQueued(formatQuantity(l10n.localeName, queued), uom),
                          tone: Tone.warning,
                        ),
                    ],
                  ),
                ],
              ],
            ),
          ),
          if (onTap != null) const Icon(Icons.chevron_right),
        ],
      ),
    );
  }
}

/// Records stock used on a work order, zone or herd. Queued; the server ledger decides.
class StockUseScreen extends ConsumerStatefulWidget {
  const StockUseScreen({this.itemId, super.key});

  final String? itemId;

  @override
  ConsumerState<StockUseScreen> createState() => _StockUseScreenState();
}

class _StockUseScreenState extends ConsumerState<StockUseScreen>
    with FormDraftMixin<StockUseScreen> {
  late String? _item = widget.itemId;
  String? _type;
  String? _target;
  String _quantity = '';
  bool _showErrors = false;
  bool _busy = false;

  num? get _amount {
    final n = num.tryParse(_quantity.trim().replaceAll(',', '.'));
    return n != null && n > 0 && n.isFinite ? n : null;
  }

  @override
  String? get draftName => 'stockUse:${widget.itemId ?? ''}';

  @override
  Map<String, Object?> draftData() => {
    // the item the screen was opened for is not input
    if (_item != widget.itemId) 'item': _item,
    'type': ?_type,
    'target': ?_target,
    if (_quantity.isNotEmpty) 'quantity': _quantity,
  };

  @override
  void applyDraft(Map<String, Object?> data) {
    _item = data['item'] as String? ?? widget.itemId;
    _type = data['type'] as String?;
    _target = data['target'] as String?;
    _quantity = data['quantity'] as String? ?? '';
  }

  @override
  void resetForm() {
    applyDraft(const {});
    _showErrors = false;
  }

  /// What the picked kind of target can be, by id.
  Map<String, String> _targets(FieldWorkState work) => switch (_type) {
    'work_order' => {
      for (final o in work.orders)
        if (o.status != 'completed' && o.status != 'cancelled') o.id: o.title,
    },
    'zone' => {
      for (final z in work.zones) z['id']! as String: '${z['name']}',
    },
    'herd' => {
      for (final g in work.groups) g['id']! as String: '${g['name']}',
    },
    _ => const <String, String>{},
  };

  Future<void> _submit() async {
    if (_busy) return;
    final amount = _amount;
    // A restored item or target may be gone by now: never send what the lists do not show.
    final work = ref.read(fieldWorkProvider);
    final offered =
        work.stock.any((s) => s['itemId'] == _item) && _targets(work).containsKey(_target);
    if (!offered || _type == null || amount == null) {
      setState(() => _showErrors = true);
      return;
    }
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    try {
      await controller.consume(
        itemId: _item!,
        quantity: amount,
        referenceType: _type!,
        referenceId: _target!,
      );
      await finishDraft();
      messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
      // not maybePop: a saved form must not ask about discarding
      navigator.pop();
      controller.sync();
    } catch (_) {
      if (mounted) {
        setState(() => _busy = false);
        messenger.showSnackBar(SnackBar(content: Text(l10n.localSaveFailed)));
      }
    }
  }

  Widget _pick(
    Key key,
    String label,
    Map<String, String> items,
    String? value,
    ValueChanged<String?> onChanged,
  ) {
    final l10n = AppLocalizations.of(context)!;
    if (items.isEmpty) return Text('$label: ${l10n.opsNoChoices}');
    return DropdownButtonFormField<String>(
      key: key,
      isExpanded: true,
      decoration: InputDecoration(
        labelText: '$label *',
        errorText: _showErrors && !items.containsKey(value) ? l10n.opsInvalid : null,
      ),
      initialValue: items.containsKey(value) ? value : null,
      items: [
        for (final e in items.entries)
          DropdownMenuItem(value: e.key, child: Text(e.value)),
      ],
      onChanged: onChanged,
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final item = work.stock.where((s) => s['itemId'] == _item).firstOrNull;
    final left = item == null
        ? null
        : (item['available']! as num) - queuedQuantity(work.records, _item!);

    final targets = _targets(work);

    return UnsavedChangesGuard(
      isDirty: !_busy && draftData().isNotEmpty,
      onDiscard: finishDraft,
      child: Scaffold(
      appBar: AppBar(title: Text(l10n.actionConsumption)),
      body: !_canUse(ref)
          ? EmptyState(icon: Icons.lock_outline, message: l10n.stockNoAccess)
          : ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                if (draftRestored) DraftBanner(onClear: clearDraft),
                BumiCard(
                  tone: Tone.info,
                  accentColor: context.colors.water,
                  child: Text(l10n.stockAppendOnlyNotice),
                ),
                BumiCard(
                  key: ValueKey('stock#$draftGeneration'),
                  padding: const EdgeInsets.all(14),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      _pick(
                        const Key('stockItem'),
                        l10n.stockItem,
                        {
                          for (final s in work.stock)
                            s['itemId']! as String:
                                '${s['name']} (${s['uomCode']})',
                        },
                        _item,
                        (v) => setState(() => _item = v),
                      ),
                      const SizedBox(height: 14),
                      TextFormField(
                        key: const Key('stockQuantity'),
                        initialValue: _quantity,
                        decoration: InputDecoration(
                          labelText: '${l10n.opsFieldQuantity} *',
                          suffixText: item?['uomCode'] as String?,
                          errorText: _showErrors && _amount == null
                              ? l10n.opsInvalid
                              : null,
                        ),
                        keyboardType: const TextInputType.numberWithOptions(
                          decimal: true,
                        ),
                        onChanged: (v) => setState(() => _quantity = v),
                      ),
                      if (left != null && (_amount ?? 0) > left) ...[
                        const SizedBox(height: 10),
                        ErrorBanner(
                          message: l10n.stockOverAvailable,
                          tone: Tone.warning,
                        ),
                      ],
                      const SizedBox(height: 14),
                      _pick(
                        const Key('stockTargetType'),
                        l10n.stockUsedFor,
                        {
                          'work_order': l10n.stockWorkOrder,
                          'zone': l10n.opsFieldZoneId,
                          'herd': l10n.opsFieldGroupId,
                        },
                        _type,
                        (v) => setState(() {
                          _type = v;
                          _target = null;
                        }),
                      ),
                      if (_type != null) ...[
                        const SizedBox(height: 14),
                        KeyedSubtree(
                          key: ValueKey(_type),
                          child: _pick(
                            const Key('stockTarget'),
                            l10n.stockTarget,
                            targets,
                            _target,
                            (v) => setState(() => _target = v),
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ],
            ),
      bottomNavigationBar: !_canUse(ref)
          ? null
          : BottomActionBar(
              child: PrimaryButton(
                label: l10n.opsSave,
                onPressed: _busy ? null : _submit,
              ),
            ),
      ),
    );
  }
}
