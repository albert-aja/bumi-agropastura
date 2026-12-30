import 'dart:async';

import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/core/sync/saved_list.dart';
import 'package:bumi_mobile/core/widgets/photo_viewer.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_reports.dart';
import 'package:bumi_mobile/features/work/report_detail_screen.dart';
import 'package:bumi_mobile/features/work/report_list_screen.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

Map<String, Object?> _sent(String id, {String template = 't1', Map<String, Object?>? answers}) => {
  'id': id,
  'templateId': template,
  'answers': answers ?? {'n': 0},
  'observedAt': '2026-12-18T01:00:00Z',
  'reportedBy': 'me',
  'attachments': <Object?>[],
};

Map<String, Object?> _form(String id, String labelEn, String labelId) => {
  'id': id,
  'kind': 'report',
  'nameEn': 'Form $id',
  'nameId': 'Formulir $id',
  'fields': [
    {'key': 'n', 'type': 'number', 'required': false, 'labelEn': labelEn, 'labelId': labelId},
  ],
};

SyncRecord _queued(String id, {String status = 'pending', String farmId = 'f'}) => SyncRecord(
  localId: id,
  tenantId: 'o',
  farmId: farmId,
  recordType: 'field_report',
  payload: {
    'body': {'id': id, 'templateId': 't1', 'answers': {'n': 3}, 'observedAt': '2026-12-18T02:00:00Z'},
  },
  createdAt: DateTime.utc(2026, 12, 18),
  updatedAt: DateTime.utc(2026, 12, 18),
  syncStatus: status,
  idempotencyKey: id,
  userId: 'me',
);

/// Answers from memory; reports for a farm can be held back.
class _FakeLists extends SavedListSource {
  _FakeLists({this.reports = const {}, this.templates = const [], this.held = const {}})
    : super(database: () async => throw StateError('not used'));

  final Map<String, List<Map<String, Object?>>> reports;
  final List<Map<String, Object?>> templates;
  final Map<String, Completer<void>> held;

  SavedList _list(String farmId, String kind) => SavedList(
    kind == reportKind ? reports[farmId] ?? const [] : templates,
    DateTime.now(),
  );

  @override
  Future<SavedList> load(
    String farmId,
    String kind,
    Future<List<Map<String, Object?>>> Function() fetch,
  ) async {
    await held[farmId]?.future;
    return _list(farmId, kind);
  }

  @override
  Future<SavedList?> saved(String farmId, String kind) async =>
      held.containsKey(farmId) ? null : _list(farmId, kind);
}

Widget _app(
  SavedListSource source, {
  String initial = '/reports',
  Locale locale = const Locale('en'),
  double textScale = 1.0,
  FieldWorkState? work,
}) => ProviderScope(
  overrides: [savedListProvider.overrideWithValue(source)],
  child: wrapRoutes(
    [
      GoRoute(path: '/reports', builder: (_, _) => const ReportListScreen()),
      GoRoute(
        path: '/reports/:id',
        builder: (_, s) => ReportDetailScreen(reportId: s.pathParameters['id']!),
      ),
    ],
    initial: initial,
    locale: locale,
    textScale: textScale,
    work: work,
    state: session(others: [farm(id: 'g', name: 'Kebun Selatan')]),
  ),
);

