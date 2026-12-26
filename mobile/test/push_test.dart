import 'dart:async';

import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/push/push_service.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/notifications/push_widgets.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'support/fake_session.dart';

class FakePlatform implements PushPlatform {
  FakePlatform({this.ready = true, this.current = PushPermission.unknown, this.answer = PushPermission.granted});

  bool ready;
  PushPermission current;
  PushPermission answer;
  String? tokenValue = 'tok-1';
  int asked = 0;
  int deleted = 0;
  PushMessage? first;
  final refresh = StreamController<String>.broadcast();
  final fg = StreamController<PushMessage>.broadcast();
  final open = StreamController<PushMessage>.broadcast();

  @override
  Future<bool> init() async => ready;

  @override
  String get platformName => 'android';

  @override
  Future<PushPermission> permission() async => current;

  @override
  Future<PushPermission> requestPermission() async {
    asked++;
    return current = answer;
  }

  @override
  Future<String?> token() async => tokenValue;

  @override
  Stream<String> get tokenRefresh => refresh.stream;

  @override
  Future<void> deleteToken() async {
    deleted++;
    tokenValue = null;
  }

  @override
  Stream<PushMessage> get foreground => fg.stream;

  @override
  Stream<PushMessage> get opened => open.stream;

  @override
  Future<PushMessage?> initialMessage() async => first;
}

class FakeApi implements PushApi {
  bool offline = false;
  bool fire = true;
  final registered = <List<String>>[];
  final removed = <String>[];

  void _check() {
    if (offline) throw Exception('offline');
  }

  @override
  Future<void> registerPushToken(String token, String platform, String locale) async {
    _check();
    registered.add([token, platform, locale]);
  }

  @override
  Future<void> deletePushToken(String token) async {
    _check();
    removed.add(token);
  }

  @override
  Future<bool> fireMessagesOn() async {
    _check();
    return fire;
  }

  @override
  Future<bool> setFireMessages(bool on) async {
    _check();
    return fire = on;
  }
}

class MemStore implements SecureKeyValueStore {
  final data = <String, String>{};

  @override
  Future<String?> read(String key) async => data[key];

  @override
  Future<void> write(String key, String value) async => data[key] = value;

  @override
  Future<void> deleteAll() async => data.clear();
}

const fireMsg = PushMessage(title: 'Smoke', body: 'Smoke seen at stop 3', route: '/fire?farmId=f2', farmId: 'f2');

void main() {
  late FakePlatform platform;
  late FakeApi api;
  late MemStore store;

  setUp(() {
    platform = FakePlatform();
    api = FakeApi();
    store = MemStore();
  });

  PushController controller({bool signedIn = true}) {
    final c = PushController(
      platform: platform,
      api: () => api,
      store: store,
      locale: () => 'id',
      signedIn: () => signedIn,
    );
    addTearDown(c.dispose);
    return c;
  }

  test('sends the token after sign-in and again when Firebase refreshes it', () async {
    platform.current = PushPermission.granted;
    final c = controller();
    await c.onSignedIn();
    expect(api.registered, [
      ['tok-1', 'android', 'id'],
    ]);
    expect(c.state.fireOn, isTrue);

    platform.refresh.add('tok-2');
    await pumpEventQueue();
    expect(api.registered.last, ['tok-2', 'android', 'id']);
  });

  test('sign-in sends nothing until the user allows messages', () async {
    final c = controller();
    await c.onSignedIn();
    expect(api.registered, isEmpty);
    expect(platform.asked, 0);
  });

  test('sign-out removes the token on the server and in Firebase', () async {
    platform.current = PushPermission.granted;
    final c = controller();
    await c.onSignedIn();
    await c.signOut();
    expect(api.removed, ['tok-1']);
    expect(platform.deleted, 1);
  });

  test('offline sign-out still removes the Firebase token', () async {
    platform.current = PushPermission.granted;
    final c = controller();
    await c.onSignedIn();
    api.offline = true;
    await c.signOut();
    expect(api.removed, isEmpty);
    expect(platform.deleted, 1);
  });

  test('fire screen asks once; a refusal is remembered and nothing is sent', () async {
    platform.answer = PushPermission.denied;
    final c = controller();
    await c.askOnce();
    await c.askOnce();
    expect(platform.asked, 1);
    expect(c.state.permission, PushPermission.denied);
    expect(api.registered, isEmpty);
  });

  test('allowing on the fire screen sends the token at once', () async {
    final c = controller();
    await c.askOnce();
    expect(api.registered.single.first, 'tok-1');
  });

  test('without Firebase config nothing is asked or sent and sign-out is safe', () async {
    platform.ready = false;
    final c = controller();
    await c.askOnce();
    await c.onSignedIn();
    await c.signOut();
    expect(c.state.available, isFalse);
    expect(platform.asked, 0);
    expect(platform.deleted, 0);
    expect(api.registered, isEmpty);
  });

  group('widgets', () {
    Widget app(Widget child, {GlobalKey<ScaffoldMessengerState>? key}) => ProviderScope(
      overrides: [
        pushPlatformProvider.overrideWithValue(platform),
        secureStoreProvider.overrideWithValue(store),
        sessionControllerProvider.overrideWith((ref) => FakeSession(ref, session())),
      ],
      child: MaterialApp(
        locale: const Locale('en'),
        supportedLocales: AppLocalizations.supportedLocales,
        localizationsDelegates: bumiLocalizationsDelegates,
        scaffoldMessengerKey: key,
        home: Scaffold(body: child),
      ),
    );

    testWidgets('a refused permission shows a hint in the profile', (tester) async {
      platform.current = PushPermission.denied;
      await tester.pumpWidget(app(const PushTile()));
      await tester.pumpAndSettle();
      final l10n = await AppLocalizations.delegate.load(const Locale('en'));
      expect(find.text(l10n.pushDenied), findsOneWidget);
      expect(find.byType(Switch), findsNothing);
    });

    testWidgets('no Firebase config shows the not set up hint', (tester) async {
      platform.ready = false;
      await tester.pumpWidget(app(const PushTile()));
      await tester.pumpAndSettle();
      final l10n = await AppLocalizations.delegate.load(const Locale('en'));
      expect(find.text(l10n.pushUnavailable), findsOneWidget);
    });

    testWidgets('tapping a message opens fire watch for that farm', (tester) async {
      final opened = <String?>[];
      platform.first = fireMsg;
      await tester.pumpWidget(app(PushListener(
        messengerKey: GlobalKey(),
        onOpenFire: opened.add,
        onSync: () {},
        child: const SizedBox(),
      )));
      await tester.pumpAndSettle();
      expect(opened, ['f2']);

      platform.open.add(const PushMessage(route: '/fire?farmId=f3', farmId: 'f3'));
      platform.open.add(const PushMessage(route: '/other'));
      await tester.pumpAndSettle();
      expect(opened, ['f2', 'f3']);
    });

    testWidgets('a message while the app is open shows a banner and starts a sync', (tester) async {
      final key = GlobalKey<ScaffoldMessengerState>();
      final opened = <String?>[];
      var syncs = 0;
      await tester.pumpWidget(app(
        PushListener(
          messengerKey: key,
          onOpenFire: opened.add,
          onSync: () => syncs++,
          child: const SizedBox(),
        ),
        key: key,
      ));
      await tester.pumpAndSettle();

      platform.fg.add(fireMsg);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      expect(syncs, 1);
      expect(find.text('Smoke seen at stop 3'), findsOneWidget);

      await tester.pumpAndSettle();
      await tester.tap(find.byType(SnackBarAction));
      await tester.pump();
      expect(opened, ['f2']);
    });
  });
}
