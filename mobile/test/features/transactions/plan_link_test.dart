import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';
import '../../support/plan_link_shape.dart';

/// "Is this a bill?" and "Is this a paycheck you expected?" (#112): asked from a row's detail sheet
/// (*Match to a bill or debt*), answered by `plan-candidates`, linked with `plan-link`. The routes
/// are hand-written ([PlanLinkShape]); the ledger is the demo's recording.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = 'row-2026-08-20-acc-0001-out-92.15';
  const northwind = 'row-2026-08-01-acc-0001-in-3200';
  const recorded = 'row-2026-08-20-acc-0001-out-4.5';

  Future<(FixtureServer, PlanLinkShape)> ledger(
    WidgetTester tester,
    PlanLinkShape shape, {
    String who = 'owner',
    String state = 'demo',
    void Function(FixtureServer server)? prepare,
  }) async {
    final server = FixtureServer.load('demo', state: state);
    shape.on(server);
    prepare?.call(server);
    final phone = TestPhone(server: server)..signedIn(who);
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    return (server, shape);
  }

  /// The detail sheet's Match row, which opens the question in its own sheet: *Match to a bill or
  /// debt* for money out, *Match to a paycheck* for money in (0.10.2).
  Future<void> match(WidgetTester tester) => inSheet(
    tester,
    inDetail(find.text(l.transactions_panel_matchIncome)).evaluate().isEmpty
        ? l.transactions_panel_match
        : l.transactions_panel_matchIncome,
  );

  /// Records the recorded coffee, as the journey does.
  Future<void> recordCoffee(WidgetTester tester) async {
    await addSpending(tester);
    await tester.enterText(find.widgetWithText(TextFormField, l.transactions_add_howMuch), '4.50');
    await tester.enterText(
      find.widgetWithText(TextFormField, l.transactions_add_where),
      'Corner Kitchen',
    );
    await tester.pump(const Duration(milliseconds: 400));
    await settle(tester);
    await payWith(tester, 'Everyday Checking');
    await openAddMore(tester);
    await tapVisible(tester, find.byType(DropdownButtonFormField<String?>).first);
    await settle(tester);
    await tester.tap(find.text('Eating Out').last);
    await settle(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
    await settle(tester);
  }

  List<String> writes(FixtureServer server) =>
      server.served.where((s) => !s.startsWith('GET ')).toList();

  group('the models', () {
    test('an older server: no income chip, no candidate flags, no lists', () {
      final row = Transaction.fromJson({
        'id': 't1',
        'accountId': 'a',
        'accountName': 'A',
        'date': '2026-08-20',
        'amount': '-4.5000',
        'currency': 'USD',
        'status': 'CLEARED',
        'transfer': false,
        'version': 0,
      });
      expect(row.income, isNull);
      expect(row.linkedToPlan, isFalse);

      final bare = PlanCandidates.fromJson({'kind': 'BILL'});
      expect(bare.bills, isEmpty);
      expect(bare.hasQuestion, isFalse);
      expect(bare.truncated, isFalse);

      final thin = PlanCandidates.fromJson({
        'kind': 'BILL',
        'currency': 'USD',
        'bills': [
          {
            'billId': 'b',
            'billName': 'Rent',
            'dueDate': '2026-08-01',
            'expectedAmount': '1450.0000',
          },
        ],
      });
      expect(thin.hasQuestion, isTrue);
      expect(thin.bills.single.suggested, isFalse);
      expect(thin.bills.single.debtPrompt, isFalse);
      expect(thin.suggestion, isNull);
    });

    test('the income chip reads, and a debt prompt needs a debt to name', () {
      final row = Transaction.fromJson({
        'id': 't1',
        'accountId': 'a',
        'accountName': 'A',
        'date': '2026-08-01',
        'amount': '3200.0000',
        'currency': 'USD',
        'status': 'CLEARED',
        'transfer': false,
        'version': 0,
        'income': {'incomeSourceId': 'i', 'name': 'Northwind', 'payDate': '2026-08-01'},
      });
      expect(row.income?.name, 'Northwind');
      expect(row.linkedToPlan, isTrue);

      final bill = BillCandidate.fromJson({
        ...billCandidate(),
        'debtPrompt': true,
        'debtName': null,
      }, 'USD');
      expect(bill.debtPrompt, isFalse);
    });

    test(
      'an attach that skipped the loan says so, and an older server is read as recorded or not',
      () {
        expect(
          PlanLinked.fromJson({
            'debtPaymentRecorded': false,
            'debtPaymentSkipped': 'ALREADY_LOGGED',
          }).alreadyLogged,
          isTrue,
        );
        expect(PlanLinked.fromJson({'debtPaymentRecorded': true}).alreadyLogged, isFalse);
      },
    );

    test('only the suggested candidate is chosen, and the body is built from what was listed', () {
      final found = PlanCandidates.fromJson(
        billQuestion('t', [
          billCandidate(billId: 'a', name: 'Alpha'),
          billCandidate(billId: 'b', name: 'Beta', suggested: true, debtName: 'Car loan'),
        ]),
      );
      expect(found.suggestion?.key, 'bill|b|2026-08-18');
      // The debt box is said either way (0.8.2): absent now pays the loan down when certain.
      expect(found.attachBody(found.suggestion?.key), {
        'billId': 'b',
        'dueDate': '2026-08-18',
        'recordDebtPayment': false,
      });
      expect(found.attachBody('bill|b|2026-08-18', rememberRule: true, recordDebt: true), {
        'billId': 'b',
        'dueDate': '2026-08-18',
        'rememberRule': true,
        'recordDebtPayment': true,
      });
      // recordDebtPayment only ever goes with a bill that has a debt prompt.
      expect(
        found.attachBody('bill|a|2026-08-18', recordDebt: true).containsKey('recordDebtPayment'),
        isFalse,
      );
      // A key the server did not list builds nothing.
      expect(found.attachBody('bill|zzz|2026-08-18'), isEmpty);
    });

    test('a suggestion reason this phone has no word for still reads as suggested (#115)', () {
      final found = PlanCandidates.fromJson(
        billQuestion('t', [
          billCandidate(billId: 'a', suggested: true, suggestedBy: 'NAME_MATCH'),
          billCandidate(billId: 'b', suggested: true, suggestedBy: 'SOMETHING_NEW'),
          billCandidate(billId: 'c', suggested: true, suggestedBy: 'AMOUNT_MATCH'),
        ]),
      );
      expect(found.bills[0].suggestedBy, SuggestedBy.nameMatch);
      expect(found.bills[1].suggestedBy, SuggestedBy.other);
      expect(found.bills[2].suggestedBy, SuggestedBy.other);
      expect(SuggestedBy.parse(null), isNull);
      // None of them throws, and the first suggested one is the suggestion.
      expect(found.suggestion?.key, found.bills[0].key);
      expect(found.suggestion?.by, SuggestedBy.nameMatch);
    });

    test('a kind or reason it does not know is no question', () {
      final found = PlanCandidates.fromJson({
        'kind': 'SOMETHING_NEW',
        'reason': 'SOMETHING_ELSE',
        'currency': 'USD',
        'bills': <Object?>[],
        'income': <Object?>[],
      });
      expect(found.kind, PlanLinkKind.none);
      expect(found.hasQuestion, isFalse);
    });

    test('paidWithoutTransaction reads, and is false from a server a release behind', () {
      final newer = BillCandidate.fromJson(
        billCandidate(paidWithoutTransaction: true, debtName: 'Car loan'),
        'USD',
      );
      expect(newer.paidWithoutTransaction, isTrue);
      final older = BillCandidate.fromJson(
        {...billCandidate()}..remove('paidWithoutTransaction'),
        'USD',
      );
      expect(older.paidWithoutTransaction, isFalse);
      // A paid occurrence follows the server's debtPrompt like any other (#113): an older server
      // sends false for a fill, so nothing is sent to it.
      final found = PlanCandidates.fromJson(
        billQuestion('t', [billCandidate(paidWithoutTransaction: true, debtName: 'Car loan')]),
      );
      expect(
        found.attachBody(found.bills.single.key, recordDebt: true),
        containsPair('recordDebtPayment', true),
      );
      final refused = PlanCandidates.fromJson(
        billQuestion('t', [
          {
            ...billCandidate(paidWithoutTransaction: true, debtName: 'Car loan'),
            'debtPrompt': false,
          },
        ]),
      );
      expect(
        refused.attachBody(refused.bills.single.key, recordDebt: true),
        isNot(contains('recordDebtPayment')),
      );
    });

    test('a paycheck is attached by source and date, never with a rule', () {
      final found = PlanCandidates.fromJson(
        incomeQuestion('t', [incomeCandidate(suggested: true)]),
      );
      expect(found.attachBody(found.suggestion?.key, rememberRule: true, recordDebt: true), {
        'incomeSourceId': 'inc-0001',
        'payDate': '2026-08-01',
      });
    });

    test('amounts stay exact strings, never a double', () {
      final found = PlanCandidates.fromJson(billQuestion('t', [billCandidate(expected: '0.1000')]));
      expect(found.bills.single.expectedAmount.amount.toString(), '0.1');
      expect(
        TransactionCandidate.fromJson(
          pick('x', payee: 'P', date: '2026-08-01', amount: '-12345678901234.5600'),
        ).amount.amount.toString(),
        '-12345678901234.56',
      );
      expect(() => asObject(<String, Object?>{}, 'x'), returnsNormally);
    });
  });

  group('there is no follow-up after saving', () {
    testWidgets('recording a transaction asks nothing about bills (#115)', (tester) async {
      // Even with a suggestion on offer for the new row, the ledger shows no "Is this a bill?".
      final shape = PlanLinkShape(
        candidates: {
          recorded: billQuestion(recorded, [billCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);
      await recordCoffee(tester);

      expect(find.text(l.planLink_billTitle), findsNothing);
      expect(find.text(l.transactions_created), findsOneWidget);
      expect(
        shape.asked.where((q) => q.contains('plan-candidates') && q.contains(recorded)),
        isEmpty,
      );
    });

    testWidgets('a VIEWER is offered no link', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [billCandidate(suggested: true)]),
        },
      );
      final (server, _) = await ledger(tester, shape, who: 'viewer', state: 'viewer');

      expect(find.text(l.transactions_addSpending), findsNothing);
      expect(find.byTooltip(l.shell_addSpending), findsNothing);
      await openRow(tester, 'Greenfield Market');
      // The row is a fact, with nothing to press.
      expect(inDetail(find.text(l.transactions_panel_match)), findsOneWidget);
      expect(
        find.ancestor(
          of: inDetail(find.text(l.transactions_panel_match)),
          matching: find.byType(InkWell),
        ),
        findsNothing,
      );
      expect(shape.asked, isEmpty);
      expect(writes(server), isEmpty);
    });
  });

  group('from a row', () {
    testWidgets('money out: "Link to a bill" asks the same question', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [billCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Greenfield Market');
      await match(tester);

      expect(find.text(l.planLink_billTitle), findsOneWidget);
      expect(
        find.text(l.planLink_billLede(r'$92.15', 'Greenfield Market', 'Aug 20, 2026')),
        findsOneWidget,
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));
      expect(shape.bodies.single, {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
      expect(find.text(l.planLink_doneBill), findsOneWidget);
    });

    testWidgets(
      'the AutoFin loan (0.8.2): the nearest date first, the loan ticked, the amount said',
      (tester) async {
        Map<String, Object?> loan(String dueDate, {bool overdue = false}) => billCandidate(
          billId: 'bil-0009',
          name: 'AutoFin Loan',
          dueDate: dueDate,
          expected: '418.2000',
          overdue: overdue,
          amountMatches: false,
          debtName: 'AutoFin Loan',
        );
        final shape = PlanLinkShape(
          candidates: {
            // The server's order: nearest the payment first.
            greenfield: billQuestion(greenfield, [
              loan('2026-08-19', overdue: true),
              loan('2026-09-02'),
              loan('2026-09-16'),
            ]),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Greenfield Market');
        await match(tester);

        expect(find.byType(RadioListTile<String>), findsOneWidget);
        expect(find.textContaining('Aug 19, 2026'), findsOneWidget);
        expect(find.textContaining('Sep 2, 2026'), findsNothing);
        await tapVisible(tester, find.text(l.planLink_otherDates));
        expect(find.byType(RadioListTile<String>), findsNWidgets(3));
        await tapVisible(tester, find.text(l.planLink_fewerDates));

        await tapVisible(tester, find.textContaining('AutoFin Loan ·'));
        expect(
          tester
              .widget<CheckboxListTile>(
                find.widgetWithText(CheckboxListTile, l.planLink_recordDebt('AutoFin Loan')),
              )
              .value,
          isTrue,
          reason: 'the debt box starts ticked, as everywhere a bill is marked paid',
        );
        expect(find.text(l.planLink_amountNote(r'$92.15', r'$418.20')), findsOneWidget);
        await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));
        expect(shape.bodies.single, {
          'billId': 'bil-0009',
          'dueDate': '2026-08-19',
          'recordDebtPayment': true,
        });
      },
    );

    testWidgets(
      'a payment near the row already on the loan: unticked, said, and a tick is a second',
      (tester) async {
        final shape = PlanLinkShape(
          candidates: {
            greenfield: billQuestion(greenfield, [
              {
                ...billCandidate(
                  billId: 'bil-0009',
                  name: 'AutoFin Loan',
                  dueDate: '2026-09-02',
                  debtName: 'AutoFin Loan',
                ),
                'existingPayment': {'amount': '852.4000', 'date': '2026-08-20'},
              },
            ]),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Greenfield Market');
        await match(tester);
        await tapVisible(tester, find.textContaining('AutoFin Loan ·'));

        expect(find.text(l.planLink_alreadyLogged(r'$852.40', 'Aug 20, 2026')), findsOneWidget);
        final box = find.widgetWithText(CheckboxListTile, l.planLink_recordDebt('AutoFin Loan'));
        expect(tester.widget<CheckboxListTile>(box).value, isFalse);
        await tapVisible(tester, box);
        await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));

        expect(shape.bodies.single, {
          'billId': 'bil-0009',
          'dueDate': '2026-09-02',
          'recordDebtPayment': true,
          'secondDebtPayment': true,
        });
      },
    );

    testWidgets('a payment already logged is said, and the debt box starts unticked (#113)', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [
            {
              ...billCandidate(suggested: true, debtName: 'Car loan'),
              'existingPayment': {'amount': '445.0000', 'date': '2026-08-04'},
            },
          ]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Greenfield Market');
      await match(tester);

      expect(find.text(l.planLink_alreadyLogged(r'$445.00', 'Aug 4, 2026')), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));
      // Unticked, and said so out loud (0.8.2): an absent box now pays the loan down when certain.
      expect(shape.bodies.single, {
        'billId': 'bil-0003',
        'dueDate': '2026-08-18',
        'recordDebtPayment': false,
      });
    });

    testWidgets('money in: "Link to a paycheck", no rule to remember', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          northwind: incomeQuestion(northwind, [incomeCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Northwind Systems');
      await match(tester);

      expect(find.text(l.planLink_incomeTitle), findsOneWidget);
      expect(find.textContaining('Remember this for'), findsNothing);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkIncome));
      expect(shape.bodies.single, {'incomeSourceId': 'inc-0001', 'payDate': '2026-08-01'});
      expect(find.text(l.planLink_doneIncome), findsOneWidget);
    });

    testWidgets('a paycheck received with no deposit says so, and links the same way (#116)', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          northwind: incomeQuestion(northwind, [
            incomeCandidate(suggested: true, receivedWithoutDeposit: true),
          ]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Northwind Systems');
      await match(tester);

      expect(find.text(l.planLink_receivedNoDeposit), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkIncome));
      expect(shape.bodies.single, {'incomeSourceId': 'inc-0001', 'payDate': '2026-08-01'});
    });

    group('a deposit of another size, a paycheck already received, every paycheck (0.10.2)', () {
      testWidgets('money in is matched to a paycheck, and the nearest one is named', (
        tester,
      ) async {
        final shape = PlanLinkShape(
          candidates: {
            northwind: incomeQuestion(northwind, [incomeCandidate(amountDifference: '200.0000')]),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');

        expect(inDetail(find.text(l.transactions_panel_matchIncome)), findsOneWidget);
        expect(inDetail(find.text(l.transactions_panel_match)), findsNothing);
        expect(inDetail(find.text(l.transactions_panel_nothingDue)), findsNothing);
        expect(
          inDetail(
            find.text(l.transactions_panel_nearestPaycheck('Northwind Systems', 'Saturday, Aug 1')),
          ),
          findsOneWidget,
        );
      });

      testWidgets('with nothing near, says no paycheck is expected, not that nothing is due', (
        tester,
      ) async {
        final shape = PlanLinkShape(candidates: {northwind: incomeQuestion(northwind, [])});
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');

        expect(inDetail(find.text(l.transactions_panel_nothingExpected)), findsOneWidget);
        expect(inDetail(find.text(l.transactions_panel_nothingDue)), findsNothing);
      });

      testWidgets('says how much more than planned, and what linking counts', (tester) async {
        final shape = PlanLinkShape(
          candidates: {
            northwind: incomeQuestion(northwind, [
              incomeCandidate(planned: '3000.0000', amountDifference: '200.0000'),
            ]),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');
        await match(tester);

        expect(find.text(l.planLink_moreThanPlanned(r'$200.00')), findsOneWidget);
        expect(find.text(l.planLink_amountDiffers), findsNothing);
        // Nothing is chosen for the person: no suggestion, so no note yet.
        expect(find.text(l.planLink_incomeAmountNote(r'$3,200.00', r'$3,000.00')), findsNothing);
        await tapVisible(tester, find.textContaining('Northwind Systems ·').first);
        expect(find.text(l.planLink_incomeAmountNote(r'$3,200.00', r'$3,000.00')), findsOneWidget);
        await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkIncome));
        expect(shape.bodies.single, {'incomeSourceId': 'inc-0001', 'payDate': '2026-08-01'});
      });

      testWidgets('says how much less than planned', (tester) async {
        final shape = PlanLinkShape(
          candidates: {
            northwind: incomeQuestion(northwind, [incomeCandidate(amountDifference: '-150.0000')]),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');
        await match(tester);

        expect(find.text(l.planLink_lessThanPlanned(r'$150.00')), findsOneWidget);
      });

      testWidgets('a paycheck marked received by hand: use this bank deposit instead', (
        tester,
      ) async {
        final shape = PlanLinkShape(
          candidates: {
            northwind: incomeQuestion(northwind, [], received: [receivedPaycheck()]),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');
        expect(
          inDetail(
            find.text(
              l.transactions_panel_receivedPaycheck('Northwind Systems', 'Saturday, Aug 1'),
            ),
          ),
          findsOneWidget,
        );
        await match(tester);

        expect(find.text(l.planLink_receivedLegend), findsOneWidget);
        expect(find.textContaining(l.planLink_useBankDeposit), findsOneWidget);
        await tapVisible(tester, find.textContaining('Northwind Systems ·').first);
        await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_useBankDeposit));

        expect(shape.bodies.single, {
          'incomeSourceId': 'inc-0001',
          'payDate': '2026-08-01',
          'replaceRecordedDeposit': true,
        });
        expect(find.text(l.planLink_doneReplaced), findsOneWidget);
      });

      testWidgets('a recorded deposit that stays says why, and cannot be chosen', (tester) async {
        final shape = PlanLinkShape(
          candidates: {
            northwind: incomeQuestion(
              northwind,
              [],
              received: [receivedPaycheck(notReplaceable: 'EDITED')],
            ),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');
        await match(tester);

        expect(find.text(l.planLink_notReplaceable_EDITED), findsOneWidget);
        final option = tester.widget<RadioListTile<String>>(find.byType(RadioListTile<String>));
        expect(option.enabled, isFalse);
        final link = tester.widget<FilledButton>(
          find.widgetWithText(FilledButton, l.planLink_linkIncome),
        );
        expect(link.onPressed, isNull);
      });

      testWidgets('with nothing near, Show every paycheck reads the wider list', (tester) async {
        final shape = PlanLinkShape(
          candidates: {northwind: incomeQuestion(northwind, [])},
          widerCandidates: {
            northwind: incomeQuestion(northwind, [
              incomeCandidate(payDate: '2026-05-01', amountDifference: '200.0000'),
            ], wider: true),
          },
        );
        await ledger(tester, shape);

        await openRow(tester, 'Northwind Systems');
        await match(tester);

        expect(find.text(l.planLink_noneIncome), findsOneWidget);
        await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_showAllPaychecks));

        expect(shape.asked.last, contains('wider=true'));
        expect(find.textContaining('Northwind Systems ·'), findsOneWidget);
        expect(find.text(l.planLink_showAllPaychecks), findsNothing);
      });

      testWidgets('a VIEWER sees the paycheck line and nothing to press', (tester) async {
        final shape = PlanLinkShape(
          candidates: {
            northwind: incomeQuestion(northwind, [], received: [receivedPaycheck()]),
          },
        );
        await ledger(tester, shape, who: 'viewer', state: 'viewer');

        await openRow(tester, 'Northwind Systems');

        expect(inDetail(find.text(l.transactions_panel_matchIncome)), findsOneWidget);
        expect(
          find.ancestor(
            of: inDetail(find.text(l.transactions_panel_matchIncome)),
            matching: find.byType(InkWell),
          ),
          findsNothing,
        );
        expect(shape.asked, isEmpty);
      });
    });

    testWidgets('an older server, which sends no flag, shows no such tag', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          northwind: incomeQuestion(northwind, [incomeCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Northwind Systems');
      await match(tester);

      expect(find.text(l.planLink_receivedNoDeposit), findsNothing);
    });

    testWidgets('a linked row says what it counts as, and Unlink undoes it', (tester) async {
      final shape = PlanLinkShape(
        candidates: {greenfield: noQuestion(greenfield, 'ALREADY_PLANNED')},
      );
      final (server, _) = await ledger(
        tester,
        shape,
        prepare: (s) => s.transform = (path, body) {
          if (path != '/api/transactions' || body is! Map<String, Object?>) return null;
          final rows = (body['content']! as List<Object?>).cast<Map<String, Object?>>();
          for (final row in rows) {
            if (row['id'] == greenfield) {
              row['bill'] = {'billId': 'bil-0003', 'name': 'Electricity', 'dueDate': '2026-08-18'};
            }
            if (row['id'] == northwind) {
              row['income'] = {
                'incomeSourceId': 'inc-0001',
                'name': 'Northwind Systems',
                'payDate': '2026-08-01',
              };
            }
          }
          return body;
        },
      );

      // Northwind is filed (Salary), so its one chip is what it fulfils. Greenfield has no
      // category, which outranks it; its sheet says which bill it paid.
      expect(find.text(l.transactions_chip_received('Northwind Systems')), findsOneWidget);
      expect(find.text(l.transactions_needsCategory), findsWidgets);

      await openRow(tester, 'Greenfield Market');
      expect(
        inDetail(find.text(l.transactions_chip_paidBill('Electricity'))),
        findsOneWidget,
        reason: 'the Match row says what it is linked to',
      );
      await match(tester);
      expect(find.text(l.planLink_linkedTitle), findsOneWidget);
      expect(find.text(l.planLink_linkedBill('Electricity', 'Aug 18, 2026')), findsOneWidget);

      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.planLink_unlink));
      expect(writes(server).last, 'DELETE /api/transactions/$greenfield/plan-link');
      expect(find.text(l.planLink_unlinked), findsOneWidget);
    });

    testWidgets('a paycheck link reads "See paycheck link" and says which paycheck', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {northwind: noQuestion(northwind, 'ALREADY_PLANNED')},
      );
      await ledger(
        tester,
        shape,
        prepare: (s) => s.transform = (path, body) {
          if (path != '/api/transactions' || body is! Map<String, Object?>) return null;
          for (final row in (body['content']! as List<Object?>).cast<Map<String, Object?>>()) {
            if (row['id'] == northwind) {
              row['income'] = {
                'incomeSourceId': 'inc-0001',
                'name': 'Northwind Systems',
                'payDate': '2026-08-01',
              };
            }
          }
          return body;
        },
      );

      await openRow(tester, 'Northwind Systems');
      await match(tester);
      expect(
        find.text(l.planLink_linkedIncome('Northwind Systems', 'Aug 1, 2026')),
        findsOneWidget,
      );
      expect(find.widgetWithText(OutlinedButton, l.planLink_unlink), findsOneWidget);
    });

    for (final (code, sentence) in [
      ('transaction-recorded-by-bill', l.planLink_recordedByBill),
      ('transaction-recorded-by-income', l.planLink_recordedByIncome),
    ]) {
      testWidgets('Unlink refused with $code says why in the planLink words', (tester) async {
        final shape = PlanLinkShape(
          candidates: {greenfield: noQuestion(greenfield, 'ALREADY_PLANNED')},
        )..refuseNext = (status: 409, body: {'code': code, 'status': 409});
        await ledger(
          tester,
          shape,
          prepare: (s) => s.transform = (path, body) {
            if (path != '/api/transactions' || body is! Map<String, Object?>) return null;
            for (final row in (body['content']! as List<Object?>).cast<Map<String, Object?>>()) {
              if (row['id'] == greenfield) {
                row['bill'] = {
                  'billId': 'bil-0003',
                  'name': 'Electricity',
                  'dueDate': '2026-08-18',
                };
              }
            }
            return body;
          },
        );

        await openRow(tester, 'Greenfield Market');
        await match(tester);
        await tapVisible(tester, find.widgetWithText(OutlinedButton, l.planLink_unlink));

        expect(find.text(sentence), findsOneWidget);
        // Still asking: the card did not close as if it had worked.
        expect(find.text(l.planLink_linkedTitle), findsOneWidget);
      });
    }

    testWidgets('a settled-meanwhile 409 says to choose again', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [billCandidate(suggested: true)]),
        },
      )..refuseNext = (status: 409, body: {'code': 'conflict', 'status': 409});
      await ledger(tester, shape);

      await openRow(tester, 'Greenfield Market');
      await match(tester);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));

      expect(find.text(l.planLink_conflict), findsOneWidget);
    });

    testWidgets('a 404 not-found for the transaction says so and keeps linking on', (tester) async {
      // No candidates for the Greenfield row: the shape answers 404 code not-found, as the API
      // does for a deleted or another household's transaction. The route exists.
      final shape = PlanLinkShape(
        candidates: {
          northwind: incomeQuestion(northwind, [incomeCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Greenfield Market');
      await match(tester);

      expect(find.text('That could not be found. It may have been removed.'), findsOneWidget);
      expect(find.text(l.planLink_none), findsNothing);
      await tapVisible(tester, find.text(l.common_close));

      // Not switched off for the sign-in: another row still offers it, and it works.
      await openRow(tester, 'Northwind Systems');
      await match(tester);
      expect(find.text(l.planLink_incomeTitle), findsOneWidget);
    });

    testWidgets('a 404 for a route that does not exist (request-rejected) turns it off quietly', (
      tester,
    ) async {
      // No shape: the fixture server answers as ApiExceptionHandler does for an unknown route.
      final server = FixtureServer.load('demo', state: 'demo');
      final phone = TestPhone(server: server)..signedIn('owner');
      await pumpApp(tester, phone);
      await openTab(tester, 'Transactions');

      await openRow(tester, 'Greenfield Market');
      await match(tester);
      // Closed without an error banner, and the row is gone next time.
      expect(find.text(l.error_generic), findsNothing);
      expect(find.text(l.planLink_billTitle), findsNothing);
      await openRow(tester, 'Greenfield Market');
      expect(inDetail(find.text(l.transactions_panel_match)), findsNothing);
    });

    test('only the no-such-route shape counts as an older server', () {
      const route = AppError(kind: AppErrorKind.http, status: 404, code: 'request-rejected');
      const resource = AppError(kind: AppErrorKind.http, status: 404, code: 'not-found');
      const bare = AppError(kind: AppErrorKind.http, status: 404);
      expect(isNoSuchRoute(route), isTrue);
      // A 404 with no problem body is a proxy's page or a real fault, not a missing route (#115).
      expect(isNoSuchRoute(bare), isFalse);
      expect(isNoSuchRoute(resource), isFalse);
      expect(
        isNoSuchRoute(
          const AppError(kind: AppErrorKind.http, status: 403, code: 'request-rejected'),
        ),
        isFalse,
      );
    });

    testWidgets('a transfer leg is offered no link', (tester) async {
      final shape = PlanLinkShape();
      await ledger(tester, shape);
      // Both legs are on the page, so the transfer is one row.
      await openRow(tester, l.transactions_movedTo('Emergency Fund'));
      expect(inDetail(find.text(l.transactions_panel_match)), findsNothing);
      expect(shape.asked, isEmpty);
    });
  });
}
