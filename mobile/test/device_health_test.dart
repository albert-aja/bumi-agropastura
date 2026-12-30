import 'dart:async';

import 'package:bumi_mobile/core/sync/saved_list.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/sensors/device_health_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_lists.dart';
import 'support/fake_session.dart';

Map<String, Object?> _device(
  String serial, {
  bool due = false,
  bool stale = false,
  bool simulated = false,
  String? seen = '2026-12-30T01:00:00Z',
  num? volts = 3.9,
  num? days = 42.7,
}) => {
  'id': serial,
  'serial': serial,
  'typeCode': 'soil_probe',
  'batteryServiceDue': due,
  'stale': stale,
  'simulated': simulated,
  'lastSeenAt': seen,
  'lastBatteryV': volts,
  'batteryRunwayDays': days,
  'attachment': {'targetName': 'North field'},
};

Widget _app(
  SavedListSource source, {
  Locale locale = const Locale('en'),
  double textScale = 1.0,
}) => wrapRoutes(
  [GoRoute(path: '/sensors/devices', builder: (_, _) => const DeviceHealthScreen())],
  initial: '/sensors/devices',
  state: session(
    active: farm(modules: {'water_iot': true}),
    others: [farm(id: 'g', name: 'Kebun Selatan', modules: {'water_iot': true})],
  ),
  locale: locale,
  textScale: textScale,
  overrides: [savedListProvider.overrideWithValue(source)],
);

FakeLists _lists(List<Map<String, Object?>> devices, {DateTime? loadedAt}) =>
    FakeLists(lists: {'f': devices}, loadedAt: loadedAt);

void main() {
  testWidgets('service due comes first, then silent, then fine', (tester) async {
    await tester.pumpWidget(
      _app(_lists([_device('A-fine'), _device('B-silent', stale: true), _device('C-due', due: true)])),
    );
    await tester.pumpAndSettle();

    double top(String serial) => tester.getTopLeft(find.text(serial)).dy;
    expect(top('C-due'), lessThan(top('B-silent')));
    expect(top('B-silent'), lessThan(top('A-fine')));
  });

  testWidgets('missing battery shows a dash', (tester) async {
    await tester.pumpWidget(_app(_lists([_device('A', volts: null, days: null)])));
    await tester.pumpAndSettle();

    expect(find.text('—'), findsOneWidget);
    expect(find.textContaining('0 V'), findsNothing);
    expect(find.textContaining('days left'), findsNothing);
  });

  testWidgets('never seen is not shown as fine', (tester) async {
    await tester.pumpWidget(_app(_lists([_device('A', seen: null)])));
    await tester.pumpAndSettle();

    expect(find.text('Never seen'), findsOneWidget);
    expect(find.text('Reporting'), findsNothing);
  });

  testWidgets('a saved copy older than 3 minutes shows no "OK" badge', (tester) async {
    final old = DateTime.now().subtract(const Duration(minutes: 4));
    await tester.pumpWidget(_app(_lists([_device('A')], loadedAt: old)));
    await tester.pumpAndSettle();

    expect(find.text('A'), findsOneWidget);
    expect(find.text('Reporting'), findsNothing);
  });

  testWidgets('a simulated device is labelled', (tester) async {
    await tester.pumpWidget(_app(_lists([_device('A', simulated: true)])));
    await tester.pumpAndSettle();

    expect(find.text('Simulated'), findsOneWidget);
    expect(find.text('About 42 days left'), findsNothing);
    expect(find.textContaining('About 42 days left'), findsOneWidget);
  });

  testWidgets('it asks again while open and on return', (tester) async {
    final lists = _lists([_device('A')]);
    await tester.pumpWidget(_app(lists));
    await tester.pumpAndSettle();

    await tester.pump(const Duration(seconds: 61));
    expect(lists.loads, 2);

    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(lists.loads, 3);
  });

  testWidgets('a saved copy shown beside an error says how old it is', (tester) async {
    final request = RequestOptions();
    await tester.pumpWidget(
      _app(
        FakeLists(
          kept: SavedList([_device('A')], DateTime(2026, 12, 1, 8)),
          failure: DioException(
            requestOptions: request,
            response: Response(requestOptions: request, statusCode: 401),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('A'), findsOneWidget);
    expect(find.textContaining('Data from'), findsWidgets);
    expect(find.textContaining('Dec 1'), findsOneWidget);
  });

  testWidgets('switching farm drops a late answer', (tester) async {
    final held = Completer<void>();
    await tester.pumpWidget(
      _app(FakeLists(lists: {'f': [_device('OLD')], 'g': [_device('NEW')]}, held: {'f': held})),
    );
    await tester.pump();
    final container = ProviderScope.containerOf(tester.element(find.byType(DeviceHealthScreen)));
    (container.read(sessionControllerProvider.notifier) as FakeSession).switchTo('g');
    await tester.pumpAndSettle();
    held.complete();
    await tester.pumpAndSettle();

    expect(find.text('NEW'), findsOneWidget);
    expect(find.text('OLD'), findsNothing);
  });

  testWidgets('no overflow at large text in either language', (tester) async {
    tester.view.physicalSize = const Size(360, 640);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    for (final locale in const [Locale('en'), Locale('id')]) {
      await tester.pumpWidget(
        _app(_lists([_device('SERIAL-0000-LONG-1', due: true, simulated: true)]), locale: locale, textScale: 1.5),
      );
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull, reason: locale.languageCode);
    }
  });
}
