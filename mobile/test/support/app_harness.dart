import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import 'fake_session.dart';

/// A router app around [routes], with a fake session and field work.
Widget wrapRoutes(
  List<RouteBase> routes, {
  required SessionState state,
  String initial = '/home',
  Locale locale = const Locale('en'),
  double textScale = 1.0,
  FieldWorkState? work,
  FieldWorkController Function(Ref ref)? controller,
  List<Override> overrides = const [],
}) => ProviderScope(
  key: UniqueKey(),
  overrides: [
    sessionControllerProvider.overrideWith((ref) => FakeSession(ref, state)),
    fieldWorkProvider.overrideWith((ref) => controller?.call(ref) ?? FakeWork(ref, work)),
    ...overrides,
  ],
  child: MaterialApp.router(
    debugShowCheckedModeBanner: false,
    theme: buildAppTheme(),
    locale: locale,
    localizationsDelegates: bumiLocalizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    routerConfig: GoRouter(initialLocation: initial, routes: routes),
    builder: (context, app) => MediaQuery(
      data: MediaQuery.of(
        context,
      ).copyWith(textScaler: TextScaler.linear(textScale)),
      child: app!,
    ),
  ),
);

GoRoute stub(String path) => GoRoute(
  path: path,
  builder: (_, _) => Scaffold(body: Text('at $path')),
);
