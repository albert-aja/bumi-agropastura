import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/db/form_draft_store.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../core/widgets/buttons.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/unsaved_changes_guard.dart';
import '../farm_context/farm_context_provider.dart';
import '../work/field_work_controller.dart';

class _ChecklistDraft {
  _ChecklistDraft(this.label, this.required, [this.watchOut = '']);
  String label;
  bool required;
  String watchOut;
}

/// Supervisor+ screen to create and optionally assign a work order (online or offline).
class CreateWorkOrderScreen extends ConsumerStatefulWidget {
  const CreateWorkOrderScreen({
    super.key,
    this.initialTitle,
    this.initialDescription,
    this.initialPriority,
    this.initialZoneId,
    this.replaceLocalId,
    this.refusalReason,
  });

  final String? initialTitle;
  final String? initialDescription;
  final String? initialPriority;
  final String? initialZoneId;
  final String? replaceLocalId;
  final String? refusalReason;

  @override
  ConsumerState<CreateWorkOrderScreen> createState() =>
      _CreateWorkOrderScreenState();
}

class _CreateWorkOrderScreenState extends ConsumerState<CreateWorkOrderScreen> {
  String get _draftKey {
    final farmId = ref.read(sessionControllerProvider).activeFarm?.id ?? 'none';
    return 'work_order_create:$farmId';
  }

  final _titleCtrl = TextEditingController();
  final _descCtrl = TextEditingController();
  String _priority = 'normal';
  String? _dueDate;
  String? _assignedTo;
  String _targetType = 'none'; // none | zone | equipment | group
  String? _targetId;
  final List<_ChecklistDraft> _checklist = [];
  List<Map<String, Object?>> _members = const [];
  bool _showErrors = false;
  bool _busy = false;
  bool _draftRestored = false;

