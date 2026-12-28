import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// The two families, each split into its `latin` and `latin-ext` subset as the web serves them
/// (frontend/src/assets/fonts/fonts.css). Flutter chooses a face by family, not by unicode range,
/// so the `-ext` subset is a fallback family. Anything neither covers falls through to the
/// platform's own font — a Greek or Russian reader gets readable text in another face, as on the
/// web. Fraunces (display) is for headings from the heading size up; Nunito (body) for the rest.
const String bodyFamily = FontTokens.body;
const String headingFamily = FontTokens.display;
const List<String> bodyFallback = ['$bodyFamily Ext'];
const List<String> headingFallback = ['$headingFamily Ext', bodyFamily];

/// The colours and roles a widget may use, from the generated tokens. Read with
/// `context.palette`, never with a literal (non-negotiable 10).
@immutable
final class Palette extends ThemeExtension<Palette> {
  const Palette({
    required this.tokens,
    required this.incoming,
    required this.needsCategory,
    required this.avatar,
    required this.onAvatar,
    required this.avatarIncoming,
    required this.onAvatarIncoming,
  });

  /// Every entry from a role, so the two themes cannot disagree about what a colour means.
  factory Palette.of(ColorTokens c) => Palette(
    tokens: c,
    incoming: c.brand,
    needsCategory: c.accentInk,
    avatar: c.accentSoft,
    onAvatar: c.accentInk,
    avatarIncoming: c.positiveSoft,
    onAvatarIncoming: c.positive,
  );

  final ColorTokens tokens;

  /// Money in: the brand, as the web's `.incoming` is. A role, so it steps for the dark ground.
  final Color incoming;

  /// "Needs a category" — marked up as well as coloured (transactions.md). The Needs-you ink, as
  /// on the web: a question waiting for you, never the olive that means "done".
  final Color needsCategory;

  /// A row's initial, on its circle.
  final Color avatar;
  final Color onAvatar;
  final Color avatarIncoming;
  final Color onAvatarIncoming;

  static final Palette light = Palette.of(lightColors);

  static final Palette dark = Palette.of(darkColors);

  @override
  Palette copyWith() => this;

  @override
  Palette lerp(Palette? other, double t) => t < 0.5 || other == null ? this : other;
}

extension PaletteRead on BuildContext {
  Palette get palette => Theme.of(this).extension<Palette>() ?? Palette.light;

  ColorTokens get colors => palette.tokens;
}

/// A text style in one of the two families at a weight.
///
/// The weight is a [FontWeight] alone, which sets the variable fonts' `wght` axis. It is never
/// also a `wght` [FontVariation]: an explicit variation wins over the weight, so a widget's
/// `copyWith(fontWeight: …)` would silently draw at the base weight (measured on this engine,
/// 2026-12-26). A heading also takes the display face's soft cut (`SOFT` 100, `WONK` 0, the web's
/// --display-axes) and an optical size equal to its size, as the web's `font-optical-sizing: auto`.
TextStyle typeface({
  required double size,
  int weight = WeightTokens.regular,
  bool heading = false,
  double? height,
  double? letterSpacing,
  Color? color,
}) => TextStyle(
  fontFamily: heading ? headingFamily : bodyFamily,
  fontFamilyFallback: heading ? headingFallback : bodyFallback,
  fontSize: size,
  fontWeight: FontWeight(weight),
  fontVariations: heading
      ? [
          const FontVariation('SOFT', FontTokens.displaySoft),
          const FontVariation('WONK', FontTokens.displayWonk),
          FontVariation('opsz', size),
        ]
      : null,
  height: height,
  letterSpacing: letterSpacing,
  color: color,
);

/// A heading: the display face at the display weight.
TextStyle _heading(double size, {double height = LeadingTokens.tight}) =>
    typeface(size: size, weight: WeightTokens.display, heading: true, height: height);

/// Page transitions that honour the platform's reduce-motion switch: with
/// `MediaQuery.disableAnimations` set, a route appears at once instead of sliding (the web zeroes
/// every duration under prefers-reduced-motion, design/README.md, Motion).
final class _CalmPageTransitionsBuilder extends PageTransitionsBuilder {
  const _CalmPageTransitionsBuilder(this.animated);

  final PageTransitionsBuilder animated;

  @override
  DelegatedTransitionBuilder? get delegatedTransition => animated.delegatedTransition;

  @override
  Duration get transitionDuration => animated.transitionDuration;

  @override
  Duration get reverseTransitionDuration => animated.reverseTransitionDuration;

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) => MediaQuery.maybeDisableAnimationsOf(context) ?? false
      ? child
      : animated.buildTransitions(route, context, animation, secondaryAnimation, child);
}

/// Each platform's own transition, Flutter's defaults, behind the reduce-motion switch.
final PageTransitionsTheme pageTransitions = PageTransitionsTheme(
  builders: {
    for (final entry in const PageTransitionsTheme().builders.entries)
      entry.key: _CalmPageTransitionsBuilder(entry.value),
  },
);

