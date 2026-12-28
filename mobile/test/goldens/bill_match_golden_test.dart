import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../features/bills_finders.dart';
import '../support/bill_match_shape.dart';
import '../support/card_bill_shape.dart';
import '../support/debt_link_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// #163: a bill's statement names on the phone. Home's one quiet line (shared with the bank's
/// matches, ADR-0082), a bill
/// question in the check-in's Needs you, and "How it shows on your statement" on the bill sheet.
/// **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> _checkIn(
  WidgetTester tester,
  Variant v, {
  String state = 'not-started',
  bool countExtra = false,
  bool card = false,
  bool held = false,
}) {
  final server = FixtureServer.load('check-in', state: state)
    ..intercept = MatchShape(
      inbox(
        countExtra: countExtra,
        asked: !card && !held,
        marked: !card && !held,
        card: card,
        held: held,
      ),
    ).call;
  final phone = TestPhone(server: server)
    ..signedIn('owner')
    ..now = DateTime.utc(2026, 8, 21, 12);
  return pumpPhone(tester, v, phone);
}

/// The demo's Greenfield row, its form open and "Match to a bill or debt" tapped.
Future<TestPhone> _matchOpen(WidgetTester tester, Variant v) async {
  final server = FixtureServer.load('demo', state: 'demo')..intercept = DebtLinkShape().call;
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'Transactions');
  // The row's detail sheet, then Split, tags or a note: the form.
  await editRow(tester, 'Greenfield Market');
  final match = find.text('Match to a bill or debt');
  await _inForm(tester, match);
  await tester.tap(match);
  await settle(tester);
  return phone;
}

/// Scrolls the form's own list until [finder] is on screen.
Future<void> _inForm(WidgetTester tester, Finder finder) async {
  if (finder.evaluate().isEmpty) {
    await tester.dragUntilVisible(finder, find.byType(ListView).last, const Offset(0, -200));
  }
  await tester.ensureVisible(finder);
  await settle(tester);
}

/// The check-in with one #176 question, its Yes tapped: what it did, and Undo.
Future<TestPhone> _answered(WidgetTester tester, Variant v, {required bool claim}) async {
  final shape = MatchShape(inbox(marked: false, asked: false, claim: claim, cardPayment: !claim));
  final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
  final phone = TestPhone(server: server)
    ..signedIn('owner')
    ..now = DateTime.utc(2026, 8, 21, 12);
  await pumpPhone(tester, v, phone);
  await openTab(tester, 'More');
  await tapVisible(tester, find.text('Check-in'));
  await tapVisible(tester, find.text(claim ? 'Yes, that was it' : 'Yes, it paid Capital One'));
  await revealIn(
    tester,
    find.text(
      claim ? 'Counted as the Aug 19, 2026 payment.' : 'Recorded as a payment to Capital One.',
    ),
  );
  return phone;
}

final List<Scenario> scenarios = [
  // #176: Yes to "Was your payment on the 3rd the 19th's?" says which date, with Undo.
  Scenario('check-in-claim-answered', bothThemes, (t, v) => _answered(t, v, claim: true)),

  // #176: Yes to "Your bank paid … Record it on {debt}?" says where it recorded it, with Undo.
  Scenario('check-in-held-recorded', bothThemes, (tester, v) async {
    final shape = MatchShape(inbox(marked: false, asked: false, held: true));
    final server = FixtureServer.load('check-in', state: 'prepaid')..intercept = shape.call;
    final phone = TestPhone(server: server)
      ..signedIn('owner')
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await tapVisible(tester, find.text('Yes, record it'));
    await revealIn(tester, find.text('Recorded on Home loan.'));
    return phone;
  }),

  // #176 G11: Yes to "Was this a payment to {card}?" says what it recorded, with Undo.
  Scenario('check-in-card-payment-answered', bothThemes, (t, v) => _answered(t, v, claim: false)),

  // #176 G3: Mark paid on a bill a card pays names the card, with Pay a card, and records nothing.
  Scenario('bill-mark-paid-card', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans');
    cardHeldBill(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openBillsTab(tester);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    return phone;
  }),

  const Scenario('home-bill-marks', bothThemes, _checkIn),

  Scenario('check-in-bill-question', [light, dark, large], (tester, v) async {
    final phone = await _checkIn(tester, v, state: 'prepaid');
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('Not this bill'));
    await revealIn(tester, find.text(r'Metro Power: $142.10 on Aug 3, 2026'));
    return phone;
  }),

  // #176: a held bank payment nothing claims any more: Record it, or leave the debt as is.
  Scenario('check-in-held-bank-payment', [light, dark, large], (tester, v) async {
    final phone = await _checkIn(tester, v, state: 'prepaid', held: true);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('No, leave the debt as is'));
    return phone;
  }),

  // #172: a card payment the bank paired, on a card with a planned extra open: Yes or No.
  Scenario('check-in-card-extra', [light, dark, large], (tester, v) async {
    final phone = await _checkIn(tester, v, state: 'prepaid', card: true);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(
      tester,
      find.text(r"Count the extra $1,350.00 toward August 2026's planned extra?"),
    );
    return phone;
  }),

  // #170: a debt's bill paid above its range, with a planned extra left: two answers, and Not this
  // bill one tap further in.
  Scenario('check-in-count-extra', bothThemes, (tester, v) async {
    final phone = await _checkIn(tester, v, state: 'prepaid', countExtra: true);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('Other answers'));
    await revealIn(
      tester,
      find.text(r"Count the extra $62.10 toward August 2026's planned extra?"),
    );
    return phone;
  }),

  // #170: "Match to a bill or debt" open on a row: the bills and the debts, a tap applying one.
  Scenario('transaction-match-open', bothThemes, (tester, v) async {
    final phone = await _matchOpen(tester, v);
    await _inForm(tester, find.text('Paying a card? Use Pay a card on Transactions.'));
    return phone;
  }),

  // #170: a debt tapped: the payment recorded, and the planned extra box under it.
  Scenario('transaction-match-debt', bothThemes, (tester, v) async {
    final phone = await _matchOpen(tester, v);
    final loan = find.widgetWithText(OutlinedButton, 'Car loan');
    await _inForm(tester, loan);
    await tester.tap(loan);
    await settle(tester);
    await _inForm(tester, find.text("Counts toward August 2026's planned extra"));
    return phone;
  }),

  Scenario('bill-statement-name', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans')
      ..intercept = (method, uri, body) {
        if (uri.path.endsWith('/statement-names') && method == 'GET') {
          return (
            status: 200,
            body: {
              'names': [
                {
                  'id': 'n-1',
                  'matchKind': 'CONTAINS',
                  'matchText': 'METRO POWER',
                  'accountId': null,
                  'accountName': null,
                },
              ],
            },
          );
        }
        if (uri.path == '/api/statement-names/preview') {
          return (
            status: 200,
            body: {
              'rows': [
                {
                  'transactionId': 't-9',
                  'date': '2026-07-19',
                  'amount': '92.1500',
                  'payeeName': 'METRO POWER 0719',
                  'accountName': 'Everyday Checking',
                },
              ],
              'matched': 3,
            },
          );
        }
        return null;
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openBillsTab(tester);
    await scrollTo(tester, 'Electricity');
    await tapVisible(tester, more('Electricity').first);
    await tapText(tester, 'Edit');
    final label = find.text('How it shows on your statement');
    await tester.scrollUntilVisible(
      label,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await tester.pump(const Duration(milliseconds: 400));
    await settle(tester);
    await tapText(tester, 'More options');
    return phone;
  }),
];
