import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:material_ui/material_ui.dart';

/// "Already recorded?" (#115): the rows the server found that look like the one about to be saved,
/// with **Save anyway** and **Cancel**. A question, not a gate: either button is a fair answer,
/// and the check that raises it is advisory. Pops true to save, false or null to go back.
class DuplicateDialog extends StatelessWidget {
  const DuplicateDialog({required this.matches, super.key});

  final List<LikelyDuplicate> matches;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return AlertDialog(
      scrollable: true,
      title: Semantics(header: true, child: Text(l.transactions_duplicateTitle)),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l.transactions_duplicateLede),
          const SizedBox(height: SpaceTokens.s3),
          for (final match in matches)
            Padding(
              padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
              child: Text(
                l.transactions_duplicateRow(
                  context.date(match.date),
                  match.payeeName ?? match.accountName,
                  context.money(match.amount),
                ),
              ),
            ),
        ],
      ),
      actions: [
        TextButton(onPressed: () => Navigator.of(context).pop(false), child: Text(l.common_cancel)),
        FilledButton(
          onPressed: () => Navigator.of(context).pop(true),
          child: Text(l.transactions_duplicateSaveAnyway),
        ),
      ],
    );
  }
}
