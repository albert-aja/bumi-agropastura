import 'dart:io';

import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:material_ui/material_ui.dart';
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
}
