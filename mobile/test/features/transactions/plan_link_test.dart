import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';

/// "Is this a bill?" and "Is this a paycheck you expected?" (#112): asked after a recording and from
/// a row, answered by `plan-candidates`, linked with `plan-link`. The routes are hand-written
/// ([PlanLinkShape]); the ledger is the demo's recording.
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

  Future<void> openRow(WidgetTester tester, String payee) =>
      tapVisible(tester, find.text(payee).first);

  /// Records the recorded coffee, as the journey does.
  Future<void> recordCoffee(WidgetTester tester) async {
    await tester.ensureVisible(find.text('Everyday Checking •4417'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Everyday Checking •4417'));
    await settle(tester);
    await tester.tap(find.text('Record a transaction'));
    await settle(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '4.50');
    await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), 'Corner Kitchen');
    await tester.pump(const Duration(milliseconds: 400));
    await settle(tester);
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
      expect(thin.suggestedKey, isNull);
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

    test('only the suggested candidate is chosen, and the body is built from what was listed', () {
      final found = PlanCandidates.fromJson(
        billQuestion('t', [
          billCandidate(billId: 'a', name: 'Alpha'),
          billCandidate(billId: 'b', name: 'Beta', suggested: true, debtName: 'Car loan'),
        ]),
      );
      expect(found.suggestedKey, 'bill|b|2026-08-18');
      expect(found.attachBody(found.suggestedKey), {'billId': 'b', 'dueDate': '2026-08-18'});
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

    test('a paycheck is attached by source and date, never with a rule', () {
      final found = PlanCandidates.fromJson(
        incomeQuestion('t', [incomeCandidate(suggested: true)]),
      );
      expect(found.attachBody(found.suggestedKey, rememberRule: true, recordDebt: true), {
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

  group('after recording', () {
    testWidgets('asks "Is this a bill?", opens on the suggestion only, and links it', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          recorded: billQuestion(recorded, [
            billCandidate(billId: 'bil-0004', name: 'Internet', dueDate: '2026-08-25'),
            billCandidate(
              suggested: true,
              suggestedBy: 'RULE_MATCH',
              overdue: true,
              amountMatches: false,
            ),
          ]),
        },
      );
      final (server, _) = await ledger(tester, shape);
      await recordCoffee(tester);

      expect(find.text(l.planLink_billTitle), findsOneWidget);
      expect(find.text(l.planLink_suggestedRule), findsOneWidget);
      expect(find.text(l.planLink_overdue), findsOneWidget);
      expect(find.text(l.planLink_amountDiffers), findsOneWidget);
      expect(find.text(l.planLink_remember('Corner Kitchen')), findsOneWidget);
      // The suggested one is chosen and the other is not.
      expect(
        tester.widget<RadioListTile<String>>(find.byType(RadioListTile<String>).last).value,
        'bill|bil-0003|2026-08-18',
      );
      final group = tester.widget<RadioGroup<String>>(find.byType(RadioGroup<String>));
      expect(group.groupValue, 'bill|bil-0003|2026-08-18');
      // Nothing about a debt, and the ledger's own notice is still there.
      expect(find.textContaining('Also record this against'), findsNothing);
      expect(find.text(l.transactions_created), findsOneWidget);

      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));

      expect(shape.bodies.single, {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
      expect(writes(server).last, 'POST /api/transactions/$recorded/plan-link');
      expect(find.text(l.planLink_doneBill), findsOneWidget);
      expect(find.text(l.planLink_billTitle), findsNothing);
    });

    testWidgets('"Remember this for Corner Kitchen" sends rememberRule only when ticked', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          recorded: billQuestion(recorded, [billCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);
      await recordCoffee(tester);

      await tapVisible(tester, find.text(l.planLink_remember('Corner Kitchen')));
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));

      expect(shape.bodies.single, {
        'billId': 'bil-0003',
        'dueDate': '2026-08-18',
        'rememberRule': true,
      });
    });

    testWidgets('a bill that pays a debt asks, and says so when the payment was recorded', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          recorded: billQuestion(recorded, [billCandidate(suggested: true, debtName: 'Car loan')]),
        },
        debtPaymentRecorded: true,
      );
      await ledger(tester, shape);
      await recordCoffee(tester);

      await tapVisible(tester, find.text(l.planLink_recordDebt('Car loan')));
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));

      expect(shape.bodies.single, containsPair('recordDebtPayment', true));
      expect(find.text(l.planLink_doneBillDebt), findsOneWidget);
    });

    testWidgets('nothing is preselected when nothing is suggested, and linking waits', (
      tester,
    ) async {
      final shape = PlanLinkShape(
        candidates: {
          recorded: billQuestion(recorded, [billCandidate()]),
        },
      );
      await ledger(tester, shape);
      await recordCoffee(tester);

      expect(find.text(l.planLink_billTitle), findsOneWidget);
      expect(find.byType(RadioGroup<String>), findsOneWidget);
      expect(tester.widget<RadioGroup<String>>(find.byType(RadioGroup<String>)).groupValue, isNull);
      await revealIn(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));
      expect(
        tester
            .widget<FilledButton>(find.widgetWithText(FilledButton, l.planLink_linkBill))
            .onPressed,
        isNull,
      );
      expect(shape.bodies, isEmpty);
    });

    for (final (name, answer) in [
      ('a transfer or another currency (NONE)', noQuestion(recorded, 'FOREIGN_CURRENCY')),
      ('nothing near it', billQuestion(recorded, [])),
    ]) {
      testWidgets('$name: shows nothing at all', (tester) async {
        final shape = PlanLinkShape(candidates: {recorded: answer});
        await ledger(tester, shape);
        await recordCoffee(tester);

        expect(shape.asked, contains('GET /api/transactions/$recorded/plan-candidates'));
        expect(find.text(l.planLink_billTitle), findsNothing);
        expect(find.text(l.planLink_none), findsNothing);
        expect(find.text(l.transactions_created), findsOneWidget);
      });
    }

    testWidgets('a server a release behind answers 404: no card, no error, no row control', (
      tester,
    ) async {
      // No intercept at all: the fixture server answers 404 as an older server does.
      final server = FixtureServer.load('demo', state: 'demo');
      final phone = TestPhone(server: server)..signedIn('owner');
      await pumpApp(tester, phone);
      await openTab(tester, 'Transactions');
      await recordCoffee(tester);

      expect(find.text(l.planLink_billTitle), findsNothing);
      expect(find.text(l.error_generic), findsNothing);
      expect(find.text(l.transactions_created), findsOneWidget);

      await openRow(tester, 'Greenfield Market');
      expect(find.text(l.planLink_open_bill), findsNothing);
      expect(find.text(l.transactions_putInEnvelope), findsOneWidget);
    });

    testWidgets('a VIEWER is asked nothing and offered no link', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          greenfield: billQuestion(greenfield, [billCandidate(suggested: true)]),
        },
      );
      final (server, _) = await ledger(tester, shape, who: 'viewer', state: 'viewer');

      expect(find.text('Record a transaction'), findsNothing);
      await openRow(tester, 'Greenfield Market');
      expect(find.text(l.planLink_open_bill), findsNothing);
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
      await tapVisible(tester, find.text(l.planLink_open_bill));

      expect(find.text(l.planLink_billTitle), findsOneWidget);
      expect(
        find.text(l.planLink_billLede(r'$92.15', 'Greenfield Market', 'Aug 20, 2026')),
        findsOneWidget,
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkBill));
      expect(shape.bodies.single, {'billId': 'bil-0003', 'dueDate': '2026-08-18'});
      expect(find.text(l.planLink_doneBill), findsOneWidget);
    });

    testWidgets('money in: "Link to a paycheck", no rule to remember', (tester) async {
      final shape = PlanLinkShape(
        candidates: {
          northwind: incomeQuestion(northwind, [incomeCandidate(suggested: true)]),
        },
      );
      await ledger(tester, shape);

      await openRow(tester, 'Northwind Systems');
      await tapVisible(tester, find.text(l.planLink_open_income));

      expect(find.text(l.planLink_incomeTitle), findsOneWidget);
      expect(find.textContaining('Remember this for'), findsNothing);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.planLink_linkIncome));
      expect(shape.bodies.single, {'incomeSourceId': 'inc-0001', 'payDate': '2026-08-01'});
      expect(find.text(l.planLink_doneIncome), findsOneWidget);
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

      expect(find.text(l.transactions_fulfilsBill('Electricity')), findsOneWidget);
      expect(find.text(l.transactions_fulfilsIncome('Northwind Systems')), findsOneWidget);

      await openRow(tester, 'Greenfield Market');
      await tapVisible(tester, find.text(l.planLink_open_linked));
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
      await tapVisible(tester, find.text(l.planLink_open_linkedIncome));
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
        await tapVisible(tester, find.text(l.planLink_open_linked));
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
      await tapVisible(tester, find.text(l.planLink_open_bill));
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
      await tapVisible(tester, find.text(l.planLink_open_bill));

      expect(find.text('That could not be found. It may have been removed.'), findsOneWidget);
      expect(find.text(l.planLink_none), findsNothing);
      await tapVisible(tester, find.text(l.common_close));

      // Not switched off for the sign-in: another row still offers it, and it works.
      await openRow(tester, 'Northwind Systems');
      await tapVisible(tester, find.text(l.planLink_open_income));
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
      await tapVisible(tester, find.text(l.planLink_open_bill));
      // Closed without an error banner, and the control is gone next time.
      expect(find.text(l.error_generic), findsNothing);
      expect(find.text(l.planLink_billTitle), findsNothing);
      await openRow(tester, 'Greenfield Market');
      expect(find.text(l.planLink_open_bill), findsNothing);
    });

    test('only the no-such-route shape counts as an older server', () {
      const route = AppError(kind: AppErrorKind.http, status: 404, code: 'request-rejected');
      const resource = AppError(kind: AppErrorKind.http, status: 404, code: 'not-found');
      const bare = AppError(kind: AppErrorKind.http, status: 404);
      expect(isNoSuchRoute(route), isTrue);
      expect(isNoSuchRoute(bare), isTrue);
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
      await openRow(tester, l.transactions_transferOut);
      expect(find.text(l.planLink_open_bill), findsNothing);
      expect(shape.asked, isEmpty);
    });
  });
}
