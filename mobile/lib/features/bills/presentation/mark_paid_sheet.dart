import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/record_debt_tile.dart';
import 'package:budget_owl/features/bills/presentation/use_transaction_sheet.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart'
    show planLinkSupportProvider;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// *Mark paid* on Budget, when one tap cannot say how (#115).
///
/// Marking a bill paid means money moved, so it either **records the payment** from an account
/// ("Paid from") or **uses a transaction already recorded**; there is no bare tick. This opens when
/// the bill names no account of its own to record from (the account last used is pre-selected, never
/// recorded into silently), when its own was archived, or when the person asks to pay from another.
///
/// With no spending account at all (cash only) it says so and links to adding one; linking a
/// transaction already recorded still works without one. Pops with the notice to show.
class MarkPaidSheet extends ConsumerStatefulWidget {
  const MarkPaidSheet({required this.bill, required this.occurrence, super.key});

  final Bill bill;
  final BillOccurrence occurrence;

  @override
  ConsumerState<MarkPaidSheet> createState() => _MarkPaidSheetState();
}

class _MarkPaidSheetState extends ConsumerState<MarkPaidSheet> {
  final _form = GlobalKey<FormState>();
  String? _paidFrom;
  AppError? _error;
  bool _busy = false;

  /// The person's own choice; until then a payment already logged leaves the box unticked.
  bool? _debtChoice;
  bool get _recordDebt => _debtChoice ?? widget.bill.existingPayment == null;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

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
    if (paidFrom.isEmpty || _bank.looking) return;
    final token = _bank.tokens.firstOrNull;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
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
      if (mounted) Navigator.of(context).pop(l.bills_markedPaid);
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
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
    final from = payable.where((a) => a.id == _paidFromNow(payable)).firstOrNull;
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
    return SheetFrame(
      title: l.bills_phone_markPaidTitle(widget.bill.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        if (payable.isEmpty) ...[
          Sentence(l.bills_addAccountToRecord),
          fieldGap,
          FilledButton(
            style: button,
            onPressed: _busy ? null : _addAccount,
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
            enabled: !_busy && _paidFromNow(payable).isNotEmpty,
            logged: widget.bill.existingPayment,
            onChanged: (on) => setState(() => _debtChoice = on),
          ),
          if (RecordDebtTile.offeredFor(widget.bill)) fieldGap,
          BankRowPicker(rows: _bank, enabled: !_busy),
          FilledButton(
            onPressed: _busy || !online || _bank.looking ? null : _record,
            child: Text(_busy ? l.common_saving : l.bills_recordIt),
          ),
        ],
        if (pickerOffered) ...[
          fieldGap,
          OutlinedButton(
            style: button,
            onPressed: _busy || !online ? null : _useTransaction,
            child: Text(l.bills_useTransaction),
          ),
        ],
        const OfflineNote(),
      ],
    );
  }
}
