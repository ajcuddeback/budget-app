import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';

/// Over by, named by account, and the rule-based tips (money-flow.md, "Over by", "Tips"; #30, #31),
/// as `GET /api/periods/{period}/advice` sends them. Every amount is the server's, in the
/// household's base currency; every sentence is made here, from the shared `en.json` keys.

/// A savings account that holds enough to cover a bank account's share. Advice only.
final class CoverFrom {
  const CoverFrom({required this.accountId, required this.accountName, required this.balance});

  final String accountId;
  final String accountName;
  final Money balance;
}

/// One account's share of the spending past the plan.
final class OverByLine {
  const OverByLine({
    required this.accountId,
    required this.accountName,
    required this.accountType,
    required this.amount,
    this.coverFrom,
    this.dueDate,
    this.owed,
    this.incomeCovers,
  });

  factory OverByLine.fromJson(JsonMap json, String currency) {
    final cover = json.objectOrNull('coverFrom');
    final due = json.stringOrNull('dueDate');
    final owed = json.stringOrNull('owed');
    final covers = json['incomeCovers'];
    return OverByLine(
      accountId: json.string('accountId'),
      accountName: json.string('accountName'),
      accountType: json.string('accountType'),
      amount: wireMoney(json.string('amount'), currency, 'amount'),
      coverFrom: cover == null
          ? null
          : CoverFrom(
              accountId: cover.string('accountId'),
              accountName: cover.string('accountName'),
              balance: wireMoney(cover.string('balance'), currency, 'balance'),
            ),
      dueDate: due == null ? null : CalendarDate.parse(due),
      owed: owed == null ? null : wireMoney(owed, currency, 'owed'),
      incomeCovers: covers is bool ? covers : null,
    );
  }

  final String accountId;
  final String accountName;

  /// `CHECKING`, `SAVINGS`, `CREDIT_CARD`, `CASH` or `INVESTMENT`.
  final String accountType;
  final Money amount;
  final CoverFrom? coverFrom;

  /// A card's next due date, this month only.
  final CalendarDate? dueDate;

  /// What a card owes in all, this month only.
  final Money? owed;

  /// `false` is the flag: the pay before the due date won't cover what the card owes.
  final bool? incomeCovers;

  bool get isCard => accountType == 'CREDIT_CARD';

  /// The flag a card line carries, with what it needs to say it.
  bool get flagged => isCard && incomeCovers == false && dueDate != null && owed != null;
}

/// How far the month is over: `amount = fromSpending + planned`.
final class OverBy {
  const OverBy({
    required this.amount,
    required this.fromSpending,
    required this.planned,
    required this.notFromAnAccount,
    required this.accounts,
  });

  factory OverBy.fromJson(JsonMap json, String currency) => OverBy(
    amount: wireMoney(json.string('amount'), currency, 'amount'),
    fromSpending: wireMoney(json.string('fromSpending'), currency, 'fromSpending'),
    planned: wireMoney(json.string('planned'), currency, 'planned'),
    notFromAnAccount: wireMoney(json.string('notFromAnAccount'), currency, 'notFromAnAccount'),
    accounts: [for (final line in json.objects('accounts')) OverByLine.fromJson(line, currency)],
  );

  final Money amount;
  final Money fromSpending;

  /// The plan itself needs this beyond income. No money has moved for it.
  final Money planned;
  final Money notFromAnAccount;
  final List<OverByLine> accounts;
}

/// One card's part of the month's card spending outside the plan.
final class CardShare {
  const CardShare({required this.accountId, required this.accountName, required this.amount});

  final String accountId;
  final String accountName;
  final Money amount;
}

/// The kinds this phone knows how to say. A newer server's other kinds are skipped.
enum TipKind {
  payCardToAvoidInterest('PAY_CARD_TO_AVOID_INTEREST'),
  cardSpendingPastLeft('CARD_SPENDING_PAST_LEFT');

  TipKind(this.wire);

  final String wire;

  static TipKind? fromWire(String wire) {
    for (final kind in values) {
      if (kind.wire == wire) return kind;
    }
    return null;
  }
}

/// One tip, with every figure its arithmetic uses. Fields its kind does not use are null.
final class Tip {
  const Tip({
    required this.key,
    required this.kind,
    this.accountId,
    this.accountName,
    this.fromAccountId,
    this.fromAccountName,
    this.amount,
    this.dueDate,
    this.interest,
    this.apr,
    this.days,
    this.fromBalance,
    this.billsBefore,
    this.incomeBefore,
    this.lowestBalance,
    this.left,
    this.cards = const [],
  });

  /// Null for a kind this phone does not know.
  static Tip? fromJson(JsonMap json, String currency) {
    final kind = TipKind.fromWire(json.string('kind'));
    if (kind == null) return null;
    Money? money(String field) {
      final wire = json.stringOrNull(field);
      return wire == null ? null : wireMoney(wire, currency, field);
    }

    final due = json.stringOrNull('dueDate');
    final days = json['days'];
    return Tip(
      key: json.string('key'),
      kind: kind,
      accountId: json.stringOrNull('accountId'),
      accountName: json.stringOrNull('accountName'),
      fromAccountId: json.stringOrNull('fromAccountId'),
      fromAccountName: json.stringOrNull('fromAccountName'),
      amount: money('amount'),
      dueDate: due == null ? null : CalendarDate.parse(due),
      interest: money('interest'),
      apr: json.stringOrNull('apr'),
      days: days is int ? days : null,
      fromBalance: money('fromBalance'),
      billsBefore: money('billsBefore'),
      incomeBefore: money('incomeBefore'),
      lowestBalance: money('lowestBalance'),
      left: money('left'),
      cards: [
        for (final share in json.objects('cards'))
          CardShare(
            accountId: share.string('accountId'),
            accountName: share.string('accountName'),
            amount: wireMoney(share.string('amount'), currency, 'amount'),
          ),
      ],
    );
  }

  final String key;
  final TipKind kind;
  final String? accountId;
  final String? accountName;
  final String? fromAccountId;
  final String? fromAccountName;
  final Money? amount;
  final CalendarDate? dueDate;
  final Money? interest;

  /// The card's APR, a percentage, as the server sent it.
  final String? apr;
  final int? days;
  final Money? fromBalance;
  final Money? billsBefore;
  final Money? incomeBefore;
  final Money? lowestBalance;
  final Money? left;
  final List<CardShare> cards;

  /// Whether this tip is about [cardId], for the card's own page.
  bool concerns(String cardId) =>
      accountId == cardId || cards.any((share) => share.accountId == cardId);
}

/// A month's Over by and the tips that apply now.
final class MoneyAdvice {
  const MoneyAdvice({
    required this.period,
    required this.currency,
    required this.overBy,
    required this.tips,
  });

  factory MoneyAdvice.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final over = json.objectOrNull('overBy');
    return MoneyAdvice(
      period: json.string('period'),
      currency: currency,
      overBy: over == null ? null : OverBy.fromJson(over, currency),
      tips: [for (final tip in json.objects('tips')) ?Tip.fromJson(tip, currency)],
    );
  }

  final String period;
  final String currency;

  /// Null when the month is not over.
  final OverBy? overBy;

  /// The current month's tips the household has not dismissed, of the kinds this phone knows.
  final List<Tip> tips;

  /// The Over by line for one account, or null.
  OverByLine? lineFor(String accountId) {
    for (final line in overBy?.accounts ?? const <OverByLine>[]) {
      if (line.accountId == accountId) return line;
    }
    return null;
  }
}
