import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import 'map_pack_store.dart';

final onMobileDataProvider = Provider<Future<bool> Function()>(
  (ref) => () async {
    final links = await Connectivity().checkConnectivity();
    return links.contains(ConnectivityResult.mobile) &&
        !links.contains(ConnectivityResult.wifi) &&
        !links.contains(ConnectivityResult.ethernet);
  },
);

/// Download, update and delete this farm's offline map, inside the map's layer sheet.
class MapPackCard extends ConsumerStatefulWidget {
  const MapPackCard({super.key, required this.farmId});

  final String farmId;

  @override
  ConsumerState<MapPackCard> createState() => _MapPackCardState();
}

class _MapPackCardState extends ConsumerState<MapPackCard> {
  String get farmId => widget.farmId;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) ref.read(mapPackProvider(farmId).notifier).refresh();
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final pack = ref.watch(mapPackProvider(farmId));
    final controller = ref.read(mapPackProvider(farmId).notifier);
    final saved = pack.saved;
    final info = pack.info;
    final why = switch (info?.available == false ? info!.reason : null) {
      'not_configured' => l10n.mapPackNotSetUp,
      'no_map' => l10n.mapPackNoShapes,
      'too_large' => l10n.mapPackTooLarge,
      null => pack.failed ? l10n.mapPackFailed : null,
      // Only show "Download failed" when the user actually initiated a download, not on background refresh/busy cuts.
      _ => pack.failed ? l10n.mapPackFailed : null,
    };
    final newer = info != null && info.available && info.version != saved?.version;
    if (saved == null && !newer && why == null) return const SizedBox.shrink();
    final size = newer ? _megabytes(info.byteSize ?? 0, l10n) : '';

    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l10n.mapPackTitle, style: Theme.of(context).textTheme.titleSmall),
          if (saved != null) Text(l10n.mapPackSaved(DateFormat.MMMd(l10n.localeName).format(saved.savedAt))),
          if (why != null) Text(why),
          if (pack.progress != null) ...[
            const SizedBox(height: 8),
            LinearProgressIndicator(value: pack.progress),
            TextButton(
              onPressed: controller.cancel,
              child: Text(MaterialLocalizations.of(context).cancelButtonLabel),
            ),
          ] else
            Wrap(
              spacing: 8,
              children: [
                if (newer)
                  FilledButton.tonal(
                    onPressed: () => _download(size),
                    child: Text(saved == null ? l10n.mapPackDownload(size) : l10n.mapPackUpdate(size)),
                  ),
                if (saved != null)
                  TextButton(onPressed: controller.delete, child: Text(l10n.mapPackDelete)),
              ],
            ),
        ],
      ),
    );
  }

  Future<void> _download(String size) async {
    final controller = ref.read(mapPackProvider(farmId).notifier);
    if (await ref.read(onMobileDataProvider)()) {
      if (!mounted) return;
      final labels = MaterialLocalizations.of(context);
      final yes = await showDialog<bool>(
        context: context,
        builder: (dialog) => AlertDialog(
          content: Text(AppLocalizations.of(dialog)!.mapPackMobileData(size)),
          actions: [
            TextButton(onPressed: () => Navigator.pop(dialog, false), child: Text(labels.cancelButtonLabel)),
            TextButton(onPressed: () => Navigator.pop(dialog, true), child: Text(labels.okButtonLabel)),
          ],
        ),
      );
      if (yes != true) return;
    }
    await controller.download();
  }

  static String _megabytes(int bytes, AppLocalizations l10n) =>
      NumberFormat('0.#', l10n.localeName).format(bytes < 104858 ? 0.1 : bytes / 1048576);
}
