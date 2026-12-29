import 'package:budget_owl/core/json/json.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';
import '../../support/pay_a_card_shape.dart';

/// **Pay a card** (docs/features/money-flow.md, "Pay a card", #66) through the widget tree: the
/// sheet from Transactions (one card, a lump sum), the card's page, a viewer and a server a
/// release behind. The card page and the accounts are the real recordings; the route the backend's
/// generator has not recorded, `POST /api/card-payments`, is answered by hand, so what each test
/// reads is the body the phone sent.
void main() {
  Object? both(String path, Object? body) =>
      withAccounts(path, body, [amexAccount, euroAccount]) ?? withTravelMinimum(path, body) ?? body;

  final sent = <Object?>[];

  /// The banner's sentences: one text, a line each.
  Finder said(List<String> lines) => find.text(lines.join('\n'), skipOffstage: false);

  Future<FixtureServer> open(
    WidgetTester tester, {
    String state = 'card',
    String who = 'owner',
    Object? Function(String, Object?)? transform,
    HistoryAnswer? Function(String, Uri, Object?)? answer,
    double textScale = 1,
  }) async {
    final server = FixtureServer.load('cards', state: state)
      ..transform = transform
      ..intercept = (method, uri, body) {
        if (method == 'POST' && uri.path == '/api/card-payments') sent.add(body);
        return amexPage(method, uri) ?? answer?.call(method, uri, body);
      };
    sent.clear();
    await pumpApp(tester, TestPhone(server: server)..signedIn(who), textScale: textScale);
    await tapVisible(tester, find.text('Transactions').last);
    return server;
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  Future<void> chooseFrom(WidgetTester tester, String account) async {
    await tap(tester, 'Choose an account');
    await tap(tester, account);
  }

  group('from Transactions', () {
    testWidgets('one card: Balance is the default, Paid from is chosen, and the body is the web’s', (
      tester,
    ) async {
      final server = await open(
        tester,
        transform: both,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
            ? paidAnswer([
                paymentOf(
                  'acc-travel-card',
                  '318.4400',
                  extra: {
                    'debtPaymentId': 'dp-1',
                    'billPaid': {'billId': 'b-1', 'name': 'Travel Card payment'},
                  },
                ),
              ], total: '318.4400')
            : null,
      );

      await moreAction(tester, 'Pay a card');
      // The card that owes most is first; what it owes is said, and the quick choices are offered.
      expect(find.text(r'Owes $412.80'), findsOneWidget);
      expect(find.text('Amex •1005'), findsWidgets);
      expect(find.text('Balance'), findsOneWidget);
      await tap(tester, 'Amex •1005');
      await showAccountsTab(tester, 'Credit cards');
      await tap(tester, 'Travel Card •8820');
      expect(find.text(r'Owes $318.44'), findsOneWidget);
      await tester.pumpAndSettle();
      expect(find.text('Minimum'), findsOneWidget);
      await chooseFrom(tester, 'Everyday Checking •4417');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(sent, [
        {
          'fromAccountId': 'acc-everyday-checking',
          'date': '2026-08-20',
          'cards': [
            {'accountId': 'acc-travel-card', 'amount': '318.44'},
          ],
        },
      ]);
      expect(
        said([
          r'Paid Travel Card $318.44.',
          'Counted in your debt plan.',
          'Travel Card payment bill marked paid.',
        ]),
        findsOneWidget,
      );
      expect(server.misses, isEmpty);
    });

    testWidgets('Minimum and Other amount are told as strings, never numbers', (tester) async {
      await open(
        tester,
        transform: both,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
            ? paidAnswer([paymentOf('acc-amex', '35.5000')], total: '35.5000')
            : null,
      );

      await moreAction(tester, 'Pay a card');
      await tap(tester, 'Other amount');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount to pay'), '35.50');
      await chooseFrom(tester, 'Everyday Checking •4417');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(
        sent.single,
        containsPair('cards', [
          {'accountId': 'acc-amex', 'amount': '35.50'},
        ]),
      );
    });

    testWidgets('Minimum is offered only when the card’s page reports one', (tester) async {
      await open(tester, transform: both);

      await moreAction(tester, 'Pay a card');
      // Amex has no minimum on its page (it is not even a recorded page): no Minimum yet.
      expect(find.text('Minimum'), findsNothing);
    });

    testWidgets('a lump sum: another card, the total, one currency, and a line per card', (
      tester,
    ) async {
      await open(
        tester,
        transform: both,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
            ? paidAnswer(
                [
                  paymentOf('acc-amex', '412.8000', extra: {'debtPaymentId': 'dp-1'}),
                  paymentOf('acc-travel-card', '318.4400'),
                ],
                group: 'g-1',
                total: '731.2400',
              )
            : null,
      );

      await moreAction(tester, 'Pay a card');
      expect(find.text(r'Total: $412.80'), findsNothing);
      await tap(tester, 'Add another card');
      expect(find.text('Card 1'), findsOneWidget);
      expect(find.text('Card 2'), findsOneWidget);
      expect(find.text(r'Total: $731.24'), findsOneWidget);
      // Only the one card left, and it is in the same currency: nothing more to add.
      expect(find.text('Add another card'), findsNothing);
      // Paid from offers the dollar accounts only: not the euro one.
      await tap(tester, 'Choose an account');
      expect(find.text('Euro Savings'), findsNothing);
      await tap(tester, 'Everyday Checking •4417');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(sent.single, {
        'fromAccountId': 'acc-everyday-checking',
        'date': '2026-08-20',
        'cards': [
          {'accountId': 'acc-amex', 'amount': '412.80'},
          {'accountId': 'acc-travel-card', 'amount': '318.44'},
        ],
      });
      expect(
        said([r'Paid 2 cards, $731.24 in all.', 'Amex: Counted in your debt plan.']),
        findsOneWidget,
      );
    });

    testWidgets('an amount left empty is asked for, and nothing is sent', (tester) async {
      final server = await open(tester, transform: both);

      await moreAction(tester, 'Pay a card');
      await tap(tester, 'Other amount');
      await chooseFrom(tester, 'Everyday Checking •4417');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(find.text('This field is required.'), findsOneWidget);
      expect(sent, isEmpty);
      expect(server.served.where((s) => s.startsWith('POST')), isEmpty);
    });

    testWidgets('a refusal is said in a sentence, and the sheet stays open', (tester) async {
      await open(
        tester,
        transform: both,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
            ? (
                status: 400,
                body: {
                  'code': 'validation-failed',
                  'status': 400,
                  'params': {'reason': 'currency-mismatch'},
                },
              )
            : null,
      );

      await moreAction(tester, 'Pay a card');
      await chooseFrom(tester, 'Everyday Checking •4417');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(
        find.text(
          "The currencies don't match, so nothing was saved. No exchange rate is guessed.",
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      expect(find.text('Record payment'), findsOneWidget);
    });

    testWidgets('large type does not clip the sheet or the action', (tester) async {
      await open(tester, transform: both, textScale: 2);
      expect(tester.takeException(), isNull, reason: 'the top bar with the new action');

      await moreAction(tester, 'Pay a card');
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull);
      expect(find.text('Record payment', skipOffstage: false), findsOneWidget);
    });
  });

  group('who sees it, and on what server', () {
    testWidgets('a viewer reads the ledger and is offered no Pay a card', (tester) async {
      await open(tester, state: 'card-viewer', who: 'viewer');

      // No ⋯ menu at all: everything in it writes.
      expect(find.byTooltip('More actions'), findsNothing);
      expect(find.text('Pay a card'), findsNothing);
      expect(find.text('Move money'), findsNothing);
    });

    testWidgets('a server a release behind refuses in words, and then Pay a card is gone', (
      tester,
    ) async {
      await open(
        tester,
        transform: both,
        answer: (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
            ? (status: 404, body: {'code': 'not-found', 'status': 404})
            : null,
      );

      await moreAction(tester, 'Pay a card');
      await chooseFrom(tester, 'Everyday Checking •4417');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));
      expect(find.text('That could not be found. It may have been removed.'), findsOneWidget);

      await tester.tap(find.byTooltip('Cancel'));
      await settle(tester);
      await openMoreMenu(tester);
      expect(find.text('Pay a card'), findsNothing);
      expect(find.text('Move money'), findsOneWidget);
      await closeMenu(tester);
    });

    testWidgets('with no open card there is nothing to pay, so no action', (tester) async {
      await open(
        tester,
        transform: (path, body) {
          if (path != '/api/accounts' || body is! Map) return null;
          final content = (body as JsonMap)['content']! as List<Object?>;
          return {
            ...body,
            'content': [
              for (final a in content)
                if ((a! as JsonMap)['type'] == 'CREDIT_CARD')
                  {...(a as JsonMap), 'archived': true}
                else
                  a,
            ],
          };
        },
      );

      await openMoreMenu(tester);
      expect(find.text('Pay a card'), findsNothing);
      expect(find.text('Import a file'), findsOneWidget);
      await closeMenu(tester);
    });
  });

  group('the card’s page', () {
    Future<void> openCardPage(WidgetTester tester, {Object? Function(String, Object?)? t}) async {
      final server = FixtureServer.load('cards', state: 'card-paid')..transform = t;
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await tapVisible(tester, find.text('Accounts').last);
      await showAccountsTab(tester, 'Credit cards');
      await tapVisible(tester, find.text('Travel Card •8820').last);
      await tapVisible(tester, find.text('Open the card').last);
    }

    testWidgets('shows what was paid this and last month, the minimum and the next due date', (
      tester,
    ) async {
      await openCardPage(
        tester,
        t: (path, body) {
          if (path != '/api/accounts/acc-travel-card/card' || body is! Map) return null;
          return {...body, 'paidLastMonth': '120.0000', 'minimumPayment': '35.0000'};
        },
      );

      expect(find.text('Paid this month'), findsOneWidget);
      expect(find.text(r'$80.00'), findsWidgets);
      expect(find.text('Paid last month'), findsOneWidget);
      expect(find.text(r'$120.00'), findsOneWidget);
      expect(find.text('Minimum payment'), findsOneWidget);
      expect(find.text(r'$35.00'), findsOneWidget);
      expect(find.textContaining('Next due Aug 28, 2026'), findsOneWidget);
    });

    testWidgets('marks a payment that was part of a lump sum', (tester) async {
      await openCardPage(
        tester,
        t: (path, body) {
          if (path != '/api/accounts/acc-travel-card/card' || body is! Map) return null;
          final payments = (body as JsonMap)['payments']! as List<Object?>;
          return {
            ...body,
            'payments': [
              for (final p in payments) {...(p! as JsonMap), 'groupId': 'g-1'},
            ],
          };
        },
      );

      expect(find.text('Part of a lump sum'), findsOneWidget);
    });

    testWidgets('draws none of it for a server a release behind', (tester) async {
      await openCardPage(
        tester,
        t: (path, body) {
          if (path != '/api/accounts/acc-travel-card/card' || body is! Map) return null;
          return {
            for (final e in (body as JsonMap).entries)
              if (!const {
                'paidThisMonth',
                'paidLastMonth',
                'minimumPayment',
                'nextDueDate',
              }.contains(e.key))
                e.key: e.value,
          };
        },
      );

      expect(find.text('Paid this month'), findsNothing);
      expect(find.text('Paid last month'), findsNothing);
      expect(find.textContaining('Next due'), findsNothing);
      expect(find.text('Part of a lump sum'), findsNothing);
      expect(find.text('Pay from…'), findsOneWidget);
    });

    testWidgets('Pay from says what else it did, in the same sentences', (tester) async {
      final server = FixtureServer.load('cards', state: 'card')
        ..intercept = (method, uri, body) =>
            method == 'POST' && uri.path == '/api/accounts/acc-travel-card/card-payments'
            ? (
                status: 201,
                body: {
                  'transferGroupId': 'tg',
                  'transactionId': 'tx',
                  'date': '2026-08-20',
                  'amount': '80.0000',
                  'currency': 'USD',
                  'fromAccountId': 'acc-everyday-checking',
                  'fromAccountName': 'Everyday Checking',
                  'itemsPaid': 1,
                  'groupId': null,
                  'debtPaymentId': null,
                  'debtNotUpdated': 'invalid-date',
                  'billPaid': {'billId': 'b', 'name': 'Travel Card payment'},
                },
              )
            : null;
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await tapVisible(tester, find.text('Accounts').last);
      await showAccountsTab(tester, 'Credit cards');
      await tapVisible(tester, find.text('Travel Card •8820').last);
      await tapVisible(tester, find.text('Open the card').last);

      await tap(tester, 'Pay from…');
      await chooseFrom(tester, 'Everyday Checking •4417');
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '80.00');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

      expect(
        said([
          r'Payment of $80.00 recorded.',
          "Your debt plan wasn't updated: that date isn't one it can take.",
          'Travel Card payment bill marked paid.',
        ]),
        findsOneWidget,
      );
    });
  });
}
