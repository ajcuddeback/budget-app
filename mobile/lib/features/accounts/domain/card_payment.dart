import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:decimal/decimal.dart';

/// **Pay a card** (docs/features/money-flow.md, "Pay a card", #66, ADR-0058): the shapes and the
/// pure rules, as the web's `card-payment.models.ts` has them. No widget and no network here, so
/// every sentence and every figure can be tested on its own.
///
/// **Money is a [Decimal] or a wire string, never a `double`.** Amounts the person types go to the
/// server as the strings they typed (trimmed); every figure shown after a save is the server's.

/// The most cards one lump sum may pay.
const int maxCards = 5;

/// A bill a card payment marked paid.
final class BillPaid {
  const BillPaid({required this.billId, required this.name});

  factory BillPaid.fromJson(JsonMap json) =>
      BillPaid(billId: json.string('billId'), name: json.string('name'));

  final String billId;
  final String name;
}

/// What else a card payment did, beyond the transfer. Every field is optional because a server a
/// release behind sends none of them, and absent reads as "nothing else happened".
final class CardPaymentEffects {
  const CardPaymentEffects({
    this.debtPaymentId,
    this.debtNotUpdated,
    this.billPaid,
    this.plannedExtra,
  });

  factory CardPaymentEffects.fromJson(JsonMap json) {
    final bill = json.objectOrNull('billPaid');
    return CardPaymentEffects(
      debtPaymentId: json.stringOrNull('debtPaymentId'),
      debtNotUpdated: json.stringOrNull('debtNotUpdated'),
      billPaid: bill == null ? null : BillPaid.fromJson(bill),
      plannedExtra: PlannedExtraCount.fromJsonOrNull(json, 'plannedExtra'),
    );
  }

  /// The payment logged on the manually tracked debt linked to the card.
  final String? debtPaymentId;

  /// Why that debt refused it: `invalid-date`, `conflict` or `currency-mismatch`. A code, never a
  /// sentence. The card payment stands either way.
  final String? debtNotUpdated;
  final BillPaid? billPaid;

  /// What the payment counts toward the month's planned extra (#172), or null. A planning figure:
  /// the transfer is what moved the money. Absent from a server a release behind.
  final PlannedExtraCount? plannedExtra;
}

/// What a card payment counts toward a planned extra (#172). [month] is `YYYY-MM`; [part] a wire
/// amount string.
final class PlannedExtraCount {
  const PlannedExtraCount({required this.plannedExtraId, required this.month, required this.part});

  /// Null when the field is absent or null.
  static PlannedExtraCount? fromJsonOrNull(JsonMap json, String key) {
    final counted = json.objectOrNull(key);
    if (counted == null) return null;
    return PlannedExtraCount(
      plannedExtraId: counted.string('plannedExtraId'),
      month: counted.string('month'),
      part: _wire(counted.string('part'), 'part'),
    );
  }

  final String plannedExtraId;
  final String month;
  final String part;
}

/// One card's share of a lump sum. [amount] is unsigned and a string (ADR-0006).
///
/// The planned extra fields are sent only when the sheet offered one (#172): [plannedExtraId] (and
/// [plannedExtraPart], blank for what is left) when it counts, [countExtra] `false` when it was
/// offered and left off, so Needs you does not ask about the payment later.
final class CardAmount {
  const CardAmount({
    required this.accountId,
    required this.amount,
    this.plannedExtraId,
    this.plannedExtraPart = '',
    this.countExtra,
  });

  final String accountId;
  final String amount;
  final String? plannedExtraId;
  final String plannedExtraPart;
  final bool? countExtra;
}

/// The body of `POST /api/card-payments`: one account's money into one to five cards on one date.
Map<String, Object?> cardPaymentsBody({
  required String fromAccountId,
  required String date,
  required List<CardAmount> cards,
  // The bank's rows for any of the legs (rule 30).
  List<String> bankMatchTokens = const [],
  bool bankRowsDeclined = false,
}) => {
  if (bankRowsDeclined) 'bankRowsDeclined': true,
  if (bankMatchTokens.isNotEmpty) 'bankMatchTokens': bankMatchTokens,
  'fromAccountId': fromAccountId,
  'date': date,
  'cards': [
    for (final card in cards)
      {
        'accountId': card.accountId,
        'amount': card.amount,
        if (card.plannedExtraId != null) 'plannedExtraId': card.plannedExtraId,
        if (card.plannedExtraId != null && card.plannedExtraPart.trim().isNotEmpty)
          'plannedExtraPart': card.plannedExtraPart.trim(),
        if (card.plannedExtraId == null && card.countExtra == false) 'countExtra': false,
      },
  ],
};

/// One card's payment as `POST /api/card-payments` answers it.
final class LumpSumPayment {
  const LumpSumPayment({
    required this.accountId,
    required this.transferGroupId,
    required this.amount,
    required this.effects,
  });

  factory LumpSumPayment.fromJson(JsonMap json) => LumpSumPayment(
    accountId: json.string('accountId'),
    transferGroupId: json.string('transferGroupId'),
    amount: _wire(json.string('amount'), 'amount'),
    effects: CardPaymentEffects.fromJson(json),
  );

  final String accountId;
  final String transferGroupId;
  final String amount;
  final CardPaymentEffects effects;
}

/// The server's answer. [groupId] is null for a single card, which has no group.
final class CardPaymentsResponse {
  const CardPaymentsResponse({
    required this.groupId,
    required this.total,
    required this.currency,
    required this.payments,
  });

