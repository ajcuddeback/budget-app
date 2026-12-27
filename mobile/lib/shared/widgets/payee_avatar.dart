import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/payee_look.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:material_ui/material_ui.dart';

/// An avatar's size: in a card's list, on a transaction row, in a detail header.
enum AvatarSize {
  sm(SizeTokens.avatarSm, TypeScaleTokens.small),
  md(SizeTokens.avatarMd, TypeScaleTokens.body),
  lg(SizeTokens.avatarLg, TypeScaleTokens.title);

  AvatarSize(this.side, this.letters);

  final double side;
  final double letters;
}

/// Where a row came from: the bank (a link badge) or typed by hand (a pencil).
enum AvatarSource { bank, hand }

/// The monogram pair [pair] (1 to 8) in this theme: its ground and its ink.
(Color, Color) monogramColors(ColorTokens c, int pair) => switch (pair) {
  1 => (c.mono1Bg, c.mono1Ink),
  2 => (c.mono2Bg, c.mono2Ink),
  3 => (c.mono3Bg, c.mono3Ink),
  4 => (c.mono4Bg, c.mono4Ink),
  5 => (c.mono5Bg, c.mono5Ink),
  6 => (c.mono6Bg, c.mono6Ink),
  7 => (c.mono7Bg, c.mono7Ink),
  _ => (c.mono8Bg, c.mono8Ink),
};

/// A payee's or member's mark: the category's icon on its pair when the keyword table knows the
/// category, else the name's initials on the name's pair (design/README.md, "Monograms"). [icon]
/// draws a fixed icon on a plain ground instead (`repeat` for a transfer, an account type).
/// Decorative, so excluded from semantics: the name is always text beside it, and the row says
/// the source in words. It grows with the text scale, as the web's rem sizes do.
class PayeeAvatar extends StatelessWidget {
  const PayeeAvatar({
    required this.name,
    this.category,
    this.parentCategory,
    this.icon,
    this.size = AvatarSize.md,
    this.source,
    super.key,
  });

  /// The name as shown: the payee, or the account when there is none.
  final String name;
  final String? category;
  final String? parentCategory;
  final BoIcons? icon;
  final AvatarSize size;
  final AvatarSource? source;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final scale = MediaQuery.textScalerOf(context);
    final side = scale.scale(size.side);
    final look = icon == null ? categoryLook(category, parentCategory) : null;
    final (ground, ink) = icon != null
        ? (c.surfaceSunk, c.ink2)
        : monogramColors(c, look?.pair ?? monogramPair(name));
    final mark = icon ?? look?.icon;
    // Keeps its own size where a parent would stretch it (a list, a stretched column).
    return Align(
      alignment: AlignmentDirectional.centerStart,
      widthFactor: 1,
      heightFactor: 1,
      child: ExcludeSemantics(
        child: SizedBox.square(
          dimension: side,
          child: Stack(
            clipBehavior: Clip.none,
            children: [
              DecoratedBox(
                decoration: BoxDecoration(
                  color: ground,
                  borderRadius: BorderRadius.circular(RadiusTokens.sm),
                ),
                child: Center(
                  child: mark != null
                      ? BoIcon(mark, size: side / 2, color: ink)
                      : Text(
                          initials(name),
                          textScaler: TextScaler.noScaling,
                          style: typeface(
                            size: scale.scale(size.letters),
                            weight: WeightTokens.bold,
                            height: 1,
                            color: ink,
                          ),
                        ),
                ),
              ),
              if (source case final from?)
                PositionedDirectional(
                  end: -SizeTokens.avatarBadge / 4,
                  bottom: -SizeTokens.avatarBadge / 4,
                  child: _Badge(from: from, side: scale.scale(SizeTokens.avatarBadge)),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _Badge extends StatelessWidget {
  const _Badge({required this.from, required this.side});

  final AvatarSource from;
  final double side;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final (ground, ink, icon) = switch (from) {
      AvatarSource.bank => (c.bankSoft, c.bank, BoIcons.link),
      AvatarSource.hand => (c.byHandSoft, c.byHand, BoIcons.pencil),
    };
    return Container(
      width: side,
      height: side,
      decoration: BoxDecoration(
        color: ground,
        borderRadius: BorderRadius.circular(RadiusTokens.xs),
        border: Border.all(color: c.surface, width: 2),
      ),
      alignment: Alignment.center,
      child: BoIcon(icon, size: side * 0.6, color: ink),
    );
  }
}
