import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/bank_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';

/// The Accounts tab (accounts.md, *Redesign (A)*), from `accounts.generated.json`
/// (MobileAccountsFixtureIT): light and dark, right-to-left and text 2.0 for the screen, and its
/// `VIEWER`, offline-stale and error states; then, from the demo recording with a bank link
/// (`bank_shape.dart`) and the debt recording's debts, the three groups together.
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

const List<Variant> _sheet = [light, dark, large];

/// `/api/debts`, which the accounts recording predates: a server a release behind (404), unless a
/// scenario hands over a recorded body.
HistoryAnswer? Function(String, Uri, Object?) _debts([Object? body]) =>
    (method, uri, _) => method == 'GET' && uri.path == '/api/debts'
    ? (body == null
          ? (status: 404, body: {'status': 404, 'code': 'request-rejected'})
          : (status: 200, body: body))
    : null;

/// The debt plan's debts as DebtFixtureIT recorded them in [state].
Object? _recordedDebts(String state) =>
    fixtureBody('debt', state: state, path: '/api/debts?includeArchived=false');

Future<TestPhone> _accounts(
  WidgetTester tester,
  Variant v, {
  String state = 'accounts',
  String who = 'owner',
  HistoryAnswer? Function(String, Uri, Object?)? intercept,
}) async {
  final phone = await signedInPhone(tester, v, file: 'accounts', state: state, who: who);
  (phone.server as FixtureServer).intercept = intercept ?? _debts();
  await tapText(tester, 'Accounts');
  return phone;
}

