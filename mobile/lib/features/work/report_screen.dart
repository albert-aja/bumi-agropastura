import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';
import 'field_work_controller.dart';
import 'form_draft.dart';
import 'work_models.dart';

/// Report / inspection form built from a server template. Unanswered stays absent,
/// never 0 or false.
class ReportScreen extends ConsumerStatefulWidget {
  const ReportScreen({super.key, required this.kind, this.workOrderId});

  final String kind;
  final String? workOrderId;

  @override
  ConsumerState<ReportScreen> createState() => _ReportScreenState();
}

class _ReportScreenState extends ConsumerState<ReportScreen>
    with FormDraftMixin<ReportScreen> {
  String? _templateId;
  final Map<String, Object?> _answers = {};
  final List<CapturedPhoto> _photos = [];
  GpsFix? _gps;
  bool _busy = false;
  bool _showErrors = false;

  @override
  String? get draftName => 'report:${widget.kind}:${widget.workOrderId ?? ''}';

  @override
  Map<String, Object?> draftData() {
    final answers = {
      for (final e in _answers.entries)
        if (e.value != null && e.value != '') e.key: e.value,
    };
    if (answers.isEmpty && _photos.isEmpty && _gps == null) return {};
    return {
      'templateId': _templateId,
      'answers': answers,
      'photos': [
        for (final p in _photos) {'path': p.path, 'mimeType': p.mimeType},
      ],
      if (_gps case final gps?) 'gps': [gps.latitude, gps.longitude, gps.accuracyM],
    };
  }

  @override
  void applyDraft(Map<String, Object?> data) {
    _templateId = data['templateId'] as String?;
    _answers
      ..clear()
      ..addAll(Map<String, Object?>.from(data['answers'] as Map? ?? const {}));
    _photos
      ..clear()
      ..addAll([
        for (final p in data['photos'] as List? ?? const [])
          // the OS may have emptied the camera cache since
          if (File((p as Map)['path'] as String).existsSync())
            CapturedPhoto(p['path'] as String, p['mimeType'] as String),
      ]);
    final gps = data['gps'] as List?;
    _gps = gps == null
        ? null
        : GpsFix(
            (gps[0] as num).toDouble(),
            (gps[1] as num).toDouble(),
            (gps[2] as num).toDouble(),
          );
  }

  @override
  void resetForm() {
    applyDraft({'templateId': _templateId});
    _showErrors = false;
  }

  bool _answered(TemplateField f) {
    final v = _answers[f.key];
    return v != null && !(v is String && v.trim().isEmpty);
  }

  void _message(String text) =>
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(text)));

  Future<void> _locate() async {
    final l10n = AppLocalizations.of(context)!;
    setState(() => _busy = true);
    final fix = await ref.read(gpsReaderProvider)();
    if (!mounted) return;
    setState(() {
      _busy = false;
      _gps = fix ?? _gps;
    });
    if (fix == null) _message(l10n.reportLocationFailed);
  }

  Future<void> _photo() async {
    final l10n = AppLocalizations.of(context)!;
    try {
      final photo = await ref.read(photoCaptureProvider)();
      if (photo != null && mounted) setState(() => _photos.add(photo));
    } catch (_) {
      if (mounted) _message(l10n.photoFailed);
    }
  }

  Future<void> _submit(ReportTemplate template) async {
    if (_busy) return;
    if (template.fields.any((f) => f.required && !_answered(f))) {
      setState(() => _showErrors = true);
      return;
    }
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.submitReport(
      templateId: template.id,
      answers: {
        for (final f in template.fields)
          if (_answered(f)) f.key: _answers[f.key],
      },
      workOrderId: widget.workOrderId,
      gps: _gps,
      photos: _photos,
    );
    await finishDraft();
    messenger.showSnackBar(SnackBar(content: Text(l10n.reportSaved)));
    navigator.pop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final lang = Localizations.localeOf(context).languageCode;
    final templates = ref
        .watch(fieldWorkProvider)
        .templates
        .where((t) => t.kind == widget.kind)
        .toList();
    final template = templates.where((t) => t.id == _templateId).firstOrNull;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.reportTitle)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          if (draftRestored) DraftBanner(onClear: clearDraft),
          if (templates.isEmpty)
            EmptyState(
              icon: Icons.description_outlined,
              message: l10n.reportNoTemplates,
            )
          else
            BumiCard(
              padding: const EdgeInsets.all(14),
              child: DropdownButtonFormField<String>(
                key: ValueKey('template#$draftGeneration'),
                decoration: InputDecoration(labelText: l10n.reportChoose),
                initialValue: template?.id,
                items: [
                  for (final t in templates)
                    DropdownMenuItem(value: t.id, child: Text(t.name(lang))),
                ],
                onChanged: (id) => setState(() {
                  _templateId = id;
                  _answers.clear();
                  _showErrors = false;
                }),
              ),
            ),
          if (template != null) ...[
            for (final field in template.fields) ...[
              KeyedSubtree(
                key: ValueKey('${template.id}:${field.key}#$draftGeneration'),
                child: field.type == 'number'
                    ? _field(l10n, lang, field)
                    : BumiCard(
                        padding: const EdgeInsets.all(14),
                        child: _field(l10n, lang, field),
                      ),
              ),
              if (_showErrors && field.required && !_answered(field))
                Padding(
                  padding: const EdgeInsets.only(bottom: 10, left: 4),
                  child: Text(
                    l10n.reportRequired,
                    style: TextStyle(
                      color: context.colors.criticalDark,
                      fontSize: 13,
                    ),
                  ),
                ),
            ],
            BumiCard(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SecondaryButton(
                    label: _gps == null
                        ? l10n.reportLocationAdd
                        : l10n.reportLocation(_gps!.accuracyM.round()),
                    icon: Icons.my_location,
                    onPressed: _busy ? null : _locate,
                  ),
                  const SizedBox(height: 6),
                  if (_gps != null)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 6),
                      child: BumiStatusBadge(
                        label: l10n.reportGpsCoords(
                          _gps!.latitude.toStringAsFixed(5),
                          _gps!.longitude.toStringAsFixed(5),
                          _gps!.accuracyM.round(),
                        ),
                        tone: Tone.info,
                        icon: Icons.pin_drop_outlined,
                      ),
                    )
                  else
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(
                        l10n.reportAttachGpsHint,
                        style: TextStyle(
                          color: context.colors.muted,
                          fontSize: 12,
                        ),
                      ),
                    ),
                  SecondaryButton(
                    label: l10n.photoAdd,
                    icon: Icons.photo_camera_outlined,
                    onPressed: _busy ? null : _photo,
                  ),
                  if (_photos.isNotEmpty) ...[
                    const SizedBox(height: 10),
                    Text(
                      l10n.photoQueued(_photos.length),
                      style: TextStyle(
                        color: context.colors.secondary,
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 8),
                    SizedBox(
                      height: 88,
                      child: ListView.separated(
                        scrollDirection: Axis.horizontal,
                        itemCount: _photos.length,
                        separatorBuilder: (_, _) => const SizedBox(width: 8),
                        itemBuilder: (_, idx) {
                          final photo = _photos[idx];
                          return Stack(
                            children: [
                              ClipRRect(
                                borderRadius: BorderRadius.circular(10),
                                child: Container(
                                  width: 88,
                                  height: 88,
                                  color: context.colors.subtle,
                                  child: Image.file(
                                    File(photo.path),
                                    fit: BoxFit.cover,
                                    errorBuilder: (_, _, _) => Icon(
                                      Icons.image_outlined,
                                      color: context.colors.muted,
                                    ),
                                  ),
                                ),
                              ),
                              Positioned(
                                top: 0,
                                right: 0,
                                child: IconButton(
                                  tooltip: l10n.photoRemove,
                                  style: IconButton.styleFrom(
                                    minimumSize: const Size(36, 36),
                                    backgroundColor: context.colors.card
                                        .withValues(alpha: 0.9),
                                  ),
                                  icon: Icon(
                                    Icons.close,
                                    size: 16,
                                    color: context.colors.criticalDark,
                                  ),
                                  onPressed: () =>
                                      setState(() => _photos.removeAt(idx)),
                                ),
                              ),
                            ],
                          );
                        },
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ],
        ],
      ),
      bottomNavigationBar: template == null
          ? null
          : BottomActionBar(
              child: PrimaryButton(
                label: l10n.reportSubmit,
                onPressed: _busy ? null : () => _submit(template),
              ),
            ),
    );
  }

  Widget _field(AppLocalizations l10n, String lang, TemplateField field) {
    final label = field.required ? '${field.label(lang)} *' : field.label(lang);
    switch (field.type) {
      case 'number':
        final v = _answers[field.key] as num?;
        return TriStateNumberField(
          label: label,
          unit: '',
          value: v == null
              ? const TriStateReadingValue.missing()
              : TriStateReadingValue.recorded(v.toDouble()),
          onChanged: (r) => setState(() => _answers[field.key] = r.value),
        );
      case 'boolean':
        return DropdownButtonFormField<bool?>(
          decoration: InputDecoration(labelText: label),
          initialValue: _answers[field.key] as bool?,
          items: [
            DropdownMenuItem(value: null, child: Text(l10n.reportUnanswered)),
            DropdownMenuItem(value: true, child: Text(l10n.reportYes)),
            DropdownMenuItem(value: false, child: Text(l10n.reportNo)),
          ],
          onChanged: (v) => setState(() => _answers[field.key] = v),
        );
      case 'choice':
        return DropdownButtonFormField<String>(
          decoration: InputDecoration(labelText: label),
          initialValue: _answers[field.key] as String?,
          items: [
            for (final o in field.options)
              DropdownMenuItem(value: o, child: Text(o)),
          ],
          onChanged: (v) => setState(() => _answers[field.key] = v),
        );
      default:
        return TextFormField(
          initialValue: _answers[field.key] as String?,
          decoration: InputDecoration(labelText: label),
          maxLength: 2000,
          minLines: 1,
          maxLines: 4,
          onChanged: (v) => setState(() => _answers[field.key] = v),
        );
    }
  }
}
