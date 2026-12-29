import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/features/debt/presentation/debt_detail_screen.dart'
    show DebtTab, debtTabsOf;
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show settlePreview, withInYourPlan;
import '../../support/harness.dart';
import '../plans_harness.dart';
import '../recorded.dart';

/// The debt plan and a debt's page through the widget tree, against `debt.generated.json`. Each
/// write starts in the state the fixture chain recorded it from and must leave the server where the
/// real API was left.
void main() {
  Future<Plans> plan(WidgetTester tester, {String state = 'plans', String who = 'owner'}) =>
      Plans.open(
        tester,
        file: 'debt',
        state: state,
        who: who,
        on: (p) async {
          await p.tap('More');
          await p.tap('Debt plan');
        },
      );

  /// How many minimums-only lines Balance to zero draws.
  int baselines(WidgetTester tester) => tester
      .widget<MonthsLineChart>(find.byType(MonthsLineChart, skipOffstage: false).first)
      .series
      .where((line) => line.baseline)
      .length;

  /// Opens *More about this plan*.
  Future<void> openMore(WidgetTester tester) async {
    await tapVisible(tester, find.text('More about this plan', skipOffstage: false));
  }

  /// The page of the debt on rung 1.
  Future<Plans> detail(WidgetTester tester, {String state = 'plans', String who = 'owner'}) async {
    final p = await plan(tester, state: state, who: who);
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    return p;
  }

  Future<void> type(WidgetTester tester, String label, String text) async {
    final field = find.widgetWithText(TextFormField, label);
    await revealIn(tester, field);
    await tester.enterText(field, text);
    await tester.pump();
  }

  group('reading', () {
    testWidgets('the plan, its debts and the what-if, none naming a household', (tester) async {
      final p = await plan(tester);

      expect(
        p.server.served,
        containsAll([
          'GET /api/debt-plan',
          'GET /api/debts?includeArchived=false',
          'GET /api/debt-plan/projection?extraAmount=310.0000',
        ]),
      );
      expect(p.server.served.where((s) => s.contains('household')), isEmpty);
      expect(find.text('Debt plan'), findsWidgets);
    });

    testWidgets('a debt no bank keeps says so, with Log a payment beside it (#174)', (
      tester,
    ) async {
      await detail(tester);

      await revealIn(
        tester,
        find.text('Kept by you, not your bank. Log each payment, or mark its bill paid.'),
      );
      expect(find.widgetWithText(TextButton, 'Log a payment'), findsOneWidget);
    });

    testWidgets('a viewer sees a debt kept by hand and no Log a payment (#174)', (tester) async {
      await detail(tester, state: 'viewer', who: 'viewer');

      await revealIn(
        tester,
        find.text('Kept by you, not your bank. Log each payment, or mark its bill paid.'),
      );
      expect(find.widgetWithText(TextButton, 'Log a payment', skipOffstage: false), findsNothing);
    });

    Future<void> bankKept(WidgetTester tester, {required bool failing}) => Plans.open(
      tester,
      file: 'debt',
      prepare: (s) => s.transform = (path, body) {
        if (path != '/api/debts/deb-0001' || body is! Map) return null;
        final debt = (body as JsonMap)['debt']! as JsonMap;
        return {
          ...body,
          'debt': {
            ...debt,
            'balanceSource': 'LINKED_STATEMENT',
            'balanceStale': false,
            'balanceAsOf': '2026-07-31',
            'bankCheck': {'checkedAt': '2026-08-02T15:12:00Z', 'failing': failing},
          },
        };
      },
      on: (p) async {
        await p.tap('More');
        await p.tap('Debt plan');
        await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
      },
    );

    testWidgets("a loan the bank keeps says its figure's day and the last check apart (#174)", (
      tester,
    ) async {
      await bankKept(tester, failing: false);

      await revealIn(tester, find.textContaining("Your bank's latest figure is from"));
      expect(find.textContaining('Checked with your bank', skipOffstage: false), findsOneWidget);
      expect(find.textContaining('Updated from your bank', skipOffstage: false), findsNothing);
      expect(find.textContaining('Kept by you', skipOffstage: false), findsNothing);
    });

    testWidgets("a loan whose bank can't be reached says so plainly (#174)", (tester) async {
      await bankKept(tester, failing: true);

      await revealIn(tester, find.textContaining("Couldn't reach your bank since"));
      expect(find.textContaining('Checked with your bank', skipOffstage: false), findsNothing);
    });

    testWidgets('an estimate says it is one and what keeps it current (#174)', (tester) async {
      await detail(tester, state: 'debt-added');

      await revealIn(
        tester,
        find.text('An estimate, kept by you. Confirm it from a statement to keep it current.'),
      );
    });

    testWidgets('a debt opens by id, with its payments', (tester) async {
      final p = await detail(tester);

      expect(p.server.served, contains('GET /api/debts/deb-0001'));
      expect(p.server.served, contains('GET /api/debts/deb-0001/payments?page=0&size=50'));
      expect(find.text('Visa'), findsWidgets);
    });
  });

  group('a VIEWER', () {
    testWidgets('sees the plan and no write control', (tester) async {
      final p = await plan(tester, state: 'viewer', who: 'viewer');

      for (final control in [
        'Add a debt',
        'Pay a card',
        'Change',
        'Plan one',
        "I've paid it",
        'Pay extra',
        'Edit terms',
        'Move down',
        'My order',
      ]) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(find.byType(SegmentedButton<Strategy>), findsNothing);
      expect(find.text('Your plan uses Highest rate first.', skipOffstage: false), findsOneWidget);

      await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
      for (final control in ['Log a payment', 'Edit terms', 'Confirm the balance']) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(p.writes, isEmpty);
    });

    testWidgets("a write, if one is ever sent, is the API's translated 403", (tester) async {
      final p = await plan(tester, state: 'viewer', who: 'viewer');

      final error = await p.forced(
        (c) => c.read(debtWriterProvider).updatePlan(strategyBody(0, Strategy.snowball)),
      );

      expect(error?.status, 403);
      expect(readOnlyText(error!), 'Your role in this household is read-only.');
    });
  });

  group('a debt', () {
    testWidgets('logging a payment previews it on the server, then records it', (tester) async {
      final p = await detail(tester);

      await p.tap('Log a payment');
      await settlePreview(tester);
      expect(p.writes, ['POST /api/debts/deb-0001/payments/preview'], reason: 'the scheduled 445');
      // The demo Visa's August interest is already charged, and the server says so (ADR-0043).
      expect(
        find.textContaining("August 2026's was charged on an earlier payment"),
        findsOneWidget,
      );
      await p.tap(r'$495.00');
      await settlePreview(tester);
      await tapVisible(tester, find.text('Not tracked here'));
      await tapVisible(tester, find.textContaining('Everyday Checking').last);
      // The recording is of the body before #88 (the box is ticked by default and would send
      // recordTransaction); the ticked body is the next group's.
      await tapVisible(tester, find.text('Take it out of Everyday Checking'));
      await p.tap('Record it');

      expect(p.writes, [
        'POST /api/debts/deb-0001/payments/preview',
        'POST /api/debts/deb-0001/payments/preview',
        'POST /api/debts/deb-0001/payments',
      ]);
      expect(p.server.state, 'payment-logged');
      expect(find.textContaining('Payment recorded'), findsOneWidget);
    });

    testWidgets('a payment taken out of an account asks which bill date it paid when two are due '
        '(#176)', (tester) async {
      final p = await detail(tester);
      final sent = <Map<String, Object?>>[];
      p.server.intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments/preview') {
          return (
            status: 200,
            body: {
              'currency': 'USD',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceBefore': '5000.0000',
              'balanceAfter': '4565.0000',
              'billDatesDue': ['2026-08-07', '2026-08-21'],
            },
          );
        }
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments') {
          final b = body! as Map<String, Object?>;
          sent.add(b);
          return (
            status: 201,
            body: {
              'id': 'pay-new',
              'debtId': 'deb-0001',
              'paidDate': b['paidDate'],
              'currency': 'USD',
              'amount': '445.0000',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceAfter': '4565.0000',
              'provenance': 'USER_LOGGED',
              'recordedTransaction': true,
              'version': 0,
            },
          );
        }
        return null;
      };

      await p.tap('Log a payment');
      await settlePreview(tester);
      expect(
        find.text('Which bill date did this pay?'),
        findsNothing,
        reason: 'no money moves yet',
      );
      await tapVisible(tester, find.text('Not tracked here'));
      await tapVisible(tester, find.textContaining('Everyday Checking').last);
      await settlePreview(tester);
      await tapVisible(tester, find.text('None of them'));
      await tapVisible(tester, find.text('Aug 21, 2026').last);
      await p.tap('Record it');

      expect(sent.single['billDueDate'], '2026-08-21');
      expect(sent.single['recordTransaction'], isTrue);
    });

    testWidgets('a payment typed by hand near two open bill dates asks which it is for (0.8.3)', (
      tester,
    ) async {
      final p = await detail(tester);
      final sent = <Map<String, Object?>>[];
      p.server.intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments/preview') {
          return (
            status: 200,
            body: {
              'currency': 'USD',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceBefore': '5000.0000',
              'balanceAfter': '4565.0000',
              'billDatesNear': ['2026-08-21', '2026-08-14'],
            },
          );
        }
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments') {
          final b = body! as Map<String, Object?>;
          sent.add(b);
          return (
            status: 201,
            body: {
              'id': 'pay-new',
              'debtId': 'deb-0001',
              'paidDate': b['paidDate'],
              'currency': 'USD',
              'amount': '445.0000',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceAfter': '4565.0000',
              'provenance': 'USER_LOGGED',
              'recordedTransaction': false,
              'version': 0,
            },
          );
        }
        return null;
      };

      await p.tap('Log a payment');
      await settlePreview(tester);
      expect(find.text('Which bill date is this for?'), findsOneWidget, reason: 'no money moves');
      await tapVisible(tester, find.text('None of them'));
      await tapVisible(tester, find.text('Aug 14, 2026').last);
      await p.tap('Record it');

      expect(sent.single['billDueDate'], '2026-08-14');
    });

    testWidgets('a payment typed by hand near one open bill date asks nothing (0.8.3)', (
      tester,
    ) async {
      final p = await detail(tester);
      final sent = <Map<String, Object?>>[];
      p.server.intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments/preview') {
          return (
            status: 200,
            body: {
              'currency': 'USD',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceBefore': '5000.0000',
              'balanceAfter': '4565.0000',
              'billDatesNear': <String>[],
            },
          );
        }
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments') {
          final b = body! as Map<String, Object?>;
          sent.add(b);
          return (
            status: 201,
            body: {
              'id': 'pay-new',
              'debtId': 'deb-0001',
              'paidDate': b['paidDate'],
              'currency': 'USD',
              'amount': '445.0000',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceAfter': '4565.0000',
              'provenance': 'USER_LOGGED',
              'recordedTransaction': false,
              'version': 0,
            },
          );
        }
        return null;
      };

      await p.tap('Log a payment');
      await settlePreview(tester);
      expect(find.text('Which bill date is this for?'), findsNothing);
      await p.tap('Record it');

      expect(sent.single.containsKey('billDueDate'), isFalse);
    });

    testWidgets('a payment in a month its bill already paid says so and needs the person to say '
        'it is another (#176)', (tester) async {
      final p = await detail(tester);
      final sent = <Map<String, Object?>>[];
      p.server.intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments/preview') {
          return (
            status: 200,
            body: {
              'currency': 'USD',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceBefore': '5000.0000',
              'balanceAfter': '4565.0000',
              'paidByItsBill': {
                'amount': '445.0000',
                'paidDate': '2026-08-07',
                'dueDate': '2026-08-07',
              },
            },
          );
        }
        if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments') {
          final b = body! as Map<String, Object?>;
          sent.add(b);
          return (
            status: 201,
            body: {
              'id': 'pay-new',
              'debtId': 'deb-0001',
              'paidDate': b['paidDate'],
              'currency': 'USD',
              'amount': '445.0000',
              'interest': '10.0000',
              'principal': '435.0000',
              'balanceAfter': '4565.0000',
              'provenance': 'USER_LOGGED',
              'recordedTransaction': false,
              'version': 0,
            },
          );
        }
        return null;
      };

      await p.tap('Log a payment');
      await settlePreview(tester);
      expect(find.textContaining("This debt's bill already recorded"), findsOneWidget);
      expect(
        find.text('Tick “This is another payment” only if you really made a second payment.'),
        findsOneWidget,
      );
      expect(find.textContaining('for the Aug 7, 2026 payment'), findsOneWidget);
      await p.tap('Record it');
      expect(sent, isEmpty, reason: 'not until the person says it is another payment');
      expect(find.text('Tick this to record a second payment this month.'), findsOneWidget);

      await tapVisible(tester, find.text('This is another payment'));
      await p.tap('Record it');

      expect(sent.single['confirmSecondPayment'], isTrue);
    });

    group('taking the payment out of an account (#88)', () {
      /// Answers the payment by hand — the recording predates `recordTransaction` — and keeps
      /// what was sent.
      List<Map<String, Object?>> answerPayment(Plans p) {
        final sent = <Map<String, Object?>>[];
        p.server.intercept = (method, uri, body) {
          if (method != 'POST' || uri.path != '/api/debts/deb-0001/payments') return null;
          final b = body! as Map<String, Object?>;
          sent.add(b);
          return (
            status: 201,
            body: {
              'id': 'pay-new',
              'debtId': 'deb-0001',
              'paidDate': b['paidDate'],
              'currency': 'USD',
              'amount': '${b['amount']}.0000',
              'interest': '0.0000',
              'principal': '${b['amount']}.0000',
              'balanceAfter': '5000.0000',
              'provenance': 'USER_LOGGED',
              'paidFromAccountId': b['paidFromAccountId'],
              'recordedTransaction': b['recordTransaction'] ?? false,
              'version': 0,
            },
          );
        };
        return sent;
      }

      Future<void> payFromEverydayChecking(WidgetTester tester) async {
        await tapVisible(tester, find.text('Not tracked here'));
        await tapVisible(tester, find.textContaining('Everyday Checking').last);
      }

      testWidgets('is offered ticked once an account is chosen, and sends recordTransaction', (
        tester,
      ) async {
        final p = await detail(tester);
        final sent = answerPayment(p);

        await p.tap('Log a payment');
        await settlePreview(tester);
        expect(find.textContaining('Take it out of'), findsNothing, reason: 'no account yet');
        await payFromEverydayChecking(tester);

        expect(find.text('Take it out of Everyday Checking'), findsOneWidget);
        expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isTrue);
        await p.tap('Record it');

        expect(sent.single['paidFromAccountId'], isNotNull);
        expect(sent.single['recordTransaction'], isTrue);
      });

      testWidgets('unticked sends the body an older phone sent: no recordTransaction', (
        tester,
      ) async {
        final p = await detail(tester);
        final sent = answerPayment(p);

        await p.tap('Log a payment');
        await settlePreview(tester);
        await payFromEverydayChecking(tester);
        await tester.tap(find.text('Take it out of Everyday Checking'));
        await settle(tester);
        expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isFalse);
        await p.tap('Record it');

        expect(sent.single['paidFromAccountId'], isNotNull);
        expect(sent.single.containsKey('recordTransaction'), isFalse);
      });

      testWidgets('the "nothing new is recorded" hint is hidden while the box is ticked', (
        tester,
      ) async {
        final p = await detail(tester);
        answerPayment(p);
        final hint = find.textContaining('Nothing new is recorded in that account');

        await p.tap('Log a payment');
        await settlePreview(tester);
        expect(hint, findsOneWidget, reason: 'no account chosen yet');
        await payFromEverydayChecking(tester);
        expect(hint, findsNothing, reason: 'ticked: the transaction is recorded');
        await tester.tap(find.text('Take it out of Everyday Checking'));
        await settle(tester);
        expect(hint, findsOneWidget, reason: 'unticked: nothing is recorded again');
      });

      testWidgets('without Paid from there is no box and no field', (tester) async {
        final p = await detail(tester);
        final sent = answerPayment(p);

        await p.tap('Log a payment');
        await settlePreview(tester);
        expect(find.byType(CheckboxListTile), findsNothing);
        await p.tap('Record it');

        expect(sent.single.containsKey('recordTransaction'), isFalse);
        expect(sent.single.containsKey('paidFromAccountId'), isFalse);
      });

      testWidgets('a payment that recorded its transaction says "Taken out of {account}"', (
        tester,
      ) async {
        final p = await plan(tester);
        p.server.transform = (path, body) {
          if (!path.startsWith('/api/debts/deb-0001/payments') || body is! Map<String, Object?>) {
            return null;
          }
          final rows = body['content'];
          if (rows is! List<Object?> || rows.isEmpty) return null;
          (rows.first! as Map<String, Object?>)
            ..['paidFromAccountId'] = 'acc-0001'
            ..['recordedTransaction'] = true;
          return body;
        };
        await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
        await p.tap('Payments');

        expect(find.textContaining('Taken out of', skipOffstage: false), findsOneWidget);
        expect(find.textContaining('Paid from', skipOffstage: false), findsNothing);
      });
    });

    testWidgets("fifty more is offered on the plan's first rung only", (tester) async {
      // An extra logged against a cheaper debt counts as paid this month and comes out of what
      // the first rung would have had (ADR-0043), so the sheet does not suggest one there.
      final p = await detail(tester);
      await p.tap('Log a payment');
      await settlePreview(tester);
      expect(find.text(r'$495.00'), findsOneWidget, reason: 'the Visa is rung 1');
      Navigator.of(tester.element(find.text(r'$495.00'))).pop();
      await tester.pumpAndSettle();

      await p.tap('Next: Car loan');
      await p.tap('Log a payment');
      await settlePreview(tester);

      expect(find.textContaining('what is scheduled'), findsOneWidget);
      expect(find.text(r'$392.00'), findsNothing, reason: 'the car loan is rung 2');
    });

    testWidgets('a back-dated payment is previewed for its own month', (tester) async {
      final p = await detail(tester);

      await p.tap('Log a payment');
      await settlePreview(tester);
      // The sheet opens on Aug 20, and August's interest is already charged (ADR-0043).
      expect(find.textContaining("August 2026's was charged"), findsOneWidget);

      // Pick February 25th: no payment was made in February, so a payment dated then would carry
      // February's interest — the server is asked about February, not this month.
      await tapVisible(tester, find.byIcon(Icons.calendar_today_outlined));
      await tester.tap(find.byIcon(Icons.edit_outlined));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).last, '02/25/2026');
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
      await settlePreview(tester);

      expect(p.writes.last, 'POST /api/debts/deb-0001/payments/preview');
      expect(find.textContaining("Includes February 2026's interest of"), findsOneWidget);
    });

    testWidgets('editing the terms sends only what changed', (tester) async {
      final p = await detail(tester, state: 'payment-logged');

      await p.tap('Edit terms');
      await type(tester, 'Who you owe it to', 'Chase Bank');
      await p.tap('Save');

      expect(p.writes, ['PATCH /api/debts/deb-0001']);
      expect(p.server.state, 'terms-edited');
      expect(find.text('Terms saved.'), findsOneWidget);
    });

    testWidgets('adding a debt with the date its balance was true', (tester) async {
      final p = await plan(tester, state: 'terms-edited');

      await p.tap('Add a debt');
      await type(tester, 'What you call it', 'Store card');
      await type(tester, 'Who you owe it to', 'Argos');
      await type(tester, 'Balance now', '1240');
      await tapVisible(tester, find.text('The date that balance was true'));
      await tapVisible(tester, find.byTooltip('Switch to input'));
      await tester.enterText(find.byType(TextField).last, '05/20/2026');
      await tapVisible(tester, find.text('OK'));
      await type(tester, 'Annual rate', '29.9');
      await type(tester, 'Minimum payment', '45');
      await p.tap('Save');

      expect(p.writes, ['POST /api/debts']);
      expect(p.server.state, 'debt-added');
      expect(find.text('Debt added.'), findsOneWidget);
    });

    testWidgets('an estimate is corrected from a statement', (tester) async {
      final p = await detail(tester, state: 'debt-added');

      await p.tap('Confirm the balance');
      await p.tap('Correct it');
      await type(tester, 'What the statement says', '1180');
      await p.tap('Save the balance');

      expect(p.writes, ['POST /api/debts/deb-0004/balance']);
      expect(p.server.state, 'estimate-corrected');
    });

    testWidgets('a bill above the minimum is asked about, then answered', (tester) async {
      final p = await plan(tester, state: 'mortgage');
      await tapVisible(tester, find.bySemanticsLabel('Open Mortgage'));
      await p.tap('Terms');

      expect(
        find.text(
          r'Your $2,100.00 bill is $753.32 more than the $1,346.68 minimum. What is the rest?',
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      await type(tester, 'Escrow, each payment', '600');
      await p.tap('Save what the bill pays');

      expect(p.writes, ['PATCH /api/debts/deb-0009']);
      expect(p.server.state, 'mortgage-answered');
      expect(
        find.text(
          r'$2,100.00 payment: $1,500.00 to the loan ($153.32 extra).',
          skipOffstage: false,
        ),
        findsOneWidget,
      );
    });

    testWidgets("the form shows the bill's extra read-only above the extra you pay yourself", (
      tester,
    ) async {
      final p = await plan(tester, state: 'mortgage-answered');
      await tapVisible(tester, find.bySemanticsLabel('Open Mortgage'));
      await p.tap('Terms');
      expect(
        find.text(
          r'Extra each month: $153.32 from the bill + $0.00 on your own.',
          skipOffstage: false,
        ),
        findsOneWidget,
      );

      await p.tap('Edit terms');
      final fromBill = find.widgetWithText(TextFormField, 'Extra from your bill');
      await tester.scrollUntilVisible(
        fromBill,
        200,
        scrollable: find
            .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
            .last,
        maxScrolls: 30,
      );

      final field = tester.widget<TextField>(
        find.descendant(of: fromBill, matching: find.byType(TextField)),
      );
      expect(field.readOnly, isTrue);
      expect(field.enabled, isNot(false));
      expect(find.text(r'$153.32 a month'), findsOneWidget);
      expect(find.text('Extra from your bill'), findsOneWidget);
      expect(
        find.text(r'Worked out from your $2,100.00 bill, less the minimum and escrow.'),
        findsOneWidget,
      );
      await tester.scrollUntilVisible(
        find.text('Extra you pay on top of the bill'),
        100,
        scrollable: find
            .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
            .last,
        maxScrolls: 30,
      );
      expect(find.text('Extra you pay on top of the bill'), findsOneWidget);
      expect(find.text('Only add money you pay separately.'), findsOneWidget);
      expect(find.text('Your own extra each month'), findsNothing);
    });

    testWidgets('the Schedule tab shows the schedule card, then Interest: before and after', (
      tester,
    ) async {
      final p = await plan(tester, state: 'mortgage-answered');
      await tapVisible(tester, find.bySemanticsLabel('Open Mortgage'));
      await p.tap('Schedule');

      final schedule = tester.getTopLeft(find.text('Show the schedule')).dy;
      final saved = tester.getTopLeft(find.text('Interest: before and after')).dy;
      expect(schedule, lessThan(saved));
    });

    testWidgets('the schedule is read only when it is opened', (tester) async {
      final p = await plan(tester, state: 'mortgage-answered');
      await tapVisible(tester, find.bySemanticsLabel('Open Mortgage'));

      expect(p.server.served.where((s) => s.endsWith('/schedule')), isEmpty);
      await p.tap('Schedule');
      expect(p.server.served.where((s) => s.endsWith('/schedule')), isEmpty);
      await p.tap('Show the schedule');

      expect(p.server.served, contains('GET /api/debts/deb-0009/schedule'));
      expect(find.textContaining('2026: paid ', skipOffstage: false), findsOneWidget);
    });

    testWidgets('a stale balance is confirmed as it stands', (tester) async {
      final p = await detail(tester, state: 'stale-added');

      await p.tap('Confirm the balance');
      await p.tap(r'Confirm $860.00');

      expect(p.writes, ['POST /api/debts/deb-0005/balance']);
      expect(p.server.state, 'stale-confirmed');
    });
  });

  group('the debt page in tabs (#59)', () {
    String where(Plans p) =>
        p.container.read(routerProvider).routeInformationProvider.value.uri.toString();
    final tabs = find.byType(Tab);

    testWidgets('a header that always shows, and Overview until another is chosen', (tester) async {
      final p = await detail(tester);

      expect(find.textContaining(' owed · '), findsOneWidget);
      expect(find.text('Overview'), findsOneWidget);
      expect(find.text('Payments'), findsOneWidget);
      expect(find.text('Terms'), findsOneWidget);
      expect(find.text('Balance now'), findsOneWidget);
      expect(find.text('Balance over time', skipOffstage: false), findsWidgets);
      expect(find.text('Loan terms'), findsNothing);
      expect(find.text('Payment history'), findsNothing);
      expect(where(p), isNot(contains('tab=')));
    });

    testWidgets('choosing a tab puts it in the location and swaps the panel, header kept', (
      tester,
    ) async {
      final p = await detail(tester);

      await p.tap('Payments');
      expect(where(p), endsWith('?tab=payments'));
      expect(find.text('Payment history'), findsOneWidget);
      expect(find.text('Balance now'), findsNothing);
      expect(find.textContaining(' owed · '), findsOneWidget);

      await p.tap('Terms');
      expect(where(p), endsWith('?tab=terms'));
      expect(find.text('Loan terms'), findsOneWidget);
      expect(find.text('Payment history'), findsNothing);
    });

    testWidgets('a tab is exposed to a screen reader as a selected tab', (tester) async {
      final p = await detail(tester);
      await p.tap('Payments');

      expect(
        tester.getSemantics(find.widgetWithText(Tab, 'Payments')),
        isSemantics(label: 'Payments\nTab 2 of 4', isSelected: true),
      );
      expect(
        tester.getSemantics(find.widgetWithText(Tab, 'Terms')),
        isSemantics(label: 'Terms\nTab 4 of 4', isSelected: false),
      );
      expect(tabs, findsNWidgets(4));
    });

    testWidgets('?tab= chooses it; an unknown or hidden one is Overview', (tester) async {
      final p = await detail(tester);
      final router = p.container.read(routerProvider)..go('/more/debt-plan/deb-0001?tab=terms');
      await settle(tester);
      expect(find.text('Loan terms'), findsOneWidget);

      router.go('/more/debt-plan/deb-0001?tab=nonsense');
      await settle(tester);
      expect(find.text('Balance now'), findsOneWidget);

      router.go('/more/debt-plan/deb-0001?tab=schedule');
      await settle(tester);
      expect(find.text('Show the schedule'), findsOneWidget);
    });

    testWidgets('with no ?tab=, the tab last chosen this session', (tester) async {
      final p = await detail(tester);
      await p.tap('Payments');

      p.container.read(routerProvider).go('/more/debt-plan/deb-0001');
      await settle(tester);

      expect(find.text('Payment history'), findsOneWidget);
    });

    test('a server a release behind sends no schedule or saving, so no Schedule tab', () {
      final recorded = Recorded('debt');
      final json = Map<String, Object?>.of(recorded.answer('plans', '/api/debts/deb-0001'))
        ..remove('interestSaved')
        ..remove('beforeAfter');

      expect(debtTabsOf(DebtDetail.fromJson(json)), [
        DebtTab.overview,
        DebtTab.payments,
        DebtTab.terms,
      ]);
      expect(debtTabsOf(DebtDetail.fromJson(recorded.answer('plans', '/api/debts/deb-0001'))), [
        DebtTab.overview,
        DebtTab.payments,
        DebtTab.schedule,
        DebtTab.terms,
      ]);
    });

    test('the in-your-plan line is parsed when sent, and empty when missing or null', () {
      final recorded = Recorded('debt');
      final json = Map<String, Object?>.of(recorded.answer('plans', '/api/debts/deb-0001'));

      expect(DebtDetail.fromJson(json).inYourPlan, isEmpty);
      expect(DebtDetail.fromJson({...json, 'inYourPlan': null}).inYourPlan, isEmpty);
      final sent = DebtDetail.fromJson({
        ...json,
        'inYourPlan': [
          {'month': '2026-08', 'balance': '6180.0000'},
          {'month': '2026-09', 'balance': '5000.5000'},
        ],
      });
      expect(sent.inYourPlan.map((p) => (p.month, p.balance)), [
        ('2026-08', '6180.0000'),
        ('2026-09', '5000.5000'),
      ]);
    });

    group('the in-your-plan line', () {
      Future<Plans> opened(WidgetTester tester, {required bool sent}) async {
        final p = await Plans.open(
          tester,
          file: 'debt',
          prepare: (s) {
            if (sent) s.transform = withInYourPlan;
          },
          on: (p) async {
            await p.tap('More');
            await p.tap('Debt plan');
          },
        );
        await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
        return p;
      }

      testWidgets('is drawn, keyed and explained when a planned extra reaches the debt', (
        tester,
      ) async {
        await opened(tester, sent: true);

        expect(find.text('In your plan, with planned extras', skipOffstage: false), findsWidgets);
        expect(
          find.textContaining('Gone by uses your regular', skipOffstage: false),
          findsOneWidget,
        );
        expect(find.bySemanticsLabel(RegExp('In your plan, with planned extras')), findsWidgets);
      });

      testWidgets('is absent, with no note, when none does', (tester) async {
        await opened(tester, sent: false);

        expect(find.text('In your plan, with planned extras', skipOffstage: false), findsNothing);
        expect(find.textContaining('Gone by uses your regular', skipOffstage: false), findsNothing);
      });
    });

    testWidgets('a debt with a schedule has the tab, and the schedule is not read until opened', (
      tester,
    ) async {
      final p = await plan(tester, state: 'mortgage-answered');
      await tapVisible(tester, find.bySemanticsLabel('Open Mortgage'));

      expect(find.text('Schedule'), findsOneWidget);
      expect(tabs, findsNWidgets(4));
      await p.tap('Schedule');
      expect(find.text('Show the schedule'), findsOneWidget);
    });

    testWidgets('the previous and next buttons keep the tab', (tester) async {
      final p = await detail(tester);
      await p.tap('Terms');

      await tapVisible(tester, find.textContaining('Next: '));
      expect(where(p), endsWith('?tab=terms'));
    });
  });

  group('the plan', () {
    testWidgets('snowball, avalanche, your own order, then a move', (tester) async {
      final p = await plan(tester, state: 'stale-confirmed');

      await p.press('Smallest first');
      expect(p.server.state, 'snowball');
      await p.press('Highest rate first');
      expect(p.server.state, 'avalanche');
      await p.press('My order');
      expect(p.server.state, 'custom');
      await tapVisible(tester, find.byKey(const ValueKey('rung-down-1')));
      expect(p.server.state, 'custom-moved');
      expect(p.writes, List.filled(4, 'PUT /api/debt-plan'));
    });

    testWidgets('the extra, on top of the minimums', (tester) async {
      final p = await plan(tester, state: 'custom-moved');

      await tapVisible(tester, find.bySemanticsLabel('Change the extra'));
      expect(
        find.text('On top of your minimums. Minimums are always paid.', skipOffstage: false),
        findsOneWidget,
      );
      await type(tester, 'Extra towards debt each month', '1355');
      await p.tap('Save');

      expect(p.writes, ['PUT /api/debt-plan']);
      expect(p.server.state, 'amount');
      expect(find.text('Extra saved.', skipOffstage: false), findsOneWidget);
    });

    testWidgets('draws no extra beside the plan and says what the extra buys', (tester) async {
      await plan(tester);

      expect(baselines(tester), 1);
      await openMore(tester);
      expect(
        find.textContaining('less interest than with no extra', skipOffstage: false),
        findsOneWidget,
      );
    });

    testWidgets('marks each debt’s payoff month, in the month its row clears, and lists them', (
      tester,
    ) async {
      await plan(tester);

      final plan0 = Plan.fromJson(Recorded('debt').answer('plans', '/api/debt-plan'));
      for (final rung in plan0.planGroup!.selected.rungs) {
        if (rung.payoffMonth == null) continue;
        // The list under the chart names each rung with the month its own Clears says.
        expect(find.textContaining('${rung.name} · ', skipOffstage: false), findsWidgets);
      }
      expect(find.bySemanticsLabel(RegExp('^When each debt clears')), findsOneWidget);
    });

    testWidgets('lists each type soonest first, and the interest saved with its subtraction', (
      tester,
    ) async {
      await plan(tester);
      // Under More about this plan, closed until asked for.
      expect(find.text('By type', skipOffstage: false), findsNothing);
      await openMore(tester);

      expect(find.text('By type', skipOffstage: false), findsOneWidget);
      expect(find.text('Interest: before and after', skipOffstage: false), findsOneWidget);
      expect(find.textContaining('You save ', skipOffstage: false), findsOneWidget);
      expect(find.textContaining(' − ', skipOffstage: false), findsWidgets);
    });

    testWidgets('says when the roll-over reaches each lower rung', (tester) async {
      await plan(tester);

      expect(find.textContaining(' once Visa is gone', skipOffstage: false), findsOneWidget);
    });

    testWidgets('names the paid-off debt whose minimum the plan kept', (tester) async {
      await plan(tester, state: 'freed');

      expect(find.textContaining('freed from Store card', skipOffstage: false), findsOneWidget);
    });

    testWidgets('no extra draws no comparison line and claims no saving from one', (tester) async {
      await plan(tester, state: 'minimums');

      expect(baselines(tester), 0);
      await openMore(tester);
      expect(find.textContaining('than with no extra', skipOffstage: false), findsNothing);
      expect(find.textContaining('Debt-free', skipOffstage: false), findsWidgets);
    });
  });

  group('with writes off', () {
    testWidgets('the writer itself refuses, offline or unconfirmed, and sends nothing', (
      tester,
    ) async {
      final p = await plan(tester);
      final before = p.server.served.length;
      Future<void> write(ProviderContainer c) =>
          c.read(debtWriterProvider).updatePlan(strategyBody(0, Strategy.snowball));

      await p.believeOffline();
      expect((await p.forced(write))?.isConnectivity, isTrue);
      await p.reachable();
      await p.unconfirm();
      expect((await p.forced(write))?.isConnectivity, isTrue);
      expect(p.server.served.length, before);
    });

    testWidgets('offline, logging a payment is refused before a sheet opens', (tester) async {
      final p = await detail(tester);
      await p.goOffline();
      final before = p.server.served.length;

      await p.tap('Log a payment');

      expect(find.text('Record it'), findsNothing);
      expect(find.text(offlineSentence, skipOffstage: false), findsOneWidget);
      expect(p.server.served.length, before);
    });

    testWidgets('offline, a strategy is not changed and nothing is sent', (tester) async {
      final p = await plan(tester);
      await p.goOffline();
      final before = p.server.served.length;

      await p.press('Smallest first');
      await p.tap('Add a debt');

      expect(find.text('Save'), findsNothing);
      expect(find.text(offlineSentence, skipOffstage: false), findsOneWidget);
      expect(p.server.served.length, before);
    });

    testWidgets('with the version unconfirmed, the refusal says so, not "offline"', (tester) async {
      final p = await plan(tester);
      await p.unconfirm();
      final before = p.server.served.length;

      await p.press('Smallest first');

      expect(find.textContaining(unconfirmedSentence, skipOffstage: false), findsOneWidget);
      expect(find.text(offlineSentence, skipOffstage: false), findsNothing);
      expect(p.server.served.length, before);
    });
  });

  group('redesign (A)', () {
    Finder chipIn(Key key) => find.descendant(
      of: find.byKey(key, skipOffstage: false),
      matching: find.byType(StatusChip, skipOffstage: false),
    );
    String chipLabel(WidgetTester tester, Finder chip) => tester.widget<StatusChip>(chip).label;

    testWidgets('the plan card says when, what is left and how much sooner', (tester) async {
      await plan(tester);
      final plan0 = Plan.fromJson(Recorded('debt').answer('plans', '/api/debt-plan'));
      final group = plan0.planGroup!;

      expect(find.textContaining('Debt-free by ', skipOffstage: false), findsWidgets);
      expect(find.textContaining('to go across 3 debts.', skipOffstage: false), findsOneWidget);
      final sooner = group.interestSaved?.monthsSooner;
      if (sooner != null && sooner > 0) {
        expect(
          find.textContaining('sooner than minimums only.', skipOffstage: false),
          findsOneWidget,
        );
      }
      for (final label in ['Each month', 'Minimums', 'Your extra']) {
        expect(
          chipIn(
            ValueKey(
              'plan-figure-debt.plan.${switch (label) {
                'Each month' => 'eachMonth',
                'Minimums' => 'minimums',
                _ => 'yourExtra',
              }}',
            ),
          ),
          findsNothing,
          reason: label,
        );
      }
    });

    testWidgets('never drops the Estimate chip from Interest saved on the plan card', (
      tester,
    ) async {
      await plan(tester);

      final chip = chipIn(const ValueKey('plan-figure-debt.plan.interestSaved'));
      expect(chip, findsOneWidget);
      expect(chipLabel(tester, chip), 'Estimate');
    });

    for (final key in ['debt.interest.baseline', 'debt.interest.plan', 'debt.interest.saved']) {
      testWidgets('never drops the Estimate chip from $key on the Interest card', (tester) async {
        await plan(tester);

        final chip = chipIn(ValueKey('interest-$key'));
        expect(chip, findsOneWidget);
        expect(chipLabel(tester, chip), 'Estimate');
      });
    }

    testWidgets('marks an estimated balance Estimate on its rung', (tester) async {
      await plan(tester, state: 'debt-added');

      expect(
        find.descendant(
          of: find.byType(StatusChip, skipOffstage: false),
          matching: find.text('Estimate', skipOffstage: false),
        ),
        findsWidgets,
      );
    });

    testWidgets('Plan one opens the planned-extra sheet and sends nothing until saved', (
      tester,
    ) async {
      final p = await plan(tester);

      await tapVisible(tester, find.bySemanticsLabel('Plan one extra payment'));

      expect(find.text('Which debt'), findsOneWidget);
      expect(p.writes, isEmpty);
    });
  });
}
