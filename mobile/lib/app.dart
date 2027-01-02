import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'core/theme/app_theme.dart';
import 'core/theme/theme_mode_provider.dart';
import 'features/gate/gate_check_in_screen.dart';
import 'features/alerts/alerts_screen.dart';
import 'features/auth/login_screen.dart';
import 'features/auth/offline_pin_screen.dart';
import 'features/farm_context/farm_context_provider.dart';
import 'features/fire/fire_screen.dart';
import 'features/field_coach/drills/field_drills_screen.dart';
import 'features/help/care_guide_screen.dart';
import 'features/field_ops/field_ops_launcher_screen.dart';
import 'features/harvest/mill_ticket_screen.dart';
import 'features/harvest/truck_load_screen.dart';
import 'features/home/home_screen.dart';
import 'features/map/farm_map_screen.dart';
import 'features/onboarding/permissions_screen.dart';
import 'features/notifications/push_widgets.dart';
import 'features/ops/handover_screen.dart';
import 'features/ops/equipment_screen.dart';
import 'features/ops/backup_power_screen.dart';
import 'features/ops/contractor_jobs_screen.dart';
import 'features/ops/internal_transfer_form.dart';
import 'features/ops/irrigation_plans_screen.dart';
import 'features/ops/ops_forms.dart';
import 'features/ops/ops_screen.dart';
import 'features/ops/soil_test_form.dart';
import 'features/ops/vaccination_due_screen.dart';
import 'features/ops/water_network_forms.dart';
import 'features/aquaculture/aqua_screen.dart';
import 'features/ops/trips_screen.dart';
import 'features/ops/trip_detail_screen.dart';
import 'features/profile/profile_screen.dart';
import 'features/passport/asset_passport_screen.dart';
import 'features/scan/scan_screen.dart';
import 'features/farm_context/farm_compare_screen.dart';
import 'features/sensors/device_health_screen.dart';
import 'features/sensors/sensors_screen.dart';
import 'features/shell/mobile_shell.dart';
import 'features/stock/material_request_screen.dart';
import 'features/stock/stock_screen.dart';
import 'features/tasks/create_work_order_screen.dart';
import 'features/tasks/tasks_screen.dart';
import 'features/auth/switch_person_screen.dart';
import 'features/work/field_work_controller.dart';
import 'features/work/report_detail_screen.dart';
import 'features/work/report_list_screen.dart';
import 'features/work/report_screen.dart';
import 'features/work/work_order_screen.dart';
import 'l10n/app_localizations.dart';
import 'l10n/bumi_localizations.dart';

final _messengerKey = GlobalKey<ScaffoldMessengerState>();

