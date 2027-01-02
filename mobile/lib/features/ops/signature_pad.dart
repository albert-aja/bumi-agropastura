import 'dart:io';
import 'dart:ui' as ui;

import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../core/theme/app_colors.dart';
import '../../l10n/app_localizations.dart';
import '../work/field_capture.dart';

/// A tap or a dot is not a signature: the strokes must add up to a line.
bool isSignature(List<List<Offset>> strokes) {
  var length = 0.0;
  for (final stroke in strokes) {
    for (var i = 1; i < stroke.length; i++) {
      length += (stroke[i] - stroke[i - 1]).distance;
    }
  }
  return length >= 40;
}

/// A drawn signature, saved as a PNG file after every stroke.
class SignaturePad extends StatefulWidget {
  const SignaturePad({super.key, required this.onChanged});

  final ValueChanged<CapturedPhoto?> onChanged;

  @override
  State<SignaturePad> createState() => _SignaturePadState();
}

class _SignaturePadState extends State<SignaturePad> {
  static const _height = 160.0;
  final List<List<Offset>> _strokes = [];

  Future<void> _save(Size size) async {
    if (!isSignature(_strokes)) return;
    final recorder = ui.PictureRecorder();
    final canvas = Canvas(recorder)..drawColor(AppColors.light.card, BlendMode.src);
    _SignaturePainter(_strokes).paint(canvas, size);
    final image = await recorder.endRecording().toImage(size.width.round(), size.height.round());
    final data = await image.toByteData(format: ui.ImageByteFormat.png);
    image.dispose();
    if (data == null) return;
    final file = File('${Directory.systemTemp.path}/signature-${const Uuid().v4()}.png');
    await file.writeAsBytes(data.buffer.asUint8List(), flush: true);
    if (mounted) widget.onChanged(CapturedPhoto(file.path, 'image/png'));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        LayoutBuilder(
          builder: (context, constraints) => GestureDetector(
            // Claim drags, so drawing does not scroll the page underneath.
            onVerticalDragUpdate: (_) {},
            onHorizontalDragUpdate: (_) {},
            child: Listener(
              key: const Key('signaturePad'),
              onPointerDown: (e) => setState(() => _strokes.add([e.localPosition])),
              onPointerMove: (e) => setState(() => _strokes.last.add(e.localPosition)),
              onPointerUp: (_) => _save(Size(constraints.maxWidth, _height)),
              child: Container(
                height: _height,
                decoration: BoxDecoration(color: AppColors.light.card, border: Border.all(color: AppColors.light.borderStrong)),
                child: CustomPaint(painter: _SignaturePainter(_strokes), size: Size.infinite),
              ),
            ),
          ),
        ),
        TextButton(
          style: TextButton.styleFrom(minimumSize: const Size.fromHeight(48)),
          onPressed: () {
            setState(_strokes.clear);
            widget.onChanged(null);
          },
          child: Text(l10n.handoverClear),
        ),
      ],
    );
  }
}

class _SignaturePainter extends CustomPainter {
  const _SignaturePainter(this.strokes);

  final List<List<Offset>> strokes;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = AppColors.light.text
      ..strokeWidth = 2.5
      ..strokeCap = StrokeCap.round
      ..style = PaintingStyle.stroke;
    for (final stroke in strokes) {
      final path = Path()..moveTo(stroke.first.dx, stroke.first.dy);
      for (final point in stroke.skip(1)) {
        path.lineTo(point.dx, point.dy);
      }
      canvas.drawPath(path, paint);
    }
  }

  @override
  bool shouldRepaint(_SignaturePainter oldDelegate) => true;
}
