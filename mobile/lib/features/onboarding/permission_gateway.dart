import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:permission_handler/permission_handler.dart';

import '../../core/db/local_database.dart';
import '../../core/push/push_service.dart';
import '../farm_context/farm_context_provider.dart';

enum AppPermission { camera, photos, location, notifications }

enum PermissionState { granted, denied, permanentlyDenied }

/// The phone's permission prompts, behind an interface for tests.
abstract class PermissionGateway {
  Future<PermissionState> status(AppPermission permission);
  Future<PermissionState> request(AppPermission permission);
  Future<void> openSettings();
}

class DevicePermissionGateway implements PermissionGateway {
  DevicePermissionGateway({this.onNotificationsAllowed});

  final Future<void> Function()? onNotificationsAllowed;

  /// Null for photos: they come from the system photo picker, which needs no
  /// permission and hands over only the pictures the person chooses.
  Permission? _of(AppPermission p) => switch (p) {
    AppPermission.camera => Permission.camera,
    AppPermission.photos => null,
    AppPermission.location => Permission.locationWhenInUse,
    AppPermission.notifications => Permission.notification,
  };

  PermissionState _map(PermissionStatus s) => s.isGranted || s.isLimited || s.isProvisional
      ? PermissionState.granted
      : s.isPermanentlyDenied || s.isRestricted
      ? PermissionState.permanentlyDenied
      : PermissionState.denied;

  @override
  Future<PermissionState> status(AppPermission permission) async {
    final native = _of(permission);
    return native == null ? PermissionState.granted : _map(await native.status);
  }

  @override
  Future<PermissionState> request(AppPermission permission) async {
    final native = _of(permission);
    if (native == null) return PermissionState.granted;
    final result = _map(await native.request());
    if (permission == AppPermission.notifications && result == PermissionState.granted) {
      await onNotificationsAllowed?.call();
    }
    return result;
  }

  @override
  Future<void> openSettings() async {
    await openAppSettings();
  }
}

final permissionGatewayProvider = Provider<PermissionGateway>(
  (ref) => DevicePermissionGateway(
    // registers this phone for messages now that they may be shown
    onNotificationsAllowed: () => ref.read(pushControllerProvider.notifier).enable(),
  ),
);

/// Whether the permissions screen has been answered on this phone.
abstract class PrimerStore {
  Future<bool> isDone();
  Future<void> markDone();
}

class DatabasePrimerStore implements PrimerStore {
  DatabasePrimerStore(this._db);

  static const key = 'onboarding.permissions';

  final Future<LocalDatabase> Function() _db;

  @override
  Future<bool> isDone() async => await (await _db()).getSetting(key) != null;

  @override
  Future<void> markDone() async => (await _db()).setSetting(key, '1');
}

final primerStoreProvider = Provider<PrimerStore>(
  (ref) => DatabasePrimerStore(() => ref.read(localDatabaseProvider.future)),
);
