import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/data/cards.dart';
import 'package:budget_owl/features/accounts/domain/card_payment.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/presentation/debt_formats.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Opens **Pay a card**. Pops with the sentences to tell the person, joined by newlines, or null
/// when nothing was recorded. [cardId] opens it on that card (the check-in's *Pay it now*);
/// [countExtra] is *Pay extra* on a card's debt (#172), which starts that card's planned extra
/// counted.
Future<String?> showPayACardSheet(
  BuildContext context, {
  String? cardId,
  bool countExtra = false,
  String? pickedExtraId,
}) => openSheet(
  context,
  PayACardSheet(initialCardId: cardId, countExtra: countExtra, pickedExtraId: pickedExtraId),
);

/// **Pay a card** (docs/features/money-flow.md, "Pay a card", #66): one account's money into one
/// to five cards on one date, as the web's sheet does it.
///
/// - **The first row sets the currency.** Other rows and **Paid from** offer only that currency
///   (no rate is invented); choosing another first card drops rows in a different one.
/// - **Quick choices** are **Balance** (what the card owes now, only while it owes), **Minimum**
///   (only when the card's page reports one) and **Other amount**. Amounts are strings; the total
///   shown is for the person to read, and the server computes the one that is stored.
/// - **Nothing is ticked**: each amount pays its card's unpaid items oldest first, which the
///   server does. The card's page keeps **Pay from** with its ticks.
/// - A `404` is a server a release behind (no such route): it is said in words, and Transactions
///   stops offering the action.
/// - **A planned extra** (#172): when a card's debt has one with something left in the payment's
///   month (its own, or *Let the plan decide* sending it there), its row offers *Counts toward
///   {Month}'s planned extra*, as Log payment does: off for a plain payment, on from *Pay extra*,
///   the part pre-filled with what is left and capped at the payment. Offered and left off is sent
///   as `countExtra: false`, so Needs you does not ask about it later.
class PayACardSheet extends ConsumerStatefulWidget {
  const PayACardSheet({this.initialCardId, this.countExtra = false, this.pickedExtraId, super.key});

  final String? initialCardId;

  /// Opened from *Pay extra*: the initial card's planned extra starts counted.
  final bool countExtra;

  /// The planned extra whose *I've paid it* opened this, for the initial card (#186).
  final String? pickedExtraId;

  @override
  ConsumerState<PayACardSheet> createState() => _PayACardSheetState();
}

class _Row {
  _Row(this.accountId, this.choice, String amount) : amount = TextEditingController(text: amount);

  String accountId;
  AmountChoice choice;
  final TextEditingController amount;

  /// The person chose or typed an amount: Pay extra stops pre-filling it.
  bool amountDirty = false;

  /// The planned extra on offer for this row, and whether it counts (#172).
  PlannedExtra? extra;
  bool settled = false;
  bool linked = false;
  final TextEditingController part = TextEditingController();
  bool partDirty = false;

  void dispose() {
    amount.dispose();
    part.dispose();
  }
}