/// The demo household with its checking account linked to Riverbank (a gap of $46.60), the car loan
/// kept from the bank, and the debt recording's debts — an estimate among them.
Future<TestPhone> _allGroups(WidgetTester tester, Variant v, {String who = 'owner'}) async {
  final server = FixtureServer.load('demo', state: 'demo')
    ..bank = BankShape(
      connections: [
        {
          ...connection(),
          'loans': [
            {
              'id': 'lln-1',
              'debtId': 'deb-0002',
              'debtName': 'Car loan',
              'bankName': 'Riverbank',
              'bankAccountName': 'Auto Loan',
              'createdDebt': false,
              'flag': null,
              'bankBalance': '10650.0000',
              'currency': 'USD',
              'balanceAsOf': '2026-08-20T09:00:00Z',
            },
          ],
        },
      ],
    ).call
    ..transform = withBankOnChecking
    ..intercept = (method, uri, body) =>
        meAs(who, method, uri) ??
        (uri.path.endsWith('/bank-gap') ? (status: 200, body: gapBody()) : null) ??
        _debts(_recordedDebts('debt-added'))(method, uri, body);
  final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
  await tapText(tester, 'Accounts');
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('accounts', everyWay, _accounts),

  // As wide as a tablet: the mascot's pointer under the groups, which a phone leaves out.
  Scenario('accounts-wide', const [tablet], (tester, v) async {
    final phone = await _accounts(tester, v);
    await revealIn(tester, find.text('Linked or by hand?'));
    return phone;
  }),

  Scenario('accounts-archived', bothThemes, (tester, v) async {
    final phone = await _accounts(tester, v);
    await tapText(tester, 'Show 2 archived');
    await revealIn(tester, find.text('Old Joint Account'));
    return phone;
  }),

  Scenario('accounts-viewer', bothThemes, (tester, v) {
    return _accounts(tester, v, state: 'accounts-viewer', who: 'viewer');
  }),

  // The first tab, Cash & savings: linked (with the gap line) and kept by hand together.
  const Scenario('accounts-linked', everyWay, _allGroups),

  Scenario('accounts-linked-gap', bothThemes, (tester, v) async {
    final phone = await _allGroups(tester, v);
    await tester.tap(find.textContaining('Your bank says'));
    await settle(tester);
    return phone;
  }),

  // Loans: from the bank and by hand, each with its progress and payoff month.
  Scenario('accounts-owed', [light, dark, large], (tester, v) async {
    final phone = await _allGroups(tester, v);
    await showAccountsTab(tester, 'Loans');
    await revealIn(tester, find.text('Loans').last);
    return phone;
  }),

  // Credit cards: the card's terms, usage and Pay this card, and a card debt's Estimate chip.
  Scenario('accounts-cards', [light, dark, large], (tester, v) async {
    final phone = await _allGroups(tester, v);
    await showAccountsTab(tester, 'Credit cards');
    await revealIn(tester, find.text('Travel Card •8820'));
    return phone;
  }),

  Scenario(
    'accounts-linked-viewer',
    bothThemes,
    (tester, v) => _allGroups(tester, v, who: 'viewer'),
  ),

  // A debts read that fails says so in its own card; the rest of the screen stays.
  Scenario('accounts-owed-failed', bothThemes, (tester, v) async {
    final phone = await _accounts(
      tester,
      v,
      intercept: (method, uri, body) => uri.path == '/api/debts'
          ? (status: 500, body: <String, Object?>{'status': 500, 'code': 'internal-error'})
          : null,
    );
    await showAccountsTab(tester, 'Loans');
    await revealIn(tester, find.text("Couldn't load this part. Try again."));
    return phone;
  }),

  Scenario('accounts-offline-stale', bothThemes, (tester, v) async {
    final phone = await _accounts(tester, v);
    (phone.server as FixtureServer).offline = true;
    phone.now = demoNow.add(const Duration(hours: 2));
    await tester.fling(find.byType(ListView).last, const Offset(0, 400), 1000);
    await settle(tester);
    return phone;
  }),

  Scenario('accounts-error', bothThemes, (tester, v) async {
    final server = FixtureServer.load('accounts', state: 'accounts')
      ..offlineAfter = 'GET /api/auth/me';
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Accounts');
    return phone;
  }),

  Scenario('accounts-row-actions', bothThemes, (tester, v) async {
    final phone = await _accounts(tester, v);
    await tapText(tester, 'Everyday Checking •4417');
    return phone;
  }),

  Scenario('account-add', _sheet, (tester, v) async {
    final phone = await _accounts(tester, v);
    await tapText(tester, 'Add an account');
    return phone;
  }),

  // #147: a new card is asked what it owed, with Owed chosen; no minus key needed.
  Scenario('account-add-card', everyWay, (tester, v) async {
    final phone = await _accounts(tester, v);
    await tapText(tester, 'Add an account');
    await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Metro Credit Card');
    await _chooseType(tester, 'Credit card');
    // The sheet's list builds lazily: at double text size the field is past what is built, so
    // scroll the sheet itself (the last Scrollable is a text field's own).
    await tester.scrollUntilVisible(
      find.widgetWithText(TextFormField, 'Owed when you started'),
      200,
      scrollable: find.ancestor(of: find.text('Currency'), matching: find.byType(Scrollable)).first,
    );
    await revealIn(tester, find.widgetWithText(TextFormField, 'Owed when you started'));
    await tester.enterText(find.widgetWithText(TextFormField, 'Owed when you started'), '420.50');
    await settle(tester);
    return phone;
  }),

  Scenario('account-add-refused', bothThemes, (tester, v) async {
    final phone = await _accounts(tester, v);
    await tapText(tester, 'Add an account');
    await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Cash Tin');
    await _chooseType(tester, 'Cash');
    await tester.enterText(find.widgetWithText(TextFormField, 'Currency'), 'ZZZ');
    await tester.enterText(find.widgetWithText(TextFormField, 'Opening balance'), '40.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
    await settle(tester);
    return phone;
  }),

  Scenario('account-edit-locked', bothThemes, (tester, v) async {
    final phone = await _accounts(tester, v);
    await tapText(tester, 'Everyday Checking •4417');
    await tapText(tester, 'Edit');
    await revealIn(tester, find.widgetWithText(TextFormField, 'Opening balance'));
    return phone;
  }),

  Scenario('account-conflict', bothThemes, (tester, v) async {
    final phone = await _accounts(tester, v, state: 'account-deleted');
    await tapText(tester, 'Everyday Checking •4417');
    await tapText(tester, 'Edit');
    await revealIn(tester, find.widgetWithText(TextFormField, 'Opening balance'));
    await tester.enterText(find.widgetWithText(TextFormField, 'Opening balance'), '1700.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
    await settle(tester);
    return phone;
  }),
];

Future<void> _chooseType(WidgetTester tester, String type) async {
  await tapVisible(tester, find.text('Current account').last);
  // At double text size the menu scrolls, and 0.9.0's taller lines put the type below its fold.
  await tapVisible(tester, find.text(type).last);
}
