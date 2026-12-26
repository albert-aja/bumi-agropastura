import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/alerts/alert_text.dart';
import 'package:bumi_mobile/features/map/tracker_panel.dart';
import 'package:bumi_mobile/features/map/trackers.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

const _cow = {
  'deviceId': 'd1', 'kind': 'animal', 'subjectId': 'a1', 'label': 'COW-01', 'batteryV': 4.1,
  'stale': false, 'outside': true,
  'latest': {'ts': '2026-12-25T03:00:00Z', 'lat': -6.9, 'lon': 107.6, 'accuracyM': 4},
};
const _silent = {
  'deviceId': 'd2', 'kind': 'tractor', 'subjectId': 't1', 'label': 'Tractor 1', 'batteryV': null,
  'stale': true, 'outside': false, 'latest': null,
};

class _FakeSource implements TrackerSource {
  int loads = 0;
  bool trackFails = false;

  @override
  Future<List<Tracker>> load(String farmId) async {
    loads++;
    return [Tracker.fromJson(_cow), Tracker.fromJson(_silent)];
  }

  @override
  Future<List<Fix>> track(String farmId, String deviceId) async {
    if (trackFails) throw Exception('403');
    return const [
      Fix(ts: '2026-12-25T02:59:00Z', lat: -6.9, lon: 107.6),
      Fix(ts: '2026-12-25T03:00:00Z', lat: -6.9, lon: 107.7),
    ];
  }
}

Widget _app(
  _FakeSource source, {
  bool online = true,
  String? picked,
  Locale locale = const Locale('en'),
  void Function(List<Tracker>, List<Fix>)? onData,
}) => ProviderScope(
  overrides: [trackerSourceProvider.overrideWithValue(source)],
  child: MaterialApp(
    theme: buildAppTheme(),
    locale: locale,
    localizationsDelegates: bumiLocalizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(
      body: TrackerPanel(
        farmId: 'f1',
        online: online,
        pickedId: picked,
        onData: onData ?? (_, _) {},
        onClose: () {},
      ),
    ),
  ),
);

Future<void> _stop(WidgetTester tester) => tester.pumpWidget(const SizedBox());

void main() {
  test('parses a tracker without a fix and ranks outside over stale', () {
    final silent = Tracker.fromJson(_silent);
    expect(silent.latest, isNull);
    expect(trackerState(silent), TrackerState.stale);
    expect(trackerState(Tracker.fromJson({..._cow, 'stale': true})), TrackerState.outside);
  });

  test('marks only trackers with a fix and draws a trail from two fixes on', () {
    final markers = trackerGeoJson([Tracker.fromJson(_cow), Tracker.fromJson(_silent)]);
    expect((markers['features'] as List).length, 1);
    expect((trailGeoJson(const [])['features'] as List), isEmpty);
    expect((trailGeoJson(const [Fix(ts: 't', lat: 1, lon: 2)])['features'] as List), isEmpty);
  });

  testWidgets('polls every 15 seconds and hands over trackers and trail', (tester) async {
    final source = _FakeSource();
    var trackers = <Tracker>[];
    var trail = <Fix>[];
    await tester.pumpWidget(
      _app(source, picked: 'd1', onData: (t, f) {
        trackers = t;
        trail = f;
      }),
    );
    await tester.pumpAndSettle();
    expect(trackers.length, 2);
    expect(trail.length, 2);
    await tester.pump(const Duration(seconds: 15));
    expect(source.loads, 2);
    await _stop(tester);
  });

  testWidgets('a failing trail does not freeze the markers', (tester) async {
    final source = _FakeSource()..trackFails = true;
    var trackers = <Tracker>[];
    await tester.pumpWidget(
      _app(source, picked: 'd1', onData: (t, _) => trackers = t),
    );
    await tester.pumpAndSettle();
    expect(trackers.length, 2);
    await _stop(tester);
  });

  testWidgets('writes the battery the Indonesian way', (tester) async {
    await tester.pumpWidget(
      _app(_FakeSource(), picked: 'd1', locale: const Locale('id')),
    );
    await tester.pumpAndSettle();
    expect(find.text('Baterai 4,1 V'), findsOneWidget);
    await _stop(tester);
  });

  testWidgets('shows the picked tracker in both languages', (tester) async {
    await tester.pumpWidget(_app(_FakeSource(), picked: 'd1'));
    await tester.pumpAndSettle();
    for (final text in ['COW-01', 'Outside its paddock', 'Battery 4.1 V']) {
      expect(find.text(text), findsOneWidget);
    }
    expect(find.textContaining('Last seen'), findsOneWidget);
    await _stop(tester);
    await tester.pumpWidget(_app(_FakeSource(), picked: 'd2', locale: const Locale('id')));
    await tester.pumpAndSettle();
    expect(find.text('Belum ada posisi'), findsOneWidget);
    await _stop(tester);
  });

  testWidgets('offline says positions need a connection and asks for nothing', (tester) async {
    final source = _FakeSource();
    var trackers = [Tracker.fromJson(_cow)];
    await tester.pumpWidget(_app(source, online: false, onData: (t, _) => trackers = t));
    await tester.pumpAndSettle();
    expect(find.text('Positions need a connection'), findsOneWidget);
    expect(source.loads, 0);
    expect(trackers, isEmpty);
    await _stop(tester);
  });

  testWidgets('words a paddock exit in the user\'s language', (tester) async {
    late AppLocalizations id;
    await tester.pumpWidget(
      MaterialApp(
        locale: const Locale('id'),
        localizationsDelegates: bumiLocalizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Builder(builder: (context) {
          id = AppLocalizations.of(context)!;
          return const SizedBox();
        }),
      ),
    );
    final json = {
      'id': '1', 'code': 'PADDOCK_EXIT', 'severity': 'WARNING', 'status': 'OPEN', 'message': 'server text',
      'details': {'animalTag': 'COW-01', 'paddockName': 'North'},
    };
    final alert = AlertItem.fromJson(json);
    expect(alertText(id, alert), 'Hewan COW-01 keluar dari padang North');
    expect(alertText(id, AlertItem.fromJson(alert.toJson().cast<String, dynamic>())), 'Hewan COW-01 keluar dari padang North');
    // cached before details were kept
    expect(alertText(id, AlertItem.fromJson({...json}..remove('details'))), 'server text');
  });
}
