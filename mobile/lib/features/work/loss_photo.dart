import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/widgets/photo_viewer.dart';
import '../../core/widgets/states.dart';
import '../../core/widgets/status_chip.dart';
import '../../l10n/app_localizations.dart';
import 'field_work_controller.dart';

/// The server keeps at most this many photos per loss record.
const maxLossPhotos = 5;

/// Optional photos of a death or pond mortality. [hint] shows when a loss rule is switched on.
class LossPhotoField extends StatelessWidget {
  const LossPhotoField({
    super.key,
    required this.photos,
    required this.hint,
    required this.onAdd,
    required this.onRemove,
  });

  final List<CapturedPhoto> photos;
  final bool hint;
  final VoidCallback? onAdd;
  final ValueChanged<CapturedPhoto> onRemove;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (hint) ...[
          ErrorBanner(message: l10n.lossPhotoHint, tone: Tone.info, icon: Icons.photo_camera_outlined),
          const SizedBox(height: 8),
        ],
        OutlinedButton.icon(
          onPressed: photos.length >= maxLossPhotos ? null : onAdd,
          icon: const Icon(Icons.photo_camera_outlined),
          label: Text(l10n.photoAdd),
        ),
        if (photos.isNotEmpty) ...[
          const SizedBox(height: 8),
          Text(l10n.photoQueued(photos.length)),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final (i, photo) in photos.indexed)
                Stack(
                  children: [
                    PhotoThumb(photos: [for (final p in photos) LocalPhoto(p.path)], index: i),
                    Positioned(
                      top: 0,
                      right: 0,
                      child: IconButton(
                        tooltip: l10n.photoRemove,
                        style: IconButton.styleFrom(
                          minimumSize: const Size(36, 36),
                          backgroundColor: context.colors.card.withValues(alpha: 0.9),
                        ),
                        icon: Icon(Icons.close, size: 16, color: context.colors.criticalDark),
                        onPressed: () => onRemove(photo),
                      ),
                    ),
                  ],
                ),
            ],
          ),
        ],
      ],
    );
  }
}
