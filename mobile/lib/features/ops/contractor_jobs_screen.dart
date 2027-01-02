import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../core/network/api_problem.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';
import 'contractor_jobs_forms.dart';

const _uuid = Uuid();

String _workTypeLabel(AppLocalizations l10n, String workType) => switch (workType) {
  'clearing' => l10n.contractorWorkClearing,
  'pruning' => l10n.contractorWorkPruning,
  'weeding' => l10n.contractorWorkWeeding,
  'dredging' => l10n.contractorWorkDredging,
  _ => l10n.contractorWorkOther,
};

String _statusLabel(AppLocalizations l10n, String status) => switch (status) {
  'signed_off' => l10n.contractorStatusSignedOff,
  'cancelled' => l10n.contractorStatusCancelled,
  'in_progress' => l10n.contractorStatusInProgress,
  _ => l10n.contractorStatusOpen,
};

Tone _statusTone(String status) => switch (status) {
  'signed_off' => Tone.ok,
  'cancelled' => Tone.critical,
  _ => Tone.warning,
};

/// Offline-first list of contractor (borongan) jobs with photo-backed progress logging
/// and online supervisor sign-off. Record-only — no payment actions.
class ContractorJobsScreen extends ConsumerWidget {
  const ContractorJobsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final work = ref.watch(fieldWorkProvider);
    final jobs = work.contractorJobs;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.contractorJobsTitle)),
      body: jobs.isEmpty
          ? EmptyState(message: l10n.contractorJobsEmpty, icon: Icons.engineering_outlined)
          : ListView.builder(
              padding: const EdgeInsets.all(AppSpace.screen),
              itemCount: jobs.length + 1,
              itemBuilder: (context, index) {
                if (index == 0) {
                  return Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Text(
                      l10n.contractorJobsDisclaimer,
                      style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        color: context.colors.secondary,
                      ),
                    ),
                  );
                }
                final job = jobs[index - 1];
                final id = job['id'] as String? ?? '';
                final code = job['jobCode'] as String? ?? id;
                final title = job['title'] as String? ?? '';
                final contractor = job['contractorName'] as String? ?? '—';
                final company = job['contractorCompany'] as String?;
                final workType = job['workType'] as String? ?? 'other';
                final target = job['targetLabel'] as String? ?? '—';
                final status = job['status'] as String? ?? 'open';
                final pct = job['latestProgressPct'] as num?;
                final photoCount = (job['photoCount'] as num?)?.toInt() ?? 0;

                return Card(
                  margin: const EdgeInsets.only(bottom: 10),
                  child: ListTile(
                    title: Text('$code · $title'),
                    subtitle: Text(
                      '$contractor${company != null && company.isNotEmpty ? ' ($company)' : ''}\n'
                      '${_workTypeLabel(l10n, workType)} · $target · '
                      '${pct != null ? '${pct.toStringAsFixed(0)}%' : '—'} · '
                      '${l10n.contractorPhotoCount(photoCount)}',
                    ),
                    isThreeLine: true,
                    trailing: StatusChip(label: _statusLabel(l10n, status), tone: _statusTone(status)),
                    onTap: () => showModalBottomSheet<void>(
                      context: context,
                      isScrollControlled: true,
                      builder: (_) => _ContractorJobSheet(job: job),
                    ),
                  ),
                );
              },
            ),
    );
  }
}

class _ContractorJobSheet extends ConsumerStatefulWidget {
  const _ContractorJobSheet({required this.job});

  final Map<String, Object?> job;

  @override
  ConsumerState<_ContractorJobSheet> createState() => _ContractorJobSheetState();
}

