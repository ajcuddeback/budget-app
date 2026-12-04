import 'dart:typed_data';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/import/domain/import.dart';
import 'package:budget_owl/features/import/domain/import_answers.dart';
import 'package:budget_owl/features/import/domain/import_questions.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/import_questions_shape.dart';

/// The questions' rules as pure functions, as the web's `import-answers.spec.ts` pins them
/// (file-import.md rule 13, "As built (web)"): which rows are asked, what is sent, and the split's
/// exact arithmetic.
void main() {
  const usd = 'USD';

  LikelyMatch match({bool offered = true}) => LikelyMatch(
    transactionId: 't-1',
    date: CalendarDate.parse('2026-08-04'),
    amount: Money.fromWire('-4.5000', usd),
    sameOffered: offered,
    adoptsDate: true,
  );

  Attention likely(int row, {bool offered = true}) => Attention(
    row: row,
    kind: AttentionKind.suspected,
    likelyMatch: match(offered: offered),
  );

  CardPaymentRow cardRow(int row, {String amount = '-300.0000', String? suggested}) =>
      CardPaymentRow.fromJson(bankCardRow(row: row, amount: amount, suggested: suggested), usd);

  const a = SplitPart(cardAccountId: 'acc-a', amount: '');

  group('Same one', () {
    test('only suspected rows that name a recorded row are asked, and Skip is the default', () {
      const plain = Attention(row: 1, kind: AttentionKind.suspected);
      const duplicate = Attention(row: 4, kind: AttentionKind.duplicate);
      final attention = [plain, likely(2), likely(3), duplicate];

      expect(likelyRows(attention).map((r) => r.row), [2, 3]);
      expect(answersFor(attention, {3: SameOne.newOne}), [
        {'row': 2, 'sameOne': 'SKIP'},
        {'row': 3, 'sameOne': 'NEW'},
      ]);
      expect(newOnesCount(attention, {3: SameOne.newOne, 2: SameOne.same}), 1);
    });

    test('a likely match is never also a tick-box row', () {
      final attention = [const Attention(row: 1, kind: AttentionKind.suspected), likely(2)];

      expect(suspectedRows(attention), [1]);
      expect(decisionsFor(attention, {1, 2}, includeAll: false).overrides, [
        (row: 1, include: true),
      ]);
      expect(rowsToImport(0, attention, {1, 2}), 1);
    });

    test('Same one is never sent for a row the server did not offer it for', () {
      final item = likely(2, offered: false);

      expect(effectiveAnswer(item, {2: SameOne.same}), SameOne.skip);
      expect(effectiveAnswer(item, {2: SameOne.newOne}), SameOne.newOne);
      expect(answersFor([item], {2: SameOne.same}), [
        {'row': 2, 'sameOne': 'SKIP'},
      ]);
    });
  });

  group('which card questions are asked', () {
    test('a likely match not written as a new row is not asked a card question', () {
      final attention = [likely(2)];
      final rows = [cardRow(2), cardRow(3)];

      expect(activeCardRows(rows, attention, {}).map((r) => r.row), [3]);
      expect(activeCardRows(rows, attention, {2: SameOne.same}).map((r) => r.row), [3]);
      expect(activeCardRows(rows, attention, {2: SameOne.newOne}).map((r) => r.row), [2, 3]);
    });

    test('the suggestion is the choice until the person chooses, and a card side has none', () {
      final suggested = cardRow(3, suggested: 'acc-travel-card');
      final card = CardPaymentRow.fromJson(cardSideRow(row: 4, amount: '300.0000'), usd);

      expect(effectiveChoices([suggested, card], {}).keys, [3]);
      final choice = effectiveChoices([suggested], {})[3]! as CardPick;
      expect(choice.cardAccountId, 'acc-travel-card');
      expect(choice.pair, isFalse);
      expect(effectiveChoices([suggested], {3: const NotCard()})[3], isA<NotCard>());
    });

    test('a suggestion naming a card the question did not list is no suggestion', () {
      final row = CardPaymentRow.fromJson(
        bankCardRow(row: 3, amount: '-5', suggested: 'acc-elsewhere'),
        usd,
      );

      expect(suggestedChoice(row.cardPayment), isNull);
    });
  });

  group('the split', () {
    Money row(String amount) => Money.fromWire(amount, usd);
    SplitPart part(String card, String amount) => SplitPart(cardAccountId: card, amount: amount);

    test('the left to assign is exact, with the row signed or not', () {
      final summary = splitSummary(row('-0.3000'), [part('a', '0.1'), part('b', '0.2')]);

      expect(summary.exact, isTrue);
      expect(summary.remaining.amount.toString(), '0');
      expect(
        splitSummary(row('300'), [part('a', '100.05'), part('b', '')]).remaining.amount.toString(),
        '199.95',
      );
      expect(
        splitSummary(row('300'), [part('a', '200'), part('b', '150')]).remaining.amount.toString(),
        '-50',
      );
    });

    test('a 19-digit sum is not rounded', () {
      final summary = splitSummary(row('999999999999999.9999'), [
        part('a', '999999999999999'),
        part('b', '0.9999'),
      ]);

      expect(summary.exact, isTrue);
      expect(
        splitSummary(row('999999999999999.9999'), [
          part('a', '999999999999999'),
          part('b', '0.9998'),
        ]).exact,
        isFalse,
      );
    });

    test('two to five different cards, every part a positive decimal', () {
      expect(
        splitSummary(row('10'), [part('a', '10')]).exact,
        isFalse,
        reason: 'one is not a split',
      );
      expect(
        splitSummary(row('10'), [
          part('a', '2'),
          part('b', '2'),
          part('c', '2'),
          part('d', '2'),
          part('e', '1'),
          part('f', '1'),
        ]).exact,
        isFalse,
        reason: 'six is too many',
      );
      expect(
        splitSummary(row('10'), [
          part('a', '2'),
          part('b', '2'),
          part('c', '2'),
          part('d', '2'),
          part('e', '2'),
        ]).exact,
        isTrue,
      );
      expect(splitSummary(row('10'), [part('a', '5'), part('a', '5')]).exact, isFalse);
      expect(splitSummary(row('10'), [part('', '5'), part('b', '5')]).exact, isFalse);
      expect(splitSummary(row('10'), [part('a', '10'), part('b', '0')]).exact, isFalse);
      expect(splitSummary(row('10'), [part('a', '5 '), part('b', ' 5')]).exact, isTrue);
    });

    test('what a part may be', () {
      for (final good in ['1', '0.5', '12.3456', '999999999999999', ' 7 ']) {
        expect(validPartAmount(good), isTrue, reason: good);
      }
      for (final bad in [
        '',
        '0',
        '0.0',
        '-1',
        '+1',
        '1.',
        '.5',
        '1.23456',
        '1,5',
        '1e3',
        'x',
        '1000000000000000',
      ]) {
        expect(validPartAmount(bad), isFalse, reason: '"$bad"');
      }
    });

    test('what stops the commit', () {
      final bank = cardRow(3);
      final side = CardPaymentRow.fromJson(cardSideRow(row: 4, amount: '300.0000'), usd);

      expect(choiceProblem(bank, null), ChoiceProblem.unanswered);
      expect(choiceProblem(side, null), isNull, reason: 'a card statement defaults to No');
      expect(choiceProblem(bank, const NotCard()), isNull);
      expect(choiceProblem(bank, const SplitChoice([a, a])), ChoiceProblem.split);
      expect(
        unresolvedCount(
          [bank, side],
          {
            3: SplitChoice([part('a', '1'), part('b', '2')]),
          },
        ),
        1, // the split that does not add up; the card side has no problem
      );
      expect(unresolvedCount([bank, side], {3: const NotCard()}), 0);
    });
  });

  group('what is sent', () {
    test('every kind has the wire form the server reads', () {
      final rows = [
        for (final n in [1, 2, 3, 4, 5]) cardRow(n),
      ];
      final sent = cardPaymentsFor(rows, {
        1: const CardPick('acc-a', pair: false),
        2: const CardPick('acc-b', pair: true),
        3: const SplitChoice([
          SplitPart(cardAccountId: 'acc-a', amount: ' 100 '),
          SplitPart(cardAccountId: 'acc-b', amount: '200.5'),
        ]),
        4: const NotCard(),
        5: const PairChoice(),
      });

      expect(sent, [
        {'row': 1, 'kind': 'CARD', 'cardAccountId': 'acc-a'},
        {'row': 2, 'kind': 'PAIR', 'cardAccountId': 'acc-b'},
        {
          'row': 3,
          'kind': 'SPLIT',
          'parts': [
            {'cardAccountId': 'acc-a', 'amount': '100'},
            {'cardAccountId': 'acc-b', 'amount': '200.5'},
          ],
        },
        {'row': 4, 'kind': 'NOT_CARD'},
        {'row': 5, 'kind': 'PAIR'},
      ]);
    });

    test('a row with no choice sends nothing, and an answer for a row not asked is dropped', () {
      expect(cardPaymentsFor([cardRow(1)], {}), isEmpty);
      expect(cardPaymentsFor([cardRow(1)], {9: const NotCard()}), isEmpty);
    });

    test('answers and cardPayments ride only when there are some', () {
      final previewed = previewRequest(
        accountId: 'acc-1',
        format: ImportFormat.ofx,
        file: ChosenFile(Uint8List.fromList([0x4f])),
      );
      final plain = commitRequestFor(
        previewed,
        'd' * 64,
        const Decisions(includeAll: false),
        saveMapping: false,
      );
      final asked = commitRequestFor(
        previewed,
        'd' * 64,
        const Decisions(includeAll: false).withAnswers(
          answers: [
            {'row': 2, 'sameOne': 'NEW'},
          ],
          cardPayments: [
            {'row': 3, 'kind': 'NOT_CARD'},
          ],
        ),
        saveMapping: false,
      );

      expect(plain.containsKey('answers'), isFalse);
      expect(plain.containsKey('cardPayments'), isFalse);
      expect(asked['answers'], [
        {'row': 2, 'sameOne': 'NEW'},
      ]);
      expect(asked['cardPayments'], [
        {'row': 3, 'kind': 'NOT_CARD'},
      ]);
    });
  });

  group('parsing', () {
    test('a preview from a server a release behind has no questions and still parses', () {
      final body = previewWith(olderServer: true)(
        '/api/imports/preview',
        recordedBody(state: 'ready', method: 'POST', path: '/api/imports/preview'),
      )!;

      final preview = ImportPreview.fromJson(body as JsonMap);

      expect(preview.cardPayments, isEmpty);
      expect(preview.cardPaymentsTruncated, isFalse);
      expect(preview.attention.single.likelyMatch, isNull);
    });

    test('a preview with the questions parses them, amounts as money and never a double', () {
      final body =
          previewWith(
            cardPayments: [bankCardRow(row: 3, amount: '-300.0000', suggested: 'acc-visa')],
            truncated: true,
          )(
            '/api/imports/preview',
            recordedBody(state: 'ready', method: 'POST', path: '/api/imports/preview'),
          )!;

      final preview = ImportPreview.fromJson(body as JsonMap);

      final likelyMatch = preview.attention.single.likelyMatch!;
      expect(likelyMatch.sameOffered, isTrue);
      expect(likelyMatch.adoptsDate, isTrue);
      expect(likelyMatch.amount, Money.fromWire('-4.5', usd));
      expect(preview.cardPaymentsTruncated, isTrue);
      final question = preview.cardPayments.single.cardPayment;
      expect(question.side, CardSide.bank);
      expect(question.suggested, 'acc-visa');
      expect(question.cards.map((c) => c.accountId), ['acc-travel-card', 'acc-visa']);
      expect(question.cardById('acc-visa')!.pairWith!.date, CalendarDate.parse('2026-08-06'));
      expect(question.cardById('acc-travel-card')!.pairWith, isNull);
    });

    test('a batch carries adopted and card payment counts, and an older one has none', () {
      final body =
          recordedBody(state: 'ready', method: 'POST', path: '/api/imports')!
              as Map<String, Object?>;

      final older = ImportBatch.fromJson(
        {...body}
          ..remove('adopted')
          ..remove('cardPayments'),
      );
      final newer = ImportBatch.fromJson({...body, 'adopted': 2, 'cardPayments': 3});

      expect([older.adopted, older.cardPayments], [0, 0]);
      expect([newer.adopted, newer.cardPayments], [2, 3]);
    });

    test('an unknown side is refused rather than guessed at', () {
      expect(
        () => CardPaymentQuestion.fromJson(const {'side': 'ELSEWHERE', 'cards': <Object?>[]}),
        throwsA(isA<UnexpectedJson>()),
      );
    });

    test('a rule reads its text and moment', () {
      final rule = ImportCardRule.fromJson(const {
        'id': 'r-1',
        'cardAccountId': 'acc-a',
        'pattern': 'AMEX EPAYMENT',
        'createdAt': '2026-08-10T12:00:00Z',
      });

      expect(rule.pattern, 'AMEX EPAYMENT');
      expect(rule.createdAt, DateTime.utc(2026, 8, 10, 12));
    });
  });
}
