import 'dart:io';

import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/core/widgets/bumi_logo.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

const _res = 'android/app/src/main/res';

String _asset(WidgetTester tester) =>
    (tester.widget<Image>(find.byType(Image)).image as AssetImage).assetName;

void main() {
  for (final (brightness, asset) in [
    (Brightness.light, 'assets/logo.png'),
    (Brightness.dark, 'assets/logo-white.png'),
  ]) {
    testWidgets('${brightness.name} theme shows $asset', (tester) async {
      await tester.pumpWidget(
        MaterialApp(
          theme: buildAppTheme(brightness),
          home: const BumiLogo(height: 44),
        ),
      );
      expect(_asset(tester), asset);
      expect(File(asset).existsSync(), isTrue);
    });
  }

  test('the Android splash uses the app page colours', () {
    for (final (folder, colors) in [
      ('values', AppColors.light),
      ('values-night', AppColors.dark),
    ]) {
      final xml = File('$_res/$folder/colors.xml').readAsStringSync();
      expect(
        xml.toUpperCase(),
        contains(AppColors.hex(colors.page).toUpperCase()),
        reason: folder,
      );
    }
  });

  test('dark mode has its own splash art, also on Android 12+', () {
    for (final path in [
      'mipmap-night-xxxhdpi/launch_image.png',
      'drawable-xxhdpi/splash_icon.png',
      'drawable-night-xxhdpi/splash_icon.png',
      'values-v31/styles.xml',
      'values-night-v31/styles.xml',
    ]) {
      expect(File('$_res/$path').existsSync(), isTrue, reason: path);
    }
    // a -v21 copy would win over drawable/ in light mode
    expect(File('$_res/drawable-v21/launch_background.xml').existsSync(), isFalse);
  });
}
