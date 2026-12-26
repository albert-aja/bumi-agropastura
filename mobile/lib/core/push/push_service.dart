import 'dart:async';
import 'dart:io';

import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../features/farm_context/farm_context_provider.dart';
import '../auth/offline_session_manager.dart';

enum PushPermission { unknown, granted, denied }

class PushMessage {
  const PushMessage({this.title, this.body, this.route, this.farmId});

  final String? title;
  final String? body;
  final String? route;
  final String? farmId;

  bool get isFire => route != null && route!.startsWith('/fire');
}

/// What the app needs from Firebase Messaging, so tests can swap it.
abstract class PushPlatform {
  /// False when push cannot work here: no Firebase config, desktop or web.
  Future<bool> init();
  String get platformName;
  Future<PushPermission> permission();
  Future<PushPermission> requestPermission();
  Future<String?> token();
  Stream<String> get tokenRefresh;
  Future<void> deleteToken();
  Stream<PushMessage> get foreground;
  Stream<PushMessage> get opened;
  Future<PushMessage?> initialMessage();
}

/// Server side of push: the token for this phone and the fire messages switch.
abstract class PushApi {
  Future<void> registerPushToken(String token, String platform, String locale);
  Future<void> deletePushToken(String token);
  Future<bool> fireMessagesOn();
  Future<bool> setFireMessages(bool on);
}

class FirebasePushPlatform implements PushPlatform {
  @override
  Future<bool> init() async {
    if (!Platform.isAndroid && !Platform.isIOS) return false;
    try {
      // Without google-services.json this throws and push stays off.
      await Firebase.initializeApp();
      return true;
    } catch (_) {
      return false;
    }
  }

  FirebaseMessaging get _fm => FirebaseMessaging.instance;

  @override
  String get platformName => Platform.isIOS ? 'ios' : 'android';

  static PushPermission _map(AuthorizationStatus s) => switch (s) {
    AuthorizationStatus.authorized || AuthorizationStatus.provisional => PushPermission.granted,
    AuthorizationStatus.denied || AuthorizationStatus.deniedPermanently => PushPermission.denied,
    AuthorizationStatus.notDetermined => PushPermission.unknown,
  };

  static PushMessage _message(RemoteMessage m) => PushMessage(
    title: m.notification?.title,
    body: m.notification?.body,
    route: m.data['route'] as String?,
    farmId: m.data['farmId'] as String?,
  );

  @override
  Future<PushPermission> permission() async =>
      _map((await _fm.getNotificationSettings()).authorizationStatus);

  @override
  Future<PushPermission> requestPermission() async =>
      _map((await _fm.requestPermission()).authorizationStatus);

  // The server sends to FCM registration tokens; the newer FID API needs an opt-in
  // in the manifest and turns tokens off, so the token API stays for now.
  @override
  // ignore: deprecated_member_use
  Future<String?> token() => _fm.getToken();

  @override
  // ignore: deprecated_member_use
  Stream<String> get tokenRefresh => _fm.onTokenRefresh;

  @override
  // ignore: deprecated_member_use
  Future<void> deleteToken() => _fm.deleteToken();

  @override
  Stream<PushMessage> get foreground => FirebaseMessaging.onMessage.map(_message);

  @override
  Stream<PushMessage> get opened => FirebaseMessaging.onMessageOpenedApp.map(_message);

  @override
  Future<PushMessage?> initialMessage() async {
    final m = await _fm.getInitialMessage();
    return m == null ? null : _message(m);
  }
}

class PushState {
  const PushState({
    this.available = false,
    this.permission = PushPermission.unknown,
    this.fireOn,
  });

  final bool available;
  final PushPermission permission;

  /// Null until read from the server.
  final bool? fireOn;

  PushState copyWith({bool? available, PushPermission? permission, bool? fireOn}) => PushState(
    available: available ?? this.available,
    permission: permission ?? this.permission,
    fireOn: fireOn ?? this.fireOn,
  );
}

const _kAsked = 'push.permission_asked';

class PushController extends StateNotifier<PushState> {
  PushController({
    required this._platform,
    required this._api,
    required this._store,
    required this._locale,
    required this._signedIn,
  }) : super(const PushState());

