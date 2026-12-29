import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';

/// *Needs you* (bank-connections.md, *Redesign (A)*): every question Nightjar Budget could not
/// settle, in one order, for the page and for Home's first three. Selection and counting only.

/// Every kind of question, in the order the page lists them and Home cuts to three.
enum NeedsYouKind {
  billAsk,
  cardExtra,
  claim,
  held,
  cardPayment,
  sameOne,
  pairQuestion,
  pairAsk,
  kept,
  suggestion,
  uncategorised,
}

/// How many of each kind are drawn.
typedef Shown = Map<NeedsYouKind, int>;

/// The first [limit] questions in [NeedsYouKind] order, counted per kind; every one when null.
Shown shownOf(Shown waiting, {int? limit}) {
  var left = limit;
  final shown = <NeedsYouKind, int>{};
  for (final kind in NeedsYouKind.values) {
    final all = waiting[kind] ?? 0;
    final take = left == null || all < left ? all : left;
    shown[kind] = take;
    if (left != null) left -= take;
  }
  return shown;
}

/// What each read brought, null where it has not landed or failed: that kind is then left out.
final class NeedsYouReads {
  const NeedsYouReads({
    this.bills,
    this.sameOne,
    this.pairs,
    this.kept = const [],
    this.suggestions = 0,
    this.uncategorised = 0,
  });

  final BillMatchInbox? bills;

  /// The "Same one?" questions listed, and how many the server holds.
  final ({int listed, int total})? sameOne;
  final ({int questions, int asks})? pairs;
  final List<KeptBill> kept;
  final int suggestions;

  /// How many rows have no category (`totalElements`).
  final int uncategorised;

  /// How many of each kind are listed.
  Shown get waiting => {
    NeedsYouKind.billAsk: bills?.asks.length ?? 0,
    NeedsYouKind.cardExtra: bills?.cardExtras.length ?? 0,
    NeedsYouKind.claim: bills?.claimAsks.length ?? 0,
    NeedsYouKind.held: bills?.heldAsks.length ?? 0,
    NeedsYouKind.cardPayment: bills?.cardPaymentAsks.length ?? 0,
    NeedsYouKind.sameOne: sameOne?.listed ?? 0,
    NeedsYouKind.pairQuestion: pairs?.questions ?? 0,
    NeedsYouKind.pairAsk: pairs?.asks ?? 0,
    NeedsYouKind.kept: kept.length,
    NeedsYouKind.suggestion: suggestions,
    NeedsYouKind.uncategorised: uncategorised > 0 ? 1 : 0,
  };

  /// The badge: one per question, the servers' totals where a list is paged, and one for the rows
  /// needing a category. A count of questions, never of money.
  int get count =>
      (bills?.waiting ?? 0) +
      (sameOne?.total ?? 0) +
      (pairs?.questions ?? 0) +
      (pairs?.asks ?? 0) +
      kept.length +
      suggestions +
      (uncategorised > 0 ? 1 : 0);
}

/// Kind 5: a due bill the bank will never settle, because it is paid from an account with no bank
/// link, or from none.
typedef KeptBill = ({
  Bill bill,
  BillOccurrence occurrence,

  /// The open account in the bill's currency "It's paid" records from; null opens Mark paid.
  Account? account,
});

/// How far ahead a bill kept by hand is asked about.
const int keptDaysAhead = 7;

/// `{billId}:{dueDate}`, the key *Not yet* is remembered under.
String keptKey(KeptBill item) => '${item.bill.id}:${item.occurrence.dueDate.iso}';

/// The bills kept by hand that are due: `DUE`, within the bill's dates, overdue or due from [today]
/// to [keptDaysAhead] days on, oldest first, then by name. A bill naming a linked account is the
/// statement matcher's to settle. A paid-from account not in [accounts] or archived counts as none.
/// [hidden] holds what *Not yet* hid, by [keptKey], with the day it was said: hidden that day only.
List<KeptBill> keptByHand(
  Iterable<BillsPage> pages,
  List<Account> accounts,
  CalendarDate today, {
  Map<String, String> hidden = const {},
}) {
  final last = CalendarDate.of(DateTime.utc(today.year, today.month, today.day + keptDaysAhead));
  final seen = <String>{};
  final items = <KeptBill>[];
  for (final page in pages) {
    for (final bill in page.content) {
      if (!bill.active || bill.ended) continue;
      final named = accounts
          .where((a) => a.id == bill.paidFromAccountId && !a.archived)
          .firstOrNull;
      if (named?.bank != null) continue;
      for (final o in bill.occurrences) {
        final due =
            o.status == OccurrenceStatus.due &&
            !o.beforeStart &&
            !o.afterEnd &&
            (o.overdue || (o.dueDate.compareTo(today) >= 0 && o.dueDate.compareTo(last) <= 0));
        if (!due) continue;
        final item = (
          bill: bill,
          occurrence: o,
          account: named != null && named.currency == bill.currency ? named : null,
        );
        if (hidden[keptKey(item)] == today.iso || !seen.add(keptKey(item))) continue;
        items.add(item);
      }
    }
  }
  return items..sort((a, b) {
    final byDate = a.occurrence.dueDate.compareTo(b.occurrence.dueDate);
    return byDate != 0 ? byDate : a.bill.name.compareTo(b.bill.name);
  });
}

