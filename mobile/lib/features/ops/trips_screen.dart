import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';

/// Offline-first list of cached movement trips.
class TripsScreen extends ConsumerWidget {
  const TripsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final trips = work.trips;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.tripsTitle)),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.all(12),
            child: Text(
              l10n.tripsWebOnlyNote,
              style: Theme.of(context).textTheme.bodySmall,
            ),
          ),
          Expanded(
            child: trips.isEmpty
                ? Center(child: Text(l10n.tripsEmpty))
                : ListView.separated(
                    itemCount: trips.length,
                    separatorBuilder: (_, _) => const Divider(height: 1),
                    itemBuilder: (context, index) {
                      final tr = trips[index];
                      final id = tr['id'] as String? ?? '';
                      final code = tr['code'] as String? ?? id;
                      final status = tr['status'] as String? ?? '';
                      final dest = tr['destName'] as String? ?? '—';
                      final date = (tr['leftOn'] ?? tr['plannedOn'] ?? '—') as String;
                      final synced = tr['syncedAt'] as String?;
                      return ListTile(
                        title: Text('$code · $status'),
                        subtitle: Text(
                          '$dest · $date'
                          '${synced != null ? '\n${l10n.tripSyncedAt}: ${synced.split('T').first}' : ''}',
                        ),
                        isThreeLine: synced != null,
                        trailing: const Icon(Icons.chevron_right),
                        onTap: id.isEmpty ? null : () => context.push('/trips/$id'),
                      );
                    },
                  ),
          ),
        ],
      ),
    );
  }
}
