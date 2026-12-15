import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart' show currentPeriod;
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// How many months ahead the picker offers: a planned extra is money known in advance, and five
/// years is further than anybody knows it.
const int plannedExtraMonthsAhead = 60;

/// Add or change a planned extra: an amount for one month, for one debt or for *Let the plan
/// decide* (#68, ADR-0057).
///
/// Two places open it. On a debt's page the debt is fixed ([debtName]) and the month is chosen; on
/// the Budget page the month is the one on screen ([monthLocked]) and the debt is chosen
/// ([pickDebt]), with *Let the plan decide (Visa now)* first. A row with payments counted toward it
/// cannot move or change debt and cannot drop below what is paid: the sheet says so and the server
/// enforces it (`planned-extra-has-payments`). The amount is the text typed, a string from the
/// keystroke to the server (ADR-0006). A refusal is said in the server's own reasons.
class PlannedExtraSheet extends ConsumerStatefulWidget {
  const PlannedExtraSheet({
    required this.month,
    required this.currency,
    this.row,
    this.debtId = '',
    this.debtName,
    this.pickDebt = false,
    this.monthLocked = false,
    super.key,
  });

  /// The row being changed, or null when adding.
  final PlannedExtra? row;

  /// The debt a new row starts on; `''` is *Let the plan decide*.
  final String debtId;

  /// The debt's name when it is fixed, for the lede.
  final String? debtName;

  /// Offer the household's debts, read now, with *Let the plan decide* first.
  final bool pickDebt;

  /// The month a new row starts on, `YYYY-MM`.
  final String month;

  /// The month is stated and not chosen: the Budget page names it.
  final bool monthLocked;
  final String currency;

  @override
  ConsumerState<PlannedExtraSheet> createState() => _PlannedExtraSheetState();
}

class _PlannedExtraSheetState extends ConsumerState<PlannedExtraSheet> {
  final _form = GlobalKey<FormState>();
  late final _amount = TextEditingController(
    text: widget.row == null ? '' : trimAmount(widget.row!.amount),
  );
  late final _note = TextEditingController(text: widget.row?.note ?? '');
  late String _debtId = widget.row == null ? widget.debtId : (widget.row!.debtId ?? '');
  late String _month = widget.row?.month ?? widget.month;
  AppError? _error;
  bool _busy = false;

  /// Payments count toward this row: it stays where it is, and cannot go below what they are.
  bool get _pinned => widget.row != null && hasPaymentsLinked(widget.row!);

  @override
  void dispose() {
    _amount.dispose();
    _note.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (_busy || !(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final form = PlannedExtraForm(
      debtId: _debtId,
      month: _month,
      amount: _amount.text,
      note: _note.text,
    );
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final writer = ref.read(debtWriterProvider);
      final row = widget.row;
      if (row == null) {
        await writer.createPlannedExtra(form);
        if (mounted) Navigator.of(context).pop(l.plannedExtra_added);
      } else if (await writer.updatePlannedExtra(row, form)) {
        if (mounted) Navigator.of(context).pop(l.plannedExtra_saved);
      } else if (mounted) {
        // Nothing changed: nothing was sent.
        Navigator.of(context).pop();
      }
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The months on offer: this one and the next sixty, and the row's own when it lies outside them.
  List<String> _months() {
    final first = YearMonth.tryParse(widget.month) ?? currentPeriod(ref.read(clockProvider)());
    final months = [for (var i = 0; i <= plannedExtraMonthsAhead; i++) first.shift(i).wire];
    if (!months.contains(_month)) months.insert(0, _month);
    return months;
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final locale = context.localeName;
    final editing = widget.row != null;
    final debts = widget.pickDebt ? ref.watch(debtsProvider).data?.debts : null;
    final planTarget = widget.pickDebt ? planTopRungName(ref.watch(debtPlanProvider).data) : null;
    return SheetFrame(
      title: editing ? l.plannedExtra_dialog_editTitle : l.plannedExtra_dialog_addTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(
          widget.debtName == null
              ? l.plannedExtra_dialog_lede
              : l.plannedExtra_dialog_ledeDebt(widget.debtName!),
        ),
        if (_pinned) CardNote(l.plannedExtra_dialog_pinned),
        if (widget.pickDebt) ...[
          fieldGap,
          DropdownButtonFormField<String>(
            key: const ValueKey('planned-extra-debt'),
            initialValue: _debtId,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.plannedExtra_dialog_debt),
            items: [
              DropdownMenuItem<String>(
                value: '',
                child: Text(
                  planTarget == null
                      ? l.plannedExtra_letThePlanDecide
                      : l.plannedExtra_letThePlanDecideNow(planTarget),
                ),
              ),
              for (final debt in debts ?? const <Debt>[])
                DropdownMenuItem<String>(value: debt.id, child: Text(debt.name)),
              // The row's own debt, when the list has not arrived (or no longer holds it, an
              // archived one): the menu must always carry the value it shows.
              if (_debtId.isNotEmpty && !(debts ?? const <Debt>[]).any((d) => d.id == _debtId))
                DropdownMenuItem<String>(
                  value: _debtId,
                  child: Text(widget.row?.debtName ?? widget.debtName ?? ''),
                ),
            ],
            onChanged: _busy || _pinned ? null : (id) => setState(() => _debtId = id ?? ''),
          ),
        ],
        fieldGap,
        if (widget.monthLocked)
          Sentence(l.plannedExtra_dialog_forMonth(monthText(_month, locale)))
        else
          DropdownButtonFormField<String>(
            key: const ValueKey('planned-extra-month'),
            initialValue: _month,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.plannedExtra_dialog_month),
            items: [
              for (final month in _months())
                DropdownMenuItem<String>(value: month, child: Text(monthText(month, locale))),
            ],
            onChanged: _busy || _pinned
                ? null
                : (month) => setState(() => _month = month ?? _month),
          ),
        fieldGap,
        TextFormField(
          key: const ValueKey('planned-extra-amount'),
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.plannedExtra_dialog_amount,
            helperText: _pinned
                ? l.plannedExtra_dialog_amountHintPaid(
                    context.money(Money.fromWire(widget.row!.paid, widget.currency)),
                  )
                : l.plannedExtra_dialog_amountHint,
            helperMaxLines: 3,
          ),
          validator: (value) => aboveZeroProblem(context, value),
        ),
        fieldGap,
        TextFormField(
          key: const ValueKey('planned-extra-note'),
          controller: _note,
          maxLength: 500,
          decoration: InputDecoration(labelText: l.plannedExtra_dialog_note),
        ),
        const SizedBox(height: SpaceTokens.s2),
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.plannedExtra_dialog_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
