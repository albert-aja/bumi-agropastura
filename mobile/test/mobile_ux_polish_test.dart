import 'dart:async';

import 'package:bumi_mobile/core/auth/offline_session_manager.dart';
import 'package:bumi_mobile/core/db/local_database.dart';
import 'package:bumi_mobile/features/auth/login_screen.dart';
import 'package:bumi_mobile/features/auth/shift_pin_nudge.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/onboarding/permission_gateway.dart';
import 'package:bumi_mobile/features/onboarding/permissions_screen.dart';
import 'package:bumi_mobile/features/scan/nfc_reader.dart';
import 'package:bumi_mobile/features/scan/scan_screen.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

class _SlowSession extends FakeSession {
  _SlowSession(super.ref, super.initial, this.gate);

  final Completer<void> gate;
  int calls = 0;

  @override
  Future<void> signInWithPassword({
    required String email,
    required String password,
  }) {
    calls++;
    return gate.future;
  }

  @override
  Future<void> requestSmsCode(String phone) {
    calls++;
    return gate.future;
  }
}

class _MemStore implements SecureKeyValueStore {
  final data = <String, String>{};

  @override
  Future<void> deleteAll() async => data.clear();

  @override
  Future<String?> read(String key) async => data[key];

  @override
  Future<void> write(String key, String value) async => data[key] = value;
}

class _FakeScanner extends MobileScannerController {
  _FakeScanner({this.torch = TorchState.off}) {
    value = value.copyWith(torchState: torch);
  }

  final TorchState torch;

  @override
  Future<void> start({CameraFacing? cameraDirection, CameraLensType? cameraLensType}) async {
    value = value.copyWith(isInitialized: false, torchState: torch);
  }

  @override
  Future<void> stop() async {}

  @override
  Future<void> toggleTorch() async {
    value = value.copyWith(
      torchState: value.torchState == TorchState.on ? TorchState.off : TorchState.on,
    );
  }
}

class _NoNfc implements NfcReader {
  @override
  Future<bool> isAvailable() async => false;

  @override
  Future<void> start(void Function(String raw) onTag) async {}

  @override
  Future<void> stop() async {}

  @override
  Future<NfcWriteResult> writeUri(String uri) async => NfcWriteResult.unavailable;
}

class _Gateway implements PermissionGateway {
  _Gateway({this.refuses = const {}});

  /// Permissions the phone will not ask about again.
  final Set<AppPermission> refuses;
  final granted = <AppPermission>{AppPermission.photos};
  final asked = <AppPermission>[];
  int settingsOpened = 0;

  @override
  Future<PermissionState> status(AppPermission p) async =>
      granted.contains(p) ? PermissionState.granted : PermissionState.denied;

  @override
  Future<PermissionState> request(AppPermission p) async {
    asked.add(p);
    if (refuses.contains(p)) return PermissionState.permanentlyDenied;
    granted.add(p);
    return PermissionState.granted;
  }

  @override
  Future<void> openSettings() async => settingsOpened++;
}

class _Primer implements PrimerStore {
  bool done = false;

  @override
  Future<bool> isDone() async => done;

  @override
  Future<void> markDone() async => done = true;
}

