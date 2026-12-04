import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/import/domain/import.dart';
import 'package:budget_owl/features/import/domain/import_questions.dart';
import 'package:decimal/decimal.dart';
import 'package:meta/meta.dart';

/// The two per-row questions an import asks (file-import.md rule 13, #57 and #65), as pure
/// functions: the web's `import-answers.ts`.
///
/// **Nothing here computes money the server will trust.** The split's running total is the
/// person's own check that their parts add up, shown beside the field, and it is exact: [Decimal]
/// arithmetic on the typed strings, never a `double`. The server re-checks that the parts sum to
/// the row exactly and writes what it computes.

/// 2 to 5 cards (rule 13).
const int minSplitParts = 2;
const int maxSplitParts = 5;

/// What the person chose for a card question. No entry for a row means no answer yet.
@immutable
sealed class CardChoice {
  const CardChoice();
}

/// One card. [pair] is true when that card's own matching row is the same payment.
final class CardPick extends CardChoice {
  const CardPick(this.cardAccountId, {required this.pair});

  final String cardAccountId;
  final bool pair;
}

final class SplitChoice extends CardChoice {
  const SplitChoice(this.parts);

  final List<SplitPart> parts;
}

final class NotCard extends CardChoice {
  const NotCard();
}

/// On a card's own statement: yes, it is the same payment as the other account's row.
final class PairChoice extends CardChoice {
  const PairChoice();
}

@immutable
final class SplitPart {
  const SplitPart({required this.cardAccountId, required this.amount});

  final String cardAccountId;

  /// What the person typed. Validated before it is sent; never turned into a number but a
  /// [Decimal], and never a `double`.
  final String amount;

  SplitPart copyWith({String? cardAccountId, String? amount}) =>
      SplitPart(cardAccountId: cardAccountId ?? this.cardAccountId, amount: amount ?? this.amount);
}

/// The suspected rows that name the recorded row they resemble: asked Same one / New one / Skip.
List<Attention> likelyRows(List<Attention> attention) => [
  for (final item in attention)
    if (item.kind == AttentionKind.suspected && item.likelyMatch != null) item,
];

/// A row's effective answer: what was chosen, or Skip, and never Same one when it is not offered.
SameOne effectiveAnswer(Attention item, Map<int, SameOne> answers) {
  final chosen = answers[item.row] ?? SameOne.skip;
  return chosen == SameOne.same && item.likelyMatch?.sameOffered == false ? SameOne.skip : chosen;
}

/// Every likely match is answered explicitly (Skip included), so the older `INCLUDE` default can
/// never decide one.
List<Map<String, Object?>> answersFor(List<Attention> attention, Map<int, SameOne> answers) => [
  for (final item in likelyRows(attention))
    {'row': item.row, 'sameOne': effectiveAnswer(item, answers).wire},
];

/// How many likely matches will be written as new rows.
int newOnesCount(List<Attention> attention, Map<int, SameOne> answers) =>
    likelyRows(attention).where((item) => effectiveAnswer(item, answers) == SameOne.newOne).length;

/// The card questions to show: a likely match answered Same one or Skip is not written as a new
/// row, so a card question about it would count for nothing and is not asked.
List<CardPaymentRow> activeCardRows(
  List<CardPaymentRow> rows,
  List<Attention> attention,
  Map<int, SameOne> answers,
) {
  final likely = {for (final item in likelyRows(attention)) item.row: item};
  return [
    for (final row in rows)
      if (likely[row.row] case final item? when effectiveAnswer(item, answers) != SameOne.newOne)
        ...const <CardPaymentRow>[]
      else
        row,
  ];
}

/// The card the server suggested, pre-selected and never applied unseen; null if none.
CardChoice? suggestedChoice(CardPaymentQuestion question) {
  final suggested = question.suggested;
  if (question.side != CardSide.bank || suggested == null) return null;
  final card = question.cardById(suggested);
  return card == null ? null : CardPick(card.accountId, pair: card.pairWith != null);
}

/// What each row's choice is: the person's, else the server's suggestion, else none.
Map<int, CardChoice> effectiveChoices(List<CardPaymentRow> rows, Map<int, CardChoice> chosen) => {
  for (final row in rows) row.row: ?(chosen[row.row] ?? suggestedChoice(row.cardPayment)),
};

final RegExp _partAmount = RegExp(r'^\d{1,15}(\.\d{1,4})?$');

/// A part the server would accept: a positive decimal string with at most four decimals.
bool validPartAmount(String text) {
  final trimmed = text.trim();
  return _partAmount.hasMatch(trimmed) && Decimal.parse(trimmed) > Decimal.zero;
}

@immutable
final class SplitSummary {
  const SplitSummary({required this.remaining, required this.exact});

  /// What is left to give a card; negative when the parts are over.
  final Money remaining;

  /// Every part is a card and a valid amount, the cards differ, and the parts sum exactly.
  final bool exact;
}

/// The split's live check against the row's amount (its sign is the statement's, ignored here).
SplitSummary splitSummary(Money rowAmount, List<SplitPart> parts) {
  final counted = [
    for (final part in parts)
      if (validPartAmount(part.amount)) Decimal.parse(part.amount.trim()),
  ];
  final remaining = counted.fold(rowAmount.amount.abs(), (left, part) => left - part);
  final cards = {for (final part in parts) part.cardAccountId};
  final exact =
      parts.length >= minSplitParts &&
      parts.length <= maxSplitParts &&
      counted.length == parts.length &&
      !cards.contains('') &&
      cards.length == parts.length &&
      remaining == Decimal.zero;
  return SplitSummary(remaining: Money(remaining, rowAmount.currency), exact: exact);
}

enum ChoiceProblem { unanswered, split }

/// Why a row cannot be committed yet, or null. A card's own statement defaults to No.
ChoiceProblem? choiceProblem(CardPaymentRow row, CardChoice? choice) {
  if (choice == null) {
    return row.cardPayment.side == CardSide.bank ? ChoiceProblem.unanswered : null;
  }
  if (choice is SplitChoice) {
    return splitSummary(row.amount, choice.parts).exact ? null : ChoiceProblem.split;
  }
  return null;
}

/// How many questions still stop the commit.
int unresolvedCount(List<CardPaymentRow> rows, Map<int, CardChoice> choices) =>
    rows.where((row) => choiceProblem(row, choices[row.row]) != null).length;

/// The wire form. A card's own statement with no answer sends nothing: it imports as today.
List<Map<String, Object?>> cardPaymentsFor(
  List<CardPaymentRow> rows,
  Map<int, CardChoice> choices,
) => [
  for (final row in rows)
    if (choices[row.row] case final choice?)
      switch (choice) {
        CardPick(:final cardAccountId, :final pair) => {
          'row': row.row,
          'kind': pair ? 'PAIR' : 'CARD',
          'cardAccountId': cardAccountId,
        },
        SplitChoice(:final parts) => {
          'row': row.row,
          'kind': 'SPLIT',
          'parts': [
            for (final part in parts)
              {'cardAccountId': part.cardAccountId, 'amount': part.amount.trim()},
          ],
        },
        PairChoice() => {'row': row.row, 'kind': 'PAIR'},
        NotCard() => {'row': row.row, 'kind': 'NOT_CARD'},
      },
];
