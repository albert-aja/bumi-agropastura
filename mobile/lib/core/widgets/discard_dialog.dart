import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import '../theme/app_colors.dart';

/// Discarding cannot be undone, so it names what goes and asks first.
Future<bool> confirmDiscard(BuildContext context, {required String kind, required DateTime at}) async {
  final l10n = AppLocalizations.of(context)!;
  final ok = await showDialog<bool>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: Text(l10n.discardTitle),
      content: Text(
        l10n.discardBody(kind, DateFormat('d MMM HH:mm', l10n.localeName).format(at.toLocal())),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.of(ctx).pop(false), child: Text(l10n.commonCancel)),
        FilledButton(
          style: FilledButton.styleFrom(backgroundColor: context.colors.critical),
          onPressed: () => Navigator.of(ctx).pop(true),
          child: Text(l10n.syncDiscard),
        ),
      ],
    ),
  );
  return ok ?? false;
}
