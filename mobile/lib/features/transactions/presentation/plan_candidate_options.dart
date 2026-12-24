import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:material_ui/material_ui.dart';

/// The choices a transaction could settle, and what to do besides: one list for both places that
/// ask, the row's "Link to a bill" card and the entry form's "Pays a bill" field, so the two read
/// and behave alike.
///
/// It opens on nothing: the caller passes the choice, and only the server's `suggested` candidate
/// is ever chosen for a person (and the form does not even do that). Presentational: the owner
/// holds the choice, the two ticks and the request.
class PlanCandidateOptions extends StatelessWidget {
  const PlanCandidateOptions({
    required this.candidates,
    required this.choice,
    required this.onChoice,
    required this.outgoing,
    required this.canRemember,
    required this.payee,
    required this.remember,
    required this.onRemember,
    required this.recordDebt,
    required this.onRecordDebt,
    this.noneLabel,
    super.key,
  });

  final PlanCandidates candidates;
  final String? choice;

  /// Called with the chosen candidate's key, or null for [noneLabel].
  final ValueChanged<String?> onChoice;
  final bool outgoing;

  /// "Remember this for {payee}" is for a bill, and only a transaction with a payee can have a rule.
  final bool canRemember;
  final String payee;
  final bool remember;
  final ValueChanged<bool> onRemember;
  final bool recordDebt;
  final ValueChanged<bool> onRecordDebt;

  /// When set, a first choice that links nothing (the form's "Not linked").
  final String? noneLabel;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final none = noneLabel;
    final bill = candidates.billFor(choice);
    final debt = bill != null && bill.debtPrompt ? bill.debtName : null;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        RadioGroup<String>(
          groupValue: choice ?? '',
          onChanged: (key) => onChoice(key == null || key.isEmpty ? null : key),
          child: Column(
            children: [
              if (none != null)
                RadioListTile<String>(
                  value: '',
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(none),
                ),
              for (final bill in candidates.bills)
                RadioListTile<String>(
                  value: bill.key,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(
                    '${bill.billName} · ${l.planLink_dueOn(context.date(bill.dueDate), context.money(bill.expectedAmount))}',
                  ),
                  subtitle: _tags(
                    context,
                    suggested: bill.suggested,
                    suggestedBy: bill.suggestedBy,
                    overdue: bill.overdue,
                    differs: !bill.amountMatches,
                    paidWithoutTransaction: bill.paidWithoutTransaction,
                  ),
                ),
              for (final paycheck in candidates.income)
                RadioListTile<String>(
                  value: paycheck.key,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(
                    '${paycheck.incomeSourceName} · ${l.planLink_expectedOn(context.date(paycheck.payDate), context.money(paycheck.plannedAmount))}',
                  ),
                  subtitle: _tags(
                    context,
                    suggested: paycheck.suggested,
                    suggestedBy: paycheck.suggestedBy,
                    differs: !paycheck.amountMatches,
                    receivedWithoutDeposit: paycheck.receivedWithoutDeposit,
                  ),
                ),
            ],
          ),
        ),
        if (candidates.truncated) CardNote(l.planLink_truncated),
        if (canRemember)
          CheckboxListTile(
            value: remember,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.planLink_remember(payee)),
            subtitle: Text(l.planLink_rememberHint(payee)),
            onChanged: (on) => onRemember(on ?? false),
          ),
        if (debt != null && bill!.existingPayment != null)
          CardNote(
            l.planLink_alreadyLogged(
              context.money(bill.existingPayment!.amount),
              context.date(bill.existingPayment!.date),
            ),
          ),
        if (debt != null)
          CheckboxListTile(
            value: recordDebt,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.planLink_recordDebt(debt)),
            onChanged: (on) => onRecordDebt(on ?? false),
          ),
      ],
    );
  }
}

/// The chips under a choice, or nothing when there is nothing to say (a null subtitle keeps the
/// row one line).
Widget? _tags(
  BuildContext context, {
  required bool suggested,
  required bool differs,
  SuggestedBy? suggestedBy,
  bool overdue = false,
  bool paidWithoutTransaction = false,
  bool receivedWithoutDeposit = false,
}) {
  final l = context.l10n;
  if (!suggested && !overdue && !differs && !paidWithoutTransaction && !receivedWithoutDeposit) {
    return null;
  }
  return Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
    child: Wrap(
      spacing: SpaceTokens.s2,
      runSpacing: SpaceTokens.s1,
      children: [
        if (suggested)
          Tag(switch (suggestedBy) {
            SuggestedBy.ruleMatch => l.planLink_suggestedRule,
            SuggestedBy.nameMatch => l.planLink_suggestedName,
            // A reason this phone has no words for is still the server's suggestion.
            SuggestedBy.other || null => l.planLink_phone_suggested,
          }, strong: true),
        if (paidWithoutTransaction) Tag(l.bills_paidNoTransaction),
        if (receivedWithoutDeposit) Tag(l.planLink_receivedNoDeposit),
        if (overdue) Tag(l.planLink_overdue),
        if (differs) Tag(l.planLink_amountDiffers),
      ],
    ),
  );
}
