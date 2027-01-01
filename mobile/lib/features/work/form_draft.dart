import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/db/form_draft_store.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/tri_state_number_field.dart';
import '../../l10n/app_localizations.dart';
import '../farm_context/farm_context_provider.dart';
import 'field_work_controller.dart';

/// Saves a form's input on every change and puts it back when the form reopens.
mixin FormDraftMixin<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  FormDraftStore? _store;
  String? _formKey;
  bool _finished = false;

  /// True while the banner shows.
  bool draftRestored = false;

  /// Grows on every restore or clear; put it in field keys so they rebuild.
  int draftGeneration = 0;

  /// Name of this form without the farm; null turns drafts off.
  String? get draftName;

  /// What was typed; empty when there is nothing worth keeping.
  Map<String, Object?> draftData();

  void applyDraft(Map<String, Object?> data);

  void resetForm();

  /// Nothing typed is left: forms that kept a time or place with the draft drop it here.
  void forgetRestored() {}

  /// Forms that take photos put one recovered from a killed app back here.
  void applyRecoveredPhoto(CapturedPhoto photo) {}

  /// Takes a photo, remembering this form asked in case Android kills the app meanwhile.
  Future<CapturedPhoto?> captureDraftPhoto() async {
    final store = _store, key = _formKey;
    try {
      if (key != null) await store?.markPhotoPending(key);
    } catch (_) {
      // Recovery is a convenience: the camera must open without it.
    }
    try {
      return await ref.read(photoCaptureProvider)();
    } finally {
      // Still set only if the app died before getting here.
      try {
        await store?.clearPendingPhoto();
      } catch (_) {}
    }
  }

  @override
  void initState() {
    super.initState();
    unawaited(_openDraft());
  }

  Future<void> _openDraft() async {
    final name = draftName;
    final session = ref.read(sessionControllerProvider);
    final userId = session.userId;
    final farmId = session.activeFarm?.id;
    if (name == null || userId == null || farmId == null) return;
    final key = '$name:$farmId';
    try {
      final store = FormDraftStore(await ref.read(localDatabaseProvider.future), userId);
      final data = await store.read(key);
      if (!mounted) return;
      _store = store;
      _formKey = key;
      // Something typed while loading wins over the saved copy.
      if (data != null && draftData().isEmpty) {
        super.setState(() {
          applyDraft(data);
          draftRestored = true;
          draftGeneration++;
        });
      } else {
        saveDraft();
      }
      if (await store.takePendingPhoto(key) && mounted) {
        final photo = await ref.read(lostPhotoProvider)();
        if (photo != null && mounted) setState(() => applyRecoveredPhoto(photo));
      }
    } catch (_) {
      // A draft is a convenience: the form must open without it.
    }
  }

  @override
  void setState(VoidCallback fn) {
    super.setState(fn);
    saveDraft();
  }

  void saveDraft() {
    final store = _store, key = _formKey;
    if (store == null || key == null || _finished) return;
    if (ref.read(sessionControllerProvider).userId != store.userId) return;
    final data = draftData();
    if (data.isEmpty) {
      draftRestored = false;
      forgetRestored();
    }
    unawaited(
      (data.isEmpty ? store.clear(key) : store.save(key, data)).catchError((_) {}),
    );
  }

  /// Call once the input is saved or queued and the form is closing.
  Future<void> finishDraft() async {
    _finished = true;
    await dropDraft();
  }

  /// Removes the stored copy. Never throws: what was saved stays saved. Safe after dispose.
  Future<void> dropDraft() async {
    final key = _formKey;
    if (key == null) return;
    try {
      await _store?.clear(key);
    } catch (_) {}
  }

  void clearDraft() => setState(() {
    resetForm();
    draftRestored = false;
    draftGeneration++;
  });
}

Map<String, Object?> encodePhoto(CapturedPhoto photo) => {
  'path': photo.path,
  'mimeType': photo.mimeType,
};

/// Null if malformed, or the OS has emptied the camera cache since.
CapturedPhoto? decodePhoto(Object? value) =>
    value is Map &&
        value['path'] is String &&
        value['mimeType'] is String &&
        File(value['path'] as String).existsSync()
    ? CapturedPhoto(value['path'] as String, value['mimeType'] as String)
    : null;

/// JSON form of a tri-state value; null when nothing was recorded.
Object? encodeTriState(TriStateReadingValue v) =>
    v.isMissing ? null : {'value': v.value, 'quality': v.quality};

TriStateReadingValue decodeTriState(Object? v) => v is Map && v['value'] is num
    ? TriStateReadingValue.recorded(
        (v['value'] as num).toDouble(),
        quality: v['quality'] as String? ?? 'measured',
      )
    : const TriStateReadingValue.missing();

class DraftBanner extends StatelessWidget {
  const DraftBanner({super.key, required this.onClear, this.message});

  final VoidCallback onClear;

  /// Defaults to the restored-draft text.
  final String? message;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Container(
      margin: const EdgeInsets.only(bottom: AppSpace.gap),
      padding: const EdgeInsets.only(left: 12),
      decoration: BoxDecoration(
        color: context.colors.infoTint,
        borderRadius: BorderRadius.circular(AppRadius.input),
      ),
      child: Row(
        children: [
          Icon(Icons.restore, size: 18, color: context.colors.infoDark),
          const SizedBox(width: 8),
          Expanded(
            child: Text(message ?? l10n.draftRestored, style: TextStyle(color: context.colors.infoDark)),
          ),
          TextButton(
            style: TextButton.styleFrom(minimumSize: const Size(64, 48)),
            onPressed: onClear,
            child: Text(l10n.draftClear),
          ),
        ],
      ),
    );
  }
}
