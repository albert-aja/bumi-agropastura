import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/widgets/tri_state_number_field.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../core/widgets/states.dart';
import '../../l10n/app_localizations.dart';
import 'field_work_controller.dart';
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

class _ReportScreenState extends ConsumerState<ReportScreen> {
  ReportTemplate? _template;
  final Map<String, Object?> _answers = {};
  final List<CapturedPhoto> _photos = [];
  GpsFix? _gps;
  bool _busy = false;
  bool _showErrors = false;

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
    final template = _template;

    return Scaffold(
      appBar: AppBar(title: Text(l10n.reportTitle)),
      body: ListView(
        padding: const EdgeInsets.all(AppSpace.screen),
        children: [
          if (templates.isEmpty)
            EmptyState(icon: Icons.description_outlined, message: l10n.reportNoTemplates)
          else
            DropdownButtonFormField<String>(
              decoration: InputDecoration(labelText: l10n.reportChoose),
              initialValue: template?.id,
              items: [
                for (final t in templates)
                  DropdownMenuItem(value: t.id, child: Text(t.name(lang))),
              ],
              onChanged: (id) => setState(() {
                _template = templates.firstWhere((t) => t.id == id);
                _answers.clear();
                _showErrors = false;
              }),
            ),
          if (template != null) ...[
            for (final field in template.fields) ...[
              const SizedBox(height: 16),
              KeyedSubtree(
                key: ValueKey('${template.id}:${field.key}'),
                child: _field(l10n, lang, field),
              ),
              if (_showErrors && field.required && !_answered(field))
                Text(
                  l10n.reportRequired,
                  style: const TextStyle(color: AppColors.critical),
                ),
            ],
            const SizedBox(height: 16),
            SecondaryButton(
              label: _gps == null ? l10n.reportLocationAdd : l10n.reportLocation(_gps!.accuracyM.round()),
              icon: Icons.my_location,
              onPressed: _busy ? null : _locate,
            ),
            const SizedBox(height: 8),
            SecondaryButton(
              label: l10n.photoAdd,
              icon: Icons.photo_camera_outlined,
              onPressed: _busy ? null : _photo,
            ),
            if (_photos.isNotEmpty) Text(l10n.photoQueued(_photos.length)),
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
            for (final o in field.options) DropdownMenuItem(value: o, child: Text(o)),
          ],
          onChanged: (v) => setState(() => _answers[field.key] = v),
        );
      default:
        return TextFormField(
          decoration: InputDecoration(labelText: label),
          maxLength: 2000,
          minLines: 1,
          maxLines: 4,
          onChanged: (v) => setState(() => _answers[field.key] = v),
        );
    }
  }
}