class _ContractorJobSheetState extends ConsumerState<_ContractorJobSheet> {
  final _pctCtrl = TextEditingController();
  final _qtyCtrl = TextEditingController();
  final _noteCtrl = TextEditingController();
  final _signNoteCtrl = TextEditingController();
  final _noPhotoReasonCtrl = TextEditingController();
  final List<CapturedPhoto> _photos = [];
  String _decision = 'approved';
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _recoverLostPhoto();
  }

  Future<void> _recoverLostPhoto() async {
    final recovered = await ref.read(lostPhotoProvider)();
    if (recovered != null && mounted && _photos.length < 5) {
      setState(() => _photos.add(recovered));
    }
  }

  @override
  void dispose() {
    _pctCtrl.dispose();
    _qtyCtrl.dispose();
    _noteCtrl.dispose();
    _signNoteCtrl.dispose();
    _noPhotoReasonCtrl.dispose();
    super.dispose();
  }

  Future<void> _addPhoto() async {
    if (_photos.length >= 5) return;
    final photo = await ref.read(photoCaptureProvider)();
    if (photo != null && mounted) {
      setState(() => _photos.add(photo));
    }
  }

  Future<void> _submitProgress() async {
    final l10n = AppLocalizations.of(context)!;
    final today = DateTime.now().toIso8601String().substring(0, 10);
    final body = buildContractorProgress(
      id: _uuid.v4(),
      progressDate: today,
      progressPctText: _pctCtrl.text,
      completedQuantityText: _qtyCtrl.text,
      note: _noteCtrl.text,
    );
    if (body == null) {
      setState(() => _error = l10n.contractorProgressInvalid);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(fieldWorkProvider.notifier).submitContractorProgress(
        widget.job['id']! as String,
        body,
        List.of(_photos),
      );
      if (mounted) Navigator.of(context).pop();
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _submitSignOff() async {
    final l10n = AppLocalizations.of(context)!;
    final sessionState = ref.read(sessionControllerProvider);
    final farm = sessionState.activeFarm;
    final userId = sessionState.userId;
    if (farm == null || userId == null) return;
    final note = _signNoteCtrl.text.trim();
    final photoCount = (widget.job['photoCount'] as num?)?.toInt() ?? 0;
    final noPhotoReason = _noPhotoReasonCtrl.text.trim();
    if (note.isEmpty || (_decision == 'approved' && photoCount == 0 && noPhotoReason.isEmpty)) {
      setState(() => _error = l10n.contractorSignOffInvalid);
      return;
    }
    // the server refuses an approval with nothing to approve
    if (_decision == 'approved' && widget.job['latestProgressPct'] == null) {
      setState(() => _error = l10n.contractorSignOffNeedsProgress);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final session = ref.read(sessionControllerProvider.notifier);
      if (!await session.ensureFreshToken()) {
        if (mounted) setState(() => _error = l10n.syncErrOffline);
        return;
      }
      final api = session.syncClient(userId);
      await api.signOffContractorJob(
        farm.id,
        widget.job['id']! as String,
        {
          'decision': _decision,
          'note': note,
          if (_decision == 'approved' && noPhotoReason.isNotEmpty) 'noPhotoReason': noPhotoReason,
        },
        _uuid.v4(),
      );
      // the decision is stored; the download that refreshes the list can take long
      unawaited(ref.read(fieldWorkProvider.notifier).sync());
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(l10n.contractorSignOffSaved)));
        Navigator.of(context).pop();
      }
    } catch (e) {
      // never the exception text: it is a page of English internals
      if (mounted) setState(() => _error = problemText(l10n, problemOf(e)));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final status = widget.job['status'] as String? ?? 'open';
    final isOpen = status == 'open' || status == 'in_progress';
    final photoCount = (widget.job['photoCount'] as num?)?.toInt() ?? 0;
    final isSupervisor = farm?.isSupervisorOrAbove ?? false;

    return Padding(
      padding: EdgeInsets.only(
        left: 16,
        right: 16,
        top: 16,
        bottom: MediaQuery.of(context).viewInsets.bottom + 24,
      ),
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              '${widget.job['jobCode']} · ${widget.job['title']}',
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: Text(_error!, style: TextStyle(color: context.colors.criticalDark)),
              ),
            if (isOpen) ...[
              TextField(
                controller: _pctCtrl,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                decoration: InputDecoration(labelText: l10n.contractorProgressPctLabel),
              ),
              const SizedBox(height: 8),
              TextField(
                controller: _qtyCtrl,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                decoration: InputDecoration(labelText: l10n.contractorCompletedQtyLabel),
              ),
              const SizedBox(height: 8),
              TextField(
                controller: _noteCtrl,
                maxLines: 2,
                decoration: InputDecoration(labelText: l10n.contractorProgressNoteLabel),
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  OutlinedButton.icon(
                    onPressed: _busy || _photos.length >= 5 ? null : _addPhoto,
                    icon: const Icon(Icons.camera_alt_outlined),
                    label: Text('${l10n.contractorAddPhoto} (${_photos.length}/5)'),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              PrimaryButton(
                label: l10n.contractorSaveProgress,
                onPressed: _busy ? null : _submitProgress,
              ),
            ],
            if (isOpen && isSupervisor) ...[
              const Divider(height: 28),
              Text(l10n.contractorSignOffTitle, style: Theme.of(context).textTheme.titleSmall),
              const SizedBox(height: 8),
              SegmentedButton<String>(
                segments: [
                  ButtonSegment(value: 'approved', label: Text(l10n.contractorApprove)),
                  ButtonSegment(value: 'rejected', label: Text(l10n.contractorReject)),
                ],
                selected: {_decision},
                onSelectionChanged: (s) => setState(() => _decision = s.first),
              ),
              if (_decision == 'approved' && photoCount == 0) ...[
                const SizedBox(height: 8),
                TextField(
                  controller: _noPhotoReasonCtrl,
                  decoration: InputDecoration(labelText: l10n.contractorNoPhotoReasonLabel),
                ),
              ],
              const SizedBox(height: 8),
              TextField(
                controller: _signNoteCtrl,
                maxLines: 2,
                decoration: InputDecoration(labelText: l10n.contractorSignOffNoteLabel),
              ),
              const SizedBox(height: 12),
              OutlinedButton(
                onPressed: _busy ? null : _submitSignOff,
                child: Text(l10n.contractorSubmitSignOff),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
