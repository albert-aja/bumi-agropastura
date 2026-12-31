import 'package:material_ui/material_ui.dart';

/// Owns a text controller for a sheet or dialog. It is disposed when the route
/// is removed, after the closing animation; disposing it when `showDialog`
/// returns is too early, because the field is still on screen.
class SheetTextController extends StatefulWidget {
  const SheetTextController({
    super.key,
    required this.controller,
    required this.child,
  });

  final TextEditingController controller;
  final Widget child;

  @override
  State<SheetTextController> createState() => _SheetTextControllerState();
}

class _SheetTextControllerState extends State<SheetTextController> {
  @override
  void dispose() {
    widget.controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => widget.child;
}