  @override
  void initState() {
    super.initState();
    if (widget.initialTitle != null) {
      _titleCtrl.text = widget.initialTitle!;
    }
    if (widget.initialDescription != null) {
      _descCtrl.text = widget.initialDescription!;
    }
    if (widget.initialPriority != null) {
      _priority = widget.initialPriority!;
    }
    if (widget.initialZoneId != null) {
      _targetType = 'zone';
      _targetId = widget.initialZoneId;
    }
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _loadDraftIfNeeded();
      _loadMembers();
    });
  }

  @override
  void dispose() {
    _titleCtrl.dispose();
    _descCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadDraftIfNeeded() async {
    // Do not overwrite alert pre-fill with an older unrelated draft.
    if (widget.initialTitle != null || widget.initialZoneId != null) return;
    final userId = ref.read(sessionControllerProvider).userId;
    if (userId == null) return;
    final db = await ref.read(localDatabaseProvider.future);
    final draft = await FormDraftStore(db, userId).read(_draftKey);
    if (draft == null || !mounted) return;
    setState(() {
      _titleCtrl.text = '${draft['title'] ?? ''}';
      _descCtrl.text = '${draft['description'] ?? ''}';
      final p = draft['priority'];
      if (p is String && (p == 'low' || p == 'normal' || p == 'high')) {
        _priority = p;
      }
      _dueDate = draft['dueDate'] as String?;
      _assignedTo = draft['assignedTo'] as String?;
      _targetType = (draft['targetType'] as String?) ?? 'none';
      _targetId = draft['targetId'] as String?;
      final rawList = draft['checklist'];
      if (rawList is List) {
        _checklist
          ..clear()
          ..addAll(
            rawList.whereType<Map>().map(
              (m) => _ChecklistDraft(
                '${m['label'] ?? ''}',
                m['required'] == true,
                '${m['watchOut'] ?? ''}',
              ),
            ),
          );
      }
      _draftRestored = true;
    });
  }

  Future<void> _saveDraft() async {
    final userId = ref.read(sessionControllerProvider).userId;
    if (userId == null) return;
    final db = await ref.read(localDatabaseProvider.future);
    await FormDraftStore(db, userId).save(_draftKey, {
      'title': _titleCtrl.text,
      'description': _descCtrl.text,
      'priority': _priority,
      'dueDate': _dueDate,
      'assignedTo': _assignedTo,
      'targetType': _targetType,
      'targetId': _targetId,
      'checklist': [
        for (final c in _checklist)
          {'label': c.label, 'required': c.required, 'watchOut': c.watchOut},
      ],
    });
  }

  Future<void> _clearDraft() async {
    final userId = ref.read(sessionControllerProvider).userId;
    if (userId == null) return;
    final db = await ref.read(localDatabaseProvider.future);
    await FormDraftStore(db, userId).clear(_draftKey);
  }

  Future<void> _loadMembers() async {
    final session = ref.read(sessionControllerProvider);
    final farm = session.activeFarm;
    if (farm == null || !session.isOnline) return;
    try {
      final list = await ref
          .read(sessionControllerProvider.notifier)
          .apiClient
          .members(farm.id);
      if (mounted) setState(() => _members = list);
    } catch (_) {
      // Optional picker; degrade gracefully offline.
    }
  }

  Future<void> _pickDueDate() async {
    final now = DateTime.now();
    final initial = _dueDate != null ? DateTime.tryParse(_dueDate!) ?? now : now;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: now.subtract(const Duration(days: 30)),
      lastDate: now.add(const Duration(days: 365 * 2)),
    );
    if (picked != null && mounted) {
      setState(() {
        _dueDate =
            '${picked.year.toString().padLeft(4, '0')}-'
            '${picked.month.toString().padLeft(2, '0')}-'
            '${picked.day.toString().padLeft(2, '0')}';
      });
      _saveDraft();
    }
  }

  Future<void> _submit() async {
    if (_busy) return;
    final title = _titleCtrl.text.trim();
    if (title.isEmpty) {
      setState(() => _showErrors = true);
      return;
    }
    setState(() => _busy = true);
    final l10n = AppLocalizations.of(context)!;
    final body = <String, Object?>{
      'title': title,
      if (_descCtrl.text.trim().isNotEmpty)
        'description': _descCtrl.text.trim(),
      'priority': _priority,
      if (_dueDate != null) 'dueDate': _dueDate,
      if (_assignedTo != null) 'assignedTo': _assignedTo,
      if (_targetType == 'zone' && _targetId != null) 'zoneId': _targetId,
      if (_targetType == 'equipment' && _targetId != null)
        'equipmentId': _targetId,
      if (_targetType == 'group' && _targetId != null) 'groupId': _targetId,
      if (_checklist.any((c) => c.label.trim().isNotEmpty))
        'checklist': [
          for (final c in _checklist)
            if (c.label.trim().isNotEmpty)
              {
                'label': c.label.trim(),
                'required': c.required,
                if (c.watchOut.trim().isNotEmpty)
                  'watchOut': c.watchOut.trim(),
              },
        ],
    };

    final controller = ref.read(fieldWorkProvider.notifier);
    final messenger = ScaffoldMessenger.of(context);
    final navigator = Navigator.of(context);
    await controller.createWorkOrder(body);
    if (widget.replaceLocalId != null) {
      await controller.discardRecord(widget.replaceLocalId!);
    }
    await _clearDraft();
    messenger.showSnackBar(SnackBar(content: Text(l10n.opsSaved)));
    await navigator.maybePop();
    controller.sync();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final farm = ref.watch(sessionControllerProvider).activeFarm;
    final work = ref.watch(fieldWorkProvider);
    final canSubmit = farm?.isSupervisorOrAbove ?? false;

    final targetItems = switch (_targetType) {
      'zone' => {
        for (final z in work.zones)
          if (z['id'] is String)
            z['id']! as String: '${z['name'] ?? z['code'] ?? z['id']}',
      },
      'equipment' => {
        for (final e in work.equipment)
          if (e['id'] is String)
            e['id']! as String: '${e['name'] ?? e['code'] ?? e['id']}',
      },
      'group' => {
        for (final g in work.groups)
          if (g['id'] is String)
            g['id']! as String: '${g['name'] ?? g['code'] ?? g['id']}',
      },
      _ => const <String, String>{},
    };

    final dirty = !_busy &&
        (_titleCtrl.text.trim().isNotEmpty ||
            _descCtrl.text.trim().isNotEmpty ||
            _checklist.isNotEmpty);
    return UnsavedChangesGuard(
      isDirty: dirty,
      onDiscard: _clearDraft,
      child: Scaffold(
      appBar: AppBar(title: Text(l10n.woCreateTitle)),
      body: !canSubmit
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(AppSpace.screen),
                child: Text(l10n.supervisorToolsRoleRequired),
              ),
            )
          : ListView(
              padding: const EdgeInsets.all(AppSpace.screen),
              children: [
                if (_draftRestored)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Text(
                      l10n.woCreateDraftRestored,
                      style: TextStyle(
                        color: context.colors.muted,
                        fontSize: 12,
                      ),
                    ),
                  ),
                TextField(
                  controller: _titleCtrl,
                  decoration: InputDecoration(
                    labelText: l10n.woCreateTitleLabel,
                    errorText: _showErrors && _titleCtrl.text.trim().isEmpty
                        ? l10n.woCreateTitleRequired
                        : null,
                  ),
                  onChanged: (_) => _saveDraft(),
                ),
                const SizedBox(height: AppSpace.gap),
                TextField(
                  controller: _descCtrl,
                  maxLines: 3,
                  decoration: InputDecoration(
                    labelText: l10n.woCreateDescriptionLabel,
                  ),
                  onChanged: (_) => _saveDraft(),
                ),
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  isExpanded: true,
                  initialValue: _priority,
                  decoration: InputDecoration(
                    labelText: l10n.woCreatePriorityLabel,
                  ),
                  items: [
                    DropdownMenuItem(
                      value: 'low',
                      child: Text(l10n.woCreatePriorityLow),
                    ),
                    DropdownMenuItem(
                      value: 'normal',
                      child: Text(l10n.woCreatePriorityNormal),
                    ),
                    DropdownMenuItem(
                      value: 'high',
                      child: Text(l10n.woCreatePriorityHigh),
                    ),
                  ],
                  onChanged: (v) {
                    if (v != null) {
                      setState(() => _priority = v);
                      _saveDraft();
                    }
                  },
                ),
                const SizedBox(height: AppSpace.gap),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  minTileHeight: 48,
                  title: Text(l10n.woCreateDueDateLabel),
                  subtitle: Text(_dueDate ?? l10n.fieldMissingDash),
                  trailing: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      if (_dueDate != null)
                        IconButton(
                          tooltip: l10n.fieldClear,
                          icon: const Icon(Icons.close),
                          onPressed: () {
                            setState(() => _dueDate = null);
                            _saveDraft();
                          },
                        ),
                      IconButton(
                        tooltip: l10n.fieldPickDate,
                        icon: const Icon(Icons.calendar_today_outlined),
                        onPressed: _pickDueDate,
                      ),
                    ],
                  ),
                  onTap: _pickDueDate,
                ),
                if (_members.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  DropdownButtonFormField<String>(
                    isExpanded: true,
                    initialValue: _assignedTo,
                    decoration: InputDecoration(
                      labelText: l10n.woCreateAssigneeLabel,
                    ),
                    items: [
                      DropdownMenuItem(
                        value: null,
                        child: Text(l10n.woCreateAssigneeUnassigned),
                      ),
                      for (final m in _members)
                        if (m['userId'] is String || m['id'] is String)
                          DropdownMenuItem(
                            value: (m['userId'] ?? m['id'])! as String,
                            child: Text(
                              '${m['displayName'] ?? m['fullName'] ?? m['email'] ?? m['userId']}',
                            ),
                          ),
                    ],
                    onChanged: (v) {
                      setState(() => _assignedTo = v);
                      _saveDraft();
                    },
                  ),
                ],
                const SizedBox(height: AppSpace.gap),
                DropdownButtonFormField<String>(
                  isExpanded: true,
                  initialValue: _targetType,
                  decoration: InputDecoration(
                    labelText: l10n.woCreateTargetTypeLabel,
                  ),
                  items: [
                    DropdownMenuItem(
                      value: 'none',
                      child: Text(l10n.woCreateTargetNone),
                    ),
                    DropdownMenuItem(
                      value: 'zone',
                      child: Text(l10n.woCreateTargetZone),
                    ),
                    if (farm?.hasScope('equipment') ?? false)
                      DropdownMenuItem(
                        value: 'equipment',
                        child: Text(l10n.woCreateTargetEquipment),
                      ),
                    if ((farm?.hasScope('livestock') ?? false) &&
                        (farm?.isModuleEnabled('livestock') ?? false))
                      DropdownMenuItem(
                        value: 'group',
                        child: Text(l10n.woCreateTargetGroup),
                      ),
                  ],
                  onChanged: (v) {
                    if (v != null) {
                      setState(() {
                        _targetType = v;
                        _targetId = null;
                      });
                      _saveDraft();
                    }
                  },
                ),
                if (_targetType != 'none' && targetItems.isNotEmpty) ...[
                  const SizedBox(height: AppSpace.gap),
                  DropdownButtonFormField<String>(
                    isExpanded: true,
                    initialValue: targetItems.containsKey(_targetId)
                        ? _targetId
                        : null,
                    decoration: InputDecoration(
                      labelText: l10n.woCreateTargetLabel,
                    ),
                    items: [
                      for (final e in targetItems.entries)
                        DropdownMenuItem(value: e.key, child: Text(e.value)),
                    ],
                    onChanged: (v) {
                      setState(() => _targetId = v);
                      _saveDraft();
                    },
                  ),
                ],
                const SizedBox(height: 16),
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        l10n.woCreateChecklistTitle,
                        style: Theme.of(context).textTheme.titleMedium,
                      ),
                    ),
                    TextButton.icon(
                      onPressed: () {
                        setState(() {
                          _checklist.add(_ChecklistDraft('', true));
                        });
                        _saveDraft();
                      },
                      icon: const Icon(Icons.add),
                      label: Text(l10n.woCreateChecklistAdd),
                    ),
                  ],
                ),
                for (var i = 0; i < _checklist.length; i++)
                  Padding(
                    key: ObjectKey(_checklist[i]),
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Column(
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: TextFormField(
                                initialValue: _checklist[i].label,
                                decoration: InputDecoration(
                                  hintText: l10n.woCreateChecklistHint,
                                ),
                                onChanged: (v) {
                                  _checklist[i].label = v;
                                  _saveDraft();
                                },
                              ),
                            ),
                            const SizedBox(width: 8),
                            FilterChip(
                              label: Text(l10n.woCreateChecklistRequired),
                              selected: _checklist[i].required,
                              onSelected: (sel) {
                                setState(() => _checklist[i].required = sel);
                                _saveDraft();
                              },
                            ),
                            IconButton(
                              icon: const Icon(Icons.delete_outline),
                              onPressed: () {
                                setState(() => _checklist.removeAt(i));
                                _saveDraft();
                              },
                            ),
                          ],
                        ),
                        TextFormField(
                          initialValue: _checklist[i].watchOut,
                          maxLength: 200,
                          decoration: InputDecoration(
                            hintText: l10n.woCreateChecklistWatchOut,
                            hintMaxLines: 4,
                            counterText: '',
                          ),
                          onChanged: (v) {
                            _checklist[i].watchOut = v;
                            _saveDraft();
                          },
                        ),
                      ],
                    ),
                  ),
                const SizedBox(height: 20),
                PrimaryButton(
                  label: l10n.woCreateSubmit,
                  icon: Icons.save_outlined,
                  onPressed: _busy ? null : _submit,
                ),
              ],
            ),
      ),
    );
  }
}
