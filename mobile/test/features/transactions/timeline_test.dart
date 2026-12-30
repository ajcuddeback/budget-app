import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/transactions/domain/timeline.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/shared/widgets/status_chip.dart' show ChipTone;

/// A ledger row as the server sends it, with [extra] laid over an ordinary filed purchase.
Transaction _row(String id, [Map<String, Object?> extra = const {}]) => Transaction.fromJson({
  'id': id,
  'accountId': 'acc-1',
  'accountName': 'Everyday Checking',
  'date': '2026-08-20',
  'amount': '-12.50',
  'currency': 'USD',
  'payeeName': 'Corner Market',
  'categoryId': 'cat-1',
  'categoryName': 'Groceries',
  'status': 'CLEARED',
  'transfer': false,
  'version': 0,
  ...extra,
});

const _none = RowSignals();

void main() {
  group('one chip per row, the first rung that applies (transactions.md)', () {
    test('1a. a bill-match ask with one choice names the bill', () {
      final chip = rowChip(_row('t1'), const RowSignals(billAsks: {'t1': 'Phone'}));
      expect(chip?.kind, ChipKind.isItBill);
      expect(chip?.name, 'Phone');
      expect(chip?.kind.tone, ChipTone.accent);
    });

    test('1b. a bill-match ask with several choices asks which bill', () {
      final chip = rowChip(_row('t1'), const RowSignals(billAsks: {'t1': null}));
      expect(chip?.kind, ChipKind.whichBill);
    });

    test('1c. a Same one? question outranks waiting and a missing category', () {
      final row = _row('t1', {'categoryId': null});
      final chip = rowChip(row, const RowSignals(sameOne: {'t1'}, waiting: {'t1'}));
      expect(chip?.kind, ChipKind.alreadyTyped);
    });

    test('1d. a pairing question asks which account paid', () {
      final chip = rowChip(_row('t1'), const RowSignals(pairQuestions: {'t1'}));
      expect(chip?.kind, ChipKind.whichAccount);
    });

    test("2b. a bank's card payment waiting for the card's side says so (2026-12-30)", () {
      final chip = rowChip(
        _row('t1', {'categoryId': null}),
        const RowSignals(waitingForCard: {'t1'}),
      );
      expect(chip?.kind, ChipKind.waitingForCard);
      expect(chip?.kind.tone, ChipTone.warning);
    });

    test('2. a card payment waiting for the bank says so, ahead of Needs a category', () {
      final chip = rowChip(_row('t1', {'categoryId': null}), const RowSignals(waiting: {'t1'}));
      expect(chip?.kind, ChipKind.waiting);
      expect(chip?.kind.tone, ChipTone.warning);
    });

    test('3. no category is Needs a category', () {
      expect(rowChip(_row('t1', {'categoryId': null}), _none)?.kind, ChipKind.needsCategory);
    });

    test('3. never for a transfer, a correction, an investment move or a split', () {
      final transfer = _row('t1', {'categoryId': null, 'transfer': true});
      final correction = _row('t2', {'categoryId': null, 'balanceCorrection': true});
      expect(rowChip(transfer, _none), isNull);
      expect(rowChip(correction, _none), isNull);
      final split = _row('t3', {
        'categoryId': null,
        'splits': [
          {'id': 's1', 'amount': '-5.00', 'categoryName': 'Groceries'},
          {'id': 's2', 'amount': '-7.50', 'categoryName': 'Household'},
        ],
      });
      expect(rowChip(split, _none)?.kind, ChipKind.split);
    });

    test('4. a paid bill', () {
      final chip = rowChip(
        _row('t1', {
          'bill': {'billId': 'b1', 'name': 'Cleaner', 'dueDate': '2026-08-20'},
        }),
        _none,
      );
      expect(chip?.kind, ChipKind.paidBill);
      expect(chip?.name, 'Cleaner');
      expect(chip?.kind.tone, ChipTone.positive);
    });

    test('4. an envelope', () {
      final chip = rowChip(
        _row('t1', {
          'envelope': {
            'envelopeId': 'e1',
            'entryId': 'x',
            'name': 'Groceries',
            'period': '2026-08',
          },
        }),
        _none,
      );
      expect(chip?.kind, ChipKind.envelope);
      expect(chip?.kind.tone, ChipTone.brand);
    });

    test('4. a paycheck received', () {
      final chip = rowChip(
        _row('t1', {
          'amount': '3200.00',
          'income': {'incomeSourceId': 'i1', 'name': 'Salary', 'payDate': '2026-08-20'},
        }),
        _none,
      );
      expect(chip?.kind, ChipKind.received);
    });

    test('4. a debt payment', () {
      final chip = rowChip(
        _row('t1', {
          'debtPayment': {'debtId': 'd1', 'name': 'Visa', 'paymentId': 'p1'},
        }),
        _none,
      );
      expect(chip?.kind, ChipKind.paidDebt);
      expect(chip?.name, 'Visa');
    });

    test('4. a goal set-aside', () {
      final chip = rowChip(
        _row('t1', {
          'goal': {'name': 'Japan'},
        }),
        _none,
      );
      expect(chip?.kind, ChipKind.setAside);
      expect(chip?.name, 'Japan');
    });

    test('4. a split names two categories, then how many more', () {
      final chip = rowChip(
        _row('t1', {
          'categoryId': null,
          'splits': [
            for (final (i, name) in ['Utilities', 'Transport', 'Fun', 'Utilities'].indexed)
              {'id': 's$i', 'amount': '-1.00', 'categoryName': name},
          ],
        }),
        _none,
      );
      expect(chip?.kind, ChipKind.split);
      expect(chip?.name, 'Utilities, Transport');
      expect(chip?.more, 1);
    });

    test('4. money moved to an investment, and money that came from one', () {
      Map<String, Object?> moved(String kind) => {
        'categoryId': null,
        'investment': {'assetId': 'a1', 'name': 'Brokerage', 'moveId': 'm1', 'kind': kind},
      };
      expect(rowChip(_row('t1', moved('CONTRIBUTION')), _none)?.kind, ChipKind.movedTo);
      expect(rowChip(_row('t2', moved('WITHDRAWAL')), _none)?.kind, ChipKind.cameFrom);
    });

    test('5. a filed row with nothing to say has no chip', () {
      expect(rowChip(_row('t1'), _none), isNull);
    });
  });

  group('the timeline', () {
    Transaction leg(String id, String date, String amount, String account) => _row(id, {
      'date': date,
      'amount': amount,
      'accountName': account,
      'transfer': true,
      'transferGroupId': 'g1',
      'categoryId': null,
    });

    test('groups rows by day, in the order the server sent them', () {
      final days = timelineDays([
        _row('a', {'date': '2026-08-20'}),
        _row('b', {'date': '2026-08-20'}),
        _row('c', {'date': '2026-08-18'}),
      ], collapse: true);
      expect(
        [for (final d in days) d.date],
        [CalendarDate(2026, 8, 20), CalendarDate(2026, 8, 18)],
      );
      expect(days.first.items, hasLength(2));
    });

    test('both legs of a transfer on the page are one item that opens the out leg', () {
      final days = timelineDays([
        leg('in', '2026-08-20', '500.00', 'Emergency Fund'),
        leg('out', '2026-08-20', '-500.00', 'Everyday Checking'),
      ], collapse: true);
      expect(days.single.items, hasLength(1));
      final item = days.single.items.single as TransferItem;
      expect(item.opens.id, 'out');
      expect(item.into.id, 'in');
    });

    test('filtered to one account, the legs stay apart', () {
      final days = timelineDays([
        leg('in', '2026-08-20', '500.00', 'Emergency Fund'),
        leg('out', '2026-08-20', '-500.00', 'Everyday Checking'),
      ], collapse: false);
      expect(days.single.items, hasLength(2));
      expect(days.single.items.every((i) => i is RowItem), isTrue);
    });

    test('a leg whose partner is off the page shows alone', () {
      final days = timelineDays([
        leg('out', '2026-08-20', '-500.00', 'Everyday Checking'),
      ], collapse: true);
      expect(days.single.items.single, isA<RowItem>());
    });
  });
}
