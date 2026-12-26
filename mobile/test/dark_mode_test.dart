import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/core/theme/app_theme.dart';
import 'package:bumi_mobile/core/theme/theme_mode_provider.dart';
import 'package:bumi_mobile/core/widgets/status_chip.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

double _contrast(Color a, Color b) {
  final x = a.computeLuminance(), y = b.computeLuminance();
  return (x > y ? x + 0.05 : y + 0.05) / (x > y ? y + 0.05 : x + 0.05);
}

void main() {
  test('dark theme uses readable dark colours', () {
    const c = AppColors.dark;
    final t = buildAppTheme(Brightness.dark);
    expect(t.brightness, Brightness.dark);
    expect(t.scaffoldBackgroundColor, c.page);
    for (final (fg, bg) in [
      (c.text, c.page),
      (c.text, c.card),
      (c.muted, c.card),
      (c.muted, c.subtle),
      (c.brand, c.card),
      (c.onBrand, c.brand),
      (c.onSide, c.side),
      (c.okDark, c.okTint),
      (c.warningDark, c.warningTint),
      (c.criticalDark, c.criticalTint),
      (c.infoDark, c.infoTint),
    ]) {
      expect(
        _contrast(fg, bg),
        greaterThanOrEqualTo(4.5),
        reason: '$fg on $bg',
      );
    }
  });

  testWidgets('widgets take their colours from the theme', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: buildAppTheme(Brightness.dark),
        home: const StatusChip(label: 'x', tone: Tone.ok),
      ),
    );
    expect(
      tester.widget<Text>(find.text('x')).style!.color,
      AppColors.dark.okDark,
    );
  });

  group('theme choice', () {
    test('is restored from storage', () async {
      final c = ThemeModeController(() async => 'dark', (_) async {});
      await Future<void>.delayed(Duration.zero);
      expect(c.state, ThemeMode.dark);
    });

    test('is saved, and a tap beats a slow load', () async {
      String? saved;
      final c = ThemeModeController(() async => 'dark', (v) async => saved = v);
      await c.set(ThemeMode.light);
      await Future<void>.delayed(Duration.zero);
      expect(c.state, ThemeMode.light);
      expect(saved, 'light');
    });

    test('follows the phone when storage fails', () async {
      final c = ThemeModeController(
        () async => throw Exception('locked'),
        (_) async {},
      );
      await Future<void>.delayed(Duration.zero);
      expect(c.state, ThemeMode.system);
    });
  });
}
