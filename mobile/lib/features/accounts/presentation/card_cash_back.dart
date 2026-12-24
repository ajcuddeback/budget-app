import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/data/cards.dart';
import 'package:budget_owl/features/accounts/data/cash_back.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// A card's **Cash back** section (#148, money-flow.md "Cash back"), as the web's: what it earned
/// this year and last, the reward rate and the estimate it gives (labelled as moving no money),
/// the recent cash back with Undo, and **Record cash back**. Every figure is the server's.
///
/// **If the section cannot be read, which is what a server a release behind answers, it is left
/// out and the page still loads.** A `VIEWER` sees the figures only; [onSaid] carries what a write
/// did to the page's notice line.
class CardCashBack extends ConsumerStatefulWidget {
  const CardCashBack({required this.card, required this.canWrite, required this.onSaid, super.key});

  final CardPage card;
  final bool canWrite;

  /// Called after a write, possibly once this section has been rebuilt: the page checks that it
  /// is still there itself.
  final void Function(String said) onSaid;

  @override
  ConsumerState<CardCashBack> createState() => _CardCashBackState();
}

class _CardCashBackState extends ConsumerState<CardCashBack> {
  AppError? _error;

  Future<void> _sheet(Widget sheet) async {
    setState(() => _error = null);
    final said = await openSheet(context, sheet);
    // The page's notice line, even if a refresh has rebuilt this section meanwhile.
    if (said != null) widget.onSaid(said);
  }

  Future<void> _undo(CashBack cashBack) async {
    final l = context.l10n;
    final amount = context.money(cashBack.amount);
    final date = context.date(cashBack.date);
    final confirmed = await confirmAction(
      context,
      heading: l.card_cashBack_undoTitle,
      // Used the bank's row: it stays. Recorded its own: it goes, or the server says why not.
      message: cashBack.recordedTransaction
          ? l.card_cashBack_undoBody(amount, date, cashBack.accountName)
          : l.card_cashBack_undoBodyBank(amount, date, cashBack.accountName),
      action: l.card_cashBack_undoConfirm,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    try {
      await ref.read(cashBackWriterProvider).undo(widget.card.accountId, cashBack);
      widget.onSaid(l.card_cashBack_undone(amount));
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(cashBackProvider(widget.card.accountId));
    final figures = snapshot.data;
    if (figures == null) return const SizedBox.shrink();
    final error = _error;
    final rate = figures.rate;
    final estimate = figures.estimateThisMonth;
    final muted = Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted);
    return PlanCard(
      title: l.card_cashBack_heading,
      children: [
        if (snapshot.isStale) StaleBanner(fetchedAt: snapshot.fetchedAt!, error: snapshot.error!),
        if (error != null) NoticeBanner(text: context.errorMessage(error)),
        CardNote(l.card_cashBack_lede),
        FigureLine(
          label: l.card_cashBack_earnedIn('${figures.year}'),
          figure: AmountText(figures.thisYear),
          strong: true,
        ),
        FigureLine(
          label: l.card_cashBack_earnedIn('${figures.year - 1}'),
          figure: AmountText(figures.lastYear),
        ),
        FigureLine(
          label: l.card_cashBack_rate,
          figure: Text(
            rate == null ? l.card_cashBack_noRate : l.card_cashBack_rateValue(plainRate(rate)),
          ),
        ),
        if (estimate != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          DecoratedBox(
            decoration: BoxDecoration(
              border: Border.all(color: context.colors.fieldBorder),
              borderRadius: BorderRadius.circular(RadiusTokens.sm),
            ),
            child: Padding(
              padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Sentence(
                    l.card_cashBack_estimate(context.money(estimate)),
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                  Sentence(
                    l.card_cashBack_estimateFrom(context.money(figures.purchasesThisMonth)),
                    style: muted,
                  ),
                ],
              ),
            ),
          ),
        ],
        if (widget.canWrite) ...[
          const SizedBox(height: SpaceTokens.s3),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              FilledButton(
                onPressed: () => _sheet(RecordCashBackSheet(card: widget.card)),
                child: Text(l.card_cashBack_record),
              ),
              OutlinedButton(
                onPressed: () => _sheet(CashBackRateSheet(card: widget.card, rate: rate)),
                child: Text(rate == null ? l.card_cashBack_setRate : l.card_cashBack_changeRate),
              ),
            ],
          ),
        ],
        if (figures.recent.isEmpty) CardNote(l.card_cashBack_none),
        for (final cashBack in figures.recent)
          Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        cashBack.statementCredit
                            ? l.card_cashBack_creditLine
                            : l.card_cashBack_depositLine(cashBack.accountName),
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                      Text(context.date(cashBack.date), style: muted),
                      if (cashBack.fromBank) Tag(l.card_cashBack_fromBank),
                      if (widget.canWrite)
                        TextButton(
                          onPressed: () => _undo(cashBack),
                          child: Text(l.card_cashBack_undo),
                        ),
                    ],
                  ),
                ),
                AmountText(cashBack.amount),
              ],
            ),
          ),
      ],
    );
  }
}

