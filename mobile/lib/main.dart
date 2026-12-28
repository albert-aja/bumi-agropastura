import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'app.dart';
import 'core/config/app_config.dart';
import 'l10n/app_localizations.dart';
import 'l10n/bumi_localizations.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  if (kReleaseMode && !AppConfig.releaseUrlOk(AppConfig.apiBaseUrl)) {
    runApp(const _ConfigProblem());
    return;
  }
  runApp(const ProviderScope(child: BumiMobileApp()));
}

class _ConfigProblem extends StatelessWidget {
  const _ConfigProblem();

  @override
  Widget build(BuildContext context) => MaterialApp(
    localizationsDelegates: bumiLocalizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(
      body: Builder(
        builder: (context) => Center(
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Text(AppLocalizations.of(context)!.configProblem, textAlign: TextAlign.center),
          ),
        ),
      ),
    ),
  );
}
