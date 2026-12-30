import 'dart:async';

import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/data/cards.dart';
import 'package:nightjar/features/accounts/data/credit_usage.dart';
import 'package:nightjar/features/accounts/domain/card_payment.dart';
import 'package:nightjar/features/accounts/presentation/card_cash_back.dart';
import 'package:nightjar/features/accounts/presentation/card_import_rules.dart';
import 'package:nightjar/features/accounts/presentation/usage_thresholds_sheet.dart';
import 'package:nightjar/features/advice/presentation/advice_views.dart';
import 'package:nightjar/features/bank/presentation/bank_balance_note.dart';
import 'package:nightjar/features/bank/presentation/bank_row_offer.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/presentation/schedule_fields.dart';
import 'package:nightjar/features/import/data/imports_repository.dart';
import 'package:nightjar/features/import/domain/import_questions.dart';
import 'package:nightjar/shared/widgets/credit_usage_view.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/year_month.dart';

/// Opens a card's page above the tabs. With [payFrom], from a tip, it opens Pay from on that
/// account with the whole balance (money-flow.md, "Tips"); the person still chooses and saves.
Future<void> openCard(BuildContext context, String accountId, {String? payFrom}) =>
    Navigator.of(context, rootNavigator: true).push<void>(
      MaterialPageRoute(
        builder: (_) => CardScreen(accountId: accountId, payFrom: payFrom),
      ),
    );

/// A credit card's page, as the web's (money-flow.md, "Card items"): what it owes against its
/// limit, its unpaid items with their ages, its payments with Undo, and Pay from, Log interest,
/// Log annual fee and Add to debt plan. A `VIEWER` sees every figure and no action; the server
/// refuses them anyway. Every figure is the server's.
class CardScreen extends ConsumerStatefulWidget {
  const CardScreen({required this.accountId, this.payFrom, super.key});

  final String accountId;

  /// From a tip: open Pay from on this account, the whole balance ticked, once the card is read.
  final String? payFrom;

  @override
  ConsumerState<CardScreen> createState() => _CardScreenState();
}

class _CardScreenState extends ConsumerState<CardScreen> {
  String? _notice;
  AppError? _error;
  bool _removingRule = false;
  bool _payAsked = false;

  Future<void> _sheet(Widget sheet) async {
    setState(() {
      _notice = null;
      _error = null;
    });
    final said = await openSheet(context, sheet);
    if (said != null && mounted) setState(() => _notice = said);
  }

