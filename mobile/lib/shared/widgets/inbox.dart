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
/// choose from). A reader who may not answer is given no [actions].
class InboxItem extends StatelessWidget {
  const InboxItem({
    required this.title,
    this.detail,
    this.actions = const [],
    this.child,
    super.key,
  });

  final String title;
  final String? detail;
  final List<InboxAction> actions;
  final Widget? child;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: SpaceTokens.s2,
          children: [
            Semantics(header: true, child: Text(title, style: text.titleMedium)),
            if (detail case final line?)
              Text(line, style: text.bodyMedium?.copyWith(color: context.colors.muted)),
            if (actions.isNotEmpty)
              Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s2,
                children: [
                  for (final action in actions.take(2))
                    if (action.primary)
                      FilledButton(onPressed: action.onPressed, child: Text(action.label))
                    else
                      OutlinedButton(onPressed: action.onPressed, child: Text(action.label)),
                ],
              ),
            ?child,
          ],
        ),
      ),
    );
  }
}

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