  factory CardPaymentsResponse.fromJson(JsonMap json) => CardPaymentsResponse(
    groupId: json.stringOrNull('groupId'),
    total: _wire(json.string('total'), 'total'),
    currency: json.stringOrNull('currency'),
    payments: [for (final p in json.objects('payments')) LumpSumPayment.fromJson(p)],
  );

  final String? groupId;
  final String total;

  /// Absent from a server that does not send it; the first card's currency stands in.
  final String? currency;
  final List<LumpSumPayment> payments;
}

String _wire(String value, String field) {
  try {
    parseWireAmount(value);
  } on FormatException {
    throw UnexpectedJson(field);
  }
  return value;
}

/// The ways the sheet may be told an amount. `other` is typed; the other two are the server's.
enum AmountChoice { balance, minimum, other }

bool isOpenCard(Account account) => account.type == 'CREDIT_CARD' && !account.archived;

/// What a card owes, from its account balance: positive while it owes, zero in credit or square.
Decimal owedOn(Account account) {
  final balance = account.balance.amount;
  return balance < Decimal.zero ? -balance : Decimal.zero;
}

/// Open cards, those that owe first (most owed first), then the rest by name.
List<Account> payableCards(Iterable<Account> accounts) {
  final cards = accounts.where(isOpenCard).toList()
    ..sort((left, right) {
      final leftOwed = owedOn(left);
      final rightOwed = owedOn(right);
      final leftOwes = leftOwed > Decimal.zero;
      final rightOwes = rightOwed > Decimal.zero;
      if (leftOwes != rightOwes) return leftOwes ? -1 : 1;
      final byOwed = rightOwed.compareTo(leftOwed);
      return byOwed != 0 ? byOwed : left.name.toLowerCase().compareTo(right.name.toLowerCase());
    });
  return cards;
}

/// Where the money may come from: open, not a card, in the card's currency.
List<Account> paidFromChoices(Iterable<Account> accounts, String currency) => [
  for (final account in accounts)
    if (!account.archived && account.type != 'CREDIT_CARD' && account.currency == currency) account,
];

/// A figure as the string an amount field and the server take: at least two decimals.
String plainAmount(Decimal value) {
  final scale = value.scale < 2 ? 2 : value.scale;
  return value.toStringAsFixed(scale);
}

/// The figure a quick choice stands for, or null when it has none (so it is not offered).
String? amountFor(AmountChoice choice, Decimal owed, Money? minimum) => switch (choice) {
  AmountChoice.balance => owed > Decimal.zero ? plainAmount(owed) : null,
  AmountChoice.minimum =>
    minimum != null && minimum.amount > Decimal.zero ? plainAmount(minimum.amount) : null,
  AmountChoice.other => null,
};

/// What the sheet's rows add up to, or null while any is not yet an amount. For the person to read
/// only: the server computes the one that is stored.
Decimal? lumpTotal(List<String> typed) {
  if (typed.isEmpty) return null;
  var total = Decimal.zero;
  for (final text in typed) {
    final amount = parseAmountInput(text);
    if (amount is! ValidAmount) return null;
    total += Decimal.parse(amount.text);
  }
  return total;
}

/// The sentences for what else a payment did: the plan, why not, the bill, and what it counts
/// toward a planned extra (#172, said only when [counted] can word it).
///
/// A reason this phone has not heard of is a newer server, and gets the general sentence.
List<String> effectLines(
  CardPaymentEffects effects,
  AppLocalizations l, {
  String Function(PlannedExtraCount counted)? counted,
}) {
  final reason = effects.debtNotUpdated;
  final bill = effects.billPaid;
  final extra = effects.plannedExtra;
  return [
    if (effects.debtPaymentId != null)
      l.cardPay_counted
    else if (reason != null)
      switch (reason) {
        'invalid-date' => l.cardPay_debtNotUpdated_invalid_date,
        'conflict' => l.cardPay_debtNotUpdated_conflict,
        'currency-mismatch' => l.cardPay_debtNotUpdated_currency_mismatch,
        _ => l.cardPay_debtNotUpdated_unknown,
      },
    if (bill != null) l.cardPay_billPaid(bill.name),
    if (extra != null && counted != null) counted(extra),
  ];
}

/// What to tell somebody after **Pay a card**: one sentence for the money, then what it did
/// besides. With several cards each extra says whose it is, because "counted in your debt plan"
/// about three cards is not an answer. Every figure is the server's.
List<String> lumpSumNotice(
  CardPaymentsResponse response, {
  required String Function(String accountId) nameOf,
  required String fallbackCurrency,
  required AppLocalizations l,
  required String Function(Money) money,
  String Function(String month)? month,
}) {
  final currency = response.currency ?? fallbackCurrency;
  Money figure(String wire) => Money.fromWire(wire, currency);
  String counted(PlannedExtraCount extra) =>
      l.cardPay_countedExtra(money(figure(extra.part)), month?.call(extra.month) ?? extra.month);
  final payments = response.payments;
  if (payments.length == 1) {
    final only = payments.single;
    return [
      l.cardPay_paidOne(nameOf(only.accountId), money(figure(only.amount))),
      ...effectLines(only.effects, l, counted: counted),
    ];
  }
  return [
    l.cardPay_paidMany('${payments.length}', money(figure(response.total))),
    for (final payment in payments)
      for (final line in effectLines(payment.effects, l, counted: counted))
        l.cardPay_forCard(nameOf(payment.accountId), line),
  ];
}

/// What to tell somebody after **Pay from**: the existing sentence, then what else it did.
List<String> payFromNotice(
  Money amount,
  CardPaymentEffects effects, {
  required AppLocalizations l,
  required String Function(Money) money,
}) => [l.card_paidNotice(money(amount)), ...effectLines(effects, l)];
