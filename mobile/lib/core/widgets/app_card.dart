import 'package:flutter/material.dart';

import 'status_chip.dart';

export 'status_chip.dart' show Tone;

/// Every boxed block. A tone other than neutral tints the card.
class AppCard extends StatelessWidget {
  const AppCard({super.key, required this.child, this.tone = Tone.neutral, this.onTap, this.padding});

  final Widget child;
  final Tone tone;
  final VoidCallback? onTap;
  final EdgeInsets? padding;

  @override
  Widget build(BuildContext context) {
    final tinted = tone != Tone.neutral;
    return Card(
      color: tinted ? tone.tint : null,
      elevation: tinted ? 0 : null,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Padding(padding: padding ?? const EdgeInsets.all(16), child: child),
      ),
    );
  }
}