/// `1.500` is "1.5": the server's rate as a person reads it, never through a double.
String plainRate(String rate) => Decimal.parse(rate).toString();

/// Where the cash back went.
enum CashBackWhere { card, deposit }

/// **Record cash back**: the amount, the day it arrived and where it went. With a bank connection
/// the synced row that is already this cash back is offered first (rule 30).
class RecordCashBackSheet extends ConsumerStatefulWidget {
  const RecordCashBackSheet({required this.card, super.key});

  final CardPage card;

  @override
  ConsumerState<RecordCashBackSheet> createState() => _RecordCashBackSheetState();
}

class _RecordCashBackSheetState extends ConsumerState<RecordCashBackSheet> {
  final _form = GlobalKey<FormState>();
  final _amount = TextEditingController();
  CashBackWhere _where = CashBackWhere.card;
  String? _into;
  late CalendarDate _date;
  AppError? _error;
  bool _busy = false;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  @override
  void initState() {
    super.initState();
    _date = CalendarDate.of(ref.read(clockProvider)());
  }

  @override
  void dispose() {
    _amount.dispose();
    _bank.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final amount = parseAmountInput(_amount.text);
    if (amount is! ValidAmount || _bank.looking) return;
    final deposit = _where == CashBackWhere.deposit;
    if (deposit && _into == null) return;
    final l = context.l10n;
    final said = l.card_cashBack_recorded(
      context.money(Money(Decimal.parse(amount.text), widget.card.currency)),
    );
    final tokens = _bank.tokens;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(cashBackWriterProvider)
          .record(
            widget.card.accountId,
            amount: amount.text,
            date: _date,
            depositAccountId: deposit ? _into : null,
            bankMatchToken: tokens.isEmpty ? null : tokens.first,
            bankRowsDeclined: _bank.declined,
          );
      if (mounted) Navigator.of(context).pop(said);
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final card = widget.card;
    final online = canWriteNow(ref);
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    final choices = [
      for (final a in accounts)
        if (!a.archived && a.currency == card.currency && a.id != card.accountId) a,
    ];
    final target = _where == CashBackWhere.card
        ? accounts.where((a) => a.id == card.accountId).firstOrNull
        : choices.where((a) => a.id == _into).firstOrNull;
    _bank.ask(
      bankLegs([bankLeg(target, out: false, amount: _amount.text, date: _date)]),
      online: online,
    );
    return SheetFrame(
      title: l.card_cashBack_recordTitle(card.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(labelText: l.card_cashBack_amount),
          onChanged: (_) => setState(() {}),
          validator: (typed) => amountProblem(context, typed),
        ),
        fieldGap,
        InkWell(
          onTap: () async {
            final picked = await showDatePicker(
              context: context,
              initialDate: _date.forPicker,
              firstDate: DateTime(1970),
              lastDate: DateTime(2100),
            );
            if (picked != null) setState(() => _date = CalendarDate.of(picked));
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.card_cashBack_date,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_date)),
          ),
        ),
        fieldGap,
        Sentence(l.card_cashBack_where, style: Theme.of(context).textTheme.titleSmall),
        RadioGroup<CashBackWhere>(
          groupValue: _where,
          onChanged: (chosen) {
            if (chosen != null) setState(() => _where = chosen);
          },
          child: Column(
            children: [
              RadioListTile<CashBackWhere>(
                contentPadding: EdgeInsetsDirectional.zero,
                value: CashBackWhere.card,
                title: Text(l.card_cashBack_statementCredit),
                subtitle: Text(l.card_cashBack_statementCreditHint),
              ),
              RadioListTile<CashBackWhere>(
                contentPadding: EdgeInsetsDirectional.zero,
                value: CashBackWhere.deposit,
                title: Text(l.card_cashBack_deposit),
              ),
            ],
          ),
        ),
        if (_where == CashBackWhere.deposit) ...[
          DropdownButtonFormField<String>(
            initialValue: _into,
            isExpanded: true,
            hint: Text(l.card_cashBack_chooseAccount),
            decoration: InputDecoration(labelText: l.card_cashBack_depositAccount),
            items: [for (final a in choices) DropdownMenuItem(value: a.id, child: Text(a.label))],
            onChanged: (chosen) => setState(() => _into = chosen),
            validator: (chosen) => chosen == null ? l.validation_required : null,
          ),
          fieldGap,
        ],
        fieldGap,
        BankRowPicker(rows: _bank, enabled: !_busy),
        FilledButton(
          onPressed: _busy || !online || _bank.looking ? null : _save,
          child: Text(_busy ? l.common_saving : l.card_cashBack_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// The card's **reward rate**: a percentage only ever used for an estimate that moves no money.
/// **Remove rate** clears it.
class CashBackRateSheet extends ConsumerStatefulWidget {
  const CashBackRateSheet({required this.card, required this.rate, super.key});

  final CardPage card;

  /// The rate now, `"1.500"`, or null.
  final String? rate;

  @override
  ConsumerState<CashBackRateSheet> createState() => _CashBackRateSheetState();
}

class _CashBackRateSheetState extends ConsumerState<CashBackRateSheet> {
  static final RegExp _shape = RegExp(r'^[0-9]{1,3}(\.[0-9]{1,3})?$');

  final _form = GlobalKey<FormState>();
  late final TextEditingController _rate = TextEditingController(
    text: widget.rate == null ? '' : plainRate(widget.rate!),
  );
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _rate.dispose();
    super.dispose();
  }

  /// Above 0 and at most 100, compared in decimals (ADR-0006).
  String? _problem(String? typed) {
    final text = (typed ?? '').trim();
    if (!_shape.hasMatch(text)) return context.l10n.card_cashBack_rateInvalid;
    final value = Decimal.parse(text);
    return value <= Decimal.zero || value > Decimal.fromInt(100)
        ? context.l10n.card_cashBack_rateInvalid
        : null;
  }

  Future<void> _send(String? rate) async {
    if (rate != null && !(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(cashBackWriterProvider).rate(widget.card.accountId, rate);
      if (mounted) {
        Navigator.of(context)
            .pop(rate == null ? l.card_cashBack_rateRemoved : l.card_cashBack_rateSaved);
      }
    } on AppError catch (error) {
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
      title: l.card_cashBack_rateTitle(widget.card.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _rate,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(
            labelText: l.card_cashBack_rateLabel,
            helperText: l.card_cashBack_rateHint,
            helperMaxLines: 3,
          ),
          validator: _problem,
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : () => _send(_rate.text.trim()),
          child: Text(_busy ? l.common_saving : l.card_cashBack_rateSave),
        ),
        if (widget.rate != null)
          OutlinedButton(
            onPressed: _busy || !online ? null : () => _send(null),
            child: Text(l.card_cashBack_rateRemove),
          ),
        const OfflineNote(),
      ],
    );
  }
}
