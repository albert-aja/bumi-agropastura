import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_bottom_sheet.dart';
import 'map_pack_card.dart';

enum MapBasemap { satellite, street, topo, offline }

typedef MapLayerToggle = ({String title, bool Function() value, ValueChanged<bool> onChanged});

/// Basemap choice, offline pack, and layer switches. Values are read through
/// callbacks so the open sheet follows the screen's state.
void openLayerSheet(
  BuildContext context, {
  required MapBasemap Function() basemap,
  required ValueChanged<MapBasemap> onBasemap,
  required String? Function() farmId,
  required List<MapLayerToggle> toggles,
}) {
  final l10n = AppLocalizations.of(context)!;
  showBumiSheet<void>(
    context,
    builder: (sheet) => StatefulBuilder(
      builder: (sheet, setSheetState) => BumiBottomSheet(
        title: l10n.mapBasemapTitle,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                for (final (bm, label, icon) in [
                  (
                    MapBasemap.satellite,
                    l10n.mapBasemapSatellite,
                    Icons.satellite_alt_outlined,
                  ),
                  (
                    MapBasemap.street,
                    l10n.mapBasemapStreet,
                    Icons.map_outlined,
                  ),
                  (
                    MapBasemap.topo,
                    l10n.mapBasemapTopo,
                    Icons.terrain_outlined,
                  ),
                  (
                    MapBasemap.offline,
                    l10n.mapBasemapOffline,
                    Icons.cloud_off_outlined,
                  ),
                ])
                  ChoiceChip(
                    materialTapTargetSize: MaterialTapTargetSize.padded,
                    avatar: Icon(icon, size: 18),
                    label: Text(label),
                    selected: basemap() == bm,
                    onSelected: (_) {
                      setSheetState(() {});
                      onBasemap(bm);
                    },
                  ),
              ],
            ),
            if (farmId() case final id?) MapPackCard(farmId: id),
            const SizedBox(height: 12),
            const Divider(),
            for (final toggle in toggles)
              SwitchListTile(
                title: Text(toggle.title),
                value: toggle.value(),
                onChanged: (v) {
                  setSheetState(() {});
                  toggle.onChanged(v);
                },
              ),
          ],
        ),
      ),
    ),
  );
}
