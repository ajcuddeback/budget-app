import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';

import '../features/bills_finders.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import '../support/pay_a_card_shape.dart';
import '../support/planned_extras_shape.dart';
import 'golden_harness.dart';

/// **Pay a card** (#66, docs/features/money-flow.md): the sheet with one card and with a lump sum,
/// what Transactions says after it, the card's page with its new figures, the check-in's *"Did you
/// pay Citi?"*, a debt payment a card payment logged and a bill it marked paid.
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

const List<Variant> _sheet = [light, dark, large];

Object? _both(String path, Object? body) =>
    withAccounts(path, body, [citiAccount, euroAccount]) ?? withTravelMinimum(path, body) ?? body;

HistoryAnswer? _answers(String method, Uri uri, Object? body) {
  if (method == 'POST' && uri.path == '/api/card-payments') {
    final cards = ((body! as JsonMap)['cards']! as List<Object?>).cast<JsonMap>();
    return paidAnswer(
      [
        for (final card in cards)
          paymentOf(
            card['accountId']! as String,
            card['amount']! as String,
            extra: card['accountId'] == 'acc-citi'
                ? {
                    'debtPaymentId': 'dp-1',
                    'billPaid': {'billId': 'b-1', 'name': 'Citi payment'},
                  }
                : null,
          ),
      ],
      group: cards.length > 1 ? 'g-1' : null,
      total: cards
          .fold(Decimal.zero, (sum, c) => sum + Decimal.parse(c['amount']! as String))
          .toStringAsFixed(2),
    );
  }
  return citiPage(method, uri, minimum: '35.0000');
}

Future<TestPhone> _ledger(
  WidgetTester tester,
  Variant v, {
  String state = 'card',
  String who = 'owner',
}) async {
  final server = FixtureServer.load('cards', state: state)
    ..transform = _both
    ..intercept = _answers;
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await openTab(tester, 'Transactions');
  return phone;
}

Future<TestPhone> _sheetOpen(WidgetTester tester, Variant v) async {
  final phone = await _ledger(tester, v);
  await moreAction(tester, 'Pay a card');
  return phone;
}

Future<void> _chooseFrom(WidgetTester tester) async {
  await tapText(tester, 'Choose an account');
  await tapText(tester, 'Everyday Checking •4417');
}

