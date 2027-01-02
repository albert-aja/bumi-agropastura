import 'package:bumi_mobile/app.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('named ops screens are not swallowed by /ops/:action', () {
    final container = ProviderContainer();
    addTearDown(container.dispose);
    final router = container.read(routerProvider);
    for (final path in const [
      '/ops/soil-test',
      '/ops/contractor-jobs',
      '/ops/line-attributes',
      '/ops/power-limits',
      '/ops/internal-transfer',
    ]) {
      expect(router.configuration.findMatch(Uri.parse(path)).fullPath, path);
    }
    expect(router.configuration.findMatch(Uri.parse('/ops/reading')).fullPath, '/ops/:action');
  });
}
