import 'dart:io';

import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('colour literals live only in app_colors.dart', () {
    final literal = RegExp(
      r"""Color\(0x|Color\.from|\bColors\.|'#[0-9A-Fa-f]{6}""",
    );
    final offenders = Directory('lib')
        .listSync(recursive: true)
        .whereType<File>()
        .map((f) => f.path.replaceAll('\\', '/'))
        .where(
          (p) =>
              p.endsWith('.dart') &&
              !p.startsWith('lib/l10n/') &&
              p != 'lib/core/theme/app_colors.dart',
        )
        .where((p) => literal.hasMatch(File(p).readAsStringSync()))
        .toSet();

    expect(offenders, isEmpty);
  });

  test('theme uses the institutional AgTech palette', () {
    final t = buildAppTheme();
    expect(t.scaffoldBackgroundColor, AppColors.light.page);
    expect(AppColors.hex(AppColors.light.page), '#F7F7F2');
    expect(t.colorScheme.primary, AppColors.light.brand);
    expect(AppColors.hex(AppColors.light.brand), '#1B3B2B');
    expect(t.cardTheme.elevation, 0);
    expect(t.cardTheme.shape, isA<RoundedRectangleBorder>());
    expect(
      t.filledButtonTheme.style!.minimumSize!.resolve({})!.height,
      greaterThanOrEqualTo(52),
    );
  });

  test('digits have equal width', () async {
    TestWidgetsFlutterBinding.ensureInitialized();
    final font = File('assets/fonts/PlusJakartaSans-Variable.ttf').readAsBytesSync();
    await (FontLoader('PlusJakartaSans')..addFont(Future.value(font.buffer.asByteData()))).load();
    double width(String text) {
      final painter = TextPainter(
        text: TextSpan(
          text: text,
          style: const TextStyle(
            fontFamily: 'PlusJakartaSans',
            fontSize: 40,
            fontFeatures: BumiTheme.tabularFigures,
          ),
        ),
        textDirection: TextDirection.ltr,
      )..layout();
      return painter.width;
    }

    // the loaded font is the one measured, not the test font, whose every glyph is square
    expect(width('1111'), isNot(160));
    expect(width('1111'), closeTo(width('8888'), 0.01));
  });

  test('text uses PlusJakartaSans and buttons do too', () {
    final t = buildAppTheme();
    expect(t.textTheme.bodyMedium!.fontFamily, 'PlusJakartaSans');
    expect(
      t.filledButtonTheme.style!.textStyle!.resolve({})!.fontFamily,
      'PlusJakartaSans',
    );
  });

  testWidgets('the sign-in headline uses Fraunces', (tester) async {
    late TextStyle style;
    await tester.pumpWidget(
      MaterialApp(
        theme: buildAppTheme(),
        home: Builder(
          builder: (context) {
            style = BumiTheme.editorialHeadline(context);
            return const SizedBox();
          },
        ),
      ),
    );

    expect(style.fontFamily, 'Fraunces');
  });
}
