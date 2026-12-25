import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/features/debt/presentation/debt_formats.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// What a choice in the picker is: `bill:<id>` or `debt:<id>`.
const _bill = 'bill:';
const _debt = 'debt:';

/// "Match to a bill or debt" on a money-out row (#163, #170). One button; its picker lists the
/// month's active bills and the household's open debts.
///
/// - A **bill**: *Always match "TECO PEOPLES" to TECO*. Saving adds that payee, exactly, to the
///   bill's statement names and decides this row at once (#163).
/// - A **debt**: records the debt's payment, linked to this row, at the row's amount and date. No
///   second row is written: the money already moved (ADR-0045). With a planned extra left that
///   month, *Counts toward {Month}'s planned extra* is offered, its part what is left, capped at
///   the row. A card the plan reads from its account is paid with *Pay a card*; one line says so.
///
/// A row already a debt's payment shows *Paid toward {debt}* and *Remove* in the button's place:
/// removing the payment keeps the row. It says what happened in one line.
class MatchToBill extends ConsumerStatefulWidget {
  const MatchToBill({
    required this.transactionId,
    required this.date,
    required this.amount,
    this.payee,
    this.debtsAllowed = true,
    this.debtPayment,
    this.enabled = true,
    super.key,
  });

  final String transactionId;

  /// The row's payee, or null: a bill needs one (it saves the name), a debt does not.
  final String? payee;

  /// The row's: which month's bills and planned extras to list.
  final CalendarDate date;

  /// The row's own amount, signed, in its account's currency: only debts in it are listed.
  final Money amount;

  /// Whether the row is free to be a debt's payment ([Transaction.canBeDebtPayment]).
  final bool debtsAllowed;

  /// The debt payment this row already is, if any.
  final DebtChip? debtPayment;
  final bool enabled;

  @override
  ConsumerState<MatchToBill> createState() => _MatchToBillState();
}

class _MatchToBillState extends ConsumerState<MatchToBill> {
  bool _open = false;
  bool _busy = false;
  bool _countExtra = false;
  String? _chosen;
  String? _error;
  String? _said;

  String get _month => YearMonth.of(widget.date).wire;

  /// The size of the row: what a debt payment from it records.
  String get _size => widget.amount.amount.abs().toString();

  Future<void> _run(Future<String> Function() write) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final said = await write();
      if (mounted) setState(() => _said = said);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _saveBill(Bill bill) {
    final l = context.l10n;
    return _run(() async {
      final decided = await ref
          .read(statementNamesWriterProvider)
          .add(bill.id, widget.payee!, widget.transactionId);
      return switch (decided) {
        'MARKED' => l.billMatch_row_marked(bill.name),
        'ASKED' => l.billMatch_row_asked,
        _ => l.billMatch_row_saved,
      };
    });
  }

  Future<void> _saveDebt(Debt debt, PlannedExtra? extra) {
    final l = context.l10n;
    final counted = _countExtra ? extra : null;
    return _run(() async {
      await ref
          .read(debtWriterProvider)
          .logPayment(
            debt,
            PaymentForm(
              paidDate: widget.date,
              amount: _size,
              transactionId: widget.transactionId,
              plannedExtraId: counted?.id,
              plannedExtraPart: counted == null ? '' : defaultExtraPart(counted.remaining, _size),
            ),
          );
      return l.billMatch_row_paidDebt(debt.name);
    });
  }

