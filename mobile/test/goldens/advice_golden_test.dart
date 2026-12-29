import 'package:flutter_test/flutter_test.dart';

import '../support/advice_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart' show scrollTo;

/// **Over by, named by account** and the **tips** (#30, #31, docs/features/money-flow.md): on the
/// Budget tab, on Home and on a card's page. The route is answered by hand (`advice_shape.dart`)
/// over the real recordings. `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Map<String, Object?> _budget() => {
  'overBy': overByOf(
    checkingId: 'acc-0001',
    checkingName: 'Everyday Checking',
    savingsId: 'acc-0002',
    savingsName: 'Emergency Fund',
    cardId: 'acc-0003',
    cardName: 'Travel Card',
  ),
  'tips': [
    payCardTip(
      cardId: 'acc-0003',
      cardName: 'Travel Card',
      fromId: 'acc-0001',
      fromName: 'Everyday Checking',
    ),
    cardSpendingTip(cardId: 'acc-0003', cardName: 'Travel Card'),
  ],
};

Future<TestPhone> _budgetTab(WidgetTester tester, Variant v, {String scrollToText = 'Tips'}) async {
  final server = FixtureServer.load('bills', state: 'plans')..advice = adviceAnswer(_budget());
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await openBillsTab(tester);
  await scrollTo(tester, scrollToText);
  return phone;
}

Future<TestPhone> _home(WidgetTester tester, Variant v) async {
  final server = FixtureServer.load('demo', state: 'demo')..advice = adviceAnswer(_budget());
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await scrollTo(tester, 'Tips');
  return phone;
}

Future<TestPhone> _card(WidgetTester tester, Variant v) async {
  final server = FixtureServer.load('cards', state: 'card')
    ..advice = adviceAnswer({
      'overBy': {
        'amount': '90.0000',
        'fromSpending': '90.0000',
        'planned': '0.0000',
        'notFromAnAccount': '0.0000',
        'accounts': [
          {
            'accountId': 'acc-travel-card',
            'accountName': 'Travel Card',
            'accountType': 'CREDIT_CARD',
            'amount': '90.0000',
            'coverFrom': null,
            'dueDate': '2026-08-28',
            'owed': '318.4400',
            'incomeCovers': true,
          },
        ],
      },
      'tips': [
        payCardTip(
          cardId: 'acc-travel-card',
          cardName: 'Travel Card',
          fromId: 'acc-everyday-checking',
          fromName: 'Everyday Checking',
        ),
      ],
    });
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await openTab(tester, 'Accounts');
  await showAccountsTab(tester, 'Credit cards');
  await tapText(tester, 'Travel Card •8820');
  await tapText(tester, 'Open the card');
  await scrollTo(tester, 'Tips');
  return phone;
}

final List<Scenario> scenarios = [
  Scenario(
    'advice-over-by',
    everyWay,
    (tester, v) => _budgetTab(tester, v, scrollToText: r'Where the $250.00 over came from'),
  ),
  const Scenario('advice-tips', everyWay, _budgetTab),
  const Scenario('advice-home', bothThemes, _home),
  const Scenario('advice-card', everyWay, _card),
];
