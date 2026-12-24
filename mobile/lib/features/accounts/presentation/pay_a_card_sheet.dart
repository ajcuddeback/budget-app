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
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Opens **Pay a card**. Pops with the sentences to tell the person, joined by newlines, or null
/// when nothing was recorded. [cardId] opens it on that card (the check-in's *Pay it now*).
Future<String?> showPayACardSheet(BuildContext context, {String? cardId}) =>
    openSheet(context, PayACardSheet(initialCardId: cardId));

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
class PayACardSheet extends ConsumerStatefulWidget {
  const PayACardSheet({this.initialCardId, super.key});

  final String? initialCardId;

  @override
  ConsumerState<PayACardSheet> createState() => _PayACardSheetState();
}

class _Row {
  _Row(this.accountId, this.choice, String amount) : amount = TextEditingController(text: amount);

  String accountId;
  AmountChoice choice;
  final TextEditingController amount;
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
      row.amount.dispose();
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

  void _cardChosen(List<Account> accounts, int index, String id) {
    final card = _find(accounts, id);
    if (card == null) return;
    setState(() {
      final fresh = _newRow(card);
      _rows[index]
        ..accountId = id
        ..choice = fresh.choice
        ..amount.text = fresh.amount.text;
      fresh.amount.dispose();
      if (index == 0) {
        // Another currency cannot share the sum, and the source has to be in the first card's own.
        for (var at = _rows.length - 1; at > 0; at--) {
          if (_find(accounts, _rows[at].accountId)?.currency != card.currency) {
            _rows.removeAt(at).amount.dispose();
          }
        }
        final sources = paidFromChoices(accounts, card.currency);
        if (!sources.any((a) => a.id == _from)) _from = null;
      }
    });
  }

  void _choose(_Row row, AmountChoice choice, Decimal owed, Money? minimum) {
    setState(() {
      row.choice = choice;
      if (choice == AmountChoice.other) {
        row.amount.text = '';
      } else if (amountFor(choice, owed, minimum) case final figure?) {
        row.amount.text = figure;
      }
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
    if (picked != null) setState(() => _date = CalendarDate.of(picked));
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
      amounts.add(CardAmount(accountId: row.accountId, amount: amount.text));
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
            onRemove: () => setState(() => _rows.removeAt(i).amount.dispose()),
            onTyped: () => setState(() {}),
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