  Future<void> _undo(CardPayment payment) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.card_undoTitle,
      message: [
        l.card_undoBody(context.money(payment.amount), context.date(payment.date)),
        // With a linked bank account, a half the bank brought in is kept (rule 30).
        if (ref.read(accountsProvider).data?.any((a) => a.bank != null) ?? false)
          l.bank_undoKeepsBankRows,
      ].join(' '),
      action: l.card_undoConfirm,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    try {
      await ref.read(cardsWriterProvider).undo(payment);
      if (mounted) setState(() => _notice = l.card_undone(context.money(payment.amount)));
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    }
  }

  /// Stop counting this (#172): the payment stays; only what it counted toward the plan goes.
  Future<void> _stopCounting(CardPayment payment) async {
    final l = context.l10n;
    setState(() {
      _notice = null;
      _error = null;
    });
    try {
      await ref.read(cardsWriterProvider).stopCountingExtra(payment.transferGroupId);
      if (mounted) setState(() => _notice = l.card_stoppedCounting);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    }
  }

  Future<void> _correct(Account account) async {
    final said = await correctToBank(context, account);
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// Removes one import rule (#65). The server decides who may; a `VIEWER` is never offered it.
  Future<void> _removeRule(ImportCardRule rule) async {
    final l = context.l10n;
    setState(() {
      _removingRule = true;
      _notice = null;
      _error = null;
    });
    try {
      await ref.read(importsWriterProvider).removeCardRule(widget.accountId, rule.id);
      if (mounted) setState(() => _notice = l.card_rules_removed);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _removingRule = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final snapshot = ref.watch(cardProvider(widget.accountId));
    // For what a linked card's bank says (rule 32); the accounts list carries it.
    final account = ref
        .watch(accountsProvider)
        .data
        ?.where((a) => a.id == widget.accountId)
        .firstOrNull;
    final online = canWriteNow(ref);
    final error = _error;
    final asked = widget.payFrom;
    final shown = snapshot.data;
    if (asked != null && !_payAsked && shown != null && canWrite && !shown.archived) {
      _payAsked = true;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) {
          unawaited(_sheet(PayCardSheet(card: shown, fromAccountId: asked, wholeBalance: true)));
        }
      });
    }
    return Scaffold(
      appBar: AppBar(title: Text(snapshot.data == null ? l.title_card : _title(snapshot.data!))),
      body: SafeArea(
        child: RefreshIndicator(
          onRefresh: () => ref.read(cardProvider(widget.accountId).notifier).refresh(),
          child: ListView(
            children: [
              Lede(l.card_lede),
              if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
              if (error != null) Gutter(child: NoticeBanner(text: context.errorMessage(error))),
              if (account != null && account.bank != null)
                Gutter(
                  child: BankBalanceNote(
                    account: account,
                    onCorrect: canWrite && online && !account.archived
                        ? () => _correct(account)
                        : null,
                  ),
                ),
              SnapshotView<CardPage>(
                snapshot: snapshot,
                onRetry: () => ref.read(cardProvider(widget.accountId).notifier).refresh(),
                builder: (context, card, stale) => _CardBody(
                  card: card,
                  stale: stale,
                  canWrite: canWrite && !card.archived,
                  onPay: () => _sheet(PayCardSheet(card: card)),
                  onCharge: (kind) => _sheet(CardChargeSheet(card: card, kind: kind)),
                  onPlan: () => _sheet(AddCardToPlanSheet(card: card)),
                  onLevels: (levels) => _sheet(UsageThresholdsSheet(thresholds: levels)),
                  onUndo: _undo,
                  onStopCounting: _stopCounting,
                  cashBack: CardCashBack(
                    card: card,
                    canWrite: canWrite && !card.archived,
                    onSaid: (said) {
                      if (mounted) setState(() => _notice = said);
                    },
                  ),
                  advice: CardAdvice(
                    cardId: widget.accountId,
                    period: currentPeriod(ref.read(clockProvider)()),
                    canWrite: canWrite && !card.archived,
                    onPay: (tip) => _sheet(
                      PayCardSheet(
                        card: card,
                        fromAccountId: tip.fromAccountId,
                        wholeBalance: true,
                      ),
                    ),
                  ),
                  rules: CardImportRules(
                    accountId: widget.accountId,
                    canWrite: canWrite && !card.archived,
                    busy: _removingRule,
                    onRemove: _removeRule,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _title(CardPage card) {
    final digits = card.lastFour;
    return digits == null ? card.name : context.l10n.accounts_nameWithDigits(card.name, digits);
  }
}

/// "Unpaid 6 days": an item's age, counted in the person's own calendar.
String unpaidAgeText(BuildContext context, CalendarDate date, CalendarDate today) {
  final l = context.l10n;
  final days = ageInDays(date, today);
  return days == 0
      ? l.card_unpaidToday
      : days == 1
      ? l.card_unpaidOneDay
      : l.card_unpaidDays('$days');
}

class _CardBody extends ConsumerWidget {
  const _CardBody({
    required this.card,
    required this.stale,
    required this.canWrite,
    required this.onPay,
    required this.onCharge,
    required this.onPlan,
    required this.onUndo,
    required this.onStopCounting,
    required this.onLevels,
    required this.cashBack,
    required this.rules,
    this.advice,
  });

  final CardPage card;
  final Widget? stale;
  final bool canWrite;
  final VoidCallback onPay;
  final void Function(String kind) onCharge;
  final VoidCallback onPlan;
  final void Function(CardPayment payment) onUndo;

  /// Stop counting this (#172), on a payment that counts toward a planned extra.
  final void Function(CardPayment payment) onStopCounting;

  /// Opens **Usage notes** with the household's thresholds as they stand (#31).
  final void Function(UsageThresholds levels) onLevels;

  /// The cash back section (#148): empty space when the server is a release behind.
  final Widget cashBack;

  /// The import rules (#65): empty space when the server is a release behind.
  final Widget rules;

  /// This card's share of Over by and its tips (#30, #31): empty space when there are none.
  final Widget? advice;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final limit = card.creditLimit;
    final utilization = card.utilization;
    final debtId = card.debtId;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        ?stale,
        PlanCard(
          title: l.card_figures,
          children: [
            FigureLine(label: l.card_owes, figure: AmountText(card.owed), strong: true),
            if (limit != null && utilization != null)
              CardNote(l.card_ofLimit(_percent(context, utilization), context.money(limit))),
            FigureLine(label: l.card_unpaid, figure: AmountText(card.unpaidTotal)),
            CardNote(
              card.unpaidCount == 1 ? l.card_unpaidOne : l.card_unpaidMany('${card.unpaidCount}'),
            ),
            if (card.dueDay != null)
              FigureLine(label: l.card_due, figure: Text(l.card_dayOfMonth('${card.dueDay}'))),
            if (card.nextDueDate case final next?) CardNote(l.card_nextDue(context.date(next))),
            if (card.minimumPayment case final minimum?)
              FigureLine(label: l.card_minimum, figure: AmountText(minimum)),
            if (card.statementDay != null)
              FigureLine(
                label: l.card_statement,
                figure: Text(l.card_dayOfMonth('${card.statementDay}')),
              ),
            if (card.apr != null)
              FigureLine(label: l.accounts_apr, figure: Text(l.card_aprValue(_rate(card.apr!)))),
            if (card.paidThisMonth case final paid?)
              FigureLine(label: l.card_paidThisMonth, figure: AmountText(paid)),
            if (card.paidLastMonth case final paid?)
              FigureLine(label: l.card_paidLastMonth, figure: AmountText(paid)),
            if (card.usage case final usage?) ...[
              const SizedBox(height: SpaceTokens.s4),
              CreditUsageView(usage: usage),
              // The thresholds are read beside the card: failing to read them (a server a
              // release behind) only leaves the summary and Usage notes out.
              if (ref.watch(cardUsageProvider).data?.thresholds case final levels?) ...[
                CardNote(
                  levels.warningsOn
                      ? l.creditUsage_levelsSummary(
                          wholePercent(context, levels.notePercent),
                          wholePercent(context, levels.warningPercent),
                          wholePercent(context, levels.highPercent),
                        )
                      : l.creditUsage_levelsOffSummary,
                ),
                if (canWrite)
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: TextButton(
                      onPressed: () => onLevels(levels),
                      child: Text(l.creditUsage_levels),
                    ),
                  ),
              ],
            ],
          ],
        ),
        if (canWrite)
          Gutter(
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                FilledButton(onPressed: onPay, child: Text(l.card_payFromAction)),
                OutlinedButton(
                  onPressed: () => onCharge('INTEREST'),
                  child: Text(l.card_logInterest),
                ),
                OutlinedButton(onPressed: () => onCharge('ANNUAL_FEE'), child: Text(l.card_logFee)),
                // A debt kept by hand is held at this card, so Add to debt plan would refuse it
                // (card-has-debt): following the card is the way on (ADR-0092).
                if (debtId == null && card.paysDebtId != null)
                  OutlinedButton(
                    onPressed: () => context.go(
                      '/more/debt-plan/${Uri.encodeComponent(card.paysDebtId!)}'
                      '?follow=${Uri.encodeQueryComponent(card.accountId)}',
                    ),
                    child: Text(l.accounts_follow_action),
                  )
                else if (debtId == null)
                  OutlinedButton(onPressed: onPlan, child: Text(l.card_addToPlan)),
              ],
            ),
          ),
        if (debtId != null) Lede(l.card_inPlan),
        ?advice,
        PlanCard(
          title: l.card_itemsHeading,
          children: [
            if (card.items.isEmpty) CardNote(l.card_nothingUnpaid),
            for (final item in card.items)
              _Line(
                title: _itemTitle(context, item),
                sub: '${context.date(item.date)} · ${unpaidAgeText(context, item.date, today)}',
                figure: AmountText(item.owed),
                note: item.partPaid
                    ? l.card_partPaid(
                        context.money(Money(-item.amount.amount, item.amount.currency)),
                      )
                    : null,
              ),
          ],
        ),
        PlanCard(
          title: l.card_paymentsHeading,
          children: [
            if (card.payments.isEmpty) CardNote(l.card_noPayments),
            for (final payment in card.payments)
              _Line(
                title: l.card_paymentFrom(payment.fromAccountName ?? ''),
                sub:
                    '${context.date(payment.date)} · '
                    '${payment.itemsPaid == 1 ? l.card_paidOneItem : l.card_paidItems('${payment.itemsPaid}')}',
                figure: AmountText(payment.amount),
                tag: payment.groupId == null ? null : l.card_lumpSum,
                // What it counts toward a planned extra (#172): a planning figure.
                counted: switch (payment.plannedExtra) {
                  final counted? => l.card_countsExtra(
                    context.money(Money.fromWire(counted.part, payment.amount.currency)),
                    monthText(counted.month, context.localeName),
                  ),
                  null => null,
                },
                action: canWrite
                    ? Wrap(
                        spacing: SpaceTokens.s2,
                        children: [
                          if (payment.plannedExtra != null)
                            Semantics(
                              label: l.card_stopCountingFor(context.date(payment.date)),
                              excludeSemantics: true,
                              button: true,
                              child: TextButton(
                                onPressed: () => onStopCounting(payment),
                                child: Text(l.card_stopCounting),
                              ),
                            ),
                          TextButton(onPressed: () => onUndo(payment), child: Text(l.card_undo)),
                        ],
                      )
                    : null,
              ),
          ],
        ),
        cashBack,
        rules,
        _BillsOnCard(accountId: card.accountId, today: today),
      ],
    );
  }

  String _itemTitle(BuildContext context, CardItem item) {
    final l = context.l10n;
    return switch (item.charge) {
      'INTEREST' => l.card_chargeInterest,
      'ANNUAL_FEE' => l.card_chargeAnnualFee,
      _ => item.payeeName ?? item.note ?? l.card_noPayee,
    };
  }

  /// The server's ratio as a whole percentage; `0.0637` is "6%".
  static String _percent(BuildContext context, String ratio) {
    final whole = (Decimal.parse(ratio) * Decimal.fromInt(100)).round();
    return '${NumberFormat.decimalPattern(context.localeName).format(whole.toBigInt().toInt())}%';
  }

  /// `22.900` is "22.9".
  static String _rate(String apr) => Decimal.parse(apr).toString();
}

/// The bills whose Paid from is this card, and what they come to this month (money-flow.md, "Card
/// items"). Nothing at all while they load or when there are none.
class _BillsOnCard extends ConsumerWidget {
  const _BillsOnCard({required this.accountId, required this.today});

  final String accountId;
  final CalendarDate today;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final period = YearMonth(today.year, today.month);
    final page = ref.watch(billsProvider(BillsQuery(period, includeInactive: false))).data;
    if (page == null) return const SizedBox.shrink();
    final bills = [
      for (final bill in page.content)
        if (bill.paidFromAccountId == accountId) bill,
    ];
    if (bills.isEmpty) return const SizedBox.shrink();
    final group = page.byAccount.where((g) => g.accountId == accountId).firstOrNull;
    return PlanCard(
      title: l.card_billsHeading,
      children: [
        for (final bill in bills)
          _Line(
            title: bill.name,
            sub: scheduleSaid(l, bill.schedule, context.localeName),
            figure: AmountText(bill.money(bill.expectedAmount)),
          ),
        if (group != null)
          CardNote(l.card_billsTotal(context.money(Money.fromWire(group.total, page.currency)))),
      ],
    );
  }
}

