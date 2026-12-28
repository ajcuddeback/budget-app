import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/needs_you/data/answering.dart';
import 'package:budget_owl/features/needs_you/domain/needs_you.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'needs_you_shapes.dart';

/// *Needs you*'s selection and counting (bank-connections.md, *Redesign (A)*; the shared phase 2
/// rules): the order Home cuts to three, the badge, which bills are kept by hand, and the note
/// under each answer.
void main() {
  final today = CalendarDate.parse('2026-08-20');

  group('the order and the cut', () {
    test('Home takes the first three in kind order, counted per kind', () {
      final waiting = {
        for (final kind in NeedsYouKind.values) kind: 0,
        NeedsYouKind.billAsk: 1,
        NeedsYouKind.pairAsk: 1,
        NeedsYouKind.kept: 2,
        NeedsYouKind.uncategorised: 1,
      };
      final shown = shownOf(waiting, limit: 3);
      expect(shown[NeedsYouKind.billAsk], 1);
      expect(shown[NeedsYouKind.pairAsk], 1);
      expect(shown[NeedsYouKind.kept], 1);
      expect(shown[NeedsYouKind.uncategorised], 0);
      expect(shown.values.fold<int>(0, (a, b) => a + b), 3);
    });

    test('with no limit every one is shown', () {
      final waiting = {for (final kind in NeedsYouKind.values) kind: 2};
      expect(shownOf(waiting), waiting);
    });

    test('the kinds run bill questions, bank questions, kept by hand, suggestions, category', () {
      expect(NeedsYouKind.values, [
        NeedsYouKind.billAsk,
        NeedsYouKind.cardExtra,
        NeedsYouKind.claim,
        NeedsYouKind.held,
        NeedsYouKind.cardPayment,
        NeedsYouKind.sameOne,
        NeedsYouKind.pairQuestion,
        NeedsYouKind.pairAsk,
        NeedsYouKind.kept,
        NeedsYouKind.suggestion,
        NeedsYouKind.uncategorised,
      ]);
    });
  });

  group('the count', () {
    test("adds the servers' totals, one per kept bill and suggestion, and one for kind 7", () {
      final bills = BillMatchInbox(
        marked: const [],
        asks: [billAsk(payable: 1)],
        asksTotal: 4,
        cardPaymentAsks: [cardPaymentAsk(cards: 1)],
      );
      final kept = keptByHand(
        [
          page([
            bill(occurrences: [due('2026-08-22')]),
          ]),
        ],
        const [],
        today,
      );
      final reads = NeedsYouReads(
        bills: bills,
        sameOne: (listed: 2, total: 7),
        pairs: (questions: 1, asks: 2),
        kept: kept,
        suggestions: 3,
        uncategorised: 12,
      );
      // 4 + 1 bill questions, 7 Same one, 1 + 2 pairs, 1 kept, 3 suggestions, 1 for the category.
      expect(reads.count, 20);
      expect(reads.waiting[NeedsYouKind.billAsk], 1, reason: 'only the listed ones are drawn');
      expect(reads.waiting[NeedsYouKind.sameOne], 2);
      expect(reads.waiting[NeedsYouKind.uncategorised], 1);
    });

    test('a read with nothing, or that failed, counts nothing', () {
      expect(const NeedsYouReads().count, 0);
    });
  });

  group('kept by hand', () {
    Account named(
      String id, {
      bool linked = false,
      bool archived = false,
      String currency = 'USD',
    }) => account(id, linked: linked, archived: archived, currency: currency);

    test('due, unpaid, from an unlinked account or none, overdue or within seven days', () {
      final kept = keptByHand(
        [
          page([
            bill(
              name: 'Rent',
              paidFrom: 'acc-hand',
              occurrences: [
                due('2026-08-27'),
                due('2026-08-28'),
                due('2026-08-15', overdue: true),
                due('2026-08-21', status: 'PAID'),
              ],
            ),
            bill(id: 'b2', name: 'Gym', occurrences: [due('2026-08-20')]),
            bill(id: 'b3', paidFrom: 'acc-bank', occurrences: [due('2026-08-21')]),
            bill(id: 'b4', name: 'Old', active: false, occurrences: [due('2026-08-21')]),
            bill(id: 'b5', name: 'Gone', ended: true, occurrences: [due('2026-08-21')]),
            bill(id: 'b6', name: 'Early', occurrences: [due('2026-08-21', beforeStart: true)]),
          ]),
        ],
        [named('acc-hand'), named('acc-bank', linked: true)],
        today,
      );
      expect(
        [for (final k in kept) '${k.bill.name} ${k.occurrence.dueDate.iso}'],
        ['Rent 2026-08-15', 'Gym 2026-08-20', 'Rent 2026-08-27'],
      );
      expect(kept.first.account?.id, 'acc-hand');
      expect(kept[1].account, isNull);
    });

    test('an archived paid-from account counts as none, so nothing records into it', () {
      final kept = keptByHand(
        [
          page([
            bill(paidFrom: 'acc-old', occurrences: [due('2026-08-21')]),
          ]),
        ],
        [named('acc-old', archived: true)],
        today,
      );
      expect(kept.single.account, isNull);
      expect(keptNote(kept.single), isA<KeptChooseNote>());
    });

    test('an account in another currency is not one tap', () {
      final kept = keptByHand(
        [
          page([
            bill(paidFrom: 'acc-eur', occurrences: [due('2026-08-21')]),
          ]),
        ],
        [named('acc-eur', currency: 'EUR')],
        today,
      );
      expect(kept.single.account, isNull);
    });

    test('next month counts while the week ahead reaches it, and a bill read twice once', () {
      final late = CalendarDate.parse('2026-08-28');
      final aug = page([
        bill(occurrences: [due('2026-09-02')]),
      ]);
      final sep = page([
        bill(occurrences: [due('2026-09-02'), due('2026-09-30')]),
      ]);
      final kept = keptByHand([aug, sep], const [], late);
      expect([for (final k in kept) k.occurrence.dueDate.iso], ['2026-09-02']);
    });

    test('Not yet hides it on the day it was said, and only that day', () {
      final pages = [
        page([
          bill(occurrences: [due('2026-08-21')]),
        ]),
      ];
      expect(keptByHand(pages, const [], today, hidden: {'b1:2026-08-21': '2026-08-20'}), isEmpty);
      expect(
        keptByHand(pages, const [], today, hidden: {'b1:2026-08-21': '2026-08-19'}),
        hasLength(1),
      );
    });

    test("a debt's bill always opens Mark paid, and its note says so (#127)", () {
      final pages = [
        page([
          bill(paidFrom: 'acc-hand', occurrences: [due('2026-08-21')]),
          bill(
            id: 'b2',
            name: 'Student loan',
            paidFrom: 'acc-hand',
            debt: ('deb-1', 'Student loan'),
            occurrences: [due('2026-08-22')],
          ),
          bill(id: 'b3', occurrences: [due('2026-08-23')]),
        ]),
      ];
      final kept = keptByHand(pages, [named('acc-hand')], today);
      expect([for (final k in kept) keptOneTap(k)], [true, false, false]);
      final paid = keptNote(kept[0]) as KeptPaidNote;
      expect((paid.account, paid.amount), ('Checking', Money.fromWire('98.0000', 'USD')));
      expect((keptNote(kept[1]) as KeptDebtNote).debt, 'Student loan');
      expect(keptNote(kept[2]), isA<KeptChooseNote>());
    });
  });

  group('the note per kind', () {
    test('a bill question names its one bill, else the bill chosen, else Not this bill', () {
      expect((billAskNote(billAsk(payable: 1)) as BillMarkNote).bill, 'Phone');
      expect(billAskNote(billAsk(payable: 2)), isA<BillChooseNote>());
      expect(billAskNote(billAsk(payable: 0)), isA<NotThisBillNote>());
    });

    test('"Count the extra?" marks the one bill paid either way', () {
      final ask = billAsk(payable: 1, countExtra: true);
      expect(countsExtra(ask), isTrue);
      expect((billAskNote(ask) as BillMarkNote).bill, 'Phone');
    });

    test('a card payment names its one card, or none with several', () {
      expect((cardPaymentNote(cardPaymentAsk(cards: 1)) as CardPaymentNote).card, 'Visa');
      expect((cardPaymentNote(cardPaymentAsk(cards: 2)) as CardPaymentNote).card, isNull);
    });
  });

  group('the footer', () {
    BankConnection connection({String? last, String? next}) => BankConnection.fromJson({
      'id': 'c1',
      'status': 'ACTIVE',
      'mine': true,
      'messages': <Object?>[],
      'links': <Object?>[],
      'openQuestions': 0,
      'lastSyncAt': ?last,
      'nextCheckAt': ?next,
    });

    test('the newest check and the soonest next one', () {
      final checks = bankChecks([
        connection(last: '2026-08-20T06:00:00Z', next: '2026-08-20T18:00:00Z'),
        connection(last: '2026-08-20T09:00:00Z', next: '2026-08-20T12:00:00Z'),
      ]);
      expect(checks.inUse, isTrue);
      expect(checks.last, DateTime.utc(2026, 8, 20, 9));
      expect(checks.next, DateTime.utc(2026, 8, 20, 12));
    });

    test('no connections, or a failed read, is not in use', () {
      expect(bankChecks(const []).inUse, isFalse);
      expect(bankChecks(null).inUse, isFalse);
    });

    test('a server that sends no next check leaves it out', () {
      expect(bankChecks([connection(last: '2026-08-20T06:00:00Z')]).next, isNull);
    });
  });

  test('one answer in flight across every kind, and every read re-read after it', () {
    final container = ProviderContainer();
    addTearDown(container.dispose);
    final answering = container.read(needsYouAnsweringProvider.notifier);
    final before = container.read(dataRevisionProvider);

    expect(answering.begin(), isTrue);
    expect(answering.begin(), isFalse, reason: 'a second answer waits');
    answering.end();
    expect(container.read(needsYouAnsweringProvider), isFalse);
    expect(container.read(dataRevisionProvider), greaterThan(before));
  });
}