/// Whether "It's paid" records in one tap: only from the bill's own account, and never for a debt's
/// bill, whose Mark paid sheet asks whether it pays the debt down or pays a card (#127).
bool keptOneTap(KeptBill item) => item.account != null && item.bill.debtId == null;

/// The one line under a question's answers saying what the primary tap moves.
sealed class AnswerNote {
  const AnswerNote();
}

/// "Marks {bill} paid with this charge. No new money is recorded."
final class BillMarkNote extends AnswerNote {
  const BillMarkNote(this.bill);

  final String bill;
}

final class BillChooseNote extends AnswerNote {
  const BillChooseNote();
}

final class NotThisBillNote extends AnswerNote {
  const NotThisBillNote();
}

final class CardExtraNote extends AnswerNote {
  const CardExtraNote();
}

final class ClaimNote extends AnswerNote {
  const ClaimNote(this.debt);

  final String debt;
}

final class HeldNote extends AnswerNote {
  const HeldNote(this.debt);

  final String debt;
}

/// [card] is null when there are several cards to choose from.
final class CardPaymentNote extends AnswerNote {
  const CardPaymentNote(this.card);

  final String? card;
}

final class SameOneNote extends AnswerNote {
  const SameOneNote();
}

final class PairNote extends AnswerNote {
  const PairNote();
}

final class OutsideNote extends AnswerNote {
  const OutsideNote();
}

/// "'It's paid' takes {amount} from {account}."
final class KeptPaidNote extends AnswerNote {
  const KeptPaidNote({required this.amount, required this.account});

  final Money amount;
  final String account;
}

/// "'It's paid' opens Mark paid, so you can say whether it pays down {debt}."
final class KeptDebtNote extends AnswerNote {
  const KeptDebtNote(this.debt);

  final String debt;
}

final class KeptChooseNote extends AnswerNote {
  const KeptChooseNote();
}

/// "Adding it plans {amount} {cadence}. No money moves."
final class SuggestionNote extends AnswerNote {
  const SuggestionNote(this.amount, this.cadence);

  final Money amount;

  /// `WEEKLY`, `FORTNIGHTLY`, `MONTHLY` or `YEARLY`.
  final String cadence;
}

/// A bill question's choices that can be marked paid: those with a date.
List<AskChoice> payableChoices(BillAsk ask) => [
  for (final choice in ask.choices)
    if (choice.dueDate != null) choice,
];

/// "Count the extra?" (#170) is asked only with one bill and a date to mark it paid on.
bool countsExtra(BillAsk ask) =>
    ask.countExtra != null && ask.reason == AskReason.outOfRange && payableChoices(ask).length == 1;

/// Both answers of "Count the extra?" mark the one bill paid; otherwise one payable bill is named,
/// several (or a nameless one) are "the bill you choose", and none leaves only *Not this bill*.
AnswerNote billAskNote(BillAsk ask) {
  final payable = payableChoices(ask);
  if (payable.isEmpty) return const NotThisBillNote();
  if (payable.length == 1 && payable.single.billName.isNotEmpty) {
    return BillMarkNote(payable.single.billName);
  }
  return const BillChooseNote();
}

AnswerNote cardPaymentNote(CardPaymentAsk ask) =>
    CardPaymentNote(ask.cards.length == 1 ? ask.cards.single.name : null);

AnswerNote keptNote(KeptBill item) => switch ((item.account, item.bill.debtId)) {
  (_, _?) => KeptDebtNote(item.bill.debtName ?? ''),
  (final account?, null) => KeptPaidNote(
    amount: item.bill.money(item.occurrence.expectedAmount),
    account: account.name,
  ),
  (null, null) => const KeptChooseNote(),
};

/// The footer's bank lines: whether bank connections are in use (one or more listed), the newest
/// check and the soonest next one. A failed read is "not in use".
({bool inUse, DateTime? last, DateTime? next}) bankChecks(List<BankConnection>? connections) {
  DateTime? last;
  DateTime? next;
  for (final c in connections ?? const <BankConnection>[]) {
    if (c.lastSyncAt case final at? when last == null || at.isAfter(last)) last = at;
    if (c.nextCheckAt case final at? when next == null || at.isBefore(next)) next = at;
  }
  return (inUse: connections?.isNotEmpty ?? false, last: last, next: next);
}
