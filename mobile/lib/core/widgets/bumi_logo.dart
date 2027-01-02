import 'package:material_ui/material_ui.dart';

/// The brand logo: colour on light surfaces, all white on dark ones.
class BumiLogo extends StatelessWidget {
  const BumiLogo({super.key, required this.height});

  final double height;

  @override
  Widget build(BuildContext context) => Image.asset(
    Theme.of(context).brightness == Brightness.dark
        ? 'assets/logo-white.png'
        : 'assets/logo.png',
    height: height,
    excludeFromSemantics: true,
  );
}
