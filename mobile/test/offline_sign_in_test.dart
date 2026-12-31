import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/features/auth/login_screen.dart';
import 'package:bumi_mobile/features/auth/offline_pin_screen.dart';
import 'package:bumi_mobile/features/auth/offline_pin_tile.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

class MemoryStore implements SecureKeyValueStore {
  final values = <String, String>{};

  @override
  Future<String?> read(String key) async => values[key];

  @override
  Future<void> write(String key, String value) async => values[key] = value;

  @override
  Future<void> deleteAll() async => values.clear();
}

Future<MemoryStore> _signedIn({String? pin}) async {
  final store = MemoryStore();
  final mgr = OfflineSessionManager(store: store);
  await mgr.recordOnlineAuth(userId: 'u1', now: DateTime.now());
  if (pin != null) await mgr.setPin(pin);
  return store;
}

Future<void> _open(
  WidgetTester tester,
  MemoryStore store,
  String path, {
  List<Override> overrides = const [],
}) async {
  phoneScreen(tester);
  await tester.pumpWidget(
    wrapRoutes(
      [
        GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
        GoRoute(
          path: '/pin-unlock',
          builder: (_, _) => const OfflinePinScreen(),
        ),
        GoRoute(
          path: '/tile',
          builder: (_, _) => const Scaffold(body: OfflinePinTile()),
        ),
      ],
      state: session(noFarm: true),
      initial: path,
      overrides: [
        secureStoreProvider.overrideWithValue(store),
        ...overrides,
      ],
    ),
  );
  await tester.pumpAndSettle();
}

void main() {
  setUpAll(() => OfflineSessionManager.hashInline = true);
  tearDownAll(() => OfflineSessionManager.hashInline = false);
  test('another user signing in removes the old PIN', () async {
    final store = await _signedIn(pin: '123456');
    final mgr = OfflineSessionManager(store: store);
    await mgr.recordOnlineAuth(userId: 'u1', now: DateTime.now());
    expect(await mgr.hasPin(), isTrue);
    await mgr.recordOnlineAuth(userId: 'u2', now: DateTime.now());
    expect(await mgr.hasPin(), isFalse);
  });

  test('five wrong PINs in a row remove the PIN', () async {
    final mgr = OfflineSessionManager(store: await _signedIn(pin: '123456'));
    for (var i = 0; i < 4; i++) {
      expect(await mgr.verifyPin('0000'), isFalse);
    }
    expect(await mgr.verifyPin('123456'), isTrue);
    for (var i = 0; i < 5; i++) {
      expect(await mgr.verifyPin('0000'), isFalse);
    }
    expect(await mgr.hasPin(), isFalse);
    expect(await mgr.verifyPin('123456'), isFalse);
  });

  testWidgets('app opens on the PIN screen, and email sign-in stays open', (
    tester,
  ) async {
    await _open(tester, await _signedIn(pin: '123456'), '/login');
    expect(find.byType(OfflinePinScreen), findsOneWidget);

    await tester.tap(find.text('Sign in with email instead'));
    await tester.pumpAndSettle();
    expect(find.byType(LoginScreen), findsOneWidget);
    expect(find.byType(OfflinePinScreen), findsNothing);
  });

  testWidgets('without a PIN the app stays on sign-in', (tester) async {
    await _open(tester, await _signedIn(), '/login');
    expect(find.byType(OfflinePinScreen), findsNothing);
  });

  testWidgets('PIN screen says when no PIN was ever set', (tester) async {
    await _open(tester, await _signedIn(), '/pin-unlock');
    await tester.enterText(find.byType(TextField), '1234');
    await tester.tap(find.text('Unlock'));
    await tester.pumpAndSettle();
    expect(find.textContaining('No shift PIN'), findsOneWidget);
  });

  testWidgets('a PIN unlock that cannot open the data says so', (tester) async {
    await _open(
      tester,
      await _signedIn(pin: '123456'),
      '/pin-unlock',
      overrides: [
        localDatabaseProvider.overrideWith(
          (ref) async => throw StateError('database will not open'),
        ),
      ],
    );
    await tester.enterText(find.byType(TextField), '123456');
    await tester.tap(find.text('Unlock'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(find.text('This did not work. Try again.'), findsOneWidget);
  });

  testWidgets('a PIN can be created from the profile tile', (tester) async {
    final store = await _signedIn();
    await _open(tester, store, '/tile');
    await tester.tap(find.text('Set PIN'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).at(0), '1234');
    await tester.enterText(find.byType(TextField).at(1), '1234');
    await tester.tap(find.text('Save PIN'));
    await tester.pumpAndSettle();
    expect(find.text('PIN must be 6 digits.'), findsOneWidget);

    await tester.enterText(find.byType(TextField).at(0), '123456');
    await tester.enterText(find.byType(TextField).at(1), '9999');
    await tester.tap(find.text('Save PIN'));
    await tester.pumpAndSettle();
    expect(find.text('PINs do not match.'), findsOneWidget);

    await tester.enterText(find.byType(TextField).at(1), '123456');
    await tester.tap(find.text('Save PIN'));
    await tester.pumpAndSettle();
    expect(await OfflineSessionManager(store: store).verifyPin('123456'), isTrue);
    expect(find.text('Offline shift PIN ready'), findsOneWidget);
    expect(find.text('Change PIN'), findsOneWidget);
  });
}
