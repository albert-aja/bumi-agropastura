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
