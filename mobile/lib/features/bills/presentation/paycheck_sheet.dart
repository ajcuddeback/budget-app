import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/income_label.dart';
import 'package:budget_owl/features/bills/presentation/recorded_offer.dart';
import 'package:budget_owl/features/bills/presentation/use_deposit_sheet.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Mark a paycheck received with what really arrived (ADR-0044). The amount opens on the plan —
/// the number to confirm or correct — and what is entered replaces the plan for this paycheck.
///
/// **A deposit already recorded comes first** (#115): when the paycheck's deposit candidates mark
/// one `suggestedBy`, it is offered at the top, chosen, so one confirm links it rather than
/// recording a second; *Record a new one* is the form below. Until the candidates are in, nothing
/// records. A row the bank's offer already shows is left to that offer.
class ReceivePaycheckSheet extends ConsumerStatefulWidget {
  const ReceivePaycheckSheet({
    required this.name,
    required this.currency,
    required this.paycheck,
    this.accountName,
    this.accountId,
    super.key,
  });

  /// The income source's name and currency, for the title and the hint.
  final String name;
  final String currency;
  final Paycheck paycheck;

  /// The source's account, where the deposit would be recorded (#87); null when it has none or it
  /// could not be read, and then no choice is offered and `recordDeposit` is left out.
  final String? accountName;

  /// The source's account, for finding the bank's row (rule 30).
  final String? accountId;

  @override
  ConsumerState<ReceivePaycheckSheet> createState() => _ReceivePaycheckSheetState();
}

