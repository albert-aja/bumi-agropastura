import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../features/farm_context/farm_context_provider.dart';

/// Light, dark or follow the phone. The choice is remembered on the device.
class ThemeModeController extends StateNotifier<ThemeMode> {
  ThemeModeController(this._read, this._write) : super(ThemeMode.system) {
    _load();
  }

  static const storageKey = 'theme_mode';

  final Future<String?> Function() _read;
  final Future<void> Function(String) _write;
  bool _chosen = false;

  Future<void> _load() async {
    try {
      final saved = await _read();
      // A tap made while loading wins over the saved value.
      if (saved != null && !_chosen && mounted) {
        state = ThemeMode.values.asNameMap()[saved] ?? ThemeMode.system;
      }
    } catch (_) {
      // Unreadable storage keeps following the phone.
    }
  }

  Future<void> set(ThemeMode mode) async {
    _chosen = true;
    state = mode;
    try {
      await _write(mode.name);
    } catch (_) {
      // The choice still applies until the app closes.
    }
  }
}

final themeModeProvider = StateNotifierProvider<ThemeModeController, ThemeMode>(
  (ref) {
    final store = ref.watch(secureStoreProvider);
    return ThemeModeController(
      () => store.read(ThemeModeController.storageKey),
      (value) => store.write(ThemeModeController.storageKey, value),
    );
  },
);

/// Persisted high-contrast one-hand glove mode toggle for bright outdoor work.
class GloveModeController extends StateNotifier<bool> {
  GloveModeController(this._read, this._write) : super(false) {
    _load();
  }

  static const storageKey = 'glove_mode';

  final Future<String?> Function() _read;
  final Future<void> Function(String) _write;
  bool _chosen = false;

  Future<void> _load() async {
    try {
      final saved = await _read();
      if (saved != null && !_chosen && mounted) {
        state = saved == 'true';
      }
    } catch (_) {
      // Unreadable storage keeps default mode off.
    }
  }

  Future<void> set(bool enabled) async {
    _chosen = true;
    state = enabled;
    try {
      await _write(enabled ? 'true' : 'false');
    } catch (_) {
      // Still applies for the current session.
    }
  }
}

final gloveModeProvider = StateNotifierProvider<GloveModeController, bool>(
  (ref) {
    final store = ref.watch(secureStoreProvider);
    return GloveModeController(
      () => store.read(GloveModeController.storageKey),
      (value) => store.write(GloveModeController.storageKey, value),
    );
  },
);
