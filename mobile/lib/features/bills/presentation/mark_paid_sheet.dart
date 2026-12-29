import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/record_debt_tile.dart';
import 'package:budget_owl/features/bills/presentation/recorded_offer.dart';
import 'package:budget_owl/features/bills/presentation/sheet_write.dart';
import 'package:budget_owl/features/bills/presentation/use_transaction_sheet.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/debt_box.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// The card a bill's debt is paid through, or null: a debt held at a card (its `accountId` is a
/// `CREDIT_CARD` account), or a card the plan reads from its account (`balanceFromAccount`). The
/// server refuses to record such a bill's payment from an account (`pay-the-card`, #176 G3): Pay a
/// card pays the card and marks the bill. Read from the debts and accounts the phone has; one it
/// cannot see is null, and the sheet offers Paid from as before. The web's `debtPaysCard`.
({String id, String name})? billPaysCard(Bill bill, List<Debt> debts, List<Account> accounts) {
  final debt = debts.where((one) => one.id == bill.debtId).firstOrNull;
  final held = accounts.where((one) => one.id == debt?.accountId).firstOrNull;
  if (debt == null || held == null) return null;
  if (held.type != 'CREDIT_CARD' && !debt.balanceFromAccount) return null;
  return (id: held.id, name: held.name);
}

/// *Mark paid* on Budget, when one tap cannot say how (#115).
///
/// Marking a bill paid means money moved, so it either **records the payment** from an account
/// ("Paid from") or **uses a transaction already recorded**; there is no bare tick. This opens when
/// the bill names no account of its own to record from (the account last used is pre-selected, never
/// recorded into silently), when its own was archived, or when the person asks to pay from another.
///
/// With no spending account at all (cash only) it says so and links to adding one; linking a
/// transaction already recorded still works without one. Pops with the notice to show.
///
/// **A payment already recorded comes first** (#115): when the bill's transaction candidates mark
/// one `suggestedBy`, it is offered at the top, chosen, so one tap links it rather than recording it
/// twice; *Record a new one* is the Paid from form. Until the candidates are in, nothing records.
/// A row the bank's offer already shows is left to that offer.
///
/// **A bill a card pays** ([billPaysCard], #176 G3) records nothing from an account, which the
/// server refuses: the sheet names the card instead, with **Pay a card** for it. Linking a
/// transaction already recorded still works.
class MarkPaidSheet extends ConsumerStatefulWidget {
  const MarkPaidSheet({
    required this.bill,
    required this.occurrence,
    this.candidates,
    this.candidatesRead = false,
    super.key,
  });

  final Bill bill;
  final BillOccurrence occurrence;

  /// The bill's transaction candidates when the caller has read them already.
  final RecordedCandidates? candidates;

  /// The caller has asked for [candidates] already, and null is the answer it got: they are not
  /// asked again.
  final bool candidatesRead;

  @override
  ConsumerState<MarkPaidSheet> createState() => _MarkPaidSheetState();
}

class _MarkPaidSheetState extends ConsumerState<MarkPaidSheet> with SheetWrite {
  final _form = GlobalKey<FormState>();
  String? _paidFrom;

  /// The person's own choice; until then a payment already logged leaves the box unticked.
  bool? _debtChoice;
  bool get _recordDebt =>
      _debtChoice ??
      debtBoxTicked(
        offered: true,
        loggedThisMonth: _linking ? _linkLogged : widget.bill.existingPayment,
      );

  /// The payment already on the loan beside the link's box: the date's own, else the offered row's
  /// own answer (0.8.2), the one its link would find.
  ExistingPayment? get _linkLogged => _found?.existingPayment ?? _offer?.existingPayment;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  late RecordedCandidates? _found = widget.candidates;
  late bool _lookingUp = widget.candidates == null && !widget.candidatesRead;

  /// Use the suggested transaction (the default while one is offered), or record a new one.
  bool _useRecorded = true;

  TransactionCandidate? get _offer => RecordedOffer.offerable(_found, _bank);

  bool get _linking => _useRecorded && _offer != null;

  /// The server's word on whether to ask about the debt when linking; an old server says nothing.
  bool get _linkAsksDebt =>
      RecordDebtTile.offeredFor(widget.bill) &&
      (_found?.debtPrompt ?? !widget.occurrence.paidWithoutTransaction);

  @override
  void initState() {
    super.initState();
    if (_lookingUp) unawaited(_lookUp());
  }

  /// Any failure, or an older server, offers nothing: the sheet records as it always has.
  Future<void> _lookUp() async {
    final found = await ref
        .read(planLinkApiProvider)
        .tryBillTransactions(widget.bill.id, widget.occurrence.dueDate);
    if (mounted) {
      setState(() {
        _found = found;
        _lookingUp = false;
      });
    }
  }

  /// What one tap records: the budgeted figure.
  String get _expected => trimAmount(widget.occurrence.expectedAmount);

  @override
  void dispose() {
    _bank.dispose();
    super.dispose();
  }

  List<Account> get _payable =>
      payableAccounts(ref.read(accountsProvider).data ?? const <Account>[], widget.bill.currency);

  /// The person's choice; else the bill's own account, else the one last used, while it is offered.
  String _paidFromNow(List<Account> payable) {
    final chosen = _paidFrom;
    if (chosen != null) return chosen;
    final lastUsed = ref.read(lastAccountProvider.notifier).pick(AccountAction.billPayment, [
      for (final account in payable) account.id,
    ]);
    final own = widget.bill.markPaidAccount(lastUsed) ?? '';
    return payable.any((account) => account.id == own) ? own : '';
  }

  Future<void> _record() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final paidFrom = _paidFromNow(_payable);
    if (paidFrom.isEmpty || _bank.looking || _lookingUp) return;
    final token = _bank.tokens.firstOrNull;
    await write(() async {
      final answer = await ref
          .read(billsWriterProvider)
          .markPaid(
            widget.bill.id,
            widget.occurrence.dueDate,
            paidFromAccountId: paidFrom,
            recordDebtPayment: RecordDebtTile.offeredFor(widget.bill) && _recordDebt,
            bankMatchToken: token,
            actualAmount: token == null ? null : _expected,
            bankRowsDeclined: _bank.declined,
          );
      unawaited(
        ref.read(lastAccountProvider.notifier).remember(AccountAction.billPayment, paidFrom),
      );
      // What the server did on the loan, never the box as it was sent (0.8.2).
      return answer.alreadyLogged
          ? l.planLink_doneBillAlreadyLogged
          : answer.asked
          ? l.planLink_doneBillAsked
          : l.bills_markedPaid;
    }, onRefused: _bankStale);
  }

  void _bankStale(AppError error) {
    if (error.code == 'bank-match-stale') _bank.again();
  }

  Future<void> _link(TransactionCandidate row) {
    final l = context.l10n;
    final debt = _linkAsksDebt ? _recordDebt : null;
    return write(() async {
      final linked = await ref
          .read(billsWriterProvider)
          .linkRecorded(
            widget.bill,
            widget.occurrence,
            row.id,
            recordDebt: debt,
            // Ticked with "already logged" beside it: a second payment, on purpose.
            secondDebtPayment: debt == true && knownOnTheLoan(_linkLogged) != null,
          );
      return linkedNotice(l, linked);
    });
  }

  /// Pay a card for the card the bill pays; it marks the bill too. Pops with what it said.
  Future<void> _payCard(String cardId) async {
    final notice = await showPayACardSheet(context, cardId: cardId);
    if (notice != null && mounted) Navigator.of(context).pop(notice);
  }

  Future<void> _useTransaction() async {
    final notice = await openSheet(
      context,
      UseTransactionSheet(bill: widget.bill, occurrence: widget.occurrence),
    );
    if (notice != null && mounted) Navigator.of(context).pop(notice);
  }

  void _addAccount() {
    final router = GoRouter.of(context);
    Navigator.of(context).pop();
    router.go('/accounts');
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    ref.watch(lastAccountProvider);
    final payable = payableAccounts(
      ref.watch(accountsProvider).data ?? const <Account>[],
      widget.bill.currency,
    );
    // Only where the server says the debt box does not apply (`debtPrompt` false): a card-held
    // debt is one of those, and no other bill needs the debts read.
    final card = widget.bill.debtId == null || RecordDebtTile.offeredFor(widget.bill)
        ? null
        : billPaysCard(
            widget.bill,
            ref.watch(debtsProvider).data?.debts ?? const <Debt>[],
            ref.watch(accountsProvider).data ?? const <Account>[],
          );
    final from = card != null
        ? null
        : payable.where((a) => a.id == _paidFromNow(payable)).firstOrNull;
    _bank.ask(
      bankLegs([
        bankLeg(
          from,
          out: true,
          amount: _expected,
          date: CalendarDate.of(ref.watch(clockProvider)()),
        ),
      ]),
      online: online,
    );
    final pickerOffered = ref.watch(planLinkSupportProvider).billPicker;
    final button = ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48)));
    final offer = _offer;
    return SheetFrame(
      title: l.bills_phone_markPaidTitle(widget.bill.name),
      busy: busy,
      formKey: _form,
      error: failure,
      children: [
        if (offer != null) ...[
          RecordedOffer(
            row: offer,
            incoming: false,
            useIt: _useRecorded,
            enabled: !busy,
            onChanged: (useIt) => setState(() {
              _useRecorded = useIt;
              _debtChoice = null;
            }),
          ),
          fieldGap,
        ],
        if (offer != null && _useRecorded) ...[
          if (_linkAsksDebt) ...[
            RecordDebtTile(
              bill: widget.bill,
              ticked: _recordDebt,
              enabled: !busy,
              logged: _linkLogged,
              onChanged: (on) => setState(() => _debtChoice = on),
            ),
            fieldGap,
          ],
          FilledButton(
            onPressed: busy || !online ? null : () => _link(offer),
            child: Text(busy ? l.common_saving : l.bills_markPaid),
          ),
        ] else if (card != null) ...[
          // The server records no payment from an account for this bill (pay-the-card): say why.
          Sentence(l.bills_markPaid_paysCard(card.name)),
          fieldGap,
          FilledButton(
            style: button,
            onPressed: busy || !online ? null : () => _payCard(card.id),
            child: Text(l.cardPay_action),
          ),
        ] else if (payable.isEmpty) ...[
          Sentence(l.bills_addAccountToRecord),
          fieldGap,
          FilledButton(
            style: button,
            onPressed: busy ? null : _addAccount,
            child: Text(l.accounts_add),
          ),
        ] else ...[
          AccountChoiceField(
            label: l.bills_paidFrom,
            hint: l.bills_paidFromHint,
            accounts: payable,
            value: _paidFromNow(payable),
            allowNone: false,
            validator: (value) => value == null || value.isEmpty ? l.validation_required : null,
            onChanged: (chosen) => setState(() => _paidFrom = chosen),
          ),
          if (widget.bill.paidFromAccountArchived && widget.bill.paidFromAccountName != null) ...[
            CardNote(l.bills_paidFromArchivedAsk(widget.bill.paidFromAccountName!)),
          ],
          fieldGap,
          RecordDebtTile(
            bill: widget.bill,
            ticked: _recordDebt,
            enabled: !busy && _paidFromNow(payable).isNotEmpty,
            logged: widget.bill.existingPayment,
            onChanged: (on) => setState(() => _debtChoice = on),
          ),
          if (RecordDebtTile.offeredFor(widget.bill)) fieldGap,
          BankRowPicker(rows: _bank, enabled: !busy),
          FilledButton(
            onPressed: busy || !online || _bank.looking || _lookingUp ? null : _record,
            child: Text(busy ? l.common_saving : l.bills_recordIt),
          ),
        ],
        if (pickerOffered) ...[
          fieldGap,
          OutlinedButton(
            style: button,
            onPressed: busy || !online ? null : _useTransaction,
            child: Text(l.bills_useTransaction),
          ),
        ],
        const OfflineNote(),
      ],
    );
  }
}
