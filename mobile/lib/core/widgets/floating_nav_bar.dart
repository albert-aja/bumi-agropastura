import 'package:material_ui/material_ui.dart';

import '../theme/app_colors.dart';

typedef NavItem = ({
  IconData icon,
  IconData selectedIcon,
  String label,
  int badge,
});

/// Dark floating bar. Only the selected tab spells out its name; the others
/// keep it as tooltip and screen-reader label.
class FloatingNavBar extends StatelessWidget {
  const FloatingNavBar({
    super.key,
    required this.index,
    required this.onSelected,
    required this.items,
  });

  final int index;
  final ValueChanged<int> onSelected;
  final List<NavItem> items;

  @override
  Widget build(BuildContext context) => SafeArea(
    top: false,
    child: Container(
      margin: const EdgeInsets.fromLTRB(14, 6, 14, 12),
      padding: const EdgeInsets.all(6),
      decoration: ShapeDecoration(
        color: context.colors.side,
        shape: StadiumBorder(),
      ),
      child: Row(
        children: [
          for (var i = 0; i < items.length; i++)
            if (i == index)
              Expanded(child: _tab(context, i))
            else
              SizedBox(width: 56, child: _tab(context, i)),
        ],
      ),
    ),
  );

  Widget _tab(BuildContext context, int i) {
    final item = items[i];
    final selected = i == index;
    final color = selected ? context.colors.side : context.colors.onSide;
    final icon = Badge(
      isLabelVisible: item.badge > 0,
      label: ExcludeSemantics(
        child: Text(item.badge > 99 ? '99+' : '${item.badge}'),
      ),
      backgroundColor: context.colors.critical,
      child: Icon(selected ? item.selectedIcon : item.icon, color: color),
    );
    return Semantics(
      container: true,
      button: true,
      selected: selected,
      label: item.badge > 0 ? '${item.label}, ${item.badge}' : item.label,
      onTap: () => onSelected(i),
      excludeSemantics: true,
      child: Tooltip(
        message: item.label,
        excludeFromSemantics: true,
        child: Material(
          color: selected ? context.colors.onDark : context.colors.side,
          shape: const StadiumBorder(),
          child: InkWell(
            customBorder: const StadiumBorder(),
            onTap: () => onSelected(i),
            child: SizedBox(
              height: 48,
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  icon,
                  if (selected) ...[
                    // A wide badge hangs past the icon; keep the name clear of it.
                    SizedBox(width: item.badge > 0 ? 22 : 8),
                    Flexible(
                      child: Text(
                        item.label,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          color: color,
                          fontWeight: FontWeight.w700,
                          fontSize: 13,
                        ),
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
