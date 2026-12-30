import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import '../media/attachment_cache.dart';
import '../theme/app_colors.dart';

/// A photo already on this phone, or one the server holds.
sealed class PhotoSource {}

class LocalPhoto extends PhotoSource {
  LocalPhoto(this.path);
  final String path;
}

class RemotePhoto extends PhotoSource {
  RemotePhoto(this.farmId, this.id);
  final String farmId;
  final String id;
}

/// Full screen, black, pinch to zoom, swipe between photos.
Future<void> openPhotoViewer(BuildContext context, List<PhotoSource> photos, {int initial = 0}) =>
    Navigator.of(context, rootNavigator: true).push(
      MaterialPageRoute<void>(
        fullscreenDialog: true,
        builder: (_) => _PhotoViewer(photos: photos, initial: initial),
      ),
    );

/// A square thumbnail that opens the viewer at its own photo.
/// A server photo is shown only when it is already saved: looking at a list costs no data.
class PhotoThumb extends ConsumerStatefulWidget {
  const PhotoThumb({super.key, required this.photos, required this.index});

  static const size = 88.0;

  final List<PhotoSource> photos;
  final int index;

  @override
  ConsumerState<PhotoThumb> createState() => _PhotoThumbState();
}

class _PhotoThumbState extends ConsumerState<PhotoThumb> {
  File? _file;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void didUpdateWidget(PhotoThumb old) {
    super.didUpdateWidget(old);
    _load();
  }

  Future<void> _load() async {
    final photo = widget.photos[widget.index];
    final File? file;
    switch (photo) {
      case LocalPhoto():
        file = File(photo.path);
      case RemotePhoto():
        file = await ref.read(attachmentCacheProvider).peek(photo.id);
    }
    if (mounted && file?.path != _file?.path) setState(() => _file = file);
  }

  Future<void> _open() async {
    await openPhotoViewer(context, widget.photos, initial: widget.index);
    // the viewer may just have saved it
    if (mounted) await _load();
  }

  @override
  Widget build(BuildContext context) {
    final placeholder = Icon(Icons.image_outlined, color: context.colors.muted);
    final file = _file;
    return Semantics(
      button: true,
      label: AppLocalizations.of(context)!.photoOpen(widget.index + 1),
      child: GestureDetector(
        onTap: _open,
        child: ClipRRect(
          borderRadius: BorderRadius.circular(10),
          child: Container(
            width: PhotoThumb.size,
            height: PhotoThumb.size,
            color: context.colors.subtle,
            child: file == null
                ? placeholder
                : Image.file(
                    file,
                    fit: BoxFit.cover,
                    cacheWidth: 264,
                    errorBuilder: (_, _, _) => placeholder,
                  ),
          ),
        ),
      ),
    );
  }
}

class _PhotoViewer extends StatefulWidget {
  const _PhotoViewer({required this.photos, required this.initial});

  final List<PhotoSource> photos;
  final int initial;

  @override
  State<_PhotoViewer> createState() => _PhotoViewerState();
}

class _PhotoViewerState extends State<_PhotoViewer> {
  late final _pages = PageController(initialPage: widget.initial);
  late int _page = widget.initial;

  /// While zoomed in, a drag moves the photo instead of turning the page.
  bool _zoomed = false;

  @override
  void dispose() {
    _pages.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.photoBackdrop,
      appBar: AppBar(
        backgroundColor: AppColors.photoBackdrop,
        foregroundColor: context.colors.onDark,
        leading: IconButton(
          icon: Icon(Icons.close, color: context.colors.onDark),
          tooltip: MaterialLocalizations.of(context).closeButtonTooltip,
          onPressed: () => Navigator.of(context).pop(),
        ),
        title: Text(
          '${_page + 1} / ${widget.photos.length}',
          style: TextStyle(color: context.colors.onDark),
        ),
      ),
      body: PageView.builder(
        controller: _pages,
        physics: _zoomed ? const NeverScrollableScrollPhysics() : null,
        itemCount: widget.photos.length,
        onPageChanged: (page) => setState(() {
          _page = page;
          _zoomed = false;
        }),
        itemBuilder: (_, i) => _ViewerPage(
          photo: widget.photos[i],
          onZoom: (zoomed) {
            if (zoomed != _zoomed) setState(() => _zoomed = zoomed);
          },
        ),
      ),
    );
  }
}

class _ViewerPage extends ConsumerStatefulWidget {
  const _ViewerPage({required this.photo, required this.onZoom});

  final PhotoSource photo;
  final ValueChanged<bool> onZoom;

  @override
  ConsumerState<_ViewerPage> createState() => _ViewerPageState();
}

class _ViewerPageState extends ConsumerState<_ViewerPage> {
  final _transform = TransformationController();
  late Future<File> _file = _load();

  /// A damaged saved photo is fetched again, but only once per visit.
  bool _refetched = false;

  /// Drops an unreadable server photo, from disk and from the decoded-image cache, which would
  /// otherwise keep answering with the old failure under the same path.
  Future<void> _discard(RemotePhoto photo, File file) async {
    await FileImage(file).evict();
    await ResizeImage(FileImage(file), width: 264).evict();
    await ref.read(attachmentCacheProvider).evict(photo.id);
  }

  Future<void> _refetch(RemotePhoto photo, File file) async {
    await _discard(photo, file);
    if (!mounted) return;
    setState(() {
      _file = _load();
    });
  }

  Future<File> _load() async {
    final photo = widget.photo;
    return switch (photo) {
      LocalPhoto() => File(photo.path),
      RemotePhoto() => await ref.read(attachmentCacheProvider).get(photo.farmId, photo.id),
    };
  }

  @override
  void dispose() {
    _transform.dispose();
    super.dispose();
  }

  Widget _message(String text) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Text(text, textAlign: TextAlign.center, style: TextStyle(color: context.colors.onDark)),
    ),
  );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FutureBuilder<File>(
      future: _file,
      builder: (context, snapshot) {
        final error = snapshot.error;
        if (error != null) {
          final offline = error is DioException && error.type != DioExceptionType.badResponse;
          return _message(offline ? l10n.photoConnectOnce : l10n.photoUnavailable);
        }
        final file = snapshot.data;
        if (file == null || snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        return InteractiveViewer(
          transformationController: _transform,
          minScale: 1,
          maxScale: 5,
          onInteractionEnd: (_) => widget.onZoom(_transform.value.getMaxScaleOnAxis() > 1.01),
          child: Center(
            child: Image.file(
              file,
              errorBuilder: (_, _, _) {
                final photo = widget.photo;
                if (photo is! RemotePhoto) return _message(l10n.photoUnavailable);
                if (!_refetched) {
                  _refetched = true;
                  WidgetsBinding.instance.addPostFrameCallback((_) => _refetch(photo, file));
                  return const Center(child: CircularProgressIndicator());
                }
                _discard(photo, file); // still unreadable: the next visit starts clean
                return _message(l10n.photoUnavailable);
              },
            ),
          ),
        );
      },
    );
  }
}
