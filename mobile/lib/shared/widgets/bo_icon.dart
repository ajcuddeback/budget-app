import 'dart:typed_data';

import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:material_ui/material_ui.dart';

export 'package:budget_owl/shared/widgets/bo_icons.g.dart';

/// One of the design's icons or mascots, from the same SVG files the web inlines (`design/icons`,
/// `design/mascot`, copied to `assets/` by tools/icons.mjs). Strokes take [color], else the ambient
/// icon colour; the mascot's role colours come from the theme. Always decorative: whatever it
/// means is in words beside it, so it is excluded from semantics. It is [size] square; art that
/// is not square (the mascot) is centred in it.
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
    // Square, as the web's 1em box: SvgPicture alone keeps the height and widens to the art's
    // aspect, so the 160 x 128 mascot would come out wider here than on the web.
    return ExcludeSemantics(
      child: SizedBox.square(
        dimension: side,
        child: SvgPicture(
          RoleSvgLoader(
            icon.asset,
            roles: SvgRoles.of(context.colors),
            theme: SvgTheme(currentColor: color ?? theme.color ?? context.colors.ink),
          ),
          width: side,
          height: side,
        ),
      ),
    );
  }
}

/// The roles the mascot files name, `var(--brand)` and the rest in [SvgRoles.names], in this
/// theme's colours. A file may give a light fallback, `var(--brand,#56633f)`, so it still draws
/// when opened on its own; the theme's colour replaces the whole of it.
///
/// The SVG parser reads `var(…)` as no colour at all, before any [ColorMapper] sees it, so
/// [RoleSvgLoader] puts these colours into the text first. This mapper is also the cache key that
/// keeps a light and a dark mascot apart; it changes no colour itself.
@immutable
final class SvgRoles extends ColorMapper {
  const SvgRoles({
    required this.brand,
    required this.onBrand,
    required this.surface,
    required this.accent,
    required this.ink,
    required this.ink2,
    required this.lineStrong,
  });

  factory SvgRoles.of(ColorTokens c) => SvgRoles(
    brand: c.brand,
    onBrand: c.onBrand,
    surface: c.surface,
    accent: c.accent,
    ink: c.ink,
    ink2: c.ink2,
    lineStrong: c.lineStrong,
  );

  final Color brand;
  final Color onBrand;
  final Color surface;
  final Color accent;
  final Color ink;
  final Color ink2;
  final Color lineStrong;

  /// Every role a design file may name, by its CSS name.
  static const names = {'brand', 'on-brand', 'surface', 'accent', 'ink', 'ink-2', 'line-strong'};

  static final _role = RegExp(r'var\(--([a-z0-9-]+)(?:,\s*([^)]*))?\)');

  Color? _colour(String name) => switch (name) {
    'brand' => brand,
    'on-brand' => onBrand,
    'surface' => surface,
    'accent' => accent,
    'ink' => ink,
    'ink-2' => ink2,
    'line-strong' => lineStrong,
    _ => null,
  };

  /// [svg] with each role it names as a hex colour. A name that is not a role keeps its fallback,
  /// or draws nothing when it has none, as on the web.
  String fill(String svg) => svg.replaceAllMapped(_role, (m) {
    final colour = _colour(m[1]!);
    return colour != null ? _hex(colour) : (m[2]?.trim() ?? 'none');
  });

  static String _hex(Color c) => '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0')}';

  @override
  Color substitute(String? id, String elementName, String attributeName, Color color) => color;

  @override
  bool operator ==(Object other) =>
      other is SvgRoles &&
      other.brand == brand &&
      other.onBrand == onBrand &&
      other.surface == surface &&
      other.accent == accent &&
      other.ink == ink &&
      other.ink2 == ink2 &&
      other.lineStrong == lineStrong;

  @override
  int get hashCode => Object.hash(brand, onBrand, surface, accent, ink, ink2, lineStrong);
}

/// An SVG asset with its role colours filled in from [roles] before it is parsed.
final class RoleSvgLoader extends SvgAssetLoader {
  const RoleSvgLoader(super.assetName, {required this.roles, super.theme})
    : super(colorMapper: roles);

  final SvgRoles roles;

  @override
  String provideSvg(ByteData? message) => roles.fill(super.provideSvg(message));
}