void main() {
  group('login', () {
    late _SlowSession fake;
    late Completer<void> gate;

    Future<void> open(WidgetTester tester) async {
      phoneScreen(tester);
      gate = Completer<void>();
      await tester.pumpWidget(
        wrapRoutes(
          [
            GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
            stub('/home'),
          ],
          state: session(noFarm: true),
          initial: '/login',
          overrides: [
            sessionControllerProvider.overrideWith(
              (ref) => fake = _SlowSession(ref, session(noFarm: true), gate),
            ),
          ],
        ),
      );
      await tester.pumpAndSettle();
    }

    FilledButton button(WidgetTester tester) => tester.widget<FilledButton>(
      find.byWidgetPredicate((w) => w is FilledButton),
    );

    testWidgets('email sign-in shows progress, locks the form, sends once', (tester) async {
      await open(tester);
      await tester.enterText(find.byType(TextField).first, 'a@b.c');
      await tester.enterText(find.byType(TextField).last, 'secret');
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pump();

      expect(find.byType(CircularProgressIndicator), findsOneWidget);
      expect(find.text('Signing in…'), findsOneWidget);
      expect(button(tester).onPressed, isNull);
      for (final field in tester.widgetList<TextField>(find.byType(TextField))) {
        expect(field.enabled, isFalse);
      }
      expect(fake.calls, 1);

      gate.complete();
      await tester.pumpAndSettle();
      expect(find.text('at /home'), findsOneWidget);
      expect(tester.testTextInput.isVisible, isFalse);
    });

    testWidgets('a finished sign-in drops keyboard focus', (tester) async {
      await open(tester);
      await tester.showKeyboard(find.byType(TextField).last);
      final node = FocusManager.instance.primaryFocus!;
      await tester.testTextInput.receiveAction(TextInputAction.done);
      gate.complete();
      await tester.pumpAndSettle();
      expect(node.hasFocus, isFalse);
      expect(tester.testTextInput.isVisible, isFalse);
    });

    testWidgets('sending an SMS code locks the form and the method switch', (tester) async {
      await open(tester);
      await tester.tap(find.text('Phone (SMS)'));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField), '081234567890');
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pump();

      expect(find.text('Sending code…'), findsOneWidget);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);
      expect(tester.widget<TextField>(find.byType(TextField)).enabled, isFalse);
      expect(
        tester.widget<SegmentedButton<bool>>(find.byType(SegmentedButton<bool>)).onSelectionChanged,
        isNull,
      );
      gate.complete();
      await tester.pump();
      await tester.pumpWidget(const SizedBox());
    });
  });

  group('scanner torch', () {
    Future<void> open(WidgetTester tester, TorchState torch) async {
      phoneScreen(tester);
      await tester.pumpWidget(
        wrapRoutes(
          [GoRoute(path: '/scan', builder: (_, _) => const ScanScreen())],
          state: session(),
          initial: '/scan',
          overrides: [
            nfcReaderProvider.overrideWithValue(_NoNfc()),
            scannerControllerFactoryProvider.overrideWithValue(() => _FakeScanner(torch: torch)),
          ],
        ),
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
    }

    testWidgets('toggles and says what the next tap does', (tester) async {
      await open(tester, TorchState.off);
      final on = find.byTooltip('Turn flashlight on');
      expect(on, findsOneWidget);
      expect(tester.getSize(on).height, greaterThanOrEqualTo(48));

      await tester.tap(on);
      await tester.pump();
      expect(find.byTooltip('Turn flashlight off'), findsOneWidget);
      expect(find.byIcon(Icons.flash_on), findsOneWidget);
      expect(tester.widget<MobileScanner>(find.byType(MobileScanner)).tapToFocus, isTrue);
    });

    testWidgets('is hidden on a phone with no torch', (tester) async {
      await open(tester, TorchState.unavailable);
      expect(find.byTooltip('Turn flashlight on'), findsNothing);
    });
  });

  group('Shift PIN nudge', () {
    Future<_MemStore> open(WidgetTester tester, {bool withPin = false, Locale locale = const Locale('en')}) async {
      phoneScreen(tester);
      final store = _MemStore();
      if (withPin) store.data['bumi.pin_hash'] = 'x';
      await tester.pumpWidget(
        wrapRoutes(
          [GoRoute(path: '/home', builder: (_, _) => const Scaffold(body: ShiftPinNudge()))],
          state: session(),
          locale: locale,
          overrides: [secureStoreProvider.overrideWithValue(store)],
        ),
      );
      await tester.pumpAndSettle();
      return store;
    }

    testWidgets('shows without a PIN and stays dismissed', (tester) async {
      await open(tester);
      expect(find.text('Open faster with a Shift PIN'), findsOneWidget);
      await tester.tap(find.text('Not now'));
      await tester.pumpAndSettle();
      expect(find.text('Open faster with a Shift PIN'), findsNothing);
    });

    testWidgets('is absent when a PIN exists', (tester) async {
      await open(tester, withPin: true);
      expect(find.text('Open faster with a Shift PIN'), findsNothing);
    });

    testWidgets('opens the PIN setup dialog, in Indonesian too', (tester) async {
      await open(tester, locale: const Locale('id'));
      expect(find.text('Buka lebih cepat dengan PIN shift'), findsOneWidget);
      await tester.tap(find.byType(FilledButton));
      await tester.pumpAndSettle();
      expect(find.byType(AlertDialog), findsOneWidget);
    });
  });

  group('permissions primer', () {
    late _Primer primer;

    Future<void> open(WidgetTester tester, _Gateway gateway,
        {Size size = const Size(360, 800), Locale locale = const Locale('en'), double scale = 1}) async {
      tester.view.physicalSize = size;
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      primer = _Primer();
      await tester.pumpWidget(
        wrapRoutes(
          [
            GoRoute(path: '/permissions', builder: (_, _) => const PermissionsScreen()),
            stub('/home'),
          ],
          state: session(),
          initial: '/permissions',
          locale: locale,
          textScale: scale,
          overrides: [
            permissionGatewayProvider.overrideWithValue(gateway),
            primerStoreProvider.overrideWithValue(primer),
          ],
        ),
      );
      await tester.pumpAndSettle();
    }

    double dot(WidgetTester tester, int i) => tester.getSize(find.byKey(ValueKey('perm-dot-$i'))).width;

    void onStep(WidgetTester tester, int step) {
      for (var i = 0; i < 4; i++) {
        expect(dot(tester, i), i == step ? greaterThan(dot(tester, (i + 1) % 4)) : lessThan(dot(tester, step)));
      }
    }

    Future<void> swipe(WidgetTester tester) async {
      await tester.fling(find.byType(PageView), const Offset(-300, 0), 1000);
      await tester.pumpAndSettle();
    }

    testWidgets('swipes through four slides and the dots follow', (tester) async {
      final gateway = _Gateway();
      await open(tester, gateway);
      for (final (step, title) in ['Camera', 'Photos', 'Location (GPS)', 'Notifications'].indexed) {
        expect(find.text(title), findsOneWidget);
        onStep(tester, step);
        if (step < 3) await swipe(tester);
      }
      expect(gateway.asked, isEmpty);
      expect(primer.done, isFalse);
    });

    testWidgets('each slide shows its own picture', (tester) async {
      await open(tester, _Gateway());
      for (final name in ['camera', 'gallery', 'gps', 'notification']) {
        final image = tester.widget<Image>(find.byType(Image)).image as ResizeImage;
        expect((image.imageProvider as AssetImage).assetName, 'assets/onboarding/$name.png');
        if (name != 'notification') await swipe(tester);
      }
    });

    testWidgets('Allow asks for this slide only, then moves on; the last one finishes', (tester) async {
      final gateway = _Gateway();
      await open(tester, gateway);
      await tester.tap(find.widgetWithText(FilledButton, 'Allow'));
      await tester.pumpAndSettle();
      expect(gateway.asked, [AppPermission.camera]);
      onStep(tester, 1);

      // photos need no permission
      expect(find.text('Allowed').hitTestable(), findsOneWidget);
      expect(find.text('Maybe later').hitTestable(), findsNothing);
      await tester.tap(find.widgetWithText(FilledButton, 'Next'));
      await tester.pumpAndSettle();

      await tester.tap(find.widgetWithText(FilledButton, 'Allow'));
      await tester.pumpAndSettle();
      onStep(tester, 3);
      await tester.tap(find.widgetWithText(FilledButton, 'Allow'));
      await tester.pumpAndSettle();
      expect(gateway.asked, [AppPermission.camera, AppPermission.location, AppPermission.notifications]);
      expect(primer.done, isTrue);
      expect(find.text('at /home'), findsOneWidget);
    });

    testWidgets('an already allowed last slide offers Get Started', (tester) async {
      final gateway = _Gateway()..granted.addAll(AppPermission.values);
      await open(tester, gateway);
      expect(find.text('Allowed').hitTestable(), findsOneWidget);
      for (var i = 0; i < 3; i++) {
        await tester.tap(find.widgetWithText(FilledButton, 'Next'));
        await tester.pumpAndSettle();
      }
      await tester.tap(find.widgetWithText(FilledButton, 'Get Started'));
      await tester.pumpAndSettle();
      expect(gateway.asked, isEmpty);
      expect(primer.done, isTrue);
      expect(find.text('at /home'), findsOneWidget);
    });

    testWidgets('a permanent refusal stays on the slide and offers Settings', (tester) async {
      final gateway = _Gateway(refuses: {AppPermission.camera});
      await open(tester, gateway);
      await tester.tap(find.widgetWithText(FilledButton, 'Allow'));
      await tester.pumpAndSettle();
      onStep(tester, 0);
      await tester.tap(find.widgetWithText(FilledButton, 'Open Settings'));
      await tester.pumpAndSettle();
      expect(gateway.settingsOpened, 1);
    });

    testWidgets('Maybe later passes one permission and stays in the slider', (tester) async {
      final gateway = _Gateway();
      await open(tester, gateway);
      await tester.tap(find.text('Maybe later'));
      await tester.pumpAndSettle();
      onStep(tester, 1);
      expect(gateway.asked, isEmpty);
      expect(primer.done, isFalse);
    });

    testWidgets('Skip is a full touch target, asks nothing and is remembered', (tester) async {
      final gateway = _Gateway();
      await open(tester, gateway);
      final skip = find.widgetWithText(TextButton, 'Skip');
      expect(tester.getSize(skip).height, greaterThanOrEqualTo(48));
      expect(tester.getSize(skip).width, greaterThanOrEqualTo(48));
      await tester.tap(skip);
      await tester.pumpAndSettle();
      expect(gateway.asked, isEmpty);
      expect(primer.done, isTrue);
      expect(find.text('at /home'), findsOneWidget);
    });

    testWidgets('fits a small phone with large Indonesian text', (tester) async {
      await open(tester, _Gateway(), size: const Size(320, 560), locale: const Locale('id'), scale: 1.6);
      for (var i = 0; i < 3; i++) {
        await swipe(tester);
        expect(tester.takeException(), isNull);
      }
    });

    test('the choice is kept in app_settings and survives a data wipe', () async {
      sqfliteFfiInit();
      final db = await LocalDatabase.open(
        factory: databaseFactoryFfi,
        pathOverride: inMemoryDatabasePath,
      );
      addTearDown(db.close);
      final store = DatabasePrimerStore(() async => db);
      expect(await store.isDone(), isFalse);
      await store.markDone();
      await db.clearAll();
      expect(await store.isDone(), isTrue);
    });
  });
}
