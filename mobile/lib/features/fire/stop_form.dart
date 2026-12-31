import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/fire_models.dart';
import '../../core/widgets/photo_viewer.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../work/field_work_controller.dart';
import '../work/form_draft.dart';

/// One patrol stop: every question is answered by the person, nothing is pre-filled.
class StopForm extends ConsumerStatefulWidget {
  const StopForm({super.key});

  @override
  ConsumerState<StopForm> createState() => _StopFormState();
}

class _StopFormState extends ConsumerState<StopForm> with FormDraftMixin<StopForm> {
  static const _maxPhotos = 3;

  final _answers = <String, bool>{};
  final _note = TextEditingController();
  final _photos = <CapturedPhoto>[];
  late final Future<GpsFix?> _gps = ref.read(gpsReaderProvider)();
  String? _selectedPointId;
  bool _userPickedPoint = false;
  GpsFix? _resolvedGps;
  bool _saving = false;

  /// Where and when a restored stop was made; saving it later must not move it.
  GpsFix? _restoredGps;
  DateTime? _restoredAt;

  @override
  String? get draftName {
    final patrol = ref.read(fieldWorkProvider).activePatrol;
    return patrol == null ? null : 'fireStop:${patrol['id']}';
  }

  @override
  Map<String, Object?> draftData() {
    // a position and the point chosen from it are not input
    if (_answers.isEmpty && _note.text.isEmpty && _photos.isEmpty) return {};
    final gps = _restoredGps ?? _resolvedGps;
    return {
      'answers': _answers,
      'note': _note.text,
      'photos': [for (final p in _photos) encodePhoto(p)],
      'pointId': _selectedPointId,
      if (gps != null) 'gps': [gps.latitude, gps.longitude, gps.accuracyM],
      'at': (_restoredAt ?? DateTime.now()).toUtc().toIso8601String(),
    };
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    _answers
      ..clear()
      ..addAll(Map<String, bool>.from(data['answers'] as Map? ?? const {}));
    _photos
      ..clear()
      ..addAll(
        [for (final p in data['photos'] as List? ?? const []) ?decodePhoto(p)].take(_maxPhotos),
      );
    final gps = data['gps'] as List?;
    _restoredGps = gps == null
        ? null
        : GpsFix((gps[0] as num).toDouble(), (gps[1] as num).toDouble(), (gps[2] as num).toDouble());
    // Without a position the draft cannot say where it was: send the live one with the live time.
    _restoredAt = gps == null ? null : DateTime.tryParse(data['at'] as String? ?? '');
    _selectedPointId = data['pointId'] as String?;
    _userPickedPoint = gps != null || _selectedPointId != null;
    if (!_userPickedPoint) {
      // the fix may already be in
      final fix = _resolvedGps;
      if (fix != null) {
        final points = ref.read(fieldWorkProvider).patrolPointVisits(gps: fix);
        _selectedPointId = nearestPointWithinRadius(points, fix.latitude, fix.longitude);
      }
    }
    _note.text = data['note'] as String? ?? '';
  }

  @override
  void resetForm() {
    applyDraft(const {});
    _pickFromLiveFix();
  }

  @override
  void forgetRestored() {
    if (_restoredAt == null && _restoredGps == null) return;
    _restoredAt = null;
    _restoredGps = null;
    _pickFromLiveFix();
  }

  void _pickFromLiveFix() {
    _userPickedPoint = false;
    final fix = _resolvedGps;
    if (fix != null) {
      final points = ref.read(fieldWorkProvider).patrolPointVisits(gps: fix);
      _selectedPointId = nearestPointWithinRadius(points, fix.latitude, fix.longitude);
    }
  }

  @override
  void applyRecoveredPhoto(CapturedPhoto photo) {
    if (_photos.length < _maxPhotos) _photos.add(photo);
  }

  @override
  void initState() {
    super.initState();
    _gps.then((fix) {
      if (!mounted) return;
      final points = ref.read(fieldWorkProvider).patrolPointVisits(gps: fix);
      setState(() {
        _resolvedGps = fix;
        if (!_userPickedPoint && fix != null) {
          _selectedPointId = nearestPointWithinRadius(points, fix.latitude, fix.longitude);
        }
      });
    });
  }

  @override
  void dispose() {
    _note.dispose();
    super.dispose();
  }

  Future<void> _takePhoto() async {
    final photo = await captureDraftPhoto();
    if (photo != null && mounted) setState(() => _photos.add(photo));
  }