class _Line extends StatelessWidget {
  const _Line({
    required this.title,
    required this.sub,
    required this.figure,
    this.note,
    this.tag,
    this.counted,
    this.action,
  });

  final String title;
  final String sub;
  final Widget figure;
  final String? note;

  /// A short label under [sub], on the text's own side: *Part of a lump sum*.
  final String? tag;

  /// What the payment counts toward a planned extra (#172), said with "no money moves".
  final String? counted;
  final Widget? action;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.ink2);
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, style: text.titleSmall),
                Text(sub, style: muted),
                if (tag != null) Text(tag!, style: muted),
                if (counted != null) ...[
                  Text(counted!, style: text.bodySmall),
                  Text(context.l10n.card_countsExtraHint, style: muted),
                ],
                ?action,
              ],
            ),
          ),
          Column(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              figure,
              if (note != null) Text(note!, style: muted),
            ],
          ),
        ],
      ),
    );
  }
}

/// **Pay from** (Decision 3): the oldest items the amount covers in full are ticked; the person
/// can change the ticks; **Pay the whole balance** enters what the card owes and ticks every item.
/// The ticks are compared exactly, in decimals, and no total is shown: the server is what pays
/// them, and refuses ticks that need more than the amount.
class PayCardSheet extends ConsumerStatefulWidget {
  const PayCardSheet({
    required this.card,
    this.fromAccountId,
    this.wholeBalance = false,
    super.key,
  });

