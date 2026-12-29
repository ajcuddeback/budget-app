import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:material_ui/material_ui.dart';

/// The mascot's four moods, each its own file in `design/mascot`.
enum MascotMood {
  calm(BoIcons.mascotCalm),
  happy(BoIcons.mascotHappy),
  sleepy(BoIcons.mascotSleepy),
  wink(BoIcons.mascotWink);

  MascotMood(this.icon);

  final BoIcons icon;
}

/// [accent] for something to act on (the mascot's fix); [brand] for a quiet pointer.
enum MascotNoteTone { accent, brand }

/// The mascot's one moment on a screen (never more than one): the mascot, a title, an optional
/// line and any [actions] under them. The web's `app-mascot-note`.
class MascotNote extends StatelessWidget {
  const MascotNote({
    required this.title,
    this.text,
    this.mood = MascotMood.calm,
    this.tone = MascotNoteTone.accent,
    this.actions = const [],
    super.key,
  });

  final String title;
  final String? text;
  final MascotMood mood;
  final MascotNoteTone tone;

  /// Buttons, drawn in a wrapping row under the words.
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final styles = Theme.of(context).textTheme;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: tone == MascotNoteTone.accent ? c.accentSoft : c.brandSofter,
        borderRadius: BorderRadius.circular(RadiusTokens.lg),
      ),
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: SpaceTokens.s3,
          children: [
            BoIcon(mood.icon, size: SizeTokens.mascotSm),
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
