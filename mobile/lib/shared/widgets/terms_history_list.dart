import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/terms_history.dart';
import 'package:material_ui/material_ui.dart';

/// The list both histories share: newest first, each row saying what changed, with **Remove** on
/// the rows that may go (ADR-0056). Presentational: it shows and reports; the screen asks, sends and
/// says what happened.
///
/// A `VIEWER` reads the history and never sees Remove: [canRemove] is false. That is a courtesy —
/// the server refuses the write whatever this draws (ADR-0017).
class TermsHistoryList extends StatelessWidget {
  const TermsHistoryList({
    required this.rows,
    required this.label,
    required this.onRemove,
    this.canRemove = false,
    this.busy = false,
    super.key,
  });

  /// Newest first.
  final List<TermsHistoryRow> rows;

  /// Names the list for a screen reader: "Amount history", "Changes over time".
  final String label;
  final bool canRemove;
  final bool busy;

  /// The id of the row somebody asked to remove.
  final void Function(String id) onRemove;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Semantics(
      container: true,
      label: label,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final row in rows)
            Container(
              padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
              decoration: BoxDecoration(
                border: Border(bottom: BorderSide(color: c.divider)),
              ),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(row.from, style: text.titleSmall),
                        if (row.changes.isNotEmpty)
                          Text(
                            row.changes.join(' · '),
                            style: text.bodySmall?.copyWith(color: c.muted),
                          ),
                      ],
                    ),
                  ),
                  if (row.removable && canRemove) ...[
                    const SizedBox(width: SpaceTokens.s2),
                    Semantics(
                      label: l.terms_removeLabel(row.from),
                      button: true,
                      excludeSemantics: true,
                      child: OutlinedButton(
                        onPressed: busy ? null : () => onRemove(row.id),
                        child: Text(l.terms_remove),
                      ),
                    ),
                  ],
                ],
              ),
            ),
        ],
      ),
    );
  }
}
