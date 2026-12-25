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

/// A payment recorded from this row, and the planned extra it may count toward.
final class _Linked {
  const _Linked(this.debtId, this.paymentId, this.version, this.extra, {this.counted = false});

  final String debtId;
  final String paymentId;
  final int version;
  final PlannedExtra? extra;
  final bool counted;
}

/// "Match to a bill or debt" on a money-out row (#163, #170). One button; it opens the month's
/// active bills and the household's open debts, and **a tap on one applies it**: the sheet keeps
/// its one Save.
///
/// - A **bill**: *Always match "TECO PEOPLES" to TECO*. Saving adds that payee, exactly, to the
///   bill's statement names and decides this row at once (#163).
/// - A **debt**: records the debt's payment, linked to this row, at the row's amount and date. No
///   second row is written: the money already moved (ADR-0045). With a planned extra left that
///   month, *Counts toward {Month}'s planned extra* is shown under the result; ticking it corrects
///   the payment at once, its part what is left, capped at the row. A card the plan reads from its
///   account is paid with *Pay a card*; one line says so.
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
  String? _error;
  String? _said;
  _Linked? _linked;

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

  Future<void> _matchBill(Bill bill) {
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

  Future<void> _matchDebt(Debt debt, PlannedExtra? extra) {
    final l = context.l10n;
    return _run(() async {
      final paid = await ref
          .read(debtWriterProvider)
          .logFromRow(
            debt,
            PaymentForm(paidDate: widget.date, amount: _size, transactionId: widget.transactionId),
          );
      _linked = _Linked(debt.id, paid.id, paid.version, extra);
      return l.billMatch_row_paidDebt(debt.name);
    });
  }

  /// Counts the payment toward the planned extra, or stops counting it: a correction, at once.
  Future<void> _countToward(bool on) async {
    final paid = _linked;
    final extra = paid?.extra;
    if (paid == null || extra == null) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final version = await ref
          .read(debtWriterProvider)
          .countTowardPlannedExtra(
            paid.debtId,
            paid.paymentId,
            paid.version,
            plannedExtraId: on ? extra.id : null,
            part: on ? defaultExtraPart(extra.remaining, _size) : null,
          );
      if (mounted) {
        setState(() => _linked = _Linked(paid.debtId, paid.paymentId, version, extra, counted: on));
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _remove(DebtChip paid) {
    final l = context.l10n;
    return _run(() async {
      await ref.read(debtWriterProvider).removePayment(paid.debtId, paid.paymentId);
      return l.billMatch_row_removed;
    });
  }

  /// One group of choices: its name, then a chip per choice. A tap applies it.
  Widget _choices(String label, List<(String, VoidCallback)> choices, {required bool enabled}) =>
      Semantics(
        container: true,
        label: label,
        child: Wrap(
          spacing: SpaceTokens.s2,
          runSpacing: SpaceTokens.s2,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(label, style: Theme.of(context).textTheme.bodySmall),
            for (final (name, onTap) in choices)
              OutlinedButton(onPressed: enabled ? onTap : null, child: Text(name)),
          ],
        ),
      );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    if (_said case final said?) {
      final paid = _linked;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s2,
        children: [
          NoticeBanner(text: said, success: true),
          // The one follow-up a debt can need, under what was chosen, applied on tap.
          if (paid?.extra case final extra?)
            CheckboxListTile(
              contentPadding: EdgeInsetsDirectional.zero,
              controlAffinity: ListTileControlAffinity.leading,
              value: paid!.counted,
              onChanged: _busy || !online ? null : (on) => _countToward(on ?? false),
              title: Text(l.debt_payment_countsToward(formatsOf(context).month(extra.month))),
            ),
          if (_error != null) NoticeBanner(text: _error!, icon: Icons.error_outline),
        ],
      );
    }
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
    final enabled = online && !_busy && widget.enabled;
    // Each choice applies on tap: the sheet keeps its one Save.
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        Text(l.billMatch_row_pick, style: Theme.of(context).textTheme.titleSmall),
        if (bills.isNotEmpty) ...[
          _choices(l.billMatch_row_bills, [
            for (final bill in bills) (bill.name, () => _matchBill(bill)),
          ], enabled: enabled),
          Text(l.billMatch_row_billHint(widget.payee!)),
        ],
        if (debts.isNotEmpty)
          _choices(l.billMatch_row_debts, [
            for (final debt in debts)
              (
                debt.name,
                () => _matchDebt(debt, openExtrasFor(extras, debt.id, _month).firstOrNull),
              ),
          ], enabled: enabled),
        if (hasCards) Text(l.billMatch_row_cards),
        if (loaded && bills.isEmpty && debts.isEmpty) Text(l.billMatch_row_nothing),
        if (_error != null) NoticeBanner(text: _error!, icon: Icons.error_outline),
      ],
    );
  }
}