class _ReceivePaycheckSheetState extends ConsumerState<ReceivePaycheckSheet> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _amount = TextEditingController(
    text: trimAmount(widget.paycheck.receivedAmount ?? widget.paycheck.plannedAmount),
  );
  AppError? _error;
  bool _busy = false;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  RecordedCandidates? _found;
  late bool _lookingUp =
      !widget.paycheck.received &&
      !_alreadyHasDeposit &&
      ref.read(planLinkSupportProvider).depositPicker;

  /// Use the suggested deposit (the default while one is offered), or record a new one.
  bool _useRecorded = true;

  /// The suggested deposit, while it is offered: not while the bank's rows are still being asked
  /// for, nor when they offer the same one.
  TransactionCandidate? get _offer {
    final row = _found?.suggested;
    if (row == null || _bank.looking || RecordedOffer.shownByBank(_bank, row)) return null;
    return row;
  }

  @override
  void initState() {
    super.initState();
    if (_lookingUp) unawaited(_lookUp());
  }

  /// Any failure, or an older server, offers nothing: the sheet records as it always has.
  Future<void> _lookUp() async {
    try {
      final found = await ref
          .read(planLinkApiProvider)
          .depositCandidates(
            widget.paycheck.incomeSourceId,
            widget.paycheck.payDate,
            accountId: widget.accountId,
          );
      if (mounted) setState(() => _found = found);
    } on AppError {
      // Nothing to offer.
    } finally {
      if (mounted) setState(() => _lookingUp = false);
    }
  }

  /// Whether this receipt can **record the deposit** in the source's account: it has one, and the
  /// paycheck is not already linked to a deposit this sheet did not write (the server would refuse
  /// to move it). Marking received always records or links a deposit (#115), so with no account
  /// the only way is to use one already recorded.
  bool get _canRecord => widget.accountName != null && !widget.paycheck.linkedElsewhere;

  /// A paycheck already linked to a deposit keeps it: re-stating it needs nothing more.
  bool get _alreadyHasDeposit => widget.paycheck.linkedElsewhere;

  @override
  void dispose() {
    _amount.dispose();
    _bank.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false) || _bank.looking || _lookingUp) return;
    final l = context.l10n;
    final token = _bank.tokens.firstOrNull;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(billsWriterProvider)
          .receive(
            widget.paycheck.incomeSourceId,
            widget.paycheck.payDate,
            _amount.text,
            recordDeposit: _canRecord,
            bankMatchToken: token,
            bankRowsDeclined: _bank.declined,
          );
      if (mounted) Navigator.of(context).pop(l.bills_income_receivedDone);
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _link(TransactionCandidate row) async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(billsWriterProvider)
          .linkDeposit(widget.paycheck.incomeSourceId, widget.paycheck.payDate, row.id);
      if (mounted) Navigator.of(context).pop(l.bills_income_receivedDone);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Swaps this form for the picker; a deposit linked there closes both.
  Future<void> _useDeposit() async {
    final notice = await openSheet(
      context,
      UseDepositSheet(
        name: widget.name,
        currency: widget.currency,
        incomeSourceId: widget.paycheck.incomeSourceId,
        payDate: widget.paycheck.payDate,
        accountId: widget.accountId,
      ),
    );
    if (notice != null && mounted) Navigator.of(context).pop(notice);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final canRecord = _canRecord;
    final mayRecord = canRecord || _alreadyHasDeposit;
    final account = ref
        .watch(accountsProvider)
        .data
        ?.where((a) => a.id == widget.accountId)
        .firstOrNull;
    _bank.ask(
      !canRecord || widget.paycheck.received
          ? const []
          : bankLegs([
              bankLeg(account, out: false, amount: _amount.text, date: widget.paycheck.payDate),
            ]),
      online: online,
    );
    final offer = _offer;
    final linking = offer != null && _useRecorded;
    return SheetFrame(
      title: l.bills_income_receiveTitle(widget.name, context.date(widget.paycheck.payDate)),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        if (offer != null) ...[
          RecordedOffer(
            row: offer,
            incoming: true,
            useIt: _useRecorded,
            enabled: !_busy,
            onChanged: (useIt) => setState(() => _useRecorded = useIt),
          ),
          fieldGap,
        ],
        if (linking)
          FilledButton(
            onPressed: _busy || !online ? null : () => _link(offer),
            child: Text(_busy ? l.common_saving : l.bills_income_receive),
          )
        else if (mayRecord) ...[
          TextFormField(
            controller: _amount,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.bills_income_receivedAmount,
              helperText: l.bills_income_receivedAmountHint(widget.currency),
              helperMaxLines: 3,
            ),
            validator: (value) => amountProblem(context, value),
            onChanged: (_) => setState(() {}),
          ),
          if (canRecord) CardNote(l.bills_phone_depositGoesTo(widget.accountName!)),
          fieldGap,
          BankRowPicker(rows: _bank, enabled: !_busy),
          FilledButton(
            onPressed: _busy || !online || _bank.looking || _lookingUp ? null : _save,
            child: Text(_busy ? l.common_saving : l.bills_income_receive),
          ),
        ] else ...[
          // No account to put the deposit in: say so, keep the button but off, and offer the one
          // way left. The picker says what to do when no deposit is there either.
          Sentence(l.bills_phone_noDepositAccount),
          fieldGap,
          FilledButton(onPressed: null, child: Text(l.bills_income_receive)),
          fieldGap,
        ],
        if (!_alreadyHasDeposit) ...[
          if (mayRecord || linking) fieldGap,
          OutlinedButton(
            style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
            onPressed: _busy || !online ? null : _useDeposit,
            child: Text(l.bills_income_useDeposit),
          ),
        ],
        const OfflineNote(),
      ],
    );
  }
}

/// Retire a source, asking for the last day it counts (ADR-0044): paychecks on or before it keep
/// counting, so retiring a job in January leaves December as it was. The date opens on today.
class RetireIncomeSheet extends ConsumerStatefulWidget {
  const RetireIncomeSheet({required this.source, super.key});

  final IncomeSource source;

  @override
  ConsumerState<RetireIncomeSheet> createState() => _RetireIncomeSheetState();
}

class _RetireIncomeSheetState extends ConsumerState<RetireIncomeSheet> {
  final _form = GlobalKey<FormState>();
  late CalendarDate _endDate = CalendarDate.of(ref.read(clockProvider)());
  AppError? _error;
  bool _busy = false;

  Future<void> _save() async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(billsWriterProvider).retireIncome(widget.source, _endDate);
      if (mounted) Navigator.of(context).pop(l.bills_income_retired);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.bills_income_retireHeading(incomeLabel(context, widget.source)),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.bills_income_retireMessage),
        fieldGap,
        InkWell(
          onTap: () async {
            final picked = await showDatePicker(
              context: context,
              initialDate: _endDate.forPicker,
              firstDate: DateTime(1970),
              lastDate: DateTime(2100),
            );
            if (picked != null) setState(() => _endDate = CalendarDate.of(picked));
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.bills_income_endDate,
              helperText: l.bills_income_endDateHint,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_endDate)),
          ),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.bills_retire),
        ),
        const OfflineNote(),
      ],
    );
  }
}
