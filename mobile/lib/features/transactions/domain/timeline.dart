import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart' show BankQuestions;
import 'package:nightjar/features/bank/domain/bank.dart' show BankQuestion;
import 'package:nightjar/features/bank/domain/bank_pairs.dart';
import 'package:nightjar/features/bills/data/statement_names.dart'
    show BillAsk, BillMark, BillMatchInbox;
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/shared/widgets/bo_icons.g.dart';
import 'package:nightjar/shared/widgets/status_chip.dart' show ChipTone;

/// The redesigned ledger's rules, the web's `timeline.ts` in Dart (transactions.md, *Redesign
/// (A)*): one chip per row, rows grouped by day, and a transfer whose two legs are both on the page
/// drawn as one row.

/// What the *Needs you* reads say about rows on this page, joined by transaction id.
final class RowSignals {
  const RowSignals({
    this.billAsks = const {},
    this.sameOne = const {},
    this.pairQuestions = const {},
    this.waiting = const {},
    this.waitingForCard = const {},
    this.askFrom = const {},
    this.matched = const {},
  });

  /// Joins the three reads; any may be absent (an older server, or offline with nothing cached).
  factory RowSignals.from(
    BillMatchInbox? inbox,
    BankQuestions? questions,
    BankPairOverview? pairs,
  ) {
    return RowSignals(
      billAsks: {
        for (final ask in inbox?.asks ?? const <BillAsk>[])
          if (ask.transactionId case final String id)
            id: ask.choices.length == 1 ? ask.choices.single.billName : null,
      },
      sameOne: {
        for (final question in questions?.content ?? const <BankQuestion>[]) ...[
          ?question.bankRowId,
          ?question.match?.transactionId,
        ],
      },
      pairQuestions: {
        for (final q in pairs?.questions ?? const <BankPairQuestion>[]) q.row.transactionId,
      },
      waiting: pairs?.waitingIds ?? const {},
      waitingForCard: pairs?.waitingForCardIds ?? const {},
      askFrom: pairs?.waitingAskFrom ?? const {},
      matched: {
        for (final mark in inbox?.marked ?? const <BillMark>[]) ?mark.transactionId,
        for (final pair in pairs?.paired ?? const <BankPairNotice>[]) ...[
          pair.from.transactionId,
          pair.to.transactionId,
        ],
      },
    );
  }

  /// `GET /api/bill-matches` asks: the bill named when there is one choice, else null.
  final Map<String, String?> billAsks;

  /// `GET /api/bank-matches`: the rows a "same one?" question is about.
  final Set<String> sameOne;

  /// `GET /api/bank-pairs` questions: "Which account paid this?".
  final Set<String> pairQuestions;

  /// `GET /api/bank-pairs` card payments still waiting for the bank's side.
  final Set<String> waiting;

  /// `GET /api/bank-pairs` bank rows paying a linked card, waiting for the card's side (2026-12-30).
  final Set<String> waitingForCard;

  /// The day each waiting card payment is asked about if nothing matches it (`askFrom`).
  final Map<String, CalendarDate> askFrom;

  /// Marked by a statement name, or paired by the matcher: "Matched by Nightjar Budget".
  final Set<String> matched;
}

enum ChipKind {
  isItBill,
  whichBill,
  alreadyTyped,
  whichAccount,
  waiting,
  waitingForCard,
  needsCategory,
  paidBill,
  envelope,
  received,
  paidDebt,
  setAside,

  /// A set-aside into a bill's savings (#212): "Saved for Car insurance".
  savedFor,
  split,
  movedTo,
  cameFrom;

  /// The icon beside the words: the tone's own, except for the four that say what kind of thing.
  BoIcons? get icon => switch (this) {
    needsCategory => BoIcons.tag,
    envelope => BoIcons.jar,
    split => BoIcons.split,
    setAside || savedFor || movedTo || cameFrom => BoIcons.target,
    _ => null,
  };

  ChipTone get tone => switch (this) {
    isItBill || whichBill || alreadyTyped || whichAccount || needsCategory => ChipTone.accent,
    waiting || waitingForCard => ChipTone.warning,
    paidBill || received || paidDebt => ChipTone.positive,
    envelope || setAside || savedFor || split || movedTo || cameFrom => ChipTone.brand,
  };
}

final class RowChip {
  const RowChip(this.kind, {this.name, this.more = 0});

  final ChipKind kind;

  /// The bill, envelope, paycheck, debt, goal or investment named; a split's first two categories.
  final String? name;

