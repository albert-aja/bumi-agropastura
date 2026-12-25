import 'package:flutter/material.dart';

import '../theme/app_colors.dart';

/// The bundled farm photos (see assets/photos/CREDITS.md).
abstract final class Photos {
  static const paddy = 'assets/photos/paddy.jpg';
  static const harvest = 'assets/photos/harvest.jpg';
  static const fields = 'assets/photos/fields.jpg';
  static const cattle = 'assets/photos/cattle.jpg';
  static const holstein = 'assets/photos/cattle-holstein-feeding.jpg';
  static const jersey = 'assets/photos/cattle-jersey-feeding.jpg';
  static const chickens = 'assets/photos/poultry-chickens.jpg';
  static const soil = 'assets/photos/soil-in-hands.jpg';
  static const vegetables = 'assets/photos/vegetable-beds.jpg';
  static const seedlings = 'assets/photos/corn-seedlings.jpg';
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
