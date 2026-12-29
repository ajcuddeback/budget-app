import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:material_ui/material_ui.dart';

/// The screen width from which the hero shows the mascot: the web's tablet breakpoint, 48 rem.
const double heroMascotFrom = 768;

/// The one big card at the top of a place (Home, Budget, Debt plan, Net worth): the largest
/// radius, the card's ground, and the mascot at its lower right on a tablet-wide screen and up. Its
/// [child] is the screen's own: the sentence, its lines and figures. The web's `app-hero`.
class HeroCard extends StatelessWidget {
  const HeroCard({required this.child, this.mascot = MascotMood.calm, super.key});

  final Widget child;

  /// The mascot in a mood, or null for none.
  final MascotMood? mascot;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final wide = MediaQuery.sizeOf(context).width >= heroMascotFrom;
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
            if (mascot case final mood? when wide) BoIcon(mood.icon, size: SizeTokens.mascotLg),
          ],
        ),
      ),
    );
  }
}