  /// How many more categories a split has than it names.
  final int more;
}

/// How many line categories a split chip names before it says "+N".
const _splitNamesShown = 2;

/// The one chip a row carries: the first rung that applies, or null (the category then leads the
/// meta line). A question about the row, then waiting for the bank, then needs a category, then what
/// it fulfils.
RowChip? rowChip(Transaction row, RowSignals signals) {
  if (signals.billAsks.containsKey(row.id)) {
    final bill = signals.billAsks[row.id];
    return bill == null
        ? const RowChip(ChipKind.whichBill)
        : RowChip(ChipKind.isItBill, name: bill);
  }
  if (signals.sameOne.contains(row.id)) return const RowChip(ChipKind.alreadyTyped);
  if (signals.pairQuestions.contains(row.id)) return const RowChip(ChipKind.whichAccount);
  if (signals.waiting.contains(row.id)) return const RowChip(ChipKind.waiting);
  if (signals.waitingForCard.contains(row.id)) return const RowChip(ChipKind.waitingForCard);
  if (!row.transfer &&
      !row.balanceCorrection &&
      row.investment == null &&
      !row.isSplit &&
      row.categoryId == null) {
    return const RowChip(ChipKind.needsCategory);
  }
  if (row.bill case final BillChip bill) return RowChip(ChipKind.paidBill, name: bill.name);
  if (row.envelope case final EnvelopeChip envelope) {
    return RowChip(ChipKind.envelope, name: envelope.name);
  }
  if (row.income case final IncomeChip paycheck) {
    return RowChip(ChipKind.received, name: paycheck.name);
  }
  if (row.debtPayment case final DebtChip debt) return RowChip(ChipKind.paidDebt, name: debt.name);
  if (row.savedForName case final String bill) return RowChip(ChipKind.savedFor, name: bill);
  if (row.goalName case final String goal) return RowChip(ChipKind.setAside, name: goal);
  if (row.isSplit) {
    final names = <String>[];
    for (final line in row.splits) {
      if (line.categoryName case final String name when !names.contains(name)) names.add(name);
    }
    return RowChip(
      ChipKind.split,
      name: names.take(_splitNamesShown).join(', '),
      more: names.length > _splitNamesShown ? names.length - _splitNamesShown : 0,
    );
  }
  if (row.investment case final InvestmentChip moved) {
    return RowChip(moved.contribution ? ChipKind.movedTo : ChipKind.cameFrom, name: moved.name);
  }
  return null;
}

/// One line of the timeline: an ordinary row, or a transfer with both legs on the page.
sealed class TimelineItem {
  const TimelineItem();

  /// The row a tap opens: the leg itself, or a collapsed transfer's money-out leg.
  Transaction get opens;
}

final class RowItem extends TimelineItem {
  const RowItem(this.row);

  final Transaction row;

  @override
  Transaction get opens => row;
}

final class TransferItem extends TimelineItem {
  const TransferItem(this.out, this.into);

  final Transaction out;
  final Transaction into;

  @override
  Transaction get opens => out;
}

final class TimelineDay {
  const TimelineDay(this.date, this.items);

  final CalendarDate date;
  final List<TimelineItem> items;
}

/// The page's rows under their days, in the order the server sent them (newest first). With
/// [collapse], the two legs of a transfer that are both on the page become one item where the first
/// of them was; a leg whose partner is elsewhere stays a row of its own.
List<TimelineDay> timelineDays(List<Transaction> rows, {required bool collapse}) {
  final legs = <String, List<Transaction>>{};
  if (collapse) {
    for (final row in rows) {
      if (row.actionableTransferId case final String group) {
        legs.putIfAbsent(group, () => []).add(row);
      }
    }
  }
  final days = <TimelineDay>[];
  final placed = <String>{};
  for (final row in rows) {
    final group = row.actionableTransferId;
    final pair = group == null ? null : legs[group];
    final TimelineItem item;
    if (pair != null && pair.length == 2) {
      if (!placed.add(group!)) continue;
      final out = pair.firstWhere((leg) => leg.outgoing, orElse: () => pair.first);
      item = TransferItem(out, pair.firstWhere((leg) => !identical(leg, out)));
    } else {
      item = RowItem(row);
    }
    if (days.isNotEmpty && days.last.date == row.date) {
      days.last.items.add(item);
    } else {
      days.add(TimelineDay(row.date, [item]));
    }
  }
  return days;
}