class _PayACardSheetState extends ConsumerState<PayACardSheet> {
  final _form = GlobalKey<FormState>();
  final List<_Row> _rows = [];
  bool _started = false;
  String? _from;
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
    for (final row in _rows) {
      row.dispose();
    }
    _bank.dispose();
    super.dispose();
  }

  Account? _find(List<Account> accounts, String id) {
    for (final account in accounts) {
      if (account.id == id) return account;
    }
    return null;
  }

  /// The first row opens on the card asked for, else the one that owes most; **Paid from** on the
  /// account this person last paid a card from, while it is still a choice.
  void _start(List<Account> cards, List<Account> accounts) {
    if (_started || cards.isEmpty) return;
    _started = true;
    final first = cards.firstWhere((c) => c.id == widget.initialCardId, orElse: () => cards.first);
    _rows.add(_newRow(first));
    final sources = paidFromChoices(accounts, first.currency);
    final remembered = ref.read(lastAccountProvider.notifier).pick(AccountAction.cardPayment, [
      for (final a in sources) a.id,
    ]);
    if (remembered.isNotEmpty) _from = remembered;
  }

  _Row _newRow(Account card) {
    final owes = owedOn(card) > Decimal.zero;
    return _Row(
      card.id,
      owes ? AmountChoice.balance : AmountChoice.other,
      owes ? plainAmount(owedOn(card)) : '',
    );
  }

  String _currency(List<Account> accounts) =>
      _rows.isEmpty ? '' : (_find(accounts, _rows.first.accountId)?.currency ?? '');

  Money? _minimum(String cardId) => ref.watch(cardProvider(cardId)).data?.minimumPayment;

  /// The payment's month, `YYYY-MM`.
  String get _month => _date.iso.substring(0, 7);

  String _currentMonth() => CalendarDate.of(ref.read(clockProvider)()).iso.substring(0, 7);

  /// The planned extra a payment into [cardId] could count toward this month, or null: the card's
  /// page names the debt it pays down, and the plan's rows from this month on are read once.
  PlannedExtra? _extraFor(String cardId) {
    final debtId = ref.watch(cardProvider(cardId)).data?.paysDebtId;
    if (debtId == null) return null;
    final rows = ref.watch(openPlannedExtrasProvider(_currentMonth())).data?.content;
    final picked = cardId == widget.initialCardId ? widget.pickedExtraId : null;
    return chosenExtra([...?rows], debtId, _month, picked);
  }

  /// A planned extra appearing for a row (the sheet opening, the card or the date changing): from
  /// Pay extra the initial card's starts counted, every other one is offered unticked. One that goes
  /// away takes the toggle with it. After the frame, so the fields are not changed mid-build.
  void _offer(List<PlannedExtra?> offered) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || offered.length != _rows.length) return;
      var changed = false;
      for (var i = 0; i < _rows.length; i++) {
        final row = _rows[i];
        final extra = offered[i];
        if (row.settled && row.extra?.id == extra?.id) continue;
        changed = true;
        row
          ..settled = true
          ..extra = extra
          ..linked = extra != null && widget.countExtra && row.accountId == widget.initialCardId
          ..partDirty = false
          ..part.clear();
        if (row.linked && extra != null && !row.amountDirty) {
          // Pay extra starts from what is left of the planned extra, never the card's balance.
          row
            ..choice = AmountChoice.other
            ..amount.text = trimAmount(extra.remaining);
        }
        _follow(row);
      }
      if (changed) setState(() {});
    });
  }

  /// The part follows the row's amount, capped at it, until somebody edits it.
  void _follow(_Row row) {
    final extra = row.extra;
    if (extra == null || row.partDirty) return;
    row.part.text = defaultExtraPart(extra.remaining, row.amount.text);
  }

  void _cardChosen(List<Account> accounts, int index, String id) {
    final card = _find(accounts, id);
    if (card == null) return;
    setState(() {
      final fresh = _newRow(card);
      _rows[index]
        ..accountId = id
        ..choice = fresh.choice
        ..amount.text = fresh.amount.text
        ..settled = false;
      fresh.dispose();
      if (index == 0) {
        // Another currency cannot share the sum, and the source has to be in the first card's own.
        for (var at = _rows.length - 1; at > 0; at--) {
          if (_find(accounts, _rows[at].accountId)?.currency != card.currency) {
            _rows.removeAt(at).dispose();
          }
        }
        final sources = paidFromChoices(accounts, card.currency);
        if (!sources.any((a) => a.id == _from)) _from = null;
      }
    });
  }

  void _choose(_Row row, AmountChoice choice, Decimal owed, Money? minimum) {
    setState(() {
      row
        ..choice = choice
        ..amountDirty = true;
      if (choice == AmountChoice.other) {
        row.amount.text = '';
      } else if (amountFor(choice, owed, minimum) case final figure?) {
        row.amount.text = figure;
      }
      _follow(row);
    });
  }

  void _addCard(List<Account> cards) {
    final taken = {for (final row in _rows) row.accountId};
    final currency = _currency(cards);
    final next = cards.where((c) => !taken.contains(c.id) && c.currency == currency).firstOrNull;
    if (next == null || _rows.length >= maxCards) return;
    setState(() => _rows.add(_newRow(next)));
  }

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: _date.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    if (picked != null) {
      setState(() {
        _date = CalendarDate.of(picked);
        // Another month may have another planned extra, or none.
        for (final row in _rows) {
          row.settled = false;
        }
      });
    }
  }

  Future<void> _save(List<Account> accounts) async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final from = _from;
    if (from == null || _bank.looking) return;
    final l = context.l10n;
    final amounts = <CardAmount>[];
    for (final row in _rows) {
      final amount = parseAmountInput(row.amount.text);
      if (amount is! ValidAmount) return;
      final extra = row.extra;
      amounts.add(
        CardAmount(
          accountId: row.accountId,
          amount: amount.text,
          plannedExtraId: extra != null && row.linked ? extra.id : null,
          plannedExtraPart: extra != null && row.linked ? row.part.text : '',
          // Offered and left off: an answer, so Needs you does not ask about it (#172).
          countExtra: extra != null && !row.linked ? false : null,
        ),
      );
    }
    final names = {for (final a in accounts) a.id: a.name};
    final currency = _currency(accounts);
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final response = await ref
          .read(cardsWriterProvider)
          .payCards(
            fromAccountId: from,
            date: _date,
            cards: amounts,
            bankMatchTokens: _bank.tokens,
            bankRowsDeclined: _bank.declined,
          );
      // A preference, never worth making the toast wait for.
      unawaited(ref.read(lastAccountProvider.notifier).remember(AccountAction.cardPayment, from));
      if (!mounted) return;
      final lines = lumpSumNotice(
        response,
        nameOf: (id) => names[id] ?? '',
        fallbackCurrency: currency,
        l: l,
        money: context.money,
        month: formatsOf(context).month,
      );
      Navigator.of(context).pop(lines.join('\n'));
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 404) ref.read(cardPaymentsUnsupportedProvider.notifier).markUnsupported();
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
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    final cards = payableCards(accounts);
    _start(cards, accounts);
    final currency = _currency(accounts);
    final sources = paidFromChoices(accounts, currency);
    final taken = {for (final row in _rows) row.accountId};
    final canAdd =
        _rows.length < maxCards &&
        cards.any((c) => !taken.contains(c.id) && c.currency == currency);
    final total = lumpTotal([for (final row in _rows) row.amount.text]);
    final source = sources.where((a) => a.id == _from).firstOrNull;
    final offered = [for (final row in _rows) _extraFor(row.accountId)];
    _offer(offered);
    // Each card's payment is two legs: out of the source, into the card.
    _bank.ask(
      bankLegs([
        for (final row in _rows) ...[
          bankLeg(source, out: true, amount: row.amount.text, date: _date),
          bankLeg(_find(accounts, row.accountId), out: false, amount: row.amount.text, date: _date),
        ],
      ]),
      online: online,
    );
    return SheetFrame(
      title: l.cardPay_title,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        if (_rows.isEmpty) Sentence(l.cardPay_owesNothing),
        for (var i = 0; i < _rows.length; i++) ...[
          _RowFields(
            key: ValueKey('pay-row-$i-${_rows[i].accountId}'),
            index: i,
            many: _rows.length > 1,
            row: _rows[i],
            card: _find(accounts, _rows[i].accountId),
            options: [
              for (final c in cards)
                if (c.id == _rows[i].accountId ||
                    (!taken.contains(c.id) && (i == 0 || c.currency == currency)))
                  c,
            ],
            minimum: _minimum(_rows[i].accountId),
            onCard: (id) => _cardChosen(accounts, i, id),
            onChoice: (choice, owed, minimum) => _choose(_rows[i], choice, owed, minimum),
            onRemove: () => setState(() => _rows.removeAt(i).dispose()),
            onTyped: () => setState(() {
              _rows[i].amountDirty = true;
              _follow(_rows[i]);
            }),
            onLinked: (on) => setState(() => _rows[i].linked = on),
          ),
          fieldGap,
        ],
        if (canAdd)
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton.icon(
              onPressed: _busy ? null : () => _addCard(cards),
              icon: const Icon(Icons.add),
              label: Text(l.cardPay_addAnother),
            ),
          ),
        if (canAdd) fieldGap,
        DropdownButtonFormField<String>(
          // A new key when the currency (so the choices) changes, so the field reads its value.
          key: ValueKey('from-$currency'),
          initialValue: sources.any((a) => a.id == _from) ? _from : null,
          isExpanded: true,
          hint: Text(l.card_chooseAccount),
          decoration: InputDecoration(labelText: l.cardPay_from, helperText: l.cardPay_fromHint),
          items: [for (final a in sources) DropdownMenuItem(value: a.id, child: Text(a.label))],
          onChanged: (chosen) => setState(() => _from = chosen),
          validator: (chosen) => chosen == null ? l.validation_required : null,
        ),
        fieldGap,
        InkWell(
          onTap: _pickDate,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.card_payDate,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_date)),
          ),
        ),
        if (_rows.length > 1) ...[
          fieldGap,
          Semantics(
            liveRegion: true,
            child: Text(
              total == null
                  ? l.cardPay_totalPending
                  : l.cardPay_total(context.money(Money(total, currency))),
              style: Theme.of(context).textTheme.titleMedium,
            ),
          ),
        ],
        fieldGap,
        BankRowPicker(rows: _bank, enabled: !_busy),
        FilledButton(
          onPressed: _busy || !online || _bank.looking || _rows.isEmpty
              ? null
              : () => _save(accounts),
          child: Text(_busy ? l.common_saving : l.cardPay_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// One card's row: which card, what it owes, and how the amount is told.
class _RowFields extends StatelessWidget {
  const _RowFields({
    required this.index,
    required this.many,
    required this.row,
    required this.card,
    required this.options,
    required this.minimum,
    required this.onCard,
    required this.onChoice,
    required this.onRemove,
    required this.onTyped,
    required this.onLinked,
    super.key,
  });

  final int index;
  final bool many;
  final _Row row;
  final Account? card;
  final List<Account> options;
  final Money? minimum;
  final void Function(String id) onCard;
  final void Function(AmountChoice choice, Decimal owed, Money? minimum) onChoice;
  final VoidCallback onRemove;
  final VoidCallback onTyped;
  final void Function(bool on) onLinked;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final account = card;
    final owed = account == null ? Decimal.zero : owedOn(account);
    final canBalance = owed > Decimal.zero;
    final canMinimum = amountFor(AmountChoice.minimum, owed, minimum) != null;
    final heading = many ? l.cardPay_cardN('${index + 1}') : l.cardPay_card;
    return Semantics(
      container: true,
      label: heading,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(heading, style: text.titleSmall),
          const SizedBox(height: SpaceTokens.s2),
          DropdownButtonFormField<String>(
            initialValue: row.accountId,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.cardPay_card),
            items: [
              for (final option in options)
                DropdownMenuItem(value: option.id, child: Text(option.label)),
            ],
            onChanged: (id) {
              if (id != null) onCard(id);
            },
          ),
          if (account != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(
                canBalance
                    ? l.cardPay_owes(context.money(Money(owed, account.currency)))
                    : l.cardPay_owesNothing,
                style: text.bodySmall?.copyWith(color: c.muted),
              ),
            ),
          const SizedBox(height: SpaceTokens.s2),
          Text(l.cardPay_amount, style: text.labelLarge),
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              if (canBalance)
                ChoiceChip(
                  label: Text(l.cardPay_balance),
                  selected: row.choice == AmountChoice.balance,
                  onSelected: (_) => onChoice(AmountChoice.balance, owed, minimum),
                ),
              if (canMinimum)
                ChoiceChip(
                  label: Text(l.cardPay_minimum),
                  selected: row.choice == AmountChoice.minimum,
                  onSelected: (_) => onChoice(AmountChoice.minimum, owed, minimum),
                ),
              ChoiceChip(
                label: Text(l.cardPay_other),
                selected: row.choice == AmountChoice.other,
                onSelected: (_) => onChoice(AmountChoice.other, owed, minimum),
              ),
            ],
          ),
          if (row.choice == AmountChoice.other)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: TextFormField(
                controller: row.amount,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                autocorrect: false,
                decoration: InputDecoration(labelText: l.cardPay_otherAmount),
                onChanged: (_) => onTyped(),
                validator: (typed) => aboveZeroProblem(context, typed),
              ),
            )
          else if (account != null && parseAmountInput(row.amount.text) is ValidAmount)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Semantics(
                liveRegion: true,
                child: Text(
                  context.money(Money(Decimal.parse(row.amount.text), account.currency)),
                  style: text.titleMedium,
                ),
              ),
            ),
          // The planned extra this card's debt has open in the payment's month (#172). A planning
          // figure: counting it moves no money, it only keeps it from counting twice.
          if (row.extra case final planned?) ...[
            const SizedBox(height: SpaceTokens.s2),
            CheckboxListTile(
              contentPadding: EdgeInsetsDirectional.zero,
              controlAffinity: ListTileControlAffinity.leading,
              value: row.linked,
              onChanged: (on) => onLinked(on ?? false),
              title: Text(l.debt_payment_countsToward(formatsOf(context).month(planned.month))),
              subtitle: Text(
                l.debt_payment_countsTowardHint(
                  context.money(Money.fromWire(planned.remaining, planned.currency)),
                  context.money(Money.fromWire(planned.amount, planned.currency)),
                ),
              ),
            ),
            if (row.linked)
              TextFormField(
                controller: row.part,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                autocorrect: false,
                enableSuggestions: false,
                onChanged: (_) => row.partDirty = true,
                decoration: InputDecoration(
                  labelText: l.debt_payment_extraPart,
                  helperText: l.debt_payment_extraPartHint,
                  helperMaxLines: 5,
                ),
                validator: (value) => aboveZeroProblem(context, value),
              ),
          ],
          if (many)
            Align(
              alignment: AlignmentDirectional.centerStart,
              // "Remove" says which card to a screen reader, as the web's hidden name does.
              child: Semantics(
                label: '${l.cardPay_remove} ${account?.name ?? ''}',
                excludeSemantics: true,
                button: true,
                child: TextButton(onPressed: onRemove, child: Text(l.cardPay_remove)),
              ),
            ),
        ],
      ),
    );
  }
}
