import 'package:material_ui/material_ui.dart';

/// Bottom sheet with the shared shape; grows with its content and scrolls.
Future<T?> showAppSheet<T>(BuildContext context, {required WidgetBuilder builder}) => showModalBottomSheet<T>(
  context: context,
  isScrollControlled: true,
  useSafeArea: true,
  builder: builder,
);

class AppDialog extends StatelessWidget {
  const AppDialog({super.key, required this.title, required this.content, required this.actions});

  final String title;
  final Widget content;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) =>
      AlertDialog(scrollable: true, title: Text(title), content: content, actions: actions);
}
