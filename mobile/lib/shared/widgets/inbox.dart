import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// One of an inbox item's answers.
final class InboxAction {
  const InboxAction(this.label, this.onPressed, {this.primary = false});

  final String label;

  /// Null draws it disabled (offline, or another answer is being sent).
  final VoidCallback? onPressed;
  final bool primary;
}

/// One thing in "Needs you": a title, one line of detail and at most two answers (the 0.8.0
/// simplicity rule). Any feature that asks the person to decide something uses this shape, so the
/// inbox reads the same whoever asks. [child] is anything shown only once asked for (a short list to
/// choose from). A reader who may not answer is given no [actions], and so sees no [note].
///
/// The redesign's card (bank-connections.md, *Needs you*), the web's `app-inbox-item`: a [leading]
/// avatar or icon, the [amount] at the end, and under the answers one line saying what the tap
/// moves, which a screen reader hears as the primary answer's hint.
class InboxItem extends StatelessWidget {
  const InboxItem({
    required this.title,
    this.detail,
    this.amount,
    this.leading,
    this.top,
    this.actions = const [],
    this.note,
    this.child,
    super.key,
  });

  final String title;
  final String? detail;

  /// The figure the question is about, already formatted: *"$184.60"*.
  final String? amount;
  final Widget? leading;

  /// Above the question, a status chip the web puts first: *"Kept by hand · Gym"*.
  final Widget? top;
  final List<InboxAction> actions;

  /// What the primary answer moves, in one line: *"'It's paid' takes $118.00 from Checking."*
  final String? note;
  final Widget? child;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final shown = actions.take(2).toList();
    return DecoratedBox(
      decoration: BoxDecoration(
        color: c.surfaceSunk,
        borderRadius: BorderRadius.circular(RadiusTokens.md),
      ),
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: SpaceTokens.s3,
          children: [
            ?top,
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: SpaceTokens.s3,
              children: [
                ?leading,
                Expanded(
                  // The amount sits after the words while they have room, and under them when not
                  // (a narrow phone, large text), as the web's wrapping row does.
                  child: LayoutBuilder(
                    builder: (context, constraints) {
                      final words = Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Semantics(
                            header: true,
                            child: Text(
                              title,
                              style: text.bodyLarge?.copyWith(
                                fontSize: TypeScaleTokens.bodyLg,
                                fontWeight: const FontWeight(WeightTokens.bold),
                              ),
                            ),
                          ),
                          if (detail case final line?)
                            Text(line, style: text.bodySmall?.copyWith(color: c.ink2)),
                        ],
                      );
                      final figure = switch (amount) {
                        final shown? => Text(
                          shown,
                          style: text.bodyMedium?.copyWith(
                            fontWeight: const FontWeight(WeightTokens.bold),
                            fontFeatures: const [FontFeature.tabularFigures()],
                          ),
                        ),
                        null => null,
                      };
                      final roomy =
                          constraints.maxWidth >=
                          MediaQuery.textScalerOf(context).scale(_wordsMinWidth);
                      return roomy
                          ? Row(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              spacing: SpaceTokens.s3,
                              children: [
                                Expanded(child: words),
                                ?figure,
                              ],
                            )
                          : Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [words, ?figure],
                            );
                    },
                  ),
                ),
              ],
            ),
            if (shown.isNotEmpty) ...[
              Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s2,
                children: [
                  for (final action in shown)
                    if (action.primary)
                      FilledButton(
                        onPressed: action.onPressed,
                        // Inside the button, so the hint joins the button's own node.
                        child: Semantics(hint: note, child: Text(action.label)),
                      )
                    else
                      OutlinedButton(onPressed: action.onPressed, child: Text(action.label)),
                ],
              ),
              if (note case final line?)
                ExcludeSemantics(
                  child: Text(line, style: text.bodySmall?.copyWith(color: c.ink3)),
                ),
            ],
            ?child,
          ],
        ),
      ),
    );
  }
}

/// Below this width (at normal text size) an inbox item's words take the whole line: the web's 12 rem.
const double _wordsMinWidth = 200;

/// One quiet line on Home: what the app did or what needs a look, a way to see it, and, when the
/// reader may, a way to hide it. Never one line per item: the caller counts.
class InboxLine extends StatelessWidget {
  const InboxLine({
    required this.text,
    required this.openLabel,
    required this.onOpen,
    this.hideLabel,
    this.onHide,
    super.key,
  });

  final String text;
  final String openLabel;
  final VoidCallback onOpen;

  /// Shown only when set: a viewer is given none.
  final String? hideLabel;
  final VoidCallback? onHide;

  @override
  Widget build(BuildContext context) => Card(
    margin: EdgeInsetsDirectional.zero,
    child: Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Wrap(
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        children: [
          Text(text, style: Theme.of(context).textTheme.bodyLarge),
          TextButton(onPressed: onOpen, child: Text(openLabel)),
          if (hideLabel case final hide?) TextButton(onPressed: onHide, child: Text(hide)),
        ],
      ),
    ),
  );
}
