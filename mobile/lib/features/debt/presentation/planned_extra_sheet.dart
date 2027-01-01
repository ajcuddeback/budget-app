import 'dart:async';

import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart' show currentPeriod;
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/plan_view.dart' show Formats;
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/features/debt/domain/planned_extra_view.dart' show poolSaid;
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/said.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/year_month.dart';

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

  /// What each target can take in [_month] (#128), or null while unknown: a server a release
  /// behind, a read that failed, or one not answered yet. Then the sheet behaves as it did.
  List<PlannedExtraLimit>? _limits;

  /// The month [_limits] were read for: another month's are never shown.
  String? _limitsMonth;
  int _limitsRead = 0;

  /// The server refused the amount as over what is owed: its own maximum, kept until the household
  /// changes the amount, month or debt.
  String? _refusedMaximum;

  @override
  void initState() {
    super.initState();
    _amount.addListener(_amountChanged);
    WidgetsBinding.instance.addPostFrameCallback((_) => _readLimits());
  }

  void _amountChanged() {
    if (mounted) setState(() => _refusedMaximum = null);
  }

  /// Reads the limits for [_month], leaving out the row being edited (its own amount is not yet
  /// spent). A later read wins over an earlier one still on its way.
  Future<void> _readLimits() async {
    final read = ++_limitsRead;
    final asked = _month;
    final limits = await ref.read(plannedExtraLimitsReaderProvider)(
      _month,
      excludeId: widget.row?.id,
    );
    if (!mounted || read != _limitsRead) return;
    setState(() {
      _limits = limits;
      _limitsMonth = asked;
      // A debt that is cleared by the new month is no longer a choice — unless it is the row's own.
      if (_debtId.isNotEmpty && _debtId != (widget.row?.debtId ?? '') && widget.pickDebt) {
        final own = _limitFor(_debtId);
        if (own != null && own.cleared) _debtId = '';
      }
    });
  }

  /// What *Let the plan decide* reads in the picker (#134): where the money goes in [_month], from
  /// the limits' pool entry. This month says *(X now)*, a later one *(X in June 2027)*, and no rung
  /// owing says nothing. Without limits for that month (a server a release behind, or not answered
  /// yet) the name the page already had stands, as it did.
  Said _poolSaid(String? planTarget, Formats f) {
    final thisMonth = currentPeriod(ref.read(clockProvider)()).wire;
    final pool = _limitsMonth == _month ? _limitFor('') : null;
    if (pool == null) return poolSaid(planTarget, _month, thisMonth, f);
    final named = poolSaid(pool.targetName, _month, thisMonth, f);
    return named.key == 'plannedExtra.letThePlanDecide' && _month.compareTo(thisMonth) <= 0
        ? poolSaid(planTarget, _month, thisMonth, f)
        : named;
  }

  PlannedExtraLimit? _limitFor(String debtId) {
    for (final limit in _limits ?? const <PlannedExtraLimit>[]) {
      if ((limit.debtId ?? '') == debtId) return limit;
    }
    return null;
  }

  /// The wire maximum for what is chosen now, or null when unknown.
  String? get _maximum => _refusedMaximum ?? _limitFor(_debtId)?.maximum;

  /// Whether the typed amount is above [_maximum]. Decimal comparison, never a `double`.
  bool get _over {
    final maximum = _maximum;
    final typed = parseAmountInput(_amount.text);
    if (maximum == null || typed is! ValidAmount) return false;
    final max = Decimal.tryParse(maximum);
    final value = Decimal.tryParse(typed.text);
    return max != null && value != null && value > max;
  }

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
      final maximum = error.params['maximum'];
      if (error.status == 422 && error.code == 'planned-extra-over-balance' && maximum is String) {
        // Said at the amount, in the same words as the sheet's own check.
        if (mounted) setState(() => _refusedMaximum = maximum);
        return;
      }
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

  /// *At most {amount}* for what is chosen, or null when the limit is not known.
  String? _maximumHint(BuildContext context) {
    final limit = _limitFor(_debtId);
    if (limit == null) return null;
    final amount = context.money(Money.fromWire(limit.maximum, limit.currency));
    if (_debtId.isEmpty) {
      // Let the plan decide is capped at what the debt it pays that month owes, so it names that
      // debt. No name means an older server, whose ceiling is the whole plan's.
      final target = limit.targetName;
      return target == null
          ? context.l10n.plannedExtra_dialog_atMostPlan(amount)
          : context.l10n.plannedExtra_dialog_atMost(amount, target);
    }
    final name = _debtName();
    return name == null ? null : context.l10n.plannedExtra_dialog_atMost(amount, name);
  }

  /// The balance the extra would pay down, for what is chosen in [_month], or null when the server
  /// did not say: an older one, or a month the plan has no row for.
  Widget? _breakdown(BuildContext context) {
    final limit = _limitsMonth == _month ? _limitFor(_debtId) : null;
    final figures = limit?.figures;
    if (limit == null || figures == null) return null;
    final name = _debtId.isEmpty ? limit.targetName : _debtName();
    if (name == null) return null;
    final l = context.l10n;
    String money(String amount) => context.money(Money.fromWire(amount, limit.currency));
    return _Figures(
      title: l.plannedExtra_dialog_figures(name, monthText(_month, context.localeName)),
      rows: [
        (l.plannedExtra_dialog_figuresOpening, money(figures.opening)),
        (l.plannedExtra_dialog_figuresInterest, '+ ${money(figures.interest)}'),
        (l.plannedExtra_dialog_figuresPlan, '− ${money(figures.planPayment)}'),
        if (!sameAmount(figures.otherExtras, '0'))
          (l.plannedExtra_dialog_figuresOtherExtras, '− ${money(figures.otherExtras)}'),
      ],
      left: (l.plannedExtra_dialog_figuresLeft, money(limit.maximum)),
    );
  }

  String? _debtName() {
    for (final debt in ref.read(debtsProvider).data?.debts ?? const <Debt>[]) {
      if (debt.id == _debtId) return debt.name;
    }
    if (_debtId == (widget.row?.debtId ?? widget.debtId)) {
      return widget.row?.debtName ?? widget.debtName;
    }
    return widget.debtName;
  }

  String? _overBalanceText(BuildContext context) {
    final maximum = _maximum;
    if (maximum == null) return null;
    final currency = _limitFor(_debtId)?.currency ?? widget.currency;
    return context.l10n.plannedExtra_dialog_overBalance(
      monthText(_month, context.localeName),
      context.money(Money.fromWire(maximum, currency)),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final locale = context.localeName;
    final editing = widget.row != null;
    final debts = widget.pickDebt ? ref.watch(debtsProvider).data?.debts : null;
    final planTarget = widget.pickDebt ? planTopRungName(ref.watch(debtPlanProvider).data) : null;
    final breakdown = _breakdown(context);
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
                child: Text(context.said(_poolSaid(planTarget, formatsOf(context)))),
              ),
              for (final debt in debts ?? const <Debt>[])
                // A debt the plan clears before this month takes nothing more (#128), except the
                // row's own, which must stay choosable (#124).
                if (!(_limitFor(debt.id)?.cleared ?? false) || debt.id == widget.row?.debtId)
                  DropdownMenuItem<String>(value: debt.id, child: Text(debt.name)),
              // The row's own debt, when the list has not arrived (or no longer holds it, an
              // archived one): the menu must always carry the value it shows.
              if (_debtId.isNotEmpty && !(debts ?? const <Debt>[]).any((d) => d.id == _debtId))
                DropdownMenuItem<String>(
                  value: _debtId,
                  child: Text(widget.row?.debtName ?? widget.debtName ?? ''),
                ),
            ],
            onChanged: _busy || _pinned
                ? null
                : (id) => setState(() {
                    _debtId = id ?? '';
                    _refusedMaximum = null;
                  }),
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
                : (month) {
                    setState(() {
                      _month = month ?? _month;
                      _refusedMaximum = null;
                    });
                    unawaited(_readLimits());
                  },
          ),
        fieldGap,
        TextFormField(
          key: const ValueKey('planned-extra-amount'),
          controller: _amount,
          // Room under the caret for the line that says why Save is off, above the keyboard.
          scrollPadding: const EdgeInsets.all(20).copyWith(bottom: 120),
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.plannedExtra_dialog_amount,
            helperText: _pinned
                ? l.plannedExtra_dialog_amountHintPaid(
                    context.money(Money.fromWire(widget.row!.paid, widget.currency)),
                  )
                : (_maximumHint(context) ?? l.plannedExtra_dialog_amountHint),
            helperMaxLines: 3,
            errorMaxLines: 3,
          ),
          autovalidateMode: AutovalidateMode.onUserInteraction,
          forceErrorText: _refusedMaximum == null ? null : _overBalanceText(context),
          validator: (value) =>
              aboveZeroProblem(context, value) ?? (_over ? _overBalanceText(context) : null),
        ),
        if (breakdown != null) ...[fieldGap, breakdown],
        fieldGap,
        TextFormField(
          key: const ValueKey('planned-extra-note'),
          controller: _note,
          maxLength: 500,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.plannedExtra_dialog_note),
        ),
        const SizedBox(height: SpaceTokens.s2),
        FilledButton(
          onPressed: _busy || !online || _over ? null : _save,
          child: Text(_busy ? l.common_saving : l.plannedExtra_dialog_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// The server's figures as a short list, ending in what is still owed.
class _Figures extends StatelessWidget {
  const _Figures({required this.title, required this.rows, required this.left});

  final String title;
  final List<(String, String)> rows;
  final (String, String) left;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme.bodySmall;
    Widget row((String, String) pair, TextStyle? label, TextStyle? value) => MergeSemantics(
      child: Padding(
        padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(child: Text(pair.$1, style: label)),
            const SizedBox(width: SpaceTokens.s3),
            Text(pair.$2, style: value, textDirection: context.amountDirection),
          ],
        ),
      ),
    );
    final bold = text?.copyWith(fontWeight: FontWeight.w700);
    return Container(
      key: const ValueKey('planned-extra-figures'),
      padding: const EdgeInsets.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        border: Border.all(color: c.line),
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Sentence(title, style: bold),
          for (final pair in rows) row(pair, text?.copyWith(color: c.ink2), text),
          Divider(color: c.line, height: SpaceTokens.s3),
          row(left, bold, bold),
        ],
      ),
    );
  }
}
