import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/widgets/buttons.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:bumi_mobile/features/home/home_screen.dart';
import 'package:bumi_mobile/features/work/work_list.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/report_screen.dart';
import 'package:bumi_mobile/features/work/work_models.dart';
import 'package:bumi_mobile/features/work/work_order_screen.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

class _Session extends SessionController {
  _Session(super.ref) {
    state = const SessionState(
      isAuthenticated: true,
      userId: 'me',
      activeFarmId: 'f',
      farms: [
        BootstrapFarm(
          id: 'f',
          organizationId: 'o',
          code: 'A',
          name: 'A',
          timezone: 'Asia/Jakarta',
          role: 'field_operator',
          scopes: ['all'],
          enabledModules: {'field_ops': true},
        ),
      ],
    );
  }
}

class _Work extends FieldWorkController {
  _Work(super.ref, FieldWorkState initial) {
    state = initial;
  }
  final submitted = <Map<String, Object?>>[];

  @override
  Future<String> submitReport({
    required String templateId,
    required Map<String, Object?> answers,
    String? workOrderId,
    GpsFix? gps,
    List<CapturedPhoto> photos = const [],
  }) async {
    submitted.add(answers);
    return 'r';
  }

  @override
  Future<void> sync() async {}
}

const _order = WorkOrder(
  id: 'wo1',
  title: 'Flush lines',
  status: 'in_progress',
  checklist: [
    ChecklistItem(id: 'i1', label: 'Close valve', required: true, done: false),
  ],
);

const _template = ReportTemplate(
  id: 't1',
  kind: 'inspection',
  nameEn: 'Pump inspection',
  nameId: 'Inspeksi pompa',
  fields: [
    TemplateField(
      key: 'running',
      type: 'boolean',
      required: true,
      labelEn: 'Pump runs',
      labelId: 'x',
    ),
    TemplateField(
      key: 'bar',
      type: 'number',
      required: false,
      labelEn: 'Pressure',
      labelId: 'x',
    ),
  ],
);

late _Work _work;

Widget _wrap(
  Widget screen,
  FieldWorkState work, {
  Locale locale = const Locale('en'),
}) => ProviderScope(
  overrides: [
    sessionControllerProvider.overrideWith(_Session.new),
    fieldWorkProvider.overrideWith((ref) => _work = _Work(ref, work)),
  ],
  child: MaterialApp(
    locale: locale,
    localizationsDelegates: bumiLocalizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: screen,
  ),
);

void _tallScreen(WidgetTester tester) {
  tester.view.physicalSize = const Size(800, 2000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
}

void main() {
  testWidgets('work tile shows status and priority as words', (tester) async {
    const late = WorkOrder(
      id: 'x',
      title: 'Late job',
      status: 'assigned',
      priority: 'high',
      checklist: [],
    );
    await tester.pumpWidget(
      _wrap(const Scaffold(body: WorkOrderTile(late)), const FieldWorkState()),
    );
    expect(find.widgetWithText(StatusChip, 'Not started'), findsOneWidget);
    expect(find.widgetWithText(StatusChip, 'High priority'), findsOneWidget);
  });

  testWidgets('equipment service reminder shows current and due meter', (
    tester,
  ) async {
    await tester.pumpWidget(
      _wrap(
        EquipmentServiceReminderTile(
          unit: {
            'id': 'u1',
            'code': 'TR-1',
            'name': 'Tractor',
            'engineHours': 1300,
            'serviceIntervalHours': 100,
            'serviceBaselineHours': 1200,
          },
          onTap: () {},
        ),
        const FieldWorkState(),
      ),
    );

    expect(find.text('TR-1 · Tractor'), findsOneWidget);
    expect(find.text('Meter: 1,300 h · due at 1,300 h'), findsOneWidget);
    expect(find.text('Service due'), findsOneWidget);
  });

  testWidgets('due equipment appears in My Work', (tester) async {
    await tester.pumpWidget(
      _wrap(
        const HomeScreen(),
        const FieldWorkState(
          equipment: [
            {
              'id': 'u1',
              'code': 'TR-1',
              'name': 'Tractor',
              'status': 'operational',
              'engineHours': 1300,
              'serviceIntervalHours': 100,
              'serviceBaselineHours': 1200,
            },
          ],
        ),
      ),
    );

    expect(find.text('TR-1 · Tractor'), findsOneWidget);
    expect(find.text('Service due'), findsOneWidget);
  });

  testWidgets('complete and save sit in the bottom bar', (tester) async {
    _tallScreen(tester);
    await tester.pumpWidget(
      _wrap(
        const WorkOrderScreen(orderId: 'wo1'),
        const FieldWorkState(orders: [_order]),
      ),
    );
    expect(
      find.descendant(
        of: find.byType(BottomActionBar),
        matching: find.text('Complete work'),
      ),
      findsOneWidget,
    );
  });

  testWidgets('cannot complete while a required item is open', (tester) async {
    _tallScreen(tester);
    await tester.pumpWidget(
      _wrap(
        const WorkOrderScreen(orderId: 'wo1'),
        const FieldWorkState(orders: [_order]),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Finish all required items first.'), findsOneWidget);
    final button = tester.widget<FilledButton>(
      find.ancestor(
        of: find.text('Complete work'),
        matching: find.bySubtype<FilledButton>(),
      ),
    );
    expect(button.onPressed, isNull);
  });

  testWidgets('required answer blocks save; blank number is left out, not 0', (
    tester,
  ) async {
    _tallScreen(tester);
    await tester.pumpWidget(
      _wrap(
        const ReportScreen(kind: 'inspection'),
        const FieldWorkState(templates: [_template]),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('Choose a form'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Pump inspection').last);
    await tester.pumpAndSettle();

    await tester.tap(find.text('Save report'));
    await tester.pumpAndSettle();
    expect(find.text('This answer is required.'), findsOneWidget);
    expect(_work.submitted, isEmpty);

    await tester.tap(find.text('Pump runs *'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('No').last);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save report'));
    await tester.pumpAndSettle();
    expect(_work.submitted.single, {'running': false});
  });

  testWidgets('work order shows a hint only where one exists', (tester) async {
    _tallScreen(tester);
    await tester.pumpWidget(
      _wrap(
        const WorkOrderScreen(orderId: 'wo1'),
        const FieldWorkState(
          orders: [
            WorkOrder(
              id: 'wo1',
              title: 'Flush lines',
              status: 'in_progress',
              checklist: [
                ChecklistItem(
                  id: 'i1',
                  label: 'Close valve',
                  required: true,
                  done: false,
                  watchOut: 'Jangan ditebak',
                ),
                ChecklistItem(id: 'i2', label: 'Flush', required: true, done: false),
              ],
            ),
          ],
        ),
        locale: const Locale('id'),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('Hindari: Jangan ditebak'), findsOneWidget);
    expect(find.textContaining('Hindari:'), findsOneWidget);
  });
}
