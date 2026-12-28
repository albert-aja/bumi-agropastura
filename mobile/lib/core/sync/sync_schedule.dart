import 'dart:async';

import 'package:flutter/widgets.dart';

/// Starts a sync by itself while the app is open: at once on return, every
/// 2 minutes while work waits, every 15 minutes otherwise. Nothing in the
/// background.
class SyncSchedule with WidgetsBindingObserver {
  SyncSchedule({required this.sync, required this.waiting, DateTime Function()? clock})
    : _clock = clock ?? DateTime.now;

  final void Function() sync;
  final bool Function() waiting;
  final DateTime Function() _clock;

  static const tick = Duration(minutes: 2);
  static const idle = Duration(minutes: 15);

  Timer? _timer;
  DateTime? _last;

  void start() {
    WidgetsBinding.instance.addObserver(this);
    _last = _clock();
    _resume();
  }

  void dispose() {
    _timer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _run();
      _resume();
    } else if (state == AppLifecycleState.paused || state == AppLifecycleState.hidden) {
      _timer?.cancel();
      _timer = null;
    }
  }

  void _resume() {
    _timer?.cancel();
    _timer = Timer.periodic(tick, (_) {
      if (waiting() || _clock().difference(_last!) >= idle) _run();
    });
  }

  void _run() {
    _last = _clock();
    sync();
  }
}
