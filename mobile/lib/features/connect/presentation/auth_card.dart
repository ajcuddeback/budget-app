import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart'
    show cardRing, cardShadow;
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:material_ui/material_ui.dart';

/// The widest the card grows: the web's 26 rem.
const double authCardMaxWidth = 416;

/// The screens before anybody is signed in — connect, sign in, set up, join, starting — as one
/// centred `--surface` card on `--bg`, `--radius-xl` and `--shadow-2`, with the mascot mark above it
/// (Redesign (A), Sign in). Only the frame: each screen's fields, words and behaviour are its own.
class AuthCard extends StatelessWidget {
  const AuthCard({
    required this.title,
    this.children = const [],
    this.body,
    this.subtitle,
    this.leading,
    this.footer,
    this.gutters = false,
    super.key,
  });

  /// Whether [children] are bare and need the card's inner gutter. Screens whose rows are already
  /// `Gutter`s and `Lede`s (connect, setup, join) leave it false, and line up the same.
  final bool gutters;

  /// The `h1`.
  final String title;

  /// One line under it: which server, or what this step is for.
  final String? subtitle;

  /// Back to the connect screen's choices, at the top corner.
  final Widget? leading;

  /// Under the card, quiet: *Your data stays on this server.*
  final Widget? footer;
  final List<Widget> children;

  /// The screen's own content as one widget, after [children]: a `Column` of `Gutter`s, a `Form`.
  final Widget? body;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final shown = subtitle;
    return Scaffold(
      backgroundColor: c.bg,
      body: SafeArea(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (leading case final leading?)
              Align(alignment: AlignmentDirectional.centerStart, child: leading),
            Expanded(
              child: SingleChildScrollView(
                padding: const EdgeInsetsDirectional.symmetric(
                  horizontal: SpaceTokens.s4,
                  vertical: SpaceTokens.s6,
                ),
                child: Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: authCardMaxWidth),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        const Center(
                          child: BoIcon(BoIcons.mascotCalm, size: SizeTokens.mascotSm * 1.6),
                        ),
                        const SizedBox(height: SpaceTokens.s4),
                        DecoratedBox(
                          decoration: BoxDecoration(
                            color: c.surface,
                            borderRadius: BorderRadius.circular(RadiusTokens.xl),
                            border: Border.all(color: cardRing(context)),
                            boxShadow: cardShadow(context),
                          ),
                          // s2 + a Gutter's s4 is the card's s6 on each side.
                          child: Padding(
                            padding: const EdgeInsetsDirectional.symmetric(
                              horizontal: SpaceTokens.s2,
                              vertical: SpaceTokens.s6,
                            ),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: [
                                Padding(
                                  padding: const EdgeInsetsDirectional.symmetric(
                                    horizontal: SpaceTokens.s4,
                                  ),
                                  child: Column(
                                    crossAxisAlignment: CrossAxisAlignment.stretch,
                                    children: [
                                      Semantics(
                                        header: true,
                                        child: Text(title, style: text.headlineSmall),
                                      ),
                                      if (shown != null) ...[
                                        const SizedBox(height: SpaceTokens.s1),
                                        Text(
                                          shown,
                                          style: text.bodyMedium?.copyWith(color: c.ink2),
                                        ),
                                      ],
                                    ],
                                  ),
                                ),
                                const SizedBox(height: SpaceTokens.s3),
                                if (gutters)
                                  Padding(
                                    padding: const EdgeInsetsDirectional.symmetric(
                                      horizontal: SpaceTokens.s4,
                                    ),
                                    child: Column(
                                      crossAxisAlignment: CrossAxisAlignment.stretch,
                                      children: children,
                                    ),
                                  )
                                else
                                  ...children,
                                ?body,
                              ],
                            ),
                          ),
                        ),
                        if (footer case final footer?) ...[
                          const SizedBox(height: SpaceTokens.s4),
                          footer,
                        ],
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// The gap between two fields or buttons in an [AuthCard].
const Widget authGap = SizedBox(height: SpaceTokens.s4);

/// An error under the form, in `--negative`, announced when it appears.
class AuthError extends StatelessWidget {
  const AuthError(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => Semantics(
    liveRegion: true,
    container: true,
    child: Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          BoIcon(BoIcons.alert, size: 18, color: context.colors.negative),
          const SizedBox(width: SpaceTokens.s2),
          Expanded(
            child: Text(
              text,
              style: Theme.of(context).textTheme.bodyMedium
                  ?.copyWith(color: context.colors.negative),
            ),
          ),
        ],
      ),
    ),
  );
}

/// The quiet line under the sign-in card: a lock and *Your data stays on this server.*
class AuthFooter extends StatelessWidget {
  const AuthFooter(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        BoIcon(BoIcons.lock, size: 16, color: c.ink3),
        const SizedBox(width: SpaceTokens.s2),
        Flexible(
          child: Text(text, style: Theme.of(context).textTheme.bodySmall?.copyWith(color: c.ink3)),
        ),
      ],
    );
  }
}
