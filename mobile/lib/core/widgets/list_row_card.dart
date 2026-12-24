import 'package:flutter/material.dart';

import '../theme/app_colors.dart';
import 'app_card.dart';

/// Round tinted icon used by rows and tiles.
class IconBadge extends StatelessWidget {
  const IconBadge(this.icon, {super.key});

  final IconData icon;

  @override
  Widget build(BuildContext context) => Container(
    width: 40,
    height: 40,
    decoration: const BoxDecoration(color: AppColors.okTint, shape: BoxShape.circle),
    child: Icon(icon, size: 22, color: AppColors.brand),
  );
}

class ListRowCard extends StatelessWidget {
  const ListRowCard({super.key, this.icon, required this.title, this.subtitle, this.trailing, this.onTap});

  final IconData? icon;
  final String title;
  final String? subtitle;
  final Widget? trailing;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => AppCard(
    onTap: onTap,
    padding: const EdgeInsets.all(14),
    child: Row(
      children: [
        if (icon != null) ...[IconBadge(icon!), const SizedBox(width: 12)],
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title, style: Theme.of(context).textTheme.titleMedium),
              if (subtitle != null) Text(subtitle!, style: const TextStyle(color: AppColors.muted)),
            ],
          ),
        ),
        if (trailing != null) ...[
          const SizedBox(width: 8),
          ConstrainedBox(constraints: const BoxConstraints(maxWidth: 140), child: trailing),
        ],
      ],
    ),
  );
}
