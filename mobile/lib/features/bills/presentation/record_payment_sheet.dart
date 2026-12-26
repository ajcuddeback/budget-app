import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/presentation/record_debt_tile.dart';
import 'package:budget_owl/features/bills/presentation/use_transaction_sheet.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart'
    show planLinkSupportProvider;
import 'package:budget_owl/shared/debt_box.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Record a payment that was not simply "what was budgeted, today" (bills-and-income.md, UI).
///
/// **Planned and actual are both kept**: this asks for the real figure and the date it went.
/// **The due date is a field only for an `IRREGULAR` bill**, whose occurrence this record brings
/// into being (ADR-0032); for every other bill it is the row that was tapped, because a date the
/// schedule does not imply is a `404`.
///
/// **"Paid from" records the payment in an account** (#115: marking paid always records or links),
/// opening on the one this payment already used, or else the one this person used last. A payment
/// linked to a charge some other way (a check-in) keeps that charge, and says so rather than
/// offering a choice the server would refuse. With no spending account to record in, the sheet
/// says so and links to adding one instead of ticking the bill with nothing behind it.
class RecordPaymentSheet extends ConsumerStatefulWidget {
  const RecordPaymentSheet({required this.bill, this.occurrence, super.key});

  final Bill bill;

  /// The occurrence being recorded against, or null for an irregular bill's new one.
  final BillOccurrence? occurrence;

  @override
  ConsumerState<RecordPaymentSheet> createState() => _RecordPaymentSheetState();
}

class _RecordPaymentSheetState extends ConsumerState<RecordPaymentSheet> {
  final _form = GlobalKey<FormState>();
  late final CalendarDate _today = CalendarDate.of(ref.read(clockProvider)());
  late CalendarDate _dueDate = widget.occurrence?.dueDate ?? _today;
  late CalendarDate _paidDate = widget.occurrence?.paidDate ?? _today;

  /// Defaulted to what was budgeted — the figure most people are confirming — written the way
  /// somebody about to edit it would write it.
  late final TextEditingController _amount = TextEditingController(
    text: switch (widget.occurrence) {
      final BillOccurrence o => trimAmount(o.actualAmount ?? o.expectedAmount),
      null => '',
    },
  );
  AppError? _error;
  bool _busy = false;

  /// The person's own choice; until then a payment already logged leaves the box unticked.
  bool? _debtChoice;
  bool get _recordDebt =>
      _debtChoice ?? debtBoxTicked(offered: true, loggedThisMonth: widget.bill.existingPayment);

  /// "Paid from", once the person has chosen; until then [_paidFromNow] decides.
  String? _paidFrom;

  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  bool get _choosesDate => widget.occurrence == null;

  /// The bill pays a debt, and this payment is one the box applies to (not one linked some other
  /// way, which the server would refuse a debt payment for).
  bool get _debtOffered => RecordDebtTile.offeredFor(widget.bill) && !_linkedElsewhere;

  /// A debt payment needs a transaction behind it: an account to record from, or one this payment
  /// already recorded.
  bool _debtEnabled(String paidFrom) =>
      paidFrom.isNotEmpty || (widget.occurrence?.recordedTransaction ?? false);

  bool get _linkedElsewhere => widget.occurrence?.linkedElsewhere ?? false;

  /// Whether this payment still has to name an account: nothing records it yet. One that already
  /// has its transaction keeps it, and re-stating it needs no account.
  bool get _needsAccount => widget.occurrence?.transactionId == null;

  List<Account> get _payable =>
      payableAccounts(ref.read(accountsProvider).data ?? const <Account>[], widget.bill.currency);

  /// The account this payment already recorded in; none for one linked some other way; else the
  /// one last used, while it is still offered.
  String _paidFromNow(List<Account> payable) {
    final chosen = _paidFrom;
    if (chosen != null) return chosen;
    final occurrence = widget.occurrence;
    if (occurrence != null && occurrence.recordedTransaction) {
      // An account archived since is not offered; sending none keeps the payment where it is.
      final current = occurrence.paidFromAccountId;
      return payable.any((account) => account.id == current) ? current! : '';
    }
    if (_linkedElsewhere) return '';
    final lastUsed = ref.read(lastAccountProvider.notifier).pick(AccountAction.billPayment, [
      for (final account in payable) account.id,
    ]);
    // The bill's own account first; none while it is archived, so the person picks another.
    final own = widget.bill.markPaidAccount(lastUsed) ?? '';
    return payable.any((account) => account.id == own) ? own : '';
  }

  @override
  void dispose() {
    _amount.dispose();
    _bank.dispose();
    super.dispose();
  }