  final PushPlatform _platform;
  final PushApi Function() _api;
  final SecureKeyValueStore _store;
  final String Function() _locale;
  final bool Function() _signedIn;
  Future<bool>? _started;
  final _subs = <StreamSubscription<Object?>>[];

  /// Sets up Firebase once; the first caller's handlers are kept.
  Future<bool> start({
    void Function(PushMessage)? onForeground,
    void Function(PushMessage)? onOpened,
  }) => _started ??= _start(onForeground, onOpened);

  Future<bool> _start(
    void Function(PushMessage)? onForeground,
    void Function(PushMessage)? onOpened,
  ) async {
    if (!await _platform.init()) return false;
    final permission = await _platform.permission();
    if (!mounted) return false;
    state = state.copyWith(available: true, permission: permission);
    _subs.add(_platform.tokenRefresh.listen((t) {
      if (_signedIn() && state.permission == PushPermission.granted) _register(t);
    }));
    if (onForeground != null) _subs.add(_platform.foreground.listen(onForeground));
    if (onOpened != null) {
      _subs.add(_platform.opened.listen(onOpened));
      final first = await _platform.initialMessage();
      if (first != null) onOpened(first);
    }
    return true;
  }

  /// After sign-in: sends the token only when the user already allowed messages.
  Future<void> onSignedIn() async {
    if (!await start()) return;
    if (state.permission != PushPermission.granted) return;
    await _sendToken();
    await loadFirePref();
  }

  /// Asks for permission the first time the fire watch screen opens.
  Future<void> askOnce() async {
    if (!await start()) return;
    if (state.permission == PushPermission.granted) return;
    if (await _store.read(_kAsked) != null) return;
    await _store.write(_kAsked, '1');
    await _ask();
  }

  /// From the profile; the system may not show the prompt again once refused.
  Future<void> enable() async {
    if (!await start()) return;
    await _ask();
  }

  Future<void> _ask() async {
    final p = await _platform.requestPermission();
    if (!mounted) return;
    state = state.copyWith(permission: p);
    if (p == PushPermission.granted && _signedIn()) {
      await _sendToken();
      await loadFirePref();
    }
  }

  Future<void> loadFirePref() async {
    try {
      final on = await _api().fireMessagesOn();
      if (mounted) state = state.copyWith(fireOn: on);
    } catch (_) {}
  }

  /// Returns false when the server could not be reached.
  Future<bool> setFire(bool on) async {
    try {
      final saved = await _api().setFireMessages(on);
      if (mounted) state = state.copyWith(fireOn: saved);
      return true;
    } catch (_) {
      return false;
    }
  }

  /// Sends the token again, e.g. after the language changes.
  Future<void> refreshToken() async {
    if (state.available && state.permission == PushPermission.granted && _signedIn()) {
      await _sendToken();
    }
  }

  /// Runs before the session is wiped. The Firebase token always goes,
  /// even offline, so this phone stops getting messages for the old user.
  Future<void> signOut() async {
    if (!state.available) return;
    try {
      final t = await _platform.token();
      if (t != null) await _api().deletePushToken(t).timeout(const Duration(seconds: 5));
    } catch (_) {}
    try {
      await _platform.deleteToken();
    } catch (_) {}
    if (mounted) state = PushState(available: true, permission: state.permission);
  }

  Future<void> _sendToken() async {
    try {
      final t = await _platform.token();
      if (t != null) await _register(t);
    } catch (_) {}
  }

  Future<void> _register(String token) async {
    try {
      await _api().registerPushToken(token, _platform.platformName, _locale());
    } catch (_) {}
  }

  @override
  void dispose() {
    for (final s in _subs) {
      s.cancel();
    }
    super.dispose();
  }
}

final pushPlatformProvider = Provider<PushPlatform>((ref) => FirebasePushPlatform());

final pushControllerProvider = StateNotifierProvider<PushController, PushState>((ref) {
  final controller = PushController(
    platform: ref.watch(pushPlatformProvider),
    api: () => ref.read(sessionControllerProvider.notifier).apiClient,
    store: ref.watch(secureStoreProvider),
    locale: () => ref.read(sessionControllerProvider).locale.languageCode,
    signedIn: () => ref.read(sessionControllerProvider).isAuthenticated,
  );
  ref.listen(
    sessionControllerProvider.select((s) => s.locale),
    (_, _) => controller.refreshToken(),
  );
  return controller;
});