@visibleForTesting
final routerProvider = Provider<GoRouter>((ref) {
  final isAuth = ref.watch(
    sessionControllerProvider.select((s) => s.isAuthenticated),
  );

  return GoRouter(
    initialLocation: isAuth ? '/home' : '/login',
    redirect: (context, state) {
      final path = state.matchedLocation;
      final public = path == '/login' || path == '/pin-unlock' || path == '/switch-person';
      if (!isAuth && !public) return '/login';
      // a shared phone: the signed-in person can hand it over or add a crew member
      final handOver = path == '/switch-person' || state.uri.queryParameters['add'] == '1';
      if (isAuth && public && !handOver) return '/home';
      return null;
    },
    routes: [
      GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
      GoRoute(path: '/pin-unlock', builder: (_, _) => const OfflinePinScreen()),
      GoRoute(path: '/switch-person', builder: (_, _) => const SwitchPersonScreen()),
      GoRoute(
        path: '/tasks',
        builder: (context, _) => Scaffold(
          appBar: AppBar(title: Text(AppLocalizations.of(context)!.tasksTitle)),
          body: const TasksScreen(),
        ),
      ),
      GoRoute(
        path: '/field-ops',
        builder: (context, _) => Scaffold(
          appBar: AppBar(
            title: Text(AppLocalizations.of(context)!.fieldOpsTitle),
          ),
          body: const FieldOpsLauncherScreen(),
        ),
      ),
      GoRoute(
        path: '/work/:id',
        builder: (_, state) =>
            WorkOrderScreen(orderId: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/report',
        builder: (_, state) => ReportScreen(
          kind: state.uri.queryParameters['kind'] ?? 'report',
          workOrderId: state.uri.queryParameters['workOrderId'],
        ),
      ),
      GoRoute(path: '/reports', builder: (_, _) => const ReportListScreen()),
      GoRoute(
        path: '/reports/:id',
        builder: (_, state) => ReportDetailScreen(reportId: state.pathParameters['id']!),
      ),
      GoRoute(path: '/stock', builder: (_, _) => const StockScreen()),
      GoRoute(path: '/stock/use', builder: (_, _) => const StockUseScreen()),
      GoRoute(
        path: '/stock/request',
        builder: (_, _) => const MaterialRequestScreen(),
      ),
      GoRoute(
        path: '/work-order/new',
        builder: (_, _) => const CreateWorkOrderScreen(),
      ),
      GoRoute(
        path: '/ops/soil-test',
        builder: (_, _) => const SoilTestFormScreen(),
      ),
      GoRoute(
        path: '/ops/handover',
        builder: (_, _) => const HandoverScreen(),
      ),
      GoRoute(
        path: '/ops/contractor-jobs',
        builder: (_, _) => const ContractorJobsScreen(),
      ),
      GoRoute(
        path: '/ops/line-attributes',
        builder: (_, _) => const LineAttributeFormScreen(),
      ),
      GoRoute(
        path: '/ops/power-limits',
        builder: (_, _) => const PowerLimitFormScreen(),
      ),
      GoRoute(
        path: '/ops/internal-transfer',
        builder: (_, _) => const InternalTransferFormScreen(),
      ),
      GoRoute(
        path: '/ops/:action',
        builder: (_, state) => OpsScreen(
          action:
              OpsAction.byName(state.pathParameters['action']!) ??
              OpsAction.reading,
          initial: state.uri.queryParameters,
        ),
      ),
      GoRoute(path: '/equipment', builder: (_, _) => const EquipmentScreen()),
      GoRoute(path: '/backup-power', builder: (_, _) => const BackupPowerScreen()),
      GoRoute(path: '/irrigation-plans', builder: (_, _) => const IrrigationPlansScreen()),
      GoRoute(path: '/vaccination-due', builder: (_, _) => const VaccinationDueScreen()),
      GoRoute(path: '/aquaculture', builder: (_, _) => const AquacultureScreen()),
      GoRoute(path: '/trips', builder: (_, _) => const TripsScreen()),
      GoRoute(
        path: '/trips/:id',
        builder: (_, state) => TripDetailScreen(tripId: state.pathParameters['id']!),
      ),
      GoRoute(path: '/harvest/load', builder: (_, _) => const TruckLoadScreen()),
      GoRoute(path: '/harvest/ticket', builder: (_, _) => const MillTicketScreen()),
      GoRoute(path: '/sensors', builder: (_, _) => const SensorsScreen()),
      GoRoute(path: '/farms/compare', builder: (_, _) => const FarmCompareScreen()),
      GoRoute(path: '/sensors/devices', builder: (_, _) => const DeviceHealthScreen()),
      GoRoute(
        path: '/scan',
        builder: (_, state) => ScanScreen(pick: state.uri.queryParameters['pick'] == '1'),
      ),
      GoRoute(
        path: '/gate',
        builder: (_, state) => GateCheckInScreen(scanned: state.extra as String?),
      ),
      GoRoute(
        path: '/passport/:type/:id',
        builder: (_, state) => AssetPassportScreen(
          assetType: state.pathParameters['type']!,
          assetId: state.pathParameters['id']!,
        ),
      ),
      GoRoute(path: '/permissions', builder: (_, _) => const PermissionsScreen()),
      GoRoute(path: '/fire', builder: (_, _) => const FireScreen()),
      GoRoute(path: '/care-guide', builder: (_, _) => const CareGuideScreen()),
      GoRoute(
        path: '/field-drills',
        builder: (_, _) => const FieldDrillsScreen(),
      ),
      ShellRoute(
        builder: (_, _, child) => MobileShell(child: child),
        routes: [
          GoRoute(path: '/home', builder: (_, _) => const HomeScreen()),
          GoRoute(
            path: '/map',
            builder: (_, _) => const FarmMapScreen(embedded: true),
          ),
          GoRoute(path: '/alerts', builder: (_, _) => const AlertsScreen()),
          GoRoute(path: '/profile', builder: (_, _) => const ProfileScreen()),
        ],
      ),
    ],
  );
});

class BumiMobileApp extends ConsumerWidget {
  const BumiMobileApp({super.key});

  static void _openFire(WidgetRef ref, String? farmId) {
    final session = ref.read(sessionControllerProvider);
    if (!session.isAuthenticated) return;
    if (farmId != null && farmId != session.activeFarmId && session.farms.any((f) => f.id == farmId)) {
      ref.read(sessionControllerProvider.notifier).selectFarm(farmId);
    }
    ref.read(routerProvider).push('/fire');
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final router = ref.watch(routerProvider);
    final locale = ref.watch(sessionControllerProvider.select((s) => s.locale));

    return MaterialApp.router(
      onGenerateTitle: (ctx) => AppLocalizations.of(ctx)!.appTitle,
      locale: locale,
      supportedLocales: AppLocalizations.supportedLocales,
      localizationsDelegates: bumiLocalizationsDelegates,
      theme: ref.watch(gloveModeProvider) ? BumiTheme.highContrast() : buildAppTheme(),
      darkTheme: buildAppTheme(Brightness.dark),
      themeMode: ref.watch(gloveModeProvider) ? ThemeMode.light : ref.watch(themeModeProvider),
      routerConfig: router,
      scaffoldMessengerKey: _messengerKey,
      builder: (_, child) => PushListener(
        messengerKey: _messengerKey,
        onOpenFire: (farmId) => _openFire(ref, farmId),
        onSync: () => ref.read(fieldWorkProvider.notifier).sync(),
        child: child ?? const SizedBox.shrink(),
      ),
    );
  }
}
