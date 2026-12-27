import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// A place's tabs, under its title (mobile-app.md, *Places, tabs and routes*): a sunk pill track,
/// the current tab raised on the card's ground. Each tab is a button marked selected for a screen
/// reader; the screen moves to the tab's route in [onSelected]. Scrolls sideways when the tabs are
/// wider than the screen. The web's `app-place-tabs`.
class PlaceTabs extends StatelessWidget {
  const PlaceTabs({
    required this.labels,
    required this.selected,
    required this.onSelected,
    super.key,
  });

  final List<String> labels;

  /// The index of the current tab.
  final int selected;
  final ValueChanged<int> onSelected;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final styles = Theme.of(context).textTheme;
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: c.surfaceSunk,
          borderRadius: BorderRadius.circular(RadiusTokens.pill),
        ),
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s1),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            spacing: SpaceTokens.s1,
            children: [
              for (final (i, label) in labels.indexed)
                Semantics(
                  button: true,
                  selected: i == selected,
                  child: Material(
                    color: i == selected ? c.surface : c.surfaceSunk,
                    elevation: i == selected ? 1 : 0,
                    shadowColor: c.ink,
                    shape: const StadiumBorder(),
                    clipBehavior: Clip.antiAlias,
                    child: InkWell(
                      onTap: i == selected ? null : () => onSelected(i),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: SizeTokens.touch),
                        child: Padding(
                          padding: const EdgeInsetsDirectional.symmetric(
                            horizontal: SpaceTokens.s4,
                          ),
                          child: Center(
                            widthFactor: 1,
                            child: Text(
                              label,
                              style: styles.bodyMedium?.copyWith(
                                color: i == selected ? c.ink : c.ink2,
                                fontWeight: FontWeight(
                                  i == selected ? WeightTokens.bold : WeightTokens.medium,
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}
