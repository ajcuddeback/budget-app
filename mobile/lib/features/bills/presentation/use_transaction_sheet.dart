import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/record_debt_tile.dart';
import 'package:budget_owl/features/bills/presentation/sheet_write.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/debt_box.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Use a transaction already recorded" (#112): settle an unpaid occurrence with money out that is
/// already in the ledger, instead of recording a second payment beside it.
///
/// The server lists the rows (near the due date, nothing a plan item already owns, optionally one
/// account's), and picking one only reports it: the server marks the occurrence paid from that
/// transaction as it stands, so no amount is typed or worked out here. A bill that pays a debt asks
/// whether to record the payment against it too. Pops with the notice to show.
///
/// **Two routes, by the state of the occurrence (#115).** An unpaid one is marked paid with `PUT`
/// and the transaction alone (`requireTransaction`), as *Mark paid* does. A debt payment to record
/// with it, or an occurrence already **paid with no transaction**, goes through the hand attach,
/// which carries `recordDebtPayment` and fills the paid occurrence in rather than writing a second.
class UseTransactionSheet extends ConsumerStatefulWidget {
  const UseTransactionSheet({required this.bill, required this.occurrence, super.key});

  final Bill bill;
  final BillOccurrence occurrence;

  @override
  ConsumerState<UseTransactionSheet> createState() => _UseTransactionSheetState();
}

class _UseTransactionSheetState extends ConsumerState<UseTransactionSheet> with SheetWrite {
  late String _accountId = widget.bill.paidFromAccountId ?? '';
  RecordedCandidates? _found;
  bool _loading = true;

  /// The person's own choice; until they make one the box follows what the server found.
  bool? _debtChoice;

  /// Already paid, with nothing recording it.
  bool get _paidAlready => widget.occurrence.paidWithoutTransaction;

  /// The server's word on whether to ask. An old server says nothing: then only an unpaid
  /// occurrence is asked, since it refuses the flag on a paid one.
  bool get _asksDebt =>
      _found != null &&
      RecordDebtTile.offeredFor(widget.bill) &&
      (_found!.debtPrompt ?? !_paidAlready);

  /// The payment already on the loan beside the box: the date's own, else the one the suggested
  /// row's link would find (0.8.2), so the box starts as that row's link would want it.
  ExistingPayment? get _logged => _found?.existingPayment ?? _found?.suggested?.existingPayment;

  /// The one rule every place a bill is marked paid uses: unticked only when the loan is known to
  /// have the payment, ticked when it only may (the server then asks in Needs you).
  bool get _recordDebt => _debtChoice ?? debtBoxTicked(offered: true, loggedThisMonth: _logged);

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      failure = null;
    });
    try {
      final found = await ref
          .read(planLinkApiProvider)
          .billTransactions(
            widget.bill.id,
            widget.occurrence.dueDate.iso,
            accountId: _accountId.isEmpty ? null : _accountId,
          );
      if (mounted) setState(() => _found = found);
    } on AppError catch (error) {
      if (mounted) setState(() => failure = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _use(TransactionCandidate pick) {
    final l = context.l10n;
    final debt = _asksDebt ? _recordDebt : null;
    // A second payment only when the person ticked the box with "already logged" in view.
    final second =
        debt == true &&
        (knownOnTheLoan(_logged) != null ||
            (_debtChoice == true && knownOnTheLoan(pick.existingPayment) != null));
    return write(() async {
      final linked = await ref
          .read(billsWriterProvider)
          .linkRecorded(
            widget.bill,
            widget.occurrence,
            pick.id,
            recordDebt: debt,
            secondDebtPayment: second,
          );
      return linkedNotice(l, linked);
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    final accounts = payableAccounts(
      ref.watch(accountsProvider).data ?? const <Account>[],
      widget.bill.currency,
    );
    final found = _found;
    final offerDebt = _asksDebt;
    final logged = _logged;
    return SheetFrame(
      title: _paidAlready ? l.bills_linkATransaction : l.bills_useTransaction,
      busy: busy,
      error: failure,
      children: [
        Sentence(l.bills_useTransactionLede(widget.bill.name)),
        fieldGap,
        if (accounts.length > 1) ...[
          DropdownButtonFormField<String>(
            initialValue: _accountId,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.bills_useTransactionAccount),
            items: [
              DropdownMenuItem(value: '', child: Text(l.bills_useTransactionAny)),
              for (final account in accounts)
                DropdownMenuItem(value: account.id, child: Text(account.label)),
            ],
            onChanged: busy
                ? null
                : (chosen) {
                    setState(() => _accountId = chosen ?? '');
                    unawaited(_load());
                  },
          ),
          fieldGap,
        ],
        if (offerDebt) ...[
          // Above the rows, because picking one sends it: the answer is given first. Picking a row
          // is choosing the transaction, so the box is always usable here.
          RecordDebtTile(
            bill: widget.bill,
            logged: logged,
            ticked: _recordDebt,
            enabled: !busy,
            onChanged: (on) => setState(() => _debtChoice = on),
          ),
        ],
        if (_loading)
          Semantics(liveRegion: true, child: Text(l.common_loading))
        else if (found != null && found.transactions.isEmpty)
          Text(l.bills_useTransactionNone, style: text.bodyMedium?.copyWith(color: c.ink2))
        else if (found != null)
          for (final pick in found.transactions) ...[
            _PickRow(
              pick: pick,
              // The row's own "already logged", when the box above does not say it already.
              logged: offerDebt && !identical(pick.existingPayment, logged)
                  ? pick.existingPayment
                  : null,
              billName: widget.bill.name,
              enabled: !busy && online,
              onUse: () => _use(pick),
            ),
            const SizedBox(height: SpaceTokens.s2),
          ],
        if (found != null && found.truncated) CardNote(l.planLink_truncated),
        const OfflineNote(),
      ],
    );
  }
}

/// One transaction the bill could be paid by: who, when and how much, and the button that uses it.
class _PickRow extends StatelessWidget {
  const _PickRow({
    required this.pick,
    required this.billName,
    required this.enabled,
    required this.onUse,
    this.logged,
  });

  final TransactionCandidate pick;

  /// The payment already on the loan for this row's real payment (0.8.2).
  final ExistingPayment? logged;
  final String billName;
  final bool enabled;
  final VoidCallback onUse;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final date = context.date(pick.date);
    return Container(
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        border: Border.all(color: c.line),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              Text(pick.title, style: text.titleSmall),
              AmountText(pick.amount),
            ],
          ),
          Text('$date · ${pick.accountName}', style: text.bodySmall?.copyWith(color: c.ink2)),
          if (logged case final already?)
            Text(
              already.mayBe
                  ? l.planLink_mayBeLogged(
                      context.money(already.amount),
                      context.date(already.date),
                    )
                  : l.planLink_alreadyLogged(
                      context.money(already.amount),
                      context.date(already.date),
                    ),
              style: text.bodySmall?.copyWith(color: c.ink2),
            ),
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Semantics(
              button: true,
              label: l.bills_useTransactionUseFor(pick.title, date, billName),
              excludeSemantics: true,
              enabled: enabled,
              child: OutlinedButton(
                style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
                onPressed: enabled ? onUse : null,
                child: Text(l.bills_useTransactionUse),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
