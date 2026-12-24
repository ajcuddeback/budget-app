import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:material_ui/material_ui.dart';

/// The transaction the server suggests a bill was paid by, or a paycheck received from (#115),
/// offered at the top of *Mark paid* and *Received*: use it, or record a new one. Drawn as the
/// bank's row offer is ([BankRowPicker]), so the two read alike.
class RecordedOffer extends StatelessWidget {
  const RecordedOffer({
    required this.row,
    required this.incoming,
    required this.useIt,
    required this.onChanged,
    this.enabled = true,
    super.key,
  });

  final TransactionCandidate row;

  /// A deposit (money in) rather than a payment.
  final bool incoming;
  final bool useIt;
  final ValueChanged<bool> onChanged;
  final bool enabled;

  /// Whether the bank's rows already offer [row]: then only the bank's offer is shown.
  static bool shownByBank(BankRows bank, TransactionCandidate row) {
    for (var i = 0; i < bank.legs.length; i++) {
      if (bank.offered(i).any((offer) => offer.transactionId == row.id)) return true;
    }
    return false;
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final amount = context.money(Money(row.amount.amount.abs(), row.amount.currency));
    final date = context.date(row.date);
    final reason = switch (row.suggestedBy) {
      SuggestedBy.ruleMatch => l.planLink_suggestedRule,
      SuggestedBy.nameMatch => l.planLink_suggestedName,
      SuggestedBy.other || null => null,
    };
    return Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
        child: RadioGroup<bool>(
          groupValue: useIt,
          onChanged: (chosen) {
            if (enabled && chosen != null) onChanged(chosen);
          },
          child: Column(
            children: [
              RadioListTile<bool>(
                contentPadding: EdgeInsetsDirectional.zero,
                value: true,
                title: Sentence(
                  incoming
                      ? l.bills_recorded_useDeposit(amount, row.title, date)
                      : l.bills_recorded_use(amount, row.title, date),
                ),
                subtitle: reason == null
                    ? null
                    : Text(reason, style: text.bodySmall?.copyWith(color: context.colors.muted)),
              ),
              RadioListTile<bool>(
                contentPadding: EdgeInsetsDirectional.zero,
                value: false,
                title: Text(l.bank_row_recordNew),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
