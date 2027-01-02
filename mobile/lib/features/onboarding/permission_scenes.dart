import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import 'permission_gateway.dart';

/// A flat farm scene for one permission, drawn with theme colours so it follows light and dark.
class PermissionScene extends StatelessWidget {
  const PermissionScene({super.key, required this.permission, required this.size});

  final AppPermission permission;
  final double size;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: CustomPaint(
      size: Size.square(size),
      painter: _ScenePainter(permission, context.colors),
    ),
  );
}

/// Draws on a 200 x 200 board scaled to the widget.
class _ScenePainter extends CustomPainter {
  const _ScenePainter(this.permission, this.c);

  final AppPermission permission;
  final AppColors c;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.scale(size.width / 200);
    _landscape(canvas);
    switch (permission) {
      case AppPermission.camera:
        _camera(canvas);
      case AppPermission.photos:
        _photos(canvas);
      case AppPermission.location:
        _location(canvas);
      case AppPermission.notifications:
        _bell(canvas);
    }
  }

  static Paint _fill(Color color) => Paint()..color = color;

  static Paint _line(Color color, double width) => Paint()
    ..color = color
    ..style = PaintingStyle.stroke
    ..strokeWidth = width
    ..strokeCap = StrokeCap.round
    ..strokeJoin = StrokeJoin.round;

  static void _box(Canvas canvas, Rect rect, double radius, Paint paint) =>
      canvas.drawRRect(RRect.fromRectAndRadius(rect, Radius.circular(radius)), paint);

  /// Sky disc, sun, two hills and field furrows behind every scene.
  void _landscape(Canvas canvas) {
    const disc = Rect.fromLTWH(4, 4, 192, 192);
    canvas.save();
    canvas.clipPath(Path()..addOval(disc));
    canvas.drawRect(disc, _fill(c.infoTint));
    canvas.drawCircle(const Offset(150, 52), 17, _fill(c.sun));
    canvas.drawPath(
      Path()
        ..moveTo(0, 128)
        ..quadraticBezierTo(58, 86, 132, 126)
        ..quadraticBezierTo(170, 104, 200, 116)
        ..lineTo(200, 200)
        ..lineTo(0, 200)
        ..close(),
      _fill(c.sage),
    );
    canvas.drawPath(
      Path()
        ..moveTo(0, 146)
        ..quadraticBezierTo(100, 122, 200, 150)
        ..lineTo(200, 200)
        ..lineTo(0, 200)
        ..close(),
      _fill(c.brandSoft),
    );
    for (final x in [-60.0, 10.0, 80.0, 150.0, 220.0]) {
      canvas.drawLine(const Offset(104, 134) + Offset((x - 80) * .18, 4), Offset(x, 200), _line(c.sage, 3));
    }
    canvas.restore();
  }

  /// A phone held up to a tagged post: viewfinder corners around a QR label.
  void _camera(Canvas canvas) {
    _box(canvas, const Rect.fromLTWH(56, 48, 88, 126), 14, _fill(c.brand));
    _box(canvas, const Rect.fromLTWH(63, 58, 74, 102), 6, _fill(c.card));
    const qr = [
      [1, 1, 1, 0, 1, 1, 1],
      [1, 0, 1, 0, 1, 0, 1],
      [1, 1, 1, 0, 1, 1, 1],
      [0, 0, 0, 1, 0, 0, 0],
      [1, 1, 1, 0, 1, 0, 1],
      [1, 0, 1, 1, 0, 1, 0],
      [1, 1, 1, 0, 1, 1, 1],
    ];
    for (var row = 0; row < qr.length; row++) {
      for (var col = 0; col < qr.length; col++) {
        if (qr[row][col] == 1) canvas.drawRect(Rect.fromLTWH(79 + col * 6, 88 + row * 6, 6, 6), _fill(c.text));
      }
    }
    for (final (x, y, dx, dy) in [(71.0, 80.0, 1, 1), (129.0, 80.0, -1, 1), (71.0, 138.0, 1, -1), (129.0, 138.0, -1, -1)]) {
      canvas.drawPath(
        Path()
          ..moveTo(x + dx * 12, y)
          ..lineTo(x, y)
          ..lineTo(x, y + dy * 12),
        _line(c.warning, 4),
      );
    }
    canvas.drawCircle(const Offset(100, 167), 3.5, _fill(c.card));
  }

  /// A stack of field photos with a clip holding them to a report.
  void _photos(Canvas canvas) {
    canvas.save();
    canvas.translate(100, 106);
    canvas.rotate(-.16);
    _box(canvas, const Rect.fromLTWH(-56, -46, 104, 90), 8, _fill(c.warningTint));
    canvas.restore();
    _box(canvas, const Rect.fromLTWH(48, 66, 112, 96), 8, _fill(c.card));
    _box(canvas, const Rect.fromLTWH(48, 66, 112, 96), 8, _line(c.brand, 3));
    canvas.save();
    canvas.clipRect(const Rect.fromLTWH(56, 74, 96, 66));
    canvas.drawRect(const Rect.fromLTWH(56, 74, 96, 66), _fill(c.infoTint));
    canvas.drawCircle(const Offset(132, 91), 9, _fill(c.sun));
    canvas.drawPath(
      Path()
        ..moveTo(56, 140)
        ..lineTo(90, 100)
        ..lineTo(116, 128)
        ..lineTo(130, 114)
        ..lineTo(152, 140)
        ..close(),
      _fill(c.sage),
    );
    canvas.restore();
    canvas.drawLine(const Offset(60, 151), const Offset(118, 151), _line(c.borderStrong, 4));
    canvas.drawPath(
      Path()
        ..moveTo(70, 80)
        ..lineTo(70, 54)
        ..arcToPoint(const Offset(86, 54), radius: const Radius.circular(8))
        ..lineTo(86, 76)
        ..arcToPoint(const Offset(76, 76), radius: const Radius.circular(5))
        ..lineTo(76, 58),
      _line(c.brand, 4),
    );
  }

  /// A map of farm zones with a pin over one pasture.
  void _location(Canvas canvas) {
    Path plot(List<Offset> points) => Path()..addPolygon(points, true);
    final zones = [
      (plot(const [Offset(36, 128), Offset(94, 114), Offset(98, 146), Offset(42, 162)]), c.okTint),
      (plot(const [Offset(94, 114), Offset(160, 124), Offset(154, 154), Offset(98, 146)]), c.warningTint),
      (plot(const [Offset(42, 162), Offset(98, 146), Offset(154, 154), Offset(112, 180), Offset(64, 178)]), c.card),
    ];
    for (final (path, color) in zones) {
      canvas.drawPath(path, _fill(color));
      canvas.drawPath(path, _line(c.brand, 2.5));
    }
    canvas.drawOval(const Rect.fromLTWH(84, 132, 32, 10), _fill(c.sage));
    canvas.drawPath(
      Path()
        ..moveTo(100, 136)
        ..cubicTo(72, 104, 66, 90, 66, 76)
        ..arcToPoint(const Offset(134, 76), radius: const Radius.circular(34))
        ..cubicTo(134, 90, 128, 104, 100, 136)
        ..close(),
      _fill(c.critical),
    );
    canvas.drawCircle(const Offset(100, 76), 13, _fill(c.card));
  }

  /// A bell sending rings out over the farm.
  void _bell(Canvas canvas) {
    for (final (radius, width) in [(52.0, 4.0), (68.0, 3.0)]) {
      final rect = Rect.fromCircle(center: const Offset(100, 94), radius: radius);
      canvas.drawArc(rect, math.pi * .82, math.pi * .36, false, _line(c.warning, width));
      canvas.drawArc(rect, -math.pi * .18, math.pi * .36, false, _line(c.warning, width));
    }
    canvas.drawCircle(const Offset(100, 55), 7, _fill(c.brand));
    canvas.drawPath(
      Path()
        ..moveTo(62, 128)
        ..cubicTo(76, 114, 68, 60, 100, 60)
        ..cubicTo(132, 60, 124, 114, 138, 128)
        ..close(),
      _fill(c.brand),
    );
    _box(canvas, const Rect.fromLTWH(58, 124, 84, 10), 5, _fill(c.brand));
    canvas.drawArc(const Rect.fromLTWH(88, 124, 24, 24), 0, math.pi, true, _fill(c.warning));
    canvas.drawCircle(const Offset(132, 62), 12, _fill(c.critical));
  }

  @override
  bool shouldRepaint(_ScenePainter old) => old.permission != permission || old.c != c;
}
