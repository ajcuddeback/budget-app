import 'package:budget_owl/core/routing/router.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/bill_match_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/rules_shape.dart';

/// The *Needs you* page (bank-connections.md, *Redesign (A)*), against `bills.generated.json` (the
/// plans household on 20 August: Gym, Electricity, Gym and Internet due by hand within the week)
/// with the question reads answered by hand. Every answer sends what the web sends.
void main() {
  const august = '/api/bills?period=2026-08&includeInactive=true';
  const electricity = '/api/bills/bil-0003';

  Future<(ProviderContainer, FixtureServer)> open(
    WidgetTester tester, {
    MatchShape? bills,
    BankShape? bank,
    RulesServer? rules,
    String who = 'owner',
    String state = 'plans',
    HistoryAnswer? Function(String method, Uri uri, Object? body)? intercept,
    Object? Function(String path, Object? body)? transform,
  }) async {
    final server = FixtureServer.load('bills', state: state)
      ..bank = bank?.call
      ..transform = transform
      ..intercept = (method, uri, body) =>
          intercept?.call(method, uri, body) ??
          bills?.call(method, uri, body) ??
          meAs(who, method, uri);
    (rules ?? RulesServer(suggestions: const [])).on(server);
    final container = await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    container.read(routerProvider).go('/more/needs-you');
    await settle(tester);
    return (container, server);
  }

  /// August's bills with Electricity due from Everyday Checking, which no bank can see; [paid]
  /// when the server holds it paid by [transactionId].
  Object? electricityByHand(
    String path,
    Object? body, {
    bool paid = false,
    String transactionId = 'tx-new',
    Map<String, Object?> extra = const {},
  }) {
    if (path != '/api/bills') return body;
    final page = body! as Map<String, Object?>;
    return {
      ...page,
      'content': [
        for (final bill in (page['content']! as List<Object?>).cast<Map<String, Object?>>())
          if (bill['id'] == 'bil-0003')
            {
              ...bill,
              'paidFromAccountId': 'acc-0001',
              'paidFromAccountName': 'Everyday Checking',
              ...extra,
              'occurrences': [
                for (final o
                    in (bill['occurrences']! as List<Object?>).cast<Map<String, Object?>>())
                  if (paid)
                    {
                      ...o,
                      'status': 'PAID',
                      'transactionId': transactionId,
                      'recordedTransaction': true,
                      'paidFromAccountId': 'acc-0001',
                    }
                  else
                    o,
              ],
            }
          else
            bill,
      ],
    };
  }

  Map<String, Object?> electricityBill({required bool paid, String transactionId = 'tx-new'}) {
    final page =
        electricityByHand(
              '/api/bills',
              fixtureBody('bills', state: 'plans', path: august),
              paid: paid,
              transactionId: transactionId,
            )!
            as Map<String, Object?>;
    return (page['content']! as List<Object?>).cast<Map<String, Object?>>().firstWhere(
      (b) => b['id'] == 'bil-0003',
    );
  }

  Object? withBalance(String path, Object? body, String balance) {
    if (path != '/api/accounts') return body;
    final page = body! as Map<String, Object?>;
    return {
      ...page,
      'content': [
        for (final a in (page['content']! as List<Object?>).cast<Map<String, Object?>>())
          if (a['id'] == 'acc-0001') {...a, 'balance': balance} else a,
      ],
    };
  }

  group('every kind', () {
    testWidgets('in order, each with the note saying what its answer moves', (tester) async {
      await open(
        tester,
        bills: MatchShape(
          inbox(marked: false, card: true, cardPayment: true, claim: true, held: true),
        ),
        bank: BankShape(questions: [question()], pairs: busyPairs()),
        rules: RulesServer(),
      );

      // 1 bill question, a card's extra, a claim, a held payment, a card payment, Same one, a pair
      // question and its ask, four kept by hand and one suggestion.
      expect(find.text('13 questions'), findsOneWidget);
      double y(Finder f) => tester.getTopLeft(f.first).dy;
      final order = [
        find.textContaining('Metro Power'),
        find.text('SQ *BLUE BOTTLE'),
        find.text(r"Record this month's $120.00 payment?"),
        find.textContaining('NETFLIX.COM'),
      ];
      for (final f in order) {
        await revealIn(tester, f.first);
      }
      for (var i = 1; i < order.length; i++) {
        expect(y(order[i - 1]), lessThan(y(order[i])));
      }
      expect(
        find.text("You'll choose the account it came from.", skipOffstage: false),
        findsWidgets,
      );
      expect(
        find.text('Pairing makes it one transfer. No money is added.', skipOffstage: false),
        findsOneWidget,
      );
      expect(find.text('Card charges stay unpaid.', skipOffstage: false), findsOneWidget);
      expect(
        find.text(
          "'Same one' keeps your row and adds the bank's details. Nothing is counted twice.",
          skipOffstage: false,
        ),
        findsOneWidget,
      );
    });

    testWidgets('nothing waiting: the count is none and everything else is handled', (
      tester,
    ) async {
      await open(tester, state: 'empty');

      expect(find.textContaining('question'), findsNothing);
      expect(find.text('Everything else is handled.'), findsOneWidget);
      expect(find.byType(FilledButton), findsNothing);
    });
  });

  group('each answer sends what the web sends', () {
    testWidgets('a bill question: Mark paid', (tester) async {
      final shape = MatchShape(inbox(marked: false));
      await open(tester, bills: shape);

      await tapVisible(tester, find.text('Mark paid'));
      expect(shape.writes.single.$1, 'POST /api/bill-matches/q-1/mark-paid');
      expect(shape.writes.single.$2, {'billId': 'bil-0002', 'dueDate': '2026-08-01'});
    });

    testWidgets("a card's extra: Yes, count it", (tester) async {
      final shape = MatchShape(inbox(marked: false, asked: false, card: true));
      await open(tester, bills: shape);

      await tapVisible(tester, find.text('Yes, count it'));
      expect(shape.writes.single.$1, 'POST /api/card-payments/tg-visa/count-extra');
      expect(shape.writes.single.$2, {
        'count': true,
        'plannedExtraId': 'pex-7',
        'amount': '1350.0000',
      });
    });

    testWidgets('a claim: Yes, that was it', (tester) async {
      final shape = MatchShape(inbox(marked: false, asked: false, claim: true));
      await open(tester, bills: shape);

      await tapVisible(tester, find.text('Yes, that was it'));
      expect(shape.writes.single.$1, 'POST /api/bill-matches/claims/occ-1/yes');
      expect(shape.writes.single.$2, {'paymentId': 'pay-1'});
    });

    testWidgets('a held payment: Yes, record it', (tester) async {
      final shape = MatchShape(inbox(marked: false, asked: false, held: true));
      await open(tester, bills: shape);

      await tapVisible(tester, find.text('Yes, record it'));
      expect(shape.writes.single.$1, 'POST /api/bill-matches/held/occ-2/record');
    });

    testWidgets('a card payment: Yes, it paid the card', (tester) async {
      final shape = MatchShape(inbox(marked: false, asked: false, cardPayment: true));
      await open(tester, bills: shape);

      await tapVisible(tester, find.text('Yes, it paid Capital One'));
      expect(shape.writes.single.$1, 'POST /api/card-payments/from-row/t-cap1');
      expect(shape.writes.single.$2, {'cardId': 'acc-cap1'});
    });

    testWidgets('Same one: the token it was shown', (tester) async {
      final shape = BankShape(questions: [question()]);
      await open(tester, bank: shape);

      await tapVisible(tester, find.text('Same one'));
      expect(shape.writes.single.$1, 'POST /api/bank-matches/q-1/answer');
      expect(shape.writes.single.$2, {'answer': 'SAME', 'matchToken': 'token-of-q-1'});
    });

    testWidgets('Skip for good asks in place, and only the second tap sends SKIP', (tester) async {
      final shape = BankShape(questions: [question()]);
      await open(tester, bank: shape);

      await tapVisible(tester, find.text('Skip for good'));
      expect(shape.writes, isEmpty);
      await tapVisible(tester, find.text('Yes, skip it'));
      expect(shape.writes.single.$2, {'answer': 'SKIP', 'matchToken': 'token-of-q-1'});
    });

    testWidgets('a pair ask: Yes, mark it', (tester) async {
      final shape = BankShape(connections: [], pairs: busyPairs());
      await open(tester, bank: shape);

      await tapVisible(tester, find.text('Yes, mark it'));
      expect(shape.writes.single.$1, 'POST /api/bank-pairs/rows/ask/answer');
      expect(shape.writes.single.$2, {'answer': 'OUTSIDE', 'withTransactionId': null});
    });

    testWidgets('a suggestion: Not a bill, and Undo takes it back', (tester) async {
      final rules = RulesServer();
      await open(tester, rules: rules);

      await tapVisible(tester, find.text('Not a bill'));
      expect(find.text("NETFLIX.COM won't be suggested again."), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(TextButton, 'Undo'));
      expect(rules.writes.map((w) => w.$1), [
        'POST /api/bill-suggestions/dismissals',
        'DELETE /api/bill-suggestions/dismissals/payee-netflix',
      ]);
      expect(rules.writes.first.$2, {'payeeId': 'payee-netflix'});
    });
  });

  group('kept by hand', () {
    testWidgets("It's paid records from the bill's account, and that account's balance moves", (
      tester,
    ) async {
      var paid = false;
      Object? sent;
      final (container, _) = await open(
        tester,
        intercept: (method, uri, body) {
          if (method == 'PUT' && uri.path == '$electricity/occurrences/2026-08-18') {
            sent = body;
            paid = true;
            return (
              status: 200,
              body: {'transactionId': 'tx-new', 'paidFromAccountId': 'acc-0001', 'status': 'PAID'},
            );
          }
          return null;
        },
        transform: (path, body) => withBalance(
          path,
          electricityByHand(path, body, paid: paid),
          paid ? '2220.0000' : '2340.0000',
        ),
      );

      expect(find.text(r"'It's paid' takes $120.00 from Everyday Checking."), findsOneWidget);
      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('kept-bil-0003:2026-08-18')),
          matching: find.text("It's paid"),
        ),
      );

      expect(sent, {
        'status': 'PAID',
        'today': '2026-08-20',
        'paidFromAccountId': 'acc-0001',
        'requireTransaction': true,
      });
      expect(find.text('Electricity marked paid.'), findsOneWidget);
      expect(find.byKey(const ValueKey('kept-bil-0003:2026-08-18')), findsNothing);

      // The write re-reads every live read: the account the payment came from is $120.00 lower.
      container.read(routerProvider).go('/accounts');
      await settle(tester);
      expect(find.text(r'$2,220.00'), findsOneWidget);
    });

    testWidgets('Undo re-reads the occurrence and forgets only the payment it recorded', (
      tester,
    ) async {
      final writes = <String>[];
      var paid = false;
      await open(
        tester,
        intercept: (method, uri, body) {
          if (method == 'PUT' && uri.path == '$electricity/occurrences/2026-08-18') {
            paid = true;
            return (
              status: 200,
              body: {'transactionId': 'tx-new', 'paidFromAccountId': 'acc-0001'},
            );
          }
          if (method == 'GET' && uri.path == electricity) {
            writes.add('GET ${uri.path}?${uri.query}');
            return (status: 200, body: electricityBill(paid: true));
          }
          if (method == 'DELETE' && uri.path.startsWith(electricity)) {
            writes.add('DELETE ${uri.path}');
            paid = false;
            return (status: 204, body: null);
          }
          return null;
        },
        transform: (path, body) => electricityByHand(path, body, paid: paid),
      );

      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('kept-bil-0003:2026-08-18')),
          matching: find.text("It's paid"),
        ),
      );
      await tapVisible(tester, find.widgetWithText(TextButton, 'Undo'));

      expect(writes, [
        'GET $electricity?period=2026-08',
        'DELETE $electricity/occurrences/2026-08-18',
      ]);
      expect(find.text('Undone.'), findsOneWidget);
    });

    testWidgets('a payment changed since is left as it is, and Undo says so', (tester) async {
      final writes = <String>[];
      var paid = false;
      await open(
        tester,
        intercept: (method, uri, body) {
          if (method == 'PUT' && uri.path == '$electricity/occurrences/2026-08-18') {
            paid = true;
            return (
              status: 200,
              body: {'transactionId': 'tx-new', 'paidFromAccountId': 'acc-0001'},
            );
          }
          if (method == 'GET' && uri.path == electricity) {
            return (status: 200, body: electricityBill(paid: true, transactionId: 'tx-relinked'));
          }
          if (method == 'DELETE') writes.add('DELETE ${uri.path}');
          return null;
        },
        transform: (path, body) => electricityByHand(path, body, paid: paid),
      );

      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('kept-bil-0003:2026-08-18')),
          matching: find.text("It's paid"),
        ),
      );
      await tapVisible(tester, find.widgetWithText(TextButton, 'Undo'));

      expect(writes, isEmpty);
      expect(find.text('That payment changed since, so it was left as it is.'), findsOneWidget);
    });

    testWidgets("a debt's bill always opens Mark paid, and records nothing by itself", (
      tester,
    ) async {
      final writes = <String>[];
      await open(
        tester,
        intercept: (method, uri, body) {
          if (method != 'GET') writes.add('$method ${uri.path}');
          return null;
        },
        transform: (path, body) => electricityByHand(
          path,
          body,
          extra: {'debtId': 'deb-0002', 'debtName': 'Car loan', 'debtPrompt': true},
        ),
      );

      expect(
        find.text("'It's paid' opens Mark paid, so you can say whether it pays down Car loan."),
        findsOneWidget,
      );
      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('kept-bil-0003:2026-08-18')),
          matching: find.text("It's paid"),
        ),
      );
      expect(find.text('How was Electricity paid?'), findsOneWidget);
      expect(writes, isEmpty);
    });

    testWidgets('a refusal says why and re-reads the month', (tester) async {
      var reads = 0;
      await open(
        tester,
        intercept: (method, uri, body) {
          if (method == 'GET' && uri.path == '/api/bills') reads++;
          if (method == 'PUT') return problem(409, 'occurrence-changed');
          return null;
        },
        transform: electricityByHand,
      );
      final before = reads;

      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('kept-bil-0003:2026-08-18')),
          matching: find.text("It's paid"),
        ),
      );

      expect(reads, greaterThan(before));
      expect(find.text('Electricity marked paid.'), findsNothing);
    });

    testWidgets('Not yet hides it until tomorrow and sends nothing', (tester) async {
      final writes = <String>[];
      await open(
        tester,
        intercept: (method, uri, body) {
          if (method != 'GET') writes.add('$method ${uri.path}');
          return null;
        },
      );

      await tapVisible(
        tester,
        find.descendant(
          of: find.byKey(const ValueKey('kept-bil-0003:2026-08-18')),
          matching: find.text('Not yet'),
        ),
      );
      expect(find.byKey(const ValueKey('kept-bil-0003:2026-08-18')), findsNothing);
      expect(writes, isEmpty);
    });
  });

  group('failures', () {
    testWidgets('a stale bank answer says so and re-reads the questions', (tester) async {
      var reads = 0;
      final shape = BankShape(questions: [question()])
        ..refusals['/answer'] = problem(409, 'bank-match-stale');
      await open(
        tester,
        bank: shape,
        intercept: (method, uri, body) {
          if (method == 'GET' && uri.path == '/api/bank-matches') reads++;
          return null;
        },
      );
      final before = reads;

      await tapVisible(tester, find.text('Same one'));
      await revealIn(tester, find.text('The bank rows changed. Check your choice and try again.'));
      expect(reads, greaterThan(before));
    });

    testWidgets('a kind that fails to load hides alone, and the page says some could not', (
      tester,
    ) async {
      await open(
        tester,
        bank: BankShape(questions: [question()]),
        intercept: (method, uri, body) => uri.path == '/api/bill-matches'
            ? (status: 500, body: {'status': 500, 'code': 'internal-error'})
            : null,
      );

      expect(find.text("Some questions couldn't be loaded."), findsOneWidget);
      expect(find.text('SQ *BLUE BOTTLE'), findsOneWidget);
      expect(find.text("It's paid"), findsWidgets);
    });
  });

  testWidgets('a VIEWER reads every question and is offered no answer, but Sort them', (
    tester,
  ) async {
    await open(
      tester,
      who: 'viewer',
      bills: MatchShape(inbox(marked: false)),
      bank: BankShape(questions: [question()]),
      intercept: (method, uri, body) =>
          method == 'GET' &&
              uri.path == '/api/transactions' &&
              uri.queryParameters['uncategorised'] == 'true'
          ? (
              status: 200,
              body: fixtureBody(
                'demo',
                state: 'demo',
                path: '/api/transactions?page=0&size=50&uncategorised=true',
              ),
            )
          : null,
    );

    expect(find.text('An owner or member answers these.'), findsOneWidget);
    expect(find.textContaining('Metro Power'), findsOneWidget);
    expect(find.text('SQ *BLUE BOTTLE'), findsOneWidget);
    for (final answer in ['Mark paid', 'Same one', 'Skip for good', "It's paid", 'Not yet']) {
      expect(find.text(answer, skipOffstage: false), findsNothing, reason: answer);
    }
    await revealIn(tester, find.text('Sort them'));
    expect(find.text('Sort them'), findsOneWidget);
  });
}
