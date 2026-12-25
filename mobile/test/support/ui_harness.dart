import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:bumi_mobile/l10n/bumi_localizations.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

Widget wrapUi(Widget child, {Locale locale = const Locale('en'), double textScale = 1.0}) => MaterialApp(
  theme: buildAppTheme(),
  locale: locale,
  localizationsDelegates: bumiLocalizationsDelegates,
  supportedLocales: AppLocalizations.supportedLocales,
  builder: (context, app) => MediaQuery(
    data: MediaQuery.of(context).copyWith(textScaler: TextScaler.linear(textScale)),
    child: app!,
  ),
  home: Scaffold(body: child),
);

void phoneScreen(WidgetTester tester) {
  tester.view.physicalSize = const Size(360, 800);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
}