void main() {
  group('merge', () {
    test('waiting reports come first and are not doubled', () {
      final merged = mergeReports(
        [FieldReport.fromJson(_sent('a'))],
        [_queued('a'), _queued('b'), _queued('c', status: 'conflict')],
      );

      expect([for (final r in merged) (r.id, r.waiting)], [('b', true), ('a', false)]);
    });
  });

  testWidgets('answers never turn a missing value into 0 or no', (tester) async {
    late AppLocalizations l10n;
    await tester.pumpWidget(
      wrapUi(
        Builder(
          builder: (context) {
            l10n = AppLocalizations.of(context)!;
            return const SizedBox();
          },
        ),
      ),
    );
    const number = TemplateField(key: 'n', type: 'number', required: false, labelEn: 'N', labelId: 'N');
    const flag = TemplateField(key: 'b', type: 'boolean', required: false, labelEn: 'B', labelId: 'B');

    expect(answerText(l10n, number, null), 'Not answered');
    expect(answerText(l10n, number, 0), '0');
    expect(answerText(l10n, flag, false), 'No');
    expect(answerText(l10n, flag, null), 'Not answered');
  });

  testWidgets('an old report uses the labels of its own form version', (tester) async {
    await tester.pumpWidget(
      _app(
        _FakeLists(
          reports: {'f': [_sent('a', template: 't1')]},
          templates: [_form('t1', 'Old label', 'Label lama'), _form('t2', 'New label', 'Label baru')],
        ),
        initial: '/reports/a',
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Old label'), findsOneWidget);
    expect(find.text('New label'), findsNothing);
    expect(find.text('0'), findsOneWidget);
    expect(find.textContaining('You'), findsOneWidget);
  });

  testWidgets('an unknown form still lists its answers', (tester) async {
    await tester.pumpWidget(
      _app(
        _FakeLists(reports: {'f': [_sent('a', template: 'gone', answers: {'leaks': 'two'})]}),
        initial: '/reports/a',
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Unknown form'), findsOneWidget);
    expect(find.text('leaks'), findsOneWidget);
    expect(find.text('two'), findsOneWidget);
  });

  testWidgets('the detail follows the language', (tester) async {
    await tester.pumpWidget(
      _app(
        _FakeLists(reports: {'f': [_sent('a')]}, templates: [_form('t1', 'Count', 'Jumlah')]),
        initial: '/reports/a',
        locale: const Locale('id'),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Jumlah'), findsOneWidget);
  });

  testWidgets('tapping a report opens its detail', (tester) async {
    await tester.pumpWidget(
      _app(_FakeLists(reports: {'f': [_sent('a')]}, templates: [_form('t1', 'Count', 'Jumlah')])),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('Form t1'));
    await tester.pumpAndSettle();

    expect(find.text('Count'), findsOneWidget);
  });

  testWidgets('switching farm drops a late answer', (tester) async {
    final gate = Completer<void>();
    await tester.pumpWidget(
      _app(
        _FakeLists(
          reports: {'f': [_sent('a')], 'g': []},
          templates: [_form('t1', 'Count', 'Jumlah')],
          held: {'f': gate},
        ),
      ),
    );
    await tester.pump();
    final container = ProviderScope.containerOf(tester.element(find.byType(ReportListScreen)));
    (container.read(sessionControllerProvider.notifier) as FakeSession).switchTo('g');
    await tester.pumpAndSettle();
    gate.complete();
    await tester.pumpAndSettle();

    expect(find.text('Form t1'), findsNothing);
    expect(find.text('No reports yet.'), findsOneWidget);
  });

  testWidgets('photos still waiting to upload show on a report already sent', (tester) async {
    await tester.pumpWidget(
      _app(
        _FakeLists(reports: {'f': [_sent('a')]}, templates: [_form('t1', 'Count', 'Jumlah')]),
        initial: '/reports/a',
        work: FieldWorkState(
          attachments: [
            PendingAttachment(
              id: 'p1',
              farmId: 'f',
              subjectType: 'field_report',
              subjectId: 'a',
              filePath: 'gone.jpg',
              createdAt: DateTime.utc(2026, 12, 18),
              mimeType: 'image/jpeg',
              byteSize: 1,
              sha256: 'x',
            ),
          ],
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byType(PhotoThumb), findsOneWidget);
  });

  testWidgets('no overflow at large text in either language', (tester) async {
    phoneScreen(tester);
    for (final code in ['en', 'id']) {
      for (final path in ['/reports', '/reports/a']) {
        await tester.pumpWidget(
          _app(
            _FakeLists(
              reports: {'f': [_sent('a')]},
              templates: [_form('t1', 'How many animals were seen near the fence line', 'Berapa banyak ternak terlihat di dekat pagar')],
            ),
            initial: path,
            locale: Locale(code),
            textScale: 1.5,
          ),
        );
        await tester.pumpAndSettle();
        expect(tester.takeException(), isNull, reason: '$code $path');
      }
    }
  });
}
