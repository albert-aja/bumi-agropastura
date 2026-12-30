import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../l10n/app_localizations.dart';
import '../theme/app_colors.dart';

/// "Data from {time}", in the warning colour once it is a day old.
class DataAsOf extends StatelessWidget {
  const DataAsOf(this.at, {super.key});

  final DateTime? at;

  @override
  Widget build(BuildContext context) {
    final at = this.at;
    if (at == null) return const SizedBox.shrink();
    final l10n = AppLocalizations.of(context)!;
    final old = DateTime.now().difference(at) > const Duration(hours: 24);
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Text(
        l10n.dataAsOf(DateFormat('d MMM HH:mm', l10n.localeName).format(at.toLocal())),
        style: Theme.of(context).textTheme.bodySmall?.copyWith(
          color: old ? context.colors.warningDark : null,
        ),
      ),
    );
  }
}
