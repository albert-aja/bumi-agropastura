import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import 'bumi_card.dart';

/// Subtle pulsing placeholder block for loading states.
class BumiSkeleton extends StatefulWidget {
  const BumiSkeleton({
    super.key,
    this.width,
    this.height = 14,
    this.radius = 8,
  });

  final double? width;
  final double height;
  final double radius;

  @override
  State<BumiSkeleton> createState() => _BumiSkeletonState();
}

class _BumiSkeletonState extends State<BumiSkeleton>
    with SingleTickerProviderStateMixin {
  late final AnimationController _ctrl = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 950),
  )..repeat(reverse: true);

  @override
  void dispose() {
    _ctrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _ctrl,
    builder: (_, _) => Container(
      width: widget.width,
      height: widget.height,
      decoration: BoxDecoration(
        color: Color.lerp(
          context.colors.subtle,
          context.colors.border,
          _ctrl.value,
        ),
        borderRadius: BorderRadius.circular(widget.radius),
      ),
    ),
  );
}

/// Card-shaped skeleton matching [BumiCard] geometry.
class BumiCardSkeleton extends StatelessWidget {
  const BumiCardSkeleton({super.key});

  @override
  Widget build(BuildContext context) => const BumiCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        BumiSkeleton(width: 90, height: 20, radius: AppRadius.pill),
        SizedBox(height: 10),
        BumiSkeleton(height: 16),
        SizedBox(height: 6),
        BumiSkeleton(width: 180, height: 12),
      ],
    ),
  );
}

/// Vertical list of pulsing [BumiCardSkeleton] placeholders for initial loads.
class BumiCardSkeletonList extends StatelessWidget {
  const BumiCardSkeletonList({
    super.key,
    this.count = 3,
    this.label,
  });

  final int count;
  final String? label;

  @override
  Widget build(BuildContext context) => Semantics(
    label: label,
    child: Column(
      children: [
        for (var i = 0; i < count; i++) ...[
          if (i > 0) const SizedBox(height: 10),
          const BumiCardSkeleton(),
        ],
      ],
    ),
  );
}