  Future<CalendarDate?> _pick(CalendarDate current) async {
    final picked = await showDatePicker(
      context: context,
      initialDate: current.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    return picked == null ? null : CalendarDate.of(picked);
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final payable = _payable;
    final offered = !_linkedElsewhere && payable.isNotEmpty;
    final paidFrom = offered ? _paidFromNow(payable) : '';
    if (_needsAccount && paidFrom.isEmpty) return;
    if (_bank.looking) return;
    final token = _bank.tokens.firstOrNull;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(billsWriterProvider)
          .record(
            widget.bill.id,
            widget.occurrence?.dueDate ?? _dueDate,
            paidBody(
              actualAmount: _amount.text,
              paidDate: _paidDate,
              paidFromAccountId: paidFrom,
              recordDebtPayment: _debtOffered && _debtEnabled(paidFrom) && _recordDebt,
              bankMatchToken: token,
              bankRowsDeclined: _bank.declined,
            ),
          );
      if (offered) {
        unawaited(
          ref.read(lastAccountProvider.notifier).remember(AccountAction.billPayment, paidFrom),
        );
      }
      if (mounted) Navigator.of(context).pop(l.bills_markedPaid);
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _addAccount() {
    final router = GoRouter.of(context);
    Navigator.of(context).pop();
    router.go('/accounts');
  }

  /// Swaps this form for the picker on the same occurrence; a link made there closes both.
  Future<void> _useTransaction(BillOccurrence occurrence) async {
    final notice = await openSheet(
      context,
      UseTransactionSheet(bill: widget.bill, occurrence: occurrence),
    );
    if (notice != null && mounted) Navigator.of(context).pop(notice);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final occurrence = widget.occurrence;
    final prefill = occurrence?.actualAmount ?? occurrence?.expectedAmount;
    // Whether there is a budgeted figure filled in: the hint must not promise one it has not got.
    final hint = prefill != null && (signOf(prefill) ?? 0) != 0
        ? l.bills_actualAmountHint
        : l.bills_actualAmountHintBlank;
    ref.watch(lastAccountProvider);
    final payable = payableAccounts(
      ref.watch(accountsProvider).data ?? const <Account>[],
      widget.bill.currency,
    );
    final linkedAccount = occurrence?.paidFromAccountName;
    // A payment about to be recorded from an account; never one that already has its row.
    final from = payable.where((a) => a.id == _paidFromNow(payable)).firstOrNull;
    _bank.ask(
      _linkedElsewhere || !_needsAccount
          ? const []
          : bankLegs([bankLeg(from, out: true, amount: _amount.text, date: _paidDate)]),
      online: online,
    );
    return SheetFrame(
      title: _choosesDate
          ? l.bills_recordTitle(widget.bill.name)
          : l.bills_paidTitle(widget.bill.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        if (_choosesDate) ...[
          InkWell(
            onTap: () async {
              final picked = await _pick(_dueDate);
              if (picked != null) setState(() => _dueDate = picked);
            },
            child: InputDecorator(
              decoration: InputDecoration(
                labelText: l.bills_dueDate,
                helperText: l.bills_dueDateHint,
                helperMaxLines: 3,
                suffixIcon: const Icon(Icons.calendar_today_outlined),
              ),
              child: Text(context.date(_dueDate)),
            ),
          ),
          fieldGap,
        ],
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.bills_actualAmount,
            helperText: hint,
            helperMaxLines: 3,
          ),
          validator: (value) => amountProblem(context, value),
          // The bank is asked about the figure as typed.
          onChanged: (_) => setState(() {}),
        ),
        fieldGap,
        InkWell(
          onTap: () async {
            final picked = await _pick(_paidDate);
            if (picked != null) setState(() => _paidDate = picked);
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.bills_paidDate,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_paidDate)),
          ),
        ),
        fieldGap,
        if (_linkedElsewhere) ...[
          if (linkedAccount != null) ...[
            Text(
              l.bills_paidFromFixed(linkedAccount),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
            ),
            fieldGap,
          ],
        ] else if (payable.isEmpty && _needsAccount) ...[
          Sentence(l.bills_addAccountToRecord),
          fieldGap,
          OutlinedButton(
            style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
            onPressed: _busy ? null : _addAccount,
            child: Text(l.accounts_add),
          ),
          fieldGap,
        ] else if (payable.isNotEmpty) ...[
          AccountChoiceField(
            label: l.bills_paidFrom,
            hint: _needsAccount ? l.bills_paidFromHint : l.bills_paidFromHint,
            accounts: payable,
            value: _paidFromNow(payable),
            allowNone: !_needsAccount,
            validator: _needsAccount
                ? (value) => value == null || value.isEmpty ? l.validation_required : null
                : null,
            onChanged: (chosen) => setState(() => _paidFrom = chosen),
          ),
          if (widget.bill.paidFromAccountArchived && widget.bill.paidFromAccountName != null) ...[
            const SizedBox(height: SpaceTokens.s2),
            Text(
              l.bills_paidFromArchivedAsk(widget.bill.paidFromAccountName!),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
            ),
          ],
          fieldGap,
        ],
        // Money already in the ledger can be linked instead of recording a second payment. Only for
        // an occurrence that is unpaid; not on a server without the picker.
        if (occurrence != null &&
            occurrence.status == OccurrenceStatus.due &&
            ref.watch(planLinkSupportProvider).billPicker) ...[
          OutlinedButton(
            style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
            onPressed: _busy || !online ? null : () => _useTransaction(occurrence),
            child: Text(l.bills_useTransaction),
          ),
          fieldGap,
        ],
        if (_debtOffered) ...[
          RecordDebtTile(
            bill: widget.bill,
            ticked: _recordDebt,
            enabled: !_busy && _debtEnabled(_paidFromNow(payable)),
            logged: widget.bill.existingPayment,
            onChanged: (on) => setState(() => _debtChoice = on),
          ),
          fieldGap,
        ],
        BankRowPicker(rows: _bank, enabled: !_busy),
        FilledButton(
          // Nothing to record it in, and nothing recording it yet: not a bare tick.
          onPressed:
              _busy ||
                  !online ||
                  _bank.looking ||
                  (payable.isEmpty && _needsAccount && !_linkedElsewhere)
              ? null
              : _save,
          child: Text(_busy ? l.common_saving : l.bills_recordIt),
        ),
        const OfflineNote(),
      ],
    );
  }
}
