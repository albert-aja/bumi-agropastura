import 'package:bumi_mobile/core/widgets/tri_state_number_field.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  testWidgets('distinguishes blank missing from explicit 0 measured', (tester) async {
    TriStateReadingValue current = const TriStateReadingValue.missing();

    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: const [
          AppLocalizations.delegate,
          GlobalMaterialLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
        ],
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: StatefulBuilder(
            builder: (_, setState) => TriStateNumberField(
              label: 'Rainfall',
              unit: 'mm',
              value: current,
              onChanged: (v) => setState(() => current = v),
            ),
          ),
        ),
      ),
    );

    expect(current.isMissing, isTrue);
    expect(current.value, isNull);
    expect(current.quality, 'missing');

    await tester.enterText(find.byType(TextField), '0');
    await tester.pumpAndSettle();

    expect(current.isMissing, isFalse);
    expect(current.value, 0.0);
    expect(current.quality, 'measured');

    await tester.enterText(find.byType(TextField), '');
    await tester.pumpAndSettle();

    expect(current.isMissing, isTrue);
    expect(current.value, isNull);
    expect(current.quality, 'missing');
  });
}
