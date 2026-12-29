import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart'
    show ExistingPayment, PlanLinked;
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:material_ui/material_ui.dart';

/// What a link of a bill's date said, from what the server did on the loan (0.8.2), never from the
/// box as it was sent: an older server that says nothing reads as nothing recorded.
String linkedNotice(AppLocalizations l, PlanLinked linked) => linked.debtPaymentRecorded
    ? l.planLink_doneBillDebt
    : linked.alreadyLogged
    ? l.planLink_doneBillAlreadyLogged
    : linked.asked
    ? l.planLink_doneBillAsked
    : l.bills_useTransactionDone;

/// "Also record this against {debt}" (#127): shown on every flow that marks a bill's occurrence
/// paid, for a bill that pays a debt, and **nowhere else**.
///
/// Ticked by default, because paying a debt bill and leaving the debt unmoved is the surprise. It
/// is disabled, and reads unticked, while nothing says where the money came from ([enabled] false):
/// the server refuses a debt payment with no transaction behind it (`needs-account`), so the box
/// does not offer one. Whether the box applies is the server's call (`debtPrompt`, #176 L6: never
/// for a debt held at a card); a server a release behind says only `debtId`/`debtName`.
class RecordDebtTile extends StatelessWidget {
  const RecordDebtTile({
    required this.bill,
    required this.ticked,
    required this.enabled,
    required this.onChanged,
    this.logged,
    super.key,
  });

  /// A payment already logged that may be this one, said above the box.
  final ExistingPayment? logged;

  final Bill bill;
  final bool ticked;
  final bool enabled;
  final ValueChanged<bool> onChanged;

  /// Whether this bill gets the box at all.
  static bool offeredFor(Bill bill) =>
      bill.debtId != null && bill.debtName != null && (bill.debtPrompt ?? true);

  @override
  Widget build(BuildContext context) {
    final debt = bill.debtName;
    if (!offeredFor(bill) || debt == null) return const SizedBox.shrink();
    final l = context.l10n;
    final tile = CheckboxListTile(
      value: enabled && ticked,
      contentPadding: EdgeInsetsDirectional.zero,
      controlAffinity: ListTileControlAffinity.leading,
      title: Text(l.bills_markPaid_recordDebt(debt)),
      subtitle: Text(
        l.bills_markPaid_recordDebtHint(debt),
        style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
      ),
      onChanged: enabled ? (on) => onChanged(on ?? false) : null,
    );
    final already = logged;
    if (already == null) return tile;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        CardNote(
          already.mayBe
              ? l.planLink_mayBeLogged(context.money(already.amount), context.date(already.date))
              : l.planLink_alreadyLogged(context.money(already.amount), context.date(already.date)),
        ),
        tile,
      ],
    );
  }
}