  Future<void> _save() async {
    final l10n = AppLocalizations.of(context)!;
    final messenger = ScaffoldMessenger.of(context);
    if (_answers['smoke_or_fire'] == true && _note.text.trim().isEmpty && _photos.isEmpty) {
      messenger.showSnackBar(SnackBar(content: Text(l10n.fireSmokeNeedsProof)));
      return;
    }
    setState(() => _saving = true);
    final work = ref.read(fieldWorkProvider.notifier);
    // A restored point may be gone by now: never send what the picker does not show.
    final offered = ref
        .read(fieldWorkProvider)
        .patrolPointVisits()
        .any((p) => p.pointId == _selectedPointId);
    try {
      await work.addPatrolStop(
        answers: _answers,
        note: _note.text,
        gps: _restoredGps ?? await _gps,
        photos: _photos,
        pointId: offered ? _selectedPointId : null,
        at: _restoredAt,
      );
      await finishDraft();
      if (mounted) Navigator.of(context).pop();
    } catch (_) {
      if (mounted) {
        setState(() => _saving = false);
        messenger.showSnackBar(SnackBar(content: Text(l10n.localSaveFailed)));
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final questions = fireQuestions(l10n);
    final points = ref.watch(fieldWorkProvider).patrolPointVisits(gps: _resolvedGps);
    return UnsavedChangesGuard(
      isDirty: !_saving && draftData().isNotEmpty,
      onDiscard: finishDraft,
      child: Scaffold(
      appBar: AppBar(title: Text(l10n.fireAddStop)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (draftRestored) DraftBanner(onClear: clearDraft),
          FutureBuilder<GpsFix?>(
            future: _gps,
            builder: (context, fix) {
              final shown = _restoredGps ?? fix.data;
              return Text(
                shown != null
                    ? '${shown.latitude.toStringAsFixed(5)}, ${shown.longitude.toStringAsFixed(5)}'
                    : fix.connectionState != ConnectionState.done
                    ? l10n.fireLocating
                    : l10n.fireNoGps,
              );
            },
          ),
          if (points.isNotEmpty) ...[
            const SizedBox(height: 12),
            DropdownButtonFormField<String?>(
              key: ValueKey('point#$draftGeneration'),
              initialValue: points.any((p) => p.pointId == _selectedPointId) ? _selectedPointId : null,
              decoration: InputDecoration(labelText: l10n.firePointPicker),
              items: [
                DropdownMenuItem<String?>(value: null, child: Text(l10n.firePointNone)),
                for (final p in points)
                  DropdownMenuItem<String?>(value: p.pointId, child: Text(p.name)),
              ],
              onChanged: (v) => setState(() {
                _userPickedPoint = true;
                _selectedPointId = v;
              }),
            ),
          ],
          for (final q in questions.entries)
            Padding(
              padding: const EdgeInsets.only(top: 16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Text(q.value, style: Theme.of(context).textTheme.titleSmall),
                  const SizedBox(height: 4),
                  SegmentedButton<bool>(
                    emptySelectionAllowed: true,
                    segments: [
                      ButtonSegment(value: true, label: Text(l10n.fireYes)),
                      ButtonSegment(value: false, label: Text(l10n.fireNo)),
                    ],
                    selected: {?_answers[q.key]},
                    onSelectionChanged: (s) => setState(() {
                      if (s.isEmpty) {
                        _answers.remove(q.key);
                      } else {
                        _answers[q.key] = s.first;
                      }
                    }),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 16),
          TextField(
            controller: _note,
            maxLength: 2000,
            maxLines: 3,
            decoration: InputDecoration(labelText: l10n.fireNote),
            onChanged: (_) => setState(() {}),
          ),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (var i = 0; i < _photos.length; i++)
                PhotoThumb(photos: [for (final ph in _photos) LocalPhoto(ph.path)], index: i),
              if (_photos.length < _maxPhotos)
                OutlinedButton.icon(
                  onPressed: _takePhoto,
                  icon: const Icon(Icons.photo_camera_outlined),
                  label: Text(l10n.fireAddPhoto),
                ),
            ],
          ),
          const SizedBox(height: 24),
          FilledButton(
            onPressed: _saving || _answers.length < questions.length ? null : _save,
            child: Text(_saving ? l10n.fireSaving : l10n.fireSaveStop),
          ),
        ],
      ),
      ),
    );
  }
}

Map<String, String> fireQuestions(AppLocalizations l10n) => {
  'smoke_or_fire': l10n.fireQSmoke,
  'dry_fuel': l10n.fireQDryFuel,
  'firebreak_clear': l10n.fireQFirebreak,
  'water_usable': l10n.fireQWater,
  'burning_nearby': l10n.fireQBurning,
};
