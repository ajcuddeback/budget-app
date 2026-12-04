import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:material_ui/material_ui.dart';

/// The ⓘ "How is this worked out?" toggle (design/README.md, "Copy").
///
/// A long explanation never sits on the page: the page keeps a short phrase and this opens the rest.
/// The text is the message under a key ending in `.help`; [label] is the button's spoken name
/// (`common_helpToggle`). Both arrive already translated, so this widget holds no strings.
///
/// A button with an expanded state for a screen reader, a 48 px touch target, and the palette's
/// colours rather than literals. The text is closed to start with, and stays on the page's width.
class HelpToggle extends StatefulWidget {
  const HelpToggle({required this.text, required this.label, super.key});

  final String text;
  final String label;

  @override
  State<HelpToggle> createState() => _HelpToggleState();
}

class _HelpToggleState extends State<HelpToggle> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final style = Theme.of(context).textTheme.bodySmall?.copyWith(color: c.muted);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Semantics(
          button: true,
          expanded: _open,
          label: widget.label,
          excludeSemantics: true,
          child: InkWell(
            onTap: () => setState(() => _open = !_open),
            borderRadius: BorderRadius.circular(RadiusTokens.sm),
            child: ConstrainedBox(
              constraints: const BoxConstraints(minWidth: 48, minHeight: 48),
              child: Center(
                widthFactor: 1,
                child: Text(
                  'ⓘ',
                  style: Theme.of(context).textTheme.titleMedium?.copyWith(color: c.accentText),
                ),
              ),
            ),
          ),
        ),
        if (_open)
          Padding(
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
            child: Text(widget.text, style: style),
          ),
      ],
    );
  }
}