  final CardPage card;

  /// The account to start on, from a tip; ignored unless it is one the card may be paid from.
  final String? fromAccountId;

  /// Start on the whole balance with every item ticked, as a tip suggests.
  final bool wholeBalance;

  @override
  ConsumerState<PayCardSheet> createState() => _PayCardSheetState();
}

class _PayCardSheetState extends ConsumerState<PayCardSheet> {
  final _form = GlobalKey<FormState>();
  final _amount = TextEditingController();
  String? _from;
  Set<String> _ticked = {};
  late CalendarDate _date;
  AppError? _error;
  bool _busy = false;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  @override
  void initState() {
    super.initState();
    _date = CalendarDate.of(ref.read(clockProvider)());
    final wanted = widget.fromAccountId;
    if (wanted != null && _sources(ref.read(accountsProvider).data).any((a) => a.id == wanted)) {
      _from = wanted;
    }
    if (widget.wholeBalance) {
      _amount.text = magnitudeOf(widget.card.owed.amount.toString());
      _ticked = {for (final item in widget.card.items) item.transactionId};
    }
  }

  /// Where a payment may come from: open, in the card's currency, and not the card itself.
  List<Account> _sources(List<Account>? accounts) => [
    for (final a in accounts ?? const <Account>[])
      if (!a.archived && a.currency == widget.card.currency && a.id != widget.card.accountId) a,
  ];

