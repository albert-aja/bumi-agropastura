import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';

class FakeSession extends SessionController {
  FakeSession(super.ref, SessionState initial) {
    state = initial;
  }

  void switchTo(String farmId) => state = state.copyWith(activeFarmId: farmId);

  void online(bool value) => state = state.copyWith(isOnline: value);

  void alertsNow(List<AlertItem> alerts) => state = state.copyWith(alerts: alerts);
}

class FakeWork extends FieldWorkController {
  FakeWork(super.ref, [FieldWorkState? initial]) {
    if (initial != null) state = initial;
  }

  @override
  Future<void> sync() async {}
}

BootstrapFarm farm({
  String id = 'f',
  String name = 'Kebun Utara',
  String role = 'supervisor',
  List<String> scopes = const ['all'],
  Map<String, bool> modules = const {'field_ops': true},
}) => BootstrapFarm(
  id: id,
  organizationId: 'o',
  code: 'A',
  name: name,
  timezone: 'Asia/Jakarta',
  role: role,
  scopes: scopes,
  enabledModules: modules,
);

SessionState session({
  String farmName = 'Kebun Utara',
  bool noFarm = false,
  int queued = 0,
  bool authRequired = false,
  List<AlertItem> alerts = const [],
  List<String>? unconfirmedModules,
  BootstrapFarm? active,
  List<BootstrapFarm> others = const [],
}) => SessionState(
  isAuthenticated: true,
  userId: 'me',
  activeFarmId: noFarm ? null : 'f',
  farms: noFarm ? const [] : [active ?? farm(name: farmName), ...others],
  queuedCount: queued,
  authRefreshRequired: authRequired,
  alerts: alerts,
  unconfirmedModules: unconfirmedModules,
);
