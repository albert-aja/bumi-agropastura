import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:geolocator/geolocator.dart';
import 'package:image_picker/image_picker.dart';

import '../../core/utils/photo_recovery.dart';

class GpsFix {
  const GpsFix(this.latitude, this.longitude, this.accuracyM);
  final double latitude;
  final double longitude;
  final double accuracyM;
}

class CapturedPhoto {
  const CapturedPhoto(this.path, this.mimeType);
  final String path;
  final String mimeType;
}

/// One position read, only when the user asks. Null if GPS or permission is unavailable.
final gpsReaderProvider = Provider<Future<GpsFix?> Function()>(
  (ref) => () async {
    try {
      if (!await Geolocator.isLocationServiceEnabled()) return null;
      var permission = await Geolocator.checkPermission();
      if (permission == LocationPermission.denied) {
        permission = await Geolocator.requestPermission();
      }
      if (permission == LocationPermission.denied ||
          permission == LocationPermission.deniedForever) {
        return null;
      }
      final pos = await Geolocator.getCurrentPosition(
        locationSettings: const LocationSettings(
          accuracy: LocationAccuracy.high,
          timeLimit: Duration(seconds: 30),
        ),
      );
      return GpsFix(pos.latitude, pos.longitude, pos.accuracy);
    } catch (_) {
      return null;
    }
  },
);

/// Camera capture, resized and re-encoded so uploads stay small. Null if cancelled.
final photoCaptureProvider = Provider<Future<CapturedPhoto?> Function()>(
  (ref) => () async {
    final shot = await ImagePicker().pickImage(
      source: ImageSource.camera,
      maxWidth: 1600,
      maxHeight: 1600,
      imageQuality: 70,
    );
    return shot == null ? null : _captured(shot.path);
  },
);

CapturedPhoto _captured(String path) =>
    CapturedPhoto(path, path.toLowerCase().endsWith('.png') ? 'image/png' : 'image/jpeg');

/// A shot taken while Android had killed the app. Null when there is none.
final lostPhotoProvider = Provider<Future<CapturedPhoto?> Function()>(
  (ref) => () async {
    final file = await recoverLostCameraPhoto();
    return file == null ? null : _captured(file.path);
  },
);
