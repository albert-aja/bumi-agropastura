import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';
import 'aqua_forms.dart';
import 'aqua_models.dart';
import 'aqua_prep_form.dart';
import 'aqua_health_visit_form.dart';

class AquacultureScreen extends ConsumerWidget {
  const AquacultureScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final units = work.waterUnits.map(WaterUnit.fromJson).toList();
    final cohorts = work.aquaCohorts.map(AquaCohort.fromJson).toList();
    final held = work.records
        .where(
          (r) =>
              (r.recordType == 'aqua_reading' ||
                  r.recordType == 'aqua_prep_log' ||
                  r.recordType == 'aqua_health_visit' ||
                  r.recordType == 'aqua_event') &&
              r.syncStatus == 'conflict',
        )
        .toList();

    return DefaultTabController(
      length: 5,
      child: Scaffold(
        appBar: AppBar(
          title: Text(l10n.aquaTitle),
          bottom: TabBar(
            tabs: [
              Tab(text: l10n.aquaTabWater),
              Tab(text: l10n.aquaTabPrep),
              Tab(text: l10n.aquaTabHealth),
              Tab(text: l10n.aquaTabEvents),
              Tab(text: l10n.aquaTabHeld),
            ],
          ),
        ),
        body: TabBarView(
          children: [
            AquaWaterForm(units: units),
            AquaPrepLogForm(units: units, cohorts: cohorts),
            AquaHealthVisitForm(units: units, cohorts: cohorts),
            AquaEventForm(cohorts: cohorts),
            ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                if (held.isEmpty)
                  Text(l10n.aquaNoHeld)
                else
                  for (final r in held)
                    Card(
                      child: ListTile(
                        leading: Icon(
                          Icons.error_outline,
                          color: Theme.of(context).colorScheme.error,
                        ),
                        title: Text(r.recordType),
                        subtitle: Text(
                          r.lastError ?? l10n.aquaHeldRefused,
                        ),
                      ),
                    ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
