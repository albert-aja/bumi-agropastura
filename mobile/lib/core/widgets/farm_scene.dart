import 'package:flutter/material.dart';

import '../theme/app_colors.dart';

/// Hills, sun and furrows behind the sign-in form. Drawn, so it needs no asset.
class FarmScene extends StatelessWidget {
  const FarmScene({super.key});

  @override
  Widget build(BuildContext context) => const CustomPaint(painter: _ScenePainter(), size: Size.infinite);
}

class _ScenePainter extends CustomPainter {
  const _ScenePainter();

  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width, h = size.height;
    canvas.drawRect(Offset.zero & size, Paint()..color = AppColors.brand);
    canvas.drawCircle(Offset(w * .8, h * .36), w * .09, Paint()..color = AppColors.sun);
    canvas.drawPath(
      Path()
        ..moveTo(0, h * .44)
        ..quadraticBezierTo(w * .28, h * .33, w * .56, h * .42)
        ..quadraticBezierTo(w * .8, h * .48, w, h * .39)
        ..lineTo(w, h)
        ..lineTo(0, h)
        ..close(),
      Paint()..color = AppColors.ok,
    );
    canvas.drawPath(
      Path()
        ..moveTo(0, h * .56)
        ..quadraticBezierTo(w * .34, h * .46, w, h * .54)
        ..lineTo(w, h)
        ..lineTo(0, h)
        ..close(),
      Paint()..color = AppColors.side,
    );
    final furrow = Paint()
      ..color = AppColors.ok
      ..style = PaintingStyle.stroke
      ..strokeWidth = 6;
    for (var i = -2; i <= 2; i++) {
      canvas.drawLine(Offset(w * .5 + i * 8, h * .55), Offset(w * .5 + i * w * .32, h), furrow);
    }
  }

  @override
  bool shouldRepaint(_ScenePainter oldDelegate) => false;
}
