import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../features/farm_context/farm_context_provider.dart';
import '../../l10n/app_localizations.dart';
import '../network/api_client.dart';
import '../widgets/states.dart';
import '../widgets/status_chip.dart';
import 'saved_list.dart';

/// A screen showing one server list: the saved copy first, then the fresh one.
mixin SavedListView<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  /// Under which farm the list is saved. Null when this person has nothing to see.
  String? listOwner(SessionState session);
  String get listKind;
  Future<List<Map<String, Object?>>> fetchList(ApiClient api, String owner);
  String loadFailed(AppLocalizations l10n);

  SavedList? list;
  Object? _error;
  bool _updating = false;

  /// Only the newest request may change the screen; a slow older one finishes unheard.
  int _request = 0;

  Timer? _timer;
  AppLifecycleListener? _lifecycle;

  @override
  void initState() {
    super.initState();
    _timer = Timer.periodic(const Duration(seconds: 60), (_) => _refresh());
    _lifecycle = AppLifecycleListener(onResume: _refresh);
    WidgetsBinding.instance.addPostFrameCallback((_) => loadList());
  }

  @override
  void dispose() {
    _timer?.cancel();
    _lifecycle?.dispose();
    super.dispose();
  }

  /// Redraw first, so what aged while nothing ran loses its colour before the answer arrives.
  void _refresh() {
    setState(() {});
    loadList();
  }

  /// Call from `build`: another farm means another list.
  void watchOwner() {
    ref.listen(sessionControllerProvider.select(listOwner), (_, _) {
      setState(() {
        list = null;
        _error = null;
        _updating = false;
      });
      loadList();
    });
  }

  Future<void> loadList() async {
    if (!mounted) return;
    final owner = listOwner(ref.read(sessionControllerProvider));
    if (owner == null) return;
    final request = ++_request;
    bool overtaken() => !mounted || request != _request;
    final source = ref.read(savedListProvider);
    if (list == null) {
      SavedList? kept;
      try {
        kept = await source.saved(owner, listKind);
      } catch (_) {
        // nothing readable on this phone: the request below is still worth making
      }
      if (overtaken()) return;
      if (kept != null) {
        setState(() {
          list = kept;
          _updating = true;
        });
      }
    }
    try {
      final fresh = await source.load(
        owner,
        listKind,
        () => fetchList(ref.read(sessionControllerProvider.notifier).apiClient, owner),
      );
      if (overtaken()) return;
      setState(() {
        list = fresh;
        _error = null;
        _updating = false;
      });
    } catch (e) {
      if (overtaken()) return;
      setState(() {
        // refused: the saved copy is already gone, so it leaves the screen too
        if (e is DioException && e.response?.statusCode == 403) list = null;
        _error = e;
        _updating = false;
      });
    }
  }

  /// Banners and states above the rows. Rows are built only when this returns true.
  bool listStatus(AppLocalizations l10n, List<Widget> out, {required String empty}) {
    final retry = TextButton(onPressed: loadList, child: Text(l10n.sensorRetry));
    final current = list;
    final error = _error;
    if (error != null) {
      final expired = error is DioException && error.response?.statusCode == 401;
      out.add(ErrorBanner(message: expired ? l10n.sensorSignInAgain : loadFailed(l10n)));
      out.add(retry);
      if (current == null) return false;
    }
    if (current == null) {
      out.add(const Center(child: CircularProgressIndicator()));
      return false;
    }
    final loadedAt = current.loadedAt;
    if (loadedAt == null) {
      out.add(ErrorBanner(message: l10n.sensorsNothingSaved));
      out.add(retry);
      return false;
    }
    final at = DateFormat.MMMd(l10n.localeName).add_Hm().format(loadedAt.toLocal());
    if (_updating) {
      out.add(ErrorBanner(tone: Tone.info, icon: Icons.sync, message: l10n.sensorsUpdating(at)));
    } else if (current.offline) {
      out.add(ErrorBanner(tone: Tone.warning, message: l10n.sensorsOfflineSaved(at)));
    } else if (error != null) {
      out.add(ErrorBanner(tone: Tone.warning, message: l10n.dataAsOf(at)));
    }
    if (current.items.isEmpty) {
      out.add(EmptyState(icon: Icons.inbox_outlined, message: empty));
      return false;
    }
    return true;
  }
}
