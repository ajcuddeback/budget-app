import 'dart:typed_data';

import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:material_ui/material_ui.dart';

export 'package:budget_owl/shared/widgets/bo_icons.g.dart';

/// One of the design's icons or owls, from the same SVG files the web inlines (`design/icons`,
/// `design/owl`, copied to `assets/` by tools/icons.mjs). Strokes take [color], else the ambient
/// icon colour; the owl's role colours come from the theme. Always decorative: whatever it means
/// is in words beside it, so it is excluded from semantics.
class BoIcon extends StatelessWidget {
  const BoIcon(this.icon, {this.size, this.color, super.key});

  final BoIcons icon;

  /// The width and height; the ambient icon size when null.
  final double? size;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final theme = IconTheme.of(context);
    final side = size ?? theme.size ?? 24;
    return ExcludeSemantics(
      child: SvgPicture(
        RoleSvgLoader(
          icon.asset,
          roles: SvgRoles.of(context.colors),
          theme: SvgTheme(currentColor: color ?? theme.color ?? context.colors.ink),
        ),
        width: side,
        height: side,
      ),
    );
  }
}

/// The four roles the owl files name, `var(--brand)`, `var(--surface)`, `var(--accent)` and
/// `var(--ink)`, in this theme's colours.
///
/// The SVG parser reads `var(…)` as no colour at all, before any [ColorMapper] sees it, so
/// [RoleSvgLoader] puts these colours into the text first. This mapper is also the cache key that
/// keeps a light and a dark owl apart; it changes no colour itself.
@immutable
final class SvgRoles extends ColorMapper {
  const SvgRoles({
    required this.brand,
    required this.surface,
    required this.accent,
    required this.ink,
  });

  factory SvgRoles.of(ColorTokens c) =>
      SvgRoles(brand: c.brand, surface: c.surface, accent: c.accent, ink: c.ink);

  final Color brand;
  final Color surface;
  final Color accent;
  final Color ink;

  /// [svg] with each role it names as a hex colour.
  String fill(String svg) => svg
      .replaceAll('var(--brand)', _hex(brand))
      .replaceAll('var(--surface)', _hex(surface))
      .replaceAll('var(--accent)', _hex(accent))
      .replaceAll('var(--ink)', _hex(ink));

  static String _hex(Color c) => '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0')}';

  @override
  Color substitute(String? id, String elementName, String attributeName, Color color) => color;

  @override
  bool operator ==(Object other) =>
      other is SvgRoles &&
      other.brand == brand &&
      other.surface == surface &&
      other.accent == accent &&
      other.ink == ink;

  @override
  int get hashCode => Object.hash(brand, surface, accent, ink);
}

/// An SVG asset with its role colours filled in from [roles] before it is parsed.
final class RoleSvgLoader extends SvgAssetLoader {
  const RoleSvgLoader(super.assetName, {required this.roles, super.theme})
    : super(colorMapper: roles);

  final SvgRoles roles;

  @override
  String provideSvg(ByteData? message) => roles.fill(super.provideSvg(message));
}
