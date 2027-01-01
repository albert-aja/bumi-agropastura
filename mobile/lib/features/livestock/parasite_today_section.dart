import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/db/local_database.dart';
import '../../core/widgets/dialogs.dart';
import '../../core/widgets/headings.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';
import 'parasite_control_card.dart';
import 'parasite_control_cue.dart';

/// Due parasite control cues on My Work. Advice only: acknowledging queues a note for the server,
/// never a treatment or a stock movement.
class ParasiteTodaySection extends ConsumerWidget {
  const ParasiteTodaySection({super.key, required this.farmId, required this.cues, required this.records});

  final String farmId;
  final List<ParasiteCueRow> cues;

  /// Records still waiting to be sent, to hide the button of a cue already acknowledged here.
  final List<SyncRecord> records;

  Future<void> _acknowledge(BuildContext context, WidgetRef ref, ParasiteCueRow cue) async {
    final work = ref.read(fieldWorkProvider.notifier);
    final l10n = AppLocalizations.of(context)!;
    final reason = await showDialog<String>(context: context, builder: (_) => const _ReasonDialog());
    if (reason == null) return;
    await work.acknowledgeParasiteCue(cue, reason);
    if (context.mounted) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(l10n.parasiteQueuedOffline)));
    }
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final waiting = {
      for (final r in records)
        if (r.recordType == parasiteAckType && r.farmId == farmId) r.payload['group'],
    };
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(l10n.parasiteHeading),
        for (final cue in cues)
          ParasiteControlCard(
            cue: cue,
            onAcknowledge: cue.acknowledged || waiting.contains('${cue.groupId}:${cue.cueKey}')
                ? null
                : () => _acknowledge(context, ref, cue),
          ),
      ],
    );
  }
}

class _ReasonDialog extends StatefulWidget {
  const _ReasonDialog();

  @override
  State<_ReasonDialog> createState() => _ReasonDialogState();
}

class _ReasonDialogState extends State<_ReasonDialog> {
  final _reason = TextEditingController();

  @override
  void dispose() {
    _reason.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return AppDialog(
      title: l10n.parasiteAcknowledge,
      content: TextField(
        controller: _reason,
        autofocus: true,
        maxLength: 500,
        decoration: InputDecoration(labelText: l10n.parasiteAckReason),
        onChanged: (_) => setState(() {}),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: Text(l10n.commonCancel)),
        TextButton(
          onPressed: _reason.text.trim().isEmpty ? null : () => Navigator.pop(context, _reason.text.trim()),
          child: Text(l10n.parasiteAcknowledge),
        ),
      ],
    );
  }
}
