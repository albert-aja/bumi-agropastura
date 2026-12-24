import 'dart:io';

import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:flutter_test/flutter_test.dart';

/// Files still holding their own colours. Each screen task empties part of it.
const pending = <String>{
  'lib/core/widgets/outdoor_button.dart',
  'lib/core/widgets/sync_status_pill.dart',
  'lib/features/alerts/alerts_screen.dart',
  'lib/features/auth/login_screen.dart',
  'lib/features/auth/offline_pin_screen.dart',
  'lib/features/field_ops/field_ops_launcher_screen.dart',
  'lib/features/home/home_screen.dart',
  'lib/features/map/farm_map_screen.dart',
  'lib/features/ops/ops_screen.dart',
  'lib/features/shell/mobile_shell.dart',
  'lib/features/stock/stock_screen.dart',
  'lib/features/work/report_screen.dart',
  'lib/features/work/work_list.dart',
};

void main() {
  test('colour literals live only in app_colors.dart', () {
    final literal = RegExp(r"""Color\(0x|Color\.from|\bColors\.|'#[0-9A-Fa-f]{6}""");
    final offenders = Directory('lib')
        .listSync(recursive: true)
        .whereType<File>()
        .map((f) => f.path.replaceAll('\\', '/'))
        .where((p) => p.endsWith('.dart') && !p.startsWith('lib/l10n/') && p != 'lib/core/theme/app_colors.dart')
        .where((p) => literal.hasMatch(File(p).readAsStringSync()))
        .toSet();

    expect(offenders.difference(pending), isEmpty);
    expect(pending.difference(offenders), isEmpty, reason: 'remove cleaned files from pending');
  });

  test('theme uses the palette', () {
    final t = buildAppTheme();
    expect(t.scaffoldBackgroundColor, AppColors.page);
    expect(t.colorScheme.primary, AppColors.brand);
    expect(AppColors.hex(AppColors.brand), '#1F6B3A');
    expect(t.filledButtonTheme.style!.minimumSize!.resolve({})!.height, greaterThanOrEqualTo(52));
  });
}
