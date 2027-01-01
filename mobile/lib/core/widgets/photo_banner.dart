import 'package:material_ui/material_ui.dart';

import '../theme/app_colors.dart';
import '../theme/app_theme.dart';

/// The bundled farm photos (see assets/photos/CREDITS.md).
abstract final class Photos {
  static const paddy = 'assets/photos/paddy.jpg';
  static const harvest = 'assets/photos/harvest.jpg';
  static const fields = 'assets/photos/fields.jpg';
  static const holstein = 'assets/photos/cattle-holstein-feeding.jpg';
  static const jersey = 'assets/photos/cattle-jersey-feeding.jpg';
  static const chickens = 'assets/photos/poultry-chickens.jpg';
  static const soil = 'assets/photos/soil-in-hands.jpg';
  static const vegetables = 'assets/photos/vegetable-beds.jpg';
  static const seedlings = 'assets/photos/corn-seedlings.jpg';
  static const palmFruit = 'assets/photos/oil-palm-loose-fruit.jpg';
  static const sprinkler = 'assets/photos/irrigation-sprinkler.jpg';
  static const dripLine = 'assets/photos/irrigation-drip-line.jpg';
  static const tractor = 'assets/photos/oil-palm-tractor.jpg';
  static const landFire = 'assets/photos/land-fire.jpg';
  static const sacks = 'assets/photos/warehouse-sacks.jpg';
  static const sensor = 'assets/photos/field-sensor.jpg';
  static const fishPonds = 'assets/photos/fish-ponds.jpg';
  static const mango = 'assets/photos/mango-harvest.jpg';
  static const repair = 'assets/photos/tractor-repair.jpg';
}

/// A short decorative photo at the top of a screen.
class PhotoStrip extends StatelessWidget {
  const PhotoStrip(this.photo, {super.key});

  final String photo;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: AppSpace.gap),
    child: PhotoBanner(
      photo: photo,
      radius: BorderRadius.circular(12),
      top: .1,
      bottom: .35,
      child: const SizedBox(height: 96, width: double.infinity),
    ),
  );
}

/// A photo with a dark wash so white text on it stays readable. The photo takes
/// its size from [child].
class PhotoBanner extends StatelessWidget {
  const PhotoBanner({
    super.key,
    required this.photo,
    required this.child,
    this.radius = BorderRadius.zero,
    this.alignment = Alignment.center,
    this.top = .55,
    this.bottom = .75,
  });

  final String photo;
  final Widget child;
  final BorderRadius radius;
  final Alignment alignment;

  /// Strength of the wash at the top and bottom edges.
  final double top;
  final double bottom;

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: radius,
    child: Stack(
      children: [
        Positioned.fill(
          child: ColoredBox(
            color: context.colors.side,
            child: Image.asset(
              photo,
              fit: BoxFit.cover,
              alignment: alignment,
              excludeFromSemantics: true,
            ),
          ),
        ),
        Positioned.fill(
          child: DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topCenter,
                end: Alignment.bottomCenter,
                colors: [
                  context.colors.side.withValues(alpha: top),
                  context.colors.side.withValues(alpha: (top + bottom) / 4),
                  context.colors.side.withValues(alpha: bottom),
                ],
              ),
            ),
          ),
        ),
        child,
      ],
    ),
  );
}