  Future<void> _remove(DebtChip paid) {
    final l = context.l10n;
    return _run(() async {
      await ref.read(debtWriterProvider).removePayment(paid.debtId, paid.paymentId);
      return l.billMatch_row_removed;
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    if (_said case final said?) return NoticeBanner(text: said, success: true);
    final online = canWriteNow(ref);
    if (widget.debtPayment case final paid?) {
      if (paid.recordedTransaction) return const SizedBox.shrink();
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            children: [
              Text(l.billMatch_row_linkedDebt(paid.name)),
              TextButton(
                onPressed: widget.enabled && online && !_busy ? () => _remove(paid) : null,
                child: Text(l.billMatch_row_remove),
              ),
            ],
          ),
          if (_error != null) NoticeBanner(text: _error!, icon: Icons.error_outline),
        ],
      );
    }
    if (!_open) {
      return Align(
        alignment: AlignmentDirectional.centerStart,
        child: TextButton(
          onPressed: widget.enabled ? () => setState(() => _open = true) : null,
          child: Text(l.billMatch_row_action),
        ),
      );
    }
    final billSnapshot = widget.payee == null
        ? null
        : ref.watch(billsProvider(BillsQuery(YearMonth.of(widget.date), includeInactive: false)));
    final bills = [
      for (final bill in billSnapshot?.data?.content ?? const <Bill>[])
        if (bill.active) bill,
    ];
    final debtSnapshot = widget.debtsAllowed ? ref.watch(debtsProvider) : null;
    final open = [
      for (final debt in debtSnapshot?.data?.debts ?? const <Debt>[])
        if (!debt.archived && !debt.paidOff) debt,
    ];
    final hasCards = open.any((debt) => debt.balanceFromAccount);
    final debts = [
      for (final debt in open)
        if (!debt.balanceFromAccount && debt.currency == widget.amount.currency) debt,
    ];
    final extras = widget.debtsAllowed
        ? ref.watch(openPlannedExtrasProvider(_month)).data?.content ?? const <PlannedExtra>[]
        : const <PlannedExtra>[];
    final loaded =
        (billSnapshot == null || billSnapshot.data != null) &&
        (debtSnapshot == null || debtSnapshot.data != null);
    final chosen =
        _chosen ??
        (bills.isNotEmpty
            ? '$_bill${bills.first.id}'
            : debts.isNotEmpty
            ? '$_debt${debts.first.id}'
            : null);
    _chosen = chosen;
    final bill = chosen != null && chosen.startsWith(_bill)
        ? bills.where((one) => '$_bill${one.id}' == chosen).firstOrNull
        : null;
    final debt = chosen != null && chosen.startsWith(_debt)
        ? debts.where((one) => '$_debt${one.id}' == chosen).firstOrNull
        : null;
    final extra = debt == null ? null : openExtrasFor(extras, debt.id, _month).firstOrNull;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (loaded && bills.isEmpty && debts.isEmpty)
          Text(l.billMatch_row_nothing)
        else
          DropdownButtonFormField<String>(
            initialValue: chosen,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.billMatch_row_pick),
            items: [
              for (final one in bills)
                DropdownMenuItem(
                  value: '$_bill${one.id}',
                  child: Text(one.name, semanticsLabel: '${l.billMatch_row_bills}: ${one.name}'),
                ),
              for (final one in debts)
                DropdownMenuItem(
                  value: '$_debt${one.id}',
                  child: Text(
                    '${one.name} · ${l.billMatch_row_debts}',
                    semanticsLabel: '${l.billMatch_row_debts}: ${one.name}',
                  ),
                ),
            ],
            onChanged: _busy
                ? null
                : (id) => setState(() {
                    _chosen = id;
                    _countExtra = false;
                  }),
          ),
        if (bill != null) Text(l.billMatch_row_billHint(widget.payee!)),
        if (extra != null)
          CheckboxListTile(
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            value: _countExtra,
            onChanged: _busy ? null : (on) => setState(() => _countExtra = on ?? false),
            title: Text(l.debt_payment_countsToward(formatsOf(context).month(extra.month))),
          ),
        if (hasCards) Text(l.billMatch_row_cards),
        if (_error != null) NoticeBanner(text: _error!, icon: Icons.error_outline),
        Wrap(
          spacing: SpaceTokens.s2,
          children: [
            FilledButton(
              onPressed: _busy || !online || (bill == null && debt == null)
                  ? null
                  : () => bill != null ? _saveBill(bill) : _saveDebt(debt!, extra),
              child: Text(l.common_save),
            ),
            OutlinedButton(
              onPressed: _busy ? null : () => setState(() => _open = false),
              child: Text(l.common_cancel),
            ),
          ],
        ),
      ],
    );
  }
}