final List<Scenario> scenarios = [
  // Pay a card lives in the ledger's ⋯ menu, with Move money and Import a file.
  Scenario('transactions-pay-a-card', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v);
    await openMoreMenu(tester);
    return phone;
  }),

  const Scenario('pay-a-card', _sheet, _sheetOpen),

  Scenario('pay-a-card-minimum', bothThemes, (tester, v) async {
    final phone = await _sheetOpen(tester, v);
    await tapText(tester, 'Citi •1005');
    await showAccountsTab(tester, 'Credit cards');
    await tapText(tester, 'Travel Card •8820');
    await settle(tester);
    await tapText(tester, 'Minimum');
    await _chooseFrom(tester);
    return phone;
  }),

  Scenario('pay-a-card-lump-sum', _sheet, (tester, v) async {
    final phone = await _sheetOpen(tester, v);
    await tapText(tester, 'Add another card');
    await _chooseFrom(tester);
    return phone;
  }),

  Scenario('pay-a-card-refused', bothThemes, (tester, v) async {
    final server = FixtureServer.load('cards', state: 'card')
      ..transform = _both
      ..intercept = (method, uri, body) => method == 'POST' && uri.path == '/api/card-payments'
          ? (
              status: 400,
              body: {
                'code': 'validation-failed',
                'status': 400,
                'params': {'reason': 'currency-mismatch'},
              },
            )
          : citiPage(method, uri);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'Transactions');
    await moreAction(tester, 'Pay a card');
    await _chooseFrom(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));
    return phone;
  }),

  Scenario('pay-a-card-recorded', bothThemes, (tester, v) async {
    final phone = await _sheetOpen(tester, v);
    await tapText(tester, 'Add another card');
    await _chooseFrom(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));
    return phone;
  }),

  // #172: the Travel Card's debt has $200.00 planned for August; ticked, the part is what is left.
  Scenario('pay-a-card-planned-extra', _sheet, (tester, v) async {
    final server = FixtureServer.load('cards', state: 'card')
      ..transform = (path, body) {
        if (path == '/api/accounts/acc-travel-card/card' && body is Map) {
          return {...(body as JsonMap), 'minimumPayment': '35.0000', 'paysDebtId': 'deb-0001'};
        }
        return withAccounts(path, body, [euroAccount]) ?? body;
      }
      ..plannedExtras = PlannedExtrasShape([
        plannedExtraJson(
          id: 'pex-9',
          month: '2026-08',
          amount: '200.0000',
          debtName: 'Travel Card',
        ),
      ]).answer
      ..intercept = _answers;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'Transactions');
    await moreAction(tester, 'Pay a card');
    await settle(tester);
    await tapVisible(tester, find.byType(CheckboxListTile));
    await revealIn(tester, find.text('How much of this payment counts toward it'));
    return phone;
  }),

  // #172: a payment on the card's page that counts toward a planned extra, with Stop counting this.
  Scenario('card-page-counts-extra', bothThemes, (tester, v) async {
    final server = FixtureServer.load('cards', state: 'card-in-plan')
      ..transform = (path, body) {
        if (path != '/api/accounts/acc-travel-card/card' || body is! Map) return null;
        final payments = (body as JsonMap)['payments']! as List<Object?>;
        return {
          ...body,
          'payments': [
            for (final p in payments)
              {
                ...(p! as JsonMap),
                'plannedExtra': {'plannedExtraId': 'pex-9', 'month': '2026-08', 'part': '50.0000'},
              },
          ],
        };
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Accounts');
    await showAccountsTab(tester, 'Credit cards');
    await tapText(tester, 'Travel Card •8820');
    await tapText(tester, 'Open the card');
    await revealIn(tester, find.text('Stop counting this'));
    return phone;
  }),

  Scenario('transactions-pay-a-card-viewer', bothThemes, (tester, v) {
    return _ledger(tester, v, state: 'card-viewer', who: 'viewer');
  }),

  Scenario('card-page-pay-a-card', _sheet, (tester, v) async {
    final server = FixtureServer.load('cards', state: 'card-in-plan')
      ..transform = (path, body) {
        if (path != '/api/accounts/acc-travel-card/card' || body is! Map) return null;
        final payments = (body as JsonMap)['payments']! as List<Object?>;
        return {
          ...body,
          'paidLastMonth': '120.0000',
          'payments': [
            for (final p in payments) {...(p! as JsonMap), 'groupId': 'g-1'},
          ],
        };
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Accounts');
    await showAccountsTab(tester, 'Credit cards');
    await tapText(tester, 'Travel Card •8820');
    await tapText(tester, 'Open the card');
    await revealIn(tester, find.text('Part of a lump sum'));
    return phone;
  }),

  Scenario('check-in-card-due', bothThemes, (tester, v) async {
    final server = FixtureServer.load('check-in', state: 'draft')
      ..transform = (path, body) =>
          withAccounts(path, body, [citiAccount]) ??
          (path.startsWith('/api/check-ins/') && body is Map
              ? {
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
                }
              : null);
    final phone = TestPhone(server: server)
      ..signedIn('owner')
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'More');
    await tapText(tester, 'Check-in');
    await tapText(tester, 'Next: categorize');
    await tapText(tester, 'Next: bills');
    await revealIn(tester, find.text('Pay it now'));
    return phone;
  }),

  Scenario('debt-payment-from-card', bothThemes, (tester, v) async {
    final server = FixtureServer.load('debt', state: 'plans')
      ..transform = (path, body) {
        if (body is! Map) return null;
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
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'More');
    await tapText(tester, 'Debt plan');
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await tapText(tester, 'Payments');
    await revealIn(tester, find.textContaining('From a card payment'));
    // In the middle of the screen, not on its top edge.
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 260));
    await settle(tester);
    return phone;
  }),

  Scenario('bill-paid-by-card-payment', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'paid')
      ..transform = (path, body) {
        if (path != '/api/bills' || body is! Map) return null;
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
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openBillsTab(tester);
    await showAllPaid(tester);
    await revealIn(tester, find.textContaining('Paid by a card payment').first);
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 260));
    await settle(tester);
    return phone;
  }),
];