  @override
  void dispose() {
    _amount.dispose();
    _bank.dispose();
    super.dispose();
  }

  void _typed(String text) {
    final amount = parseAmountInput(text);
    setState(
      () => _ticked = amount is ValidAmount
          ? ticksFor(widget.card.items, Decimal.parse(amount.text))
          : {},
    );
  }

  void _whole() {
    setState(() {
      _amount.text = magnitudeOf(widget.card.owed.amount.toString());
      _ticked = {for (final item in widget.card.items) item.transactionId};
    });
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final amount = parseAmountInput(_amount.text);
    final from = _from;
    if (amount is! ValidAmount || from == null || _bank.looking) return;
    final l = context.l10n;
    final paid = Money(Decimal.parse(amount.text), widget.card.currency);
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final effects = await ref
          .read(cardsWriterProvider)
          .pay(
            widget.card.accountId,
            fromAccountId: from,
            amount: amount.text,
            date: _date,
            itemIds: [
              for (final item in widget.card.items)
                if (_ticked.contains(item.transactionId)) item.transactionId,
            ],
            bankMatchTokens: _bank.tokens,
            bankRowsDeclined: _bank.declined,
          );
      if (mounted) {
        // The money, then what else it did: the debt plan, a bill (the same lines Pay a card says).
        final lines = payFromNotice(paid, effects, l: l, money: context.money);
        Navigator.of(context).pop(lines.join('\n'));
      }
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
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
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    final sources = _sources(accounts);
    _bank.ask(
      bankLegs([
        bankLeg(
          sources.where((a) => a.id == _from).firstOrNull,
          out: true,
          amount: _amount.text,
          date: _date,
        ),
        bankLeg(
          accounts.where((a) => a.id == card.accountId).firstOrNull,
          out: false,
          amount: _amount.text,
          date: _date,
        ),
      ]),
      online: online,
    );
    return SheetFrame(
      title: l.card_payTitle(card.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        DropdownButtonFormField<String>(
          initialValue: sources.any((a) => a.id == _from) ? _from : null,
          isExpanded: true,
          hint: Text(l.card_chooseAccount),
          decoration: InputDecoration(labelText: l.card_payFrom, helperText: l.card_payFromHint),
          items: [for (final a in sources) DropdownMenuItem(value: a.id, child: Text(a.label))],
          onChanged: (chosen) => setState(() => _from = chosen),
          validator: (chosen) => chosen == null ? l.validation_required : null,
        ),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(
            labelText: l.card_payAmount,
            helperText: l.card_payAmountHint(context.money(card.owed)),
            helperMaxLines: 3,
          ),
          onChanged: _typed,
          validator: (typed) => amountProblem(context, typed),
        ),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton(onPressed: _whole, child: Text(l.card_payWholeBalance)),
        ),
        fieldGap,
        Sentence(l.card_payItems, style: Theme.of(context).textTheme.titleSmall),
        for (final item in card.items)
          CheckboxListTile(
            value: _ticked.contains(item.transactionId),
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(item.payeeName ?? item.note ?? context.date(item.date)),
            subtitle: Text(
              '${context.date(item.date)} · ${unpaidAgeText(context, item.date, today)}',
            ),
            secondary: AmountText(item.owed),
            onChanged: (on) => setState(() {
              _ticked = {..._ticked};
              if (on ?? false) {
                _ticked.add(item.transactionId);
              } else {
                _ticked.remove(item.transactionId);
              }
            }),
          ),
        fieldGap,
        BankRowPicker(rows: _bank, enabled: !_busy),
        FilledButton(
          onPressed: _busy || !online || _bank.looking ? null : _save,
          child: Text(_busy ? l.common_saving : l.card_paySave),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// **Log interest** or **Log annual fee**: an amount, dated today.
class CardChargeSheet extends ConsumerStatefulWidget {
  const CardChargeSheet({required this.card, required this.kind, super.key});

  final CardPage card;

  /// `INTEREST` or `ANNUAL_FEE`.
  final String kind;

  @override
  ConsumerState<CardChargeSheet> createState() => _CardChargeSheetState();
}

class _CardChargeSheetState extends ConsumerState<CardChargeSheet> {
  final _form = GlobalKey<FormState>();
  final _amount = TextEditingController();
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _amount.dispose();
    super.dispose();
  }

  bool get _interest => widget.kind == 'INTEREST';

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final amount = parseAmountInput(_amount.text);
    if (amount is! ValidAmount) return;
    final l = context.l10n;
    final figure = context.money(Money(Decimal.parse(amount.text), widget.card.currency));
    final said = _interest ? l.card_interestLogged(figure) : l.card_feeLogged(figure);
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(cardsWriterProvider)
          .charge(
            widget.card.accountId,
            kind: widget.kind,
            amount: amount.text,
            date: CalendarDate.of(ref.read(clockProvider)()),
          );
      if (mounted) Navigator.of(context).pop(said);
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
      title: _interest ? l.card_interestTitle(widget.card.name) : l.card_feeTitle(widget.card.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(
            labelText: l.card_chargeAmount,
            helperText: l.card_chargeAmountHint,
            helperMaxLines: 3,
          ),
          validator: (typed) => amountProblem(context, typed),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.card_chargeSave),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// **Add to debt plan**: the minimum, and the APR, opening on the card's own.
class AddCardToPlanSheet extends ConsumerStatefulWidget {
  const AddCardToPlanSheet({required this.card, super.key});

  final CardPage card;

  @override
  ConsumerState<AddCardToPlanSheet> createState() => _AddCardToPlanSheetState();
}

class _AddCardToPlanSheetState extends ConsumerState<AddCardToPlanSheet> {
  static final RegExp _rate = RegExp(r'^[0-9]{1,3}(\.[0-9]{1,3})?$');

  final _form = GlobalKey<FormState>();
  final _minimum = TextEditingController();
  late final TextEditingController _apr = TextEditingController(
    text: widget.card.apr == null ? '' : Decimal.parse(widget.card.apr!).toString(),
  );
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _minimum.dispose();
    _apr.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final minimum = parseAmountInput(_minimum.text);
    if (minimum is! ValidAmount) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(cardsWriterProvider)
          .addToPlan(widget.card.accountId, minimumPayment: minimum.text, apr: _apr.text.trim());
      if (mounted) Navigator.of(context).pop(l.card_addedToPlan);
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
      title: l.card_addToPlanTitle(widget.card.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.card_addToPlanBody(context.money(widget.card.owed))),
        fieldGap,
        TextFormField(
          controller: _minimum,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(
            labelText: l.card_minimumPayment,
            helperText: l.card_minimumPaymentHint,
          ),
          validator: (typed) => amountProblem(context, typed),
        ),
        fieldGap,
        TextFormField(
          controller: _apr,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(labelText: l.accounts_apr),
          validator: (typed) => _rate.hasMatch((typed ?? '').trim()) ? null : l.validation_required,
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.card_addToPlan),
        ),
        const OfflineNote(),
      ],
    );
  }
}
