import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/splits_shape.dart';

/// Splits and tags in the model and the bodies (transactions.md rules 12–23, API changes): what a
/// row says, and what is sent — **only what the person used**, since a server a release behind
/// refuses a property it does not know.
void main() {
  final split = Transaction.fromJson(splitRow());
  final plain = Transaction.fromJson(plainRow());

  TransactionForm form({
    String amount = '120.00',
    Direction direction = Direction.out,
    String? category,
    List<SplitForm>? splits,
    List<String>? tags,
    String payee = 'Harbour Hardware',
  }) => TransactionForm(
    accountId: 'acc-0001',
    date: CalendarDate.parse('2026-08-20'),
    direction: direction,
    amount: ValidAmount(amount),
    payeeName: payee,
    categoryId: category,
    splits: splits,
    tags: tags,
  );

  SplitForm line(String amount, [String? category]) =>
      SplitForm(amount: ValidAmount(amount), categoryId: category);

  group('the row', () {
    test('a server older than #96 sends neither field: not split, no tags', () {
      final older = Map<String, Object?>.from(plainRow())
        ..remove('splits')
        ..remove('tags');
      final t = Transaction.fromJson(older);

      expect(t.splits, isEmpty);
      expect(t.tags, isEmpty);
      expect(t.isSplit, isFalse);
      expect(t.needsCategory, isFalse);
      expect(Transaction.fromJson({...older, 'categoryId': null}).needsCategory, isTrue);
    });

    test('null lists read as empty too', () {
      final t = Transaction.fromJson({...plainRow(), 'splits': null, 'tags': null});
      expect(t.splits, isEmpty);
      expect(t.tags, isEmpty);
    });

    test('a split reads its lines in order, signed, and its tags', () {
      expect(split.isSplit, isTrue);
      expect(split.categoryId, isNull);
      expect([for (final l in split.splits) l.categoryName], ['Groceries', 'Home', 'Pharmacy']);
      expect(split.splits.first.amount, Decimal.parse('-70'));
      expect(split.splits.last.categoryParentName, 'Health');
      expect([for (final t in split.tags) t.name], ['vacation-2027']);
    });

    test('a split with every line filed needs no category, though the row has none', () {
      expect(split.needsCategory, isFalse);
    });

    test('a split with a line that has none needs a category', () {
      final t = Transaction.fromJson(
        splitRow(
          lines: [
            splitLine('a', 'cat-0006', 'Groceries', '-100.0000'),
            splitLine('b', null, null, '-20.0000'),
          ],
        ),
      );
      expect(t.needsCategory, isTrue);
    });

    test('a split is never put in an envelope', () {
      expect(split.canPutInEnvelope('USD'), isFalse);
      expect(plain.canPutInEnvelope('USD'), isTrue);
    });

    test('what can be split: not a transfer, a correction, or a row in an envelope', () {
      expect(plain.canSplit, isTrue);
      expect(Transaction.fromJson({...plainRow(), 'transfer': true}).canSplit, isFalse);
      expect(Transaction.fromJson({...plainRow(), 'balanceCorrection': true}).canSplit, isFalse);
      expect(
        Transaction.fromJson({
          ...plainRow(),
          'envelope': {
            'envelopeId': 'env-1',
            'entryId': 'entry-1',
            'name': 'Groceries',
            'period': '2026-08',
          },
        }).canSplit,
        isFalse,
      );
    });

    test('a split line that is not an amount the API sends is refused, not guessed', () {
      expect(
        () => Transaction.fromJson(splitRow(lines: [splitLine('a', null, null, '1e3')])),
        throwsFormatException,
      );
    });
  });

  group('a new transaction', () {
    test('sends neither splits nor tags when neither was used', () {
      final body = createTransactionBody(form(category: 'cat-0006', tags: const []));
      expect(body.containsKey('splits'), isFalse);
      expect(body.containsKey('tags'), isFalse);
      expect(body['categoryId'], 'cat-0006');
    });

    test('a form with no tags field (an older server) sends no tags', () {
      expect(createTransactionBody(form()).containsKey('tags'), isFalse);
    });

    test('a split sends its lines signed with the direction, and never a categoryId', () {
      final body = createTransactionBody(
        form(category: 'cat-0006', splits: [line('70', 'cat-0006'), line('50')]),
      );
      expect(body.containsKey('categoryId'), isFalse);
      expect(body['splits'], [
        {'categoryId': 'cat-0006', 'amount': '-70'},
        {'amount': '-50'},
      ]);
    });

    test('money in: the lines are unsigned too', () {
      final body = createTransactionBody(
        form(direction: Direction.into, splits: [line('60.5'), line('59.5')]),
      );
      expect(body['splits'], [
        {'amount': '60.5'},
        {'amount': '59.5'},
      ]);
    });

    test('tags are sent by name', () {
      final body = createTransactionBody(form(tags: ['trip', 'reimbursable']));
      expect(body['tags'], ['trip', 'reimbursable']);
    });
  });

  group('an edit', () {
    test('an untouched split row sends nothing: not its lines, not its tags', () {
      final patch = transactionPatch(split, TransactionForm.of(split));
      expect(patchIsEmpty(patch), isTrue, reason: '$patch');
    });

    test('a changed line sends every line, and no category', () {
      final patch = transactionPatch(
        split,
        form(splits: [line('70', 'cat-0006'), line('50', 'gen-0010')], tags: ['vacation-2027']),
      );
      expect(patch, {
        'version': 3,
        'splits': [
          {'categoryId': 'cat-0006', 'amount': '-70'},
          {'categoryId': 'gen-0010', 'amount': '-50'},
        ],
      });
    });

    test('a new amount on a split row carries its lines, even unchanged ones (rule 16)', () {
      final same = TransactionForm.of(split);
      final patch = transactionPatch(
        split,
        form(
          amount: '120.01',
          splits: [line('70.01', 'cat-0006'), line('30', 'gen-0010'), line('20', 'gen-0014')],
          tags: same.tags,
        ),
      );
      expect(patch['amount'], '-120.01');
      expect(patch['splits'], hasLength(3));
    });

    test('lines with the same amounts at another scale are no change', () {
      final patch = transactionPatch(
        split,
        form(
          splits: [line('70.00', 'cat-0006'), line('30.0', 'gen-0010'), line('20', 'gen-0014')],
          tags: ['vacation-2027'],
        ),
      );
      expect(patchIsEmpty(patch), isTrue, reason: '$patch');
    });

    test("Don't split sends splits: null with the category to return to (rule 17)", () {
      final patch = transactionPatch(split, form(category: 'cat-0006', tags: ['vacation-2027']));
      expect(patch, {'version': 3, 'splits': null, 'categoryId': 'cat-0006'});
    });

    test("Don't split to Needs a category sends no category", () {
      final patch = transactionPatch(split, form(tags: ['vacation-2027']));
      expect(patch, {'version': 3, 'splits': null});
    });

    test('splitting an unsplit row sends the lines and leaves the category to the server', () {
      final patch = transactionPatch(
        plain,
        form(
          amount: '42.50',
          payee: 'Corner Shop',
          splits: [line('40', 'cat-0006'), line('2.5')],
          tags: const [],
        ),
      );
      expect(patch, {
        'version': 1,
        'splits': [
          {'categoryId': 'cat-0006', 'amount': '-40'},
          {'amount': '-2.5'},
        ],
      });
    });

    test('an unsplit row edited as before never sends splits', () {
      final patch = transactionPatch(
        plain,
        form(amount: '42.50', payee: 'Corner Shop', category: 'gen-0010', tags: []),
      );
      expect(patch, {'version': 1, 'categoryId': 'gen-0010'});
    });

    test('tags go only when changed, in any order, and [] clears them', () {
      expect(transactionPatch(split, form(splits: _lines, tags: ['vacation-2027'])).length, 1);
      expect(transactionPatch(split, form(splits: _lines, tags: ['trip']))['tags'], ['trip']);
      expect(transactionPatch(split, form(splits: _lines, tags: const []))['tags'], isEmpty);
      expect(transactionPatch(split, form(splits: _lines)).containsKey('tags'), isFalse);
    });
  });

  group('Left to split', () {
    test('is the amount less the lines, exactly, in decimals', () {
      expect(splitRemainder('100.10', ['33.33', '66.77']), Decimal.zero);
      expect(splitRemainder('0.3', ['0.1', '0.2']), Decimal.zero, reason: 'never 5.5e-17');
      expect(splitRemainder('100', ['60']), Decimal.parse('40'));
    });

    test('goes negative when the lines come to more', () {
      expect(splitRemainder('100', ['60', '45.5']), Decimal.parse('-5.5'));
    });

    test('a typed minus on the amount is its direction, not its size', () {
      expect(splitRemainder('-100', ['100']), Decimal.zero);
    });

    test('is unknown until the amount and every line are amounts', () {
      expect(splitRemainder('', ['1']), isNull);
      expect(splitRemainder('100', ['', '3']), isNull);
      expect(splitRemainder('100', ['1.23456']), isNull, reason: 'four places at most');
      expect(splitRemainder('100', ['-5']), isNull, reason: 'a line is typed unsigned');
    });

    test('holds at the largest amounts the API takes', () {
      expect(
        splitRemainder('999999999999999.9999', ['999999999999999.9998', '0.0001']),
        Decimal.zero,
      );
    });
  });

  group('tag names', () {
    test('are trimmed, split on commas, and a second copy in another case is dropped', () {
      expect(addTagNames(['Trip'], ' trip , reimbursable,, '), ['Trip', 'reimbursable']);
    });

    test('a name past 40 characters is not added', () {
      expect(addTagNames(const [], 'x' * 41), isEmpty);
      expect(addTagNames(const [], 'x' * 40), ['x' * 40]);
    });
  });

  group('the ledger', () {
    test('asks for a tag, and counts it as a filter', () {
      const query = LedgerQuery(tagId: 'tag-1');
      expect(query.filtered, isTrue);
      expect(query.toQuery()['tagId'], 'tag-1');
      expect(const LedgerQuery().toQuery().containsKey('tagId'), isFalse);
      expect(query.copyWith(tagId: () => null).tagId, isNull);
      expect(query, isNot(const LedgerQuery()));
    });

    Map<String, Object?> page({Object? total, Object? currency}) => {
      'content': <Object?>[],
      'page': 0,
      'size': 50,
      'totalElements': 0,
      'totalPages': 0,
      'pageTotal': null,
      'pageTotalCurrency': null,
      'tagTotal': total,
      'tagTotalCurrency': currency,
    };

    test("reads the tag's total in its currency", () {
      expect(
        Ledger.fromJson(page(total: '-123.4500', currency: 'USD')).tagTotal,
        Money.fromWire('-123.4500', 'USD'),
      );
    });

    test('mixed currencies are no total, never a converted one', () {
      expect(Ledger.fromJson(page()).tagTotal, isNull);
      expect(Ledger.fromJson(page(total: '10.0000')).tagTotal, isNull);
    });

    test('an older server has no tag total at all', () {
      final older = page()
        ..remove('tagTotal')
        ..remove('tagTotalCurrency');
      expect(Ledger.fromJson(older).tagTotal, isNull);
    });
  });
}

final List<SplitForm> _lines = [
  const SplitForm(amount: ValidAmount('70'), categoryId: 'cat-0006'),
  const SplitForm(amount: ValidAmount('30'), categoryId: 'gen-0010'),
  const SplitForm(amount: ValidAmount('20'), categoryId: 'gen-0014'),
];
