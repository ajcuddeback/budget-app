import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:material_ui/material_ui.dart';

/// The owl's four moods, each its own file in `design/owl`.
enum OwlMood {
  calm(BoIcons.owlCalm),
  happy(BoIcons.owlHappy),
  sleepy(BoIcons.owlSleepy),
  wink(BoIcons.owlWink);

  OwlMood(this.icon);

  final BoIcons icon;
}

/// [accent] for something to act on (the owl's fix); [brand] for a quiet pointer.
enum OwlNoteTone { accent, brand }

/// The owl's one moment on a screen (never more than one): the owl, a title, an optional line and
/// any [actions] under them. The web's `app-owl-note`.
class OwlNote extends StatelessWidget {
  const OwlNote({
    required this.title,
    this.text,
    this.mood = OwlMood.calm,
    this.tone = OwlNoteTone.accent,
    this.actions = const [],
    super.key,
  });

  final String title;
  final String? text;
  final OwlMood mood;
  final OwlNoteTone tone;

  /// Buttons, drawn in a wrapping row under the words.
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final styles = Theme.of(context).textTheme;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: tone == OwlNoteTone.accent ? c.accentSoft : c.brandSofter,
        borderRadius: BorderRadius.circular(RadiusTokens.lg),
      ),
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: SpaceTokens.s3,
          children: [
            BoIcon(mood.icon, size: SizeTokens.owlSm),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: SpaceTokens.s1,
                children: [
                  Text(
                    title,
                    style: styles.bodyMedium?.copyWith(
                      color: c.ink,
                      fontWeight: const FontWeight(WeightTokens.bold),
                    ),
                  ),
                  if (text case final line?)
                    Text(line, style: styles.bodySmall?.copyWith(color: c.ink2)),
                  if (actions.isNotEmpty)
                    Padding(
                      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
                      child: Wrap(
                        spacing: SpaceTokens.s2,
                        runSpacing: SpaceTokens.s2,
                        children: actions,
                      ),
                    ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
