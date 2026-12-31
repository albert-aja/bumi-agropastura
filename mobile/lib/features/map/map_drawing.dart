import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:material_ui/material_ui.dart';

import '../../core/network/api_models.dart';
import '../../core/theme/app_colors.dart';

String alertStatusFor(String? subjectId, List<AlertItem> alerts) {
  if (subjectId == null) return 'ok';
  final hits = alerts.where((a) => a.zoneId == subjectId);
  if (hits.any((a) => a.severity == 'CRITICAL')) return 'critical';
  if (hits.any((a) => a.severity == 'WARNING')) return 'warning';
  return 'ok';
}

Map<String, Object?> enrichFeatures(
  Map<String, Object?> raw,
  List<AlertItem> alerts, {
  required bool showZones,
  required bool showBlocks,
  required bool showAssets,
}) {
  final list = raw['features'] as List<dynamic>? ?? const [];
  final out = <Map<String, Object?>>[];
  for (final item in list) {
    final f = Map<String, Object?>.from(item as Map);
    final props = Map<String, Object?>.from(
      (f['properties'] as Map?) ?? const {},
    );
    final type = '${props['subjectType'] ?? ''}';
    if (type == 'zone' && !showZones) continue;
    if (type == 'block' && !showBlocks) continue;
    if (type != 'zone' && type != 'block' && type != 'farm' && !showAssets) {
      continue;
    }
    final id = '${props['subjectId'] ?? props['id'] ?? f['id'] ?? ''}';
    props['alertStatus'] = alertStatusFor(id.isEmpty ? null : id, alerts);
    f['properties'] = props;
    out.add(f);
  }
  return {'type': 'FeatureCollection', 'features': out};
}

List<Object> fillColorExpr(AppColors colors) => [
  'match',
  ['get', 'subjectType'],
  'farm',
  AppColors.hex(colors.mapFarmStroke),
  'block',
  AppColors.hex(colors.mapBlockStroke),
  [
    'match',
    ['get', 'alertStatus'],
    'critical',
    AppColors.hex(colors.critical),
    'warning',
    AppColors.hex(colors.warning),
    AppColors.hex(colors.mapZoneFill),
  ],
];

List<Object> lineColorExpr(AppColors colors) => [
  'match',
  ['get', 'subjectType'],
  'farm',
  AppColors.hex(colors.onDark),
  'block',
  AppColors.hex(colors.warning),
  [
    'match',
    ['get', 'alertStatus'],
    'critical',
    AppColors.hex(colors.critical),
    'warning',
    AppColors.hex(colors.warning),
    AppColors.hex(colors.ok),
  ],
];

const pinScale = 3.0; // pixels per dp in the pin image: 36 x 40 dp on the map

/// A pin with its count. Drawn here because the online map styles carry no fonts for labels.
Future<Uint8List> pinPng(String label, Color fill, Color ink) async {
  final recorder = ui.PictureRecorder();
  final canvas = Canvas(recorder)..scale(pinScale / 2); // drawn on a 72 x 80 grid
  final paint = Paint()..color = fill;
  final rim = Paint()
    ..color = ink
    ..style = PaintingStyle.stroke
    ..strokeWidth = 4;
  final tip = Path()
    ..moveTo(20, 48)
    ..lineTo(36, 78)
    ..lineTo(52, 48)
    ..close();
  canvas.drawPath(tip, paint);
  canvas.drawCircle(const Offset(36, 34), 30, paint);
  canvas.drawCircle(const Offset(36, 34), 30, rim);
  final text = TextPainter(
    text: TextSpan(
      text: label,
      style: TextStyle(fontSize: 30, fontWeight: FontWeight.w800, color: ink),
    ),
    textDirection: ui.TextDirection.ltr,
  )..layout();
  text.paint(canvas, Offset(36 - text.width / 2, 34 - text.height / 2));
  final image = await recorder.endRecording().toImage((36 * pinScale).round(), (40 * pinScale).round());
  final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
  return bytes!.buffer.asUint8List();
}

/// Map glyph fonts have no emoji, so the marker pictures are drawn here.
Future<Uint8List> emojiPng(String emoji) async {
  final recorder = ui.PictureRecorder();
  final text = TextPainter(
    text: TextSpan(text: emoji, style: const TextStyle(fontSize: 40)),
    textDirection: ui.TextDirection.ltr,
  )..layout();
  text.paint(
    Canvas(recorder),
    Offset((48 - text.width) / 2, (48 - text.height) / 2),
  );
  final image = await recorder.endRecording().toImage(48, 48);
  final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
  return bytes!.buffer.asUint8List();
}