ThemeData buildTheme(Brightness brightness) {
  final palette = brightness == Brightness.dark ? Palette.dark : Palette.light;
  final c = palette.tokens;
  // Every colour from a role (design/README.md, "Direction A tokens"). The page is --bg and a card
  // is --surface; wells and inputs at rest are --surface-sunk; an error is --negative, never the
  // brand, which means "done".
  final scheme = ColorScheme(
    brightness: brightness,
    primary: c.brand,
    onPrimary: c.onBrand,
    primaryContainer: c.brandSoft,
    onPrimaryContainer: c.brandStrong,
    secondary: c.jarFill,
    onSecondary: c.ink,
    secondaryContainer: c.brandSoft,
    onSecondaryContainer: c.ink,
    tertiary: c.accentInk,
    onTertiary: c.surface,
    tertiaryContainer: c.accentSoft,
    onTertiaryContainer: c.accentInk,
    error: c.negative,
    onError: c.surface,
    errorContainer: c.negativeSoft,
    onErrorContainer: c.negative,
    surface: c.bg,
    onSurface: c.ink,
    surfaceContainerLowest: c.surfaceRaised,
    surfaceContainerLow: c.surface,
    surfaceContainer: c.surface,
    surfaceContainerHigh: c.surfaceSunk,
    surfaceContainerHighest: c.surfaceSunk,
    onSurfaceVariant: c.ink2,
    outline: c.lineStrong,
    outlineVariant: c.line,
    inverseSurface: c.ink,
    onInverseSurface: c.bg,
    inversePrimary: c.brandSoft,
    scrim: c.scrim,
    shadow: c.ink,
  );

  // The type scale, at phone sizes. Headings (from --text-heading up) are Fraunces, soft cut, at the
  // display weight; everything else is Nunito. Fraunces never sets a column of money.
  final text = TextTheme(
    displayLarge: typeface(
      size: TypeScaleTokens.hero,
      weight: WeightTokens.hero,
      heading: true,
      height: LeadingTokens.tight,
    ),
    displayMedium: typeface(
      size: TypeScaleTokens.heroSentence,
      weight: WeightTokens.hero,
      heading: true,
      height: LeadingTokens.tight,
    ),
    displaySmall: _heading(TypeScaleTokens.display),
    headlineLarge: _heading(TypeScaleTokens.display),
    headlineMedium: _heading(TypeScaleTokens.title),
    headlineSmall: _heading(TypeScaleTokens.display),
    titleLarge: _heading(TypeScaleTokens.heading, height: LeadingTokens.snug),
    titleMedium: typeface(
      size: TypeScaleTokens.body,
      weight: WeightTokens.medium,
      height: LeadingTokens.snug,
    ),
    titleSmall: typeface(
      size: TypeScaleTokens.small,
      weight: WeightTokens.medium,
      height: LeadingTokens.snug,
    ),
    bodyLarge: typeface(size: TypeScaleTokens.body, height: LeadingTokens.body),
    bodyMedium: typeface(size: TypeScaleTokens.body, height: LeadingTokens.body),
    bodySmall: typeface(size: TypeScaleTokens.small, height: LeadingTokens.body),
    labelLarge: typeface(size: TypeScaleTokens.body, weight: WeightTokens.bold),
    labelMedium: typeface(size: TypeScaleTokens.small, weight: WeightTokens.medium),
    labelSmall: typeface(
      size: TypeScaleTokens.micro,
      weight: WeightTokens.medium,
      letterSpacing: TypeScaleTokens.micro * 0.08,
    ),
  ).apply(bodyColor: c.ink, displayColor: c.ink);

  const pill = StadiumBorder();
  final rounded = RoundedRectangleBorder(borderRadius: BorderRadius.circular(RadiusTokens.md));
  const minimumTap = Size(SizeTokens.touchLg, SizeTokens.touchLg);

  return ThemeData(
    useMaterial3: true,
    brightness: brightness,
    colorScheme: scheme,
    scaffoldBackgroundColor: c.bg,
    canvasColor: c.bg,
    textTheme: text,
    fontFamily: bodyFamily,
    fontFamilyFallback: bodyFallback,
    dividerColor: c.divider,
    extensions: [palette],
    materialTapTargetSize: MaterialTapTargetSize.padded,
    pageTransitionsTheme: pageTransitions,
    appBarTheme: AppBarTheme(
      backgroundColor: c.bg,
      foregroundColor: c.text,
      surfaceTintColor: c.bg,
      elevation: 0,
      scrolledUnderElevation: 0,
      titleTextStyle: text.titleLarge,
    ),
    cardTheme: CardThemeData(
      color: c.surface,
      surfaceTintColor: c.surface,
      elevation: 0,
      margin: EdgeInsets.zero,
      shape: rounded,
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        backgroundColor: c.primary,
        foregroundColor: c.onPrimary,
        disabledBackgroundColor: c.line,
        disabledForegroundColor: c.ink2,
        minimumSize: minimumTap,
        shape: pill,
        textStyle: text.labelLarge,
        padding: const EdgeInsetsDirectional.symmetric(
          horizontal: SpaceTokens.s6,
          vertical: SpaceTokens.s3,
        ),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        foregroundColor: c.text,
        minimumSize: minimumTap,
        shape: pill,
        side: BorderSide(color: c.fieldBorder),
        textStyle: text.labelLarge,
        padding: const EdgeInsetsDirectional.symmetric(
          horizontal: SpaceTokens.s6,
          vertical: SpaceTokens.s3,
        ),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        foregroundColor: c.brand,
        minimumSize: minimumTap,
        textStyle: text.labelLarge,
      ),
    ),
    floatingActionButtonTheme: FloatingActionButtonThemeData(
      backgroundColor: c.primary,
      foregroundColor: c.onPrimary,
      shape: pill,
      extendedTextStyle: text.labelLarge,
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: c.card,
      labelStyle: text.bodyMedium?.copyWith(color: c.muted),
      floatingLabelStyle: text.bodySmall?.copyWith(color: c.brand),
      helperStyle: text.bodySmall?.copyWith(color: c.muted),
      helperMaxLines: 4,
      errorMaxLines: 4,
      errorStyle: text.bodySmall?.copyWith(color: c.negative),
      contentPadding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s3,
      ),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        borderSide: BorderSide(color: c.fieldBorder),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        borderSide: BorderSide(color: c.fieldBorder),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        borderSide: BorderSide(color: c.focus, width: 2),
      ),
      errorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        borderSide: BorderSide(color: c.negative, width: 2),
      ),
      focusedErrorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        borderSide: BorderSide(color: c.negative, width: 2),
      ),
    ),
    chipTheme: ChipThemeData(
      backgroundColor: c.bg,
      selectedColor: c.text,
      // A selected FilterChip is filled with c.text, so its label turns c.bg the way a selected
      // ChoiceChip's does through secondaryLabelStyle. A FilterChip only reads labelStyle, and a
      // constant c.text there left the label of an active filter invisible on its own fill.
      labelStyle: text.labelLarge?.copyWith(
        color: WidgetStateColor.resolveWith(
          (states) => states.contains(WidgetState.selected) ? c.bg : c.text,
        ),
      ),
      secondaryLabelStyle: text.labelLarge?.copyWith(color: c.bg),
      side: BorderSide(color: c.fieldBorder),
      shape: pill,
      checkmarkColor: c.bg,
      padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
    ),
    navigationBarTheme: NavigationBarThemeData(
      backgroundColor: c.surface,
      surfaceTintColor: c.surface,
      indicatorColor: c.brandSoft,
      elevation: 0,
      // The current place: a brand pill behind its icon and its label in brand. One weight for
      // both: at the bold one "Transactions" no longer fits a fifth of a 390-wide phone.
      labelTextStyle: WidgetStateProperty.resolveWith(
        (states) => typeface(
          size: TypeScaleTokens.micro,
          weight: WeightTokens.medium,
          color: states.contains(WidgetState.selected) ? c.brand : c.ink2,
        ),
      ),
      iconTheme: WidgetStateProperty.resolveWith(
        (states) => IconThemeData(color: states.contains(WidgetState.selected) ? c.brand : c.ink2),
      ),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: c.bg,
      surfaceTintColor: c.bg,
      showDragHandle: true,
      dragHandleColor: c.fieldBorder,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(RadiusTokens.lg)),
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: c.bg,
      surfaceTintColor: c.bg,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(RadiusTokens.lg)),
      titleTextStyle: text.titleLarge,
      contentTextStyle: text.bodyMedium,
    ),
    listTileTheme: ListTileThemeData(
      iconColor: c.muted,
      textColor: c.text,
      minVerticalPadding: SpaceTokens.s3,
      contentPadding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4),
    ),
    snackBarTheme: SnackBarThemeData(
      backgroundColor: c.text,
      contentTextStyle: text.bodyMedium?.copyWith(color: c.bg),
      behavior: SnackBarBehavior.floating,
    ),
    segmentedButtonTheme: SegmentedButtonThemeData(
      style: ButtonStyle(
        minimumSize: const WidgetStatePropertyAll(minimumTap),
        textStyle: WidgetStatePropertyAll(text.labelLarge),
        foregroundColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected) ? c.bg : c.text,
        ),
        backgroundColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected) ? c.text : c.bg,
        ),
        side: WidgetStatePropertyAll(BorderSide(color: c.fieldBorder)),
      ),
    ),
    progressIndicatorTheme: ProgressIndicatorThemeData(color: c.brand),
  );
}
