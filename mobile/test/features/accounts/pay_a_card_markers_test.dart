import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../bills_finders.dart';
import '../plans_harness.dart';

/// Where a card payment shows up beyond the card itself (docs/features/money-flow.md, "Pay a
/// card", #66): the check-in's *"Did you pay Citi?"*, a debt payment a card payment logged, and a
/// bill it marked paid. The recordings carry the new fields as `null`/empty, so each test fills
/// one in and reads what the phone draws from it.
void main() {
  group('the check-in question', () {
    const citiPage = (
      status: 200,
      body: {
        'accountId': 'acc-citi',
        'name': 'Citi',
        'lastFour': '1005',
        'archived': false,
        'currency': 'USD',
        'owed': '412.8000',
        'creditLimit': null,
        'utilization': null,
        'statementDay': null,
        'dueDay': 24,
        'apr': null,
        'unpaidTotal': '0.0000',
        'unpaidCount': 0,
        'items': <Object?>[],
        'payments': <Object?>[],
        'debtId': null,
        'paidThisMonth': '0.0000',
        'paidLastMonth': '0.0000',
        'minimumPayment': '35.0000',
        'nextDueDate': '2026-08-24',
      },
    );

    Object? withAmexDue(String path, Object? body) {
      if (path == '/api/accounts' && body is Map) {
        return {
          ...body,
          'content': [
            ...(body as JsonMap)['content']! as List<Object?>,
            {
              'id': 'acc-citi',
              'name': 'Citi',
              'lastFour': '1005',
              'type': 'CREDIT_CARD',
              'currency': 'USD',
              'openingBalance': '0.0000',
              'balance': '-412.8000',
              'empty': false,
              'archived': false,
              'creditLimit': null,
              'statementDay': null,
              'dueDay': 24,
              'apr': null,
              'version': 0,
            },
          ],
        };
      }
      if (path.startsWith('/api/check-ins/') && body is Map) {
        return {
          ...body,
          'steps': [
            for (final step in (body as JsonMap)['steps']! as List<Object?>)
              if ((step! as JsonMap)['step'] == 'BILLS')
                {
                  ...(step as JsonMap),
                  'cardsDue': [
                    {
                      'accountId': 'acc-citi',
                      'name': 'Citi',
                      'dueDate': '2026-08-24',
                      'owed': {'amount': '412.8000', 'currency': 'USD'},
                      'minimumPayment': {'amount': '35.0000', 'currency': 'USD'},
                      'currency': 'USD',
                    },
                  ],
                }
              else
                step,
          ],
        };
      }
      return null;
    }

    Future<FixtureServer> bills(
      WidgetTester tester, {
      String state = 'draft',
      String who = 'owner',
    }) async {
      final sent = <Object?>[];
      final server = FixtureServer.load('check-in', state: state)
        ..transform = withAmexDue
        ..intercept = (method, uri, body) {
          if (method == 'GET' && uri.path == '/api/accounts/acc-citi/card') return citiPage;
          if (method == 'POST' && uri.path == '/api/card-payments') {
            sent.add(body);
            return (
              status: 201,
              body: {
                'groupId': null,
                'total': '412.8000',
                'currency': 'USD',
                'payments': [
                  {
                    'accountId': 'acc-citi',
                    'transferGroupId': 'tg-1',
                    'amount': '412.8000',
                    'debtPaymentId': null,
                    'debtNotUpdated': null,
                    'billPaid': null,
                  },
                ],
              },
            );
          }
          return null;
        };
      addTearDown(() => expect(sent.length, lessThanOrEqualTo(1)));
      final phone = TestPhone(server: server)
        ..signedIn(who)
        ..now = DateTime.utc(2026, 8, 21, 12);
      await pumpApp(tester, phone);
      await tester.tap(find.text('More'));
      await settle(tester);
      await tester.tap(find.text('Check-in'));
      await settle(tester);
      for (final next in ['Next: categorize', 'Next: bills']) {
        await tapVisible(tester, find.text(next).last);
      }
      return server;
    }

    testWidgets('asks "Did you pay Citi?" with what it owes and the minimum', (tester) async {
      await bills(tester);

      expect(find.text('Did you pay Citi?'), findsOneWidget);
      expect(
        find.text(r'It owes $412.80, due Aug 24, 2026. The minimum is $35.00.'),
        findsOneWidget,
      );
      expect(find.text('Pay it now'), findsOneWidget);
      expect(find.text('Not yet'), findsOneWidget);
    });

    testWidgets('Not yet hides the question for this visit, and stores nothing', (tester) async {
      final server = await bills(tester);

      await tapVisible(tester, find.text('Not yet').last);

      expect(find.text('Did you pay Citi?'), findsNothing);
      expect(server.served.where((s) => !s.startsWith('GET')), isEmpty);
    });

    testWidgets('Pay it now opens Pay a card on that card, and the toast says what happened', (
      tester,
    ) async {
      final server = await bills(tester);

      await tapVisible(tester, find.text('Pay it now').last);
      expect(find.text(r'Owes $412.80'), findsOneWidget);
      expect(find.text('Citi •1005'), findsWidgets);
      await tapVisible(tester, find.text('Choose an account').last);
      await tapVisible(tester, find.text('Northbank •4412').last);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(server.served, contains('POST /api/card-payments'));
      expect(find.text(r'Paid Citi $412.80.', skipOffstage: false), findsOneWidget);
    });

    testWidgets('a viewer sees the question and neither button', (tester) async {
      await bills(tester, state: 'viewer-draft', who: 'viewer');

      expect(find.text('Did you pay Citi?'), findsOneWidget);
      expect(find.text('Pay it now'), findsNothing);
      expect(find.text('Not yet'), findsNothing);
    });
  });

  group('a debt payment a card payment logged', () {
    Future<Plans> payments(WidgetTester tester, {bool older = false}) async {
      final p = await Plans.open(
        tester,
        file: 'debt',
        prepare: (s) {
          s.transform = (path, body) {
            if (older || body is! Map) return null;
            if (path == '/api/debts/deb-0001/payments') {
              final rows = (body as JsonMap)['content']! as List<Object?>;
              return {
                ...body,
                'content': [
                  {
                    ...(rows.first! as JsonMap),
                    'fromCardPayment': {
                      'transferGroupId': 'tg-1',
                      'fromAccountName': 'Riverbank Checking',
                    },
                  },
                  ...rows.skip(1),
                ],
              };
            }
            if (path == '/api/debts/deb-0001') {
              final debt = (body as JsonMap)['debt']! as JsonMap;
              return {
                ...body,
                'debt': {...debt, 'accountId': 'acc-card'},
              };
            }
            return null;
          };
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Debt plan');
        },
      );
      await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
      await p.tap('Payments');
      return p;
    }

    testWidgets('says it came from a card payment, and where to undo it', (tester) async {
      await payments(tester);

      expect(
        find.text('From a card payment · Riverbank Checking', skipOffstage: false),
        findsOneWidget,
      );
      expect(
        find.textContaining('To undo it, undo the payment', skipOffstage: false),
        findsOneWidget,
      );
      expect(find.text('Open the card', skipOffstage: false), findsOneWidget);
    });

    testWidgets('a server a release behind says nothing of it', (tester) async {
      await payments(tester, older: true);

      expect(find.textContaining('From a card payment', skipOffstage: false), findsNothing);
      expect(find.text('Open the card', skipOffstage: false), findsNothing);
    });
  });

  group('a bill a card payment marked paid', () {
    Future<Plans> bills(WidgetTester tester, {required bool marked}) => Plans.open(
      tester,
      file: 'bills',
      state: 'paid',
      prepare: (s) {
        s.transform = (path, body) {
          if (!marked || path != '/api/bills' || body is! Map) return null;
          return {
            ...body,
            'content': [
              for (final bill in (body as JsonMap)['content']! as List<Object?>)
                {
                  ...(bill! as JsonMap),
                  'occurrences': [
                    for (final o in (bill as JsonMap)['occurrences']! as List<Object?>)
                      {
                        ...(o! as JsonMap),
                        if ((o as JsonMap)['status'] == 'PAID') ...{
                          'statusSource': 'AUTO_MATCHED',
                          'paidByCardPayment': {'transferGroupId': 'tg-1', 'date': '2026-08-03'},
                        },
                      },
                  ],
                },
            ],
          };
        };
      },
      on: (p) async {
        await p.openBills();
        await showAllPaid(tester);
      },
    );

    testWidgets('shows "Paid by a card payment" with its date, beside the auto-match tag', (
      tester,
    ) async {
      await bills(tester, marked: true);

      expect(find.text('Paid by a card payment · Aug 3, 2026'), findsWidgets);
      // The auto-match tag is among the row's facts, in its More.
      await tapVisible(
        tester,
        below(tester, find.text('More'), 'Paid by a card payment · Aug 3, 2026'),
      );
      expect(find.text('Matched automatically'), findsOneWidget);
    });

    testWidgets('a server a release behind draws no such line', (tester) async {
      await bills(tester, marked: false);

      expect(find.textContaining('Paid by a card payment'), findsNothing);
    });
  });
}
