import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:image_picker/image_picker.dart';

/// Recovers a photo captured by the Android camera when the OS killed the app
/// activity while the camera was in the foreground.
/// Safely returns `null` on non-Android platforms or in test environments.
Future<File?> recoverLostCameraPhoto({ImagePicker? picker}) async {
  if (kIsWeb || !Platform.isAndroid) return null;
  try {
    final res = await (picker ?? ImagePicker()).retrieveLostData();
    if (res.isEmpty) return null;
    final file = res.file ?? (res.files?.isNotEmpty == true ? res.files!.first : null);
    if (file == null) return null;
    final f = File(file.path);
    return f.existsSync() ? f : null;
  } catch (_) {
    return null;
  }
}
