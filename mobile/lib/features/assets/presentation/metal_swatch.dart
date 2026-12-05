import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// A metal's colour token (light and dark). Never the only cue: the name is always beside it.
Color metalColor(ColorTokens colors, String metal) => switch (metal) {
  'GOLD' => colors.metalGold,
  'SILVER' => colors.metalSilver,
  'PLATINUM' => colors.metalPlatinum,
  _ => colors.metalPalladium,
};

/// The small disc in a metal's colour that heads its row and its chart. Decorative: the metal's
/// name is the text beside it, so a screen reader skips it.
class MetalSwatch extends StatelessWidget {
  const MetalSwatch({required this.metal, super.key});

  final String metal;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: SizedBox.square(
      dimension: SpaceTokens.s3,
      child: DecoratedBox(
        key: ValueKey('swatch-$metal'),
        decoration: BoxDecoration(color: metalColor(context.colors, metal), shape: BoxShape.circle),
      ),
    ),
  );
}
