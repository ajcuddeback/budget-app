import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/transactions/presentation/suggested_by_words.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';

/// The choices a transaction could settle, and what to do besides: one list for both places that
/// ask, the row's "Link to a bill" card and the entry form's "Pays a bill" field, so the two read
/// and behave alike.
///
/// It opens on nothing: the caller passes the choice, and only the server's `suggested` candidate
/// is ever chosen for a person. Presentational: the owner
/// holds the choice, the two ticks and the request.
class PlanCandidateOptions extends StatefulWidget {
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
    this.paid,
    this.accountName,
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

  /// What the transaction paid, for "This records {paid} paid against {budgeted} budgeted" on a
  /// bill whose amount differs (0.8.2). Null leaves the note out.
  final Money? paid;

  /// The transaction's account, for "Remember: {payee} charges of about {amount} to {account}".
  final String? accountName;

  @override
  State<PlanCandidateOptions> createState() => _PlanCandidateOptionsState();
}

class _PlanCandidateOptionsState extends State<PlanCandidateOptions> {
  /// Each bill opens on its nearest date; the others are one tap away (0.8.2).
  bool _otherDates = false;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final none = widget.noneLabel;
    final bill = widget.candidates.billFor(widget.choice);
    final debt = bill != null && bill.debtPrompt ? bill.debtName : null;
    final candidates = widget.candidates;
    final nearest = candidates.nearestBills;
    // A suggestion or choice on another date (a charge rule's) stays in view.
    final shownBills = _otherDates
        ? candidates.bills
        : [...nearest, if (bill != null && !nearest.contains(bill)) bill];
    final paid = widget.paid;
    final account = widget.accountName;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        RadioGroup<String>(
          groupValue: widget.choice ?? '',
          onChanged: (key) => widget.onChoice(key == null || key.isEmpty ? null : key),
          child: Column(
            children: [
              if (none != null)
                RadioListTile<String>(
                  value: '',
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(none),
                ),
              for (final bill in shownBills)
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
              for (final paycheck in widget.candidates.income)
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
                    difference: _differenceTag(context, paycheck),
                    receivedWithoutDeposit: paycheck.receivedWithoutDeposit,
                  ),
                ),
              // 0.10.2: a paycheck marked received by hand, whose own deposit this row can take
              // the place of. A refused one says why and cannot be chosen.
              if (candidates.received.isNotEmpty)
                Padding(
                  padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
                  child: Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: Semantics(
                      header: true,
                      child: Text(
                        l.planLink_receivedLegend,
                        style: Theme.of(context).textTheme.labelLarge,
                      ),
                    ),
                  ),
                ),
              for (final paycheck in candidates.received)
                RadioListTile<String>(
                  value: paycheck.key,
                  enabled: paycheck.replaceable,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(
                    '${paycheck.incomeSourceName} · ${l.planLink_receivedOption(context.date(paycheck.payDate), context.money(paycheck.receivedAmount))}',
                  ),
                  subtitle: Padding(
                    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                    child: Text(
                      paycheck.replaceable
                          ? '${l.planLink_useBankDeposit}. ${l.planLink_useBankDepositNote(context.money(paycheck.receivedAmount), context.date(paycheck.depositDate), paycheck.depositAccountName ?? account ?? '')}'
                          : _notReplaceable(context, paycheck.notReplaceable),
                    ),
                  ),
                ),
            ],
          ),
        ),
        if (candidates.otherBills.isNotEmpty)
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
              onPressed: () => setState(() => _otherDates = !_otherDates),
              child: Text(_otherDates ? l.planLink_fewerDates : l.planLink_otherDates),
            ),
          ),
        // The actual amount is what is recorded; the bill's own amount is not touched (0.8.2).
        if (bill != null && !bill.amountMatches && paid != null)
          CardNote(l.planLink_amountNote(context.money(paid), context.money(bill.expectedAmount))),
        // The deposit's own amount is what is received; the paycheck's plan is not touched (0.10.2).
        if (candidates.incomeFor(widget.choice) case final chosen?
            when chosen.differs != null && paid != null)
          CardNote(
            l.planLink_incomeAmountNote(context.money(paid), context.money(chosen.plannedAmount)),
          ),
        if (candidates.truncated) CardNote(l.planLink_truncated),
        if (widget.canRemember)
          CheckboxListTile(
            value: widget.remember,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(
              bill != null && account != null
                  ? l.planLink_rememberAmount(
                      widget.payee,
                      context.money(bill.expectedAmount),
                      account,
                    )
                  : l.planLink_remember(widget.payee),
            ),
            subtitle: Text(l.planLink_rememberHint(widget.payee)),
            onChanged: (on) => widget.onRemember(on ?? false),
          ),
        if (debt != null && bill!.existingPayment != null)
          CardNote(
            bill.existingPayment!.mayBe
                ? l.planLink_mayBeLogged(
                    context.money(bill.existingPayment!.amount),
                    context.date(bill.existingPayment!.date),
                  )
                : l.planLink_alreadyLogged(
                    context.money(bill.existingPayment!.amount),
                    context.date(bill.existingPayment!.date),
                  ),
          ),
        if (debt != null)
          CheckboxListTile(
            value: widget.recordDebt,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.planLink_recordDebt(debt)),
            onChanged: (on) => widget.onRecordDebt(on ?? false),
          ),
      ],
    );
  }
}

/// "$150.00 more than planned" / "$50.00 less than planned" for a paycheck (0.10.2), or null.
String? _differenceTag(BuildContext context, IncomeCandidate paycheck) {
  final difference = paycheck.differs;
  if (difference == null) return null;
  final l = context.l10n;
  final size = context.money(difference.abs());
  return difference.isNegative
      ? l.planLink_lessThanPlanned(size)
      : l.planLink_moreThanPlanned(size);
}

/// Why a received paycheck's recorded deposit stays, in words.
String _notReplaceable(BuildContext context, NotReplaceable? reason) {
  final l = context.l10n;
  return switch (reason) {
    NotReplaceable.reconciled => l.planLink_notReplaceable_RECONCILED,
    NotReplaceable.fromBank => l.planLink_notReplaceable_FROM_BANK,
    NotReplaceable.transfer => l.planLink_notReplaceable_TRANSFER,
    _ => l.planLink_notReplaceable_EDITED,
  };
}

/// The chips under a choice, or nothing when there is nothing to say (a null subtitle keeps the
/// row one line).
Widget? _tags(
  BuildContext context, {
  required bool suggested,
  required bool differs,
  SuggestedBy? suggestedBy,
  String? difference,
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
        if (suggested) Tag(suggestedBy.tag(l), strong: true),
        if (paidWithoutTransaction) Tag(l.bills_paidNoTransaction),
        if (receivedWithoutDeposit) Tag(l.planLink_receivedNoDeposit),
        if (overdue) Tag(l.planLink_overdue),
        if (difference != null) Tag(difference) else if (differs) Tag(l.planLink_amountDiffers),
      ],
    ),
  );
}
