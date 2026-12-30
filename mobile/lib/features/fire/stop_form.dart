import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/fire_models.dart';
import '../../core/widgets/photo_viewer.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_work_controller.dart';

/// One patrol stop: every question is answered by the person, nothing is pre-filled.
class StopForm extends ConsumerStatefulWidget {
  const StopForm({super.key});

  @override
  ConsumerState<StopForm> createState() => _StopFormState();
}

class _StopFormState extends ConsumerState<StopForm> {
  static const _maxPhotos = 3;

  final _answers = <String, bool>{};
  final _note = TextEditingController();
  final _photos = <CapturedPhoto>[];
  late final Future<GpsFix?> _gps = ref.read(gpsReaderProvider)();
  String? _selectedPointId;
  bool _userPickedPoint = false;
  GpsFix? _resolvedGps;
  bool _saving = false;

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
    final photo = await ref.read(photoCaptureProvider)();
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
    final gps = await _gps;
    await work.addPatrolStop(
      answers: _answers,
      note: _note.text,
      gps: gps,
      photos: _photos,
      pointId: _selectedPointId,
    );
    if (mounted) Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final questions = fireQuestions(l10n);
    final points = ref.watch(fieldWorkProvider).patrolPointVisits(gps: _resolvedGps);
    return Scaffold(
      appBar: AppBar(title: Text(l10n.fireAddStop)),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          FutureBuilder<GpsFix?>(
            future: _gps,
            builder: (context, fix) => Text(
              fix.connectionState != ConnectionState.done
                  ? l10n.fireLocating
                  : fix.data == null
                  ? l10n.fireNoGps
                  : '${fix.data!.latitude.toStringAsFixed(5)}, ${fix.data!.longitude.toStringAsFixed(5)}',
            ),
          ),
          if (points.isNotEmpty) ...[
            const SizedBox(height: 12),
            DropdownButtonFormField<String?>(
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
