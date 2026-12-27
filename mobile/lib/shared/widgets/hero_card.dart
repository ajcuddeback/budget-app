import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/owl_note.dart';
import 'package:material_ui/material_ui.dart';

/// The screen width from which the hero shows the owl: the web's tablet breakpoint, 48 rem.
const double heroOwlFrom = 768;

/// The one big card at the top of a place (Home, Budget, Debt plan, Net worth): the largest
/// radius, the card's ground, and the owl at its lower right on a tablet-wide screen and up. Its
/// [child] is the screen's own: the sentence, its lines and figures. The web's `app-hero`.
class HeroCard extends StatelessWidget {
  const HeroCard({required this.child, this.owl = OwlMood.calm, super.key});

  final Widget child;

  /// The owl in a mood, or null for none.
  final OwlMood? owl;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final wide = MediaQuery.sizeOf(context).width >= heroOwlFrom;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.xl),
      ),
      child: Padding(
        padding: EdgeInsetsDirectional.all(wide ? SpaceTokens.s8 : SpaceTokens.s5),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          spacing: SpaceTokens.s6,
          children: [
            Expanded(child: child),
            if (owl case final mood? when wide) BoIcon(mood.icon, size: SizeTokens.owlLg),
          ],
        ),
      ),
    );
  }
}
