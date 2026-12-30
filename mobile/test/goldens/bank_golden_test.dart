import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';

import '../support/bank_row_shape.dart';
import '../support/bank_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import '../support/plan_link_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart' show below, settlePreview;

/// Bank connections: settings, linking, "Same one?", the account's bank figures and a synced row.
/// The recordings are the demo's; the bank routes are written by hand (`bank_shape.dart`).
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<TestPhone> _phone(
  WidgetTester tester,
  Variant v,
  BankShape shape, {
  Object? Function(String path, Object? body)? transform,
  HistoryAnswer? Function(String method, Uri uri, Object? body)? intercept,
}) {
  final server = FixtureServer.load('demo', state: 'demo')
    ..bank = shape.call
    ..transform = transform ?? withBankOnLinked(shape)
    ..intercept = intercept;
  return pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
}

Future<TestPhone> _settings(WidgetTester tester, Variant v, BankShape shape) async {
  final phone = await _phone(tester, v, shape);
  await tapText(tester, 'More');
  await tapText(tester, 'Banks');
  return phone;
}

/// Scrolls so [finder] starts at the top of the screen.
Future<void> _toTop(WidgetTester tester, Finder finder) async {
  await revealIn(tester, finder);
  await Scrollable.ensureVisible(tester.element(finder), alignment: 0);
  await settle(tester);
}

Future<void> _down(WidgetTester tester, double by) async {
  await tester.drag(find.byType(Scrollable).last, Offset(0, -by));
  await settle(tester);
}

BankShape _connected() => BankShape(
  connections: [
    connection(
      status: 'PARTIAL',
      messages: ['Sign in at Riverbank again to keep this account updating.'],
      links: [
        bankLink(unreadableRows: 1),
        bankLink(
          id: 'link-2',
          accountId: 'acc-0002',
          accountName: 'Emergency Fund',
          bankAccountName: 'Savings 9021',
          bankBalance: '6420.0000',
          flag: 'MISSING',
        ),
      ],
    ),
  ],
);

final List<Scenario> scenarios = [
  Scenario('bank-settings', everyWay, (tester, v) => _settings(tester, v, _connected())),

  Scenario('bank-settings-controls', everyWay, (tester, v) async {
    final phone = await _settings(tester, v, _connected());
    await _down(tester, 2000);
    return phone;
  }),

  Scenario(
    'bank-acknowledgement',
    bothThemes,
    (tester, v) => _settings(tester, v, BankShape(acknowledged: false, connections: [])),
  ),

  Scenario(
    'bank-not-configured',
    bothThemes,
    (tester, v) => _settings(tester, v, BankShape(configured: false)),
  ),

  // Switched off in Admin (#158, ADR-0077): what the administrator reads, and the way to Admin.
  Scenario(
    'bank-switched-off',
    bothThemes,
    (tester, v) => _settings(tester, v, BankShape(enabled: false)),
  ),

  Scenario(
    'bank-suspended',
    bothThemes,
    (tester, v) => _settings(
      tester,
      v,
      BankShape(
        connections: [connection(status: 'SUSPENDED', suspendReason: 'RESTORED')],
      ),
    ),
  ),

  Scenario('bank-setup-token', bothThemes, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(connections: []));
    await tapText(tester, 'Connect your bank');
    await tester.enterText(find.byType(TextField), 'a-setup-token-that-is-never-shown');
    await settle(tester);
    return phone;
  }),

  Scenario('bank-link-accounts', everyWay, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(connections: [connection(links: [])]));
    await tapText(tester, 'Link more accounts');
    return phone;
  }),

  Scenario('bank-link-choices', bothThemes, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(connections: [connection(links: [])]));
    await tapText(tester, 'Link more accounts');
    await useAs(tester, 'An existing account');
    await useAs(tester, 'A new account', index: -1);
    await _down(tester, 300);
    return phone;
  }),

  // A brokerage tracked as an investment (#99): the choice, its hint and the investment picker.
  Scenario('bank-link-invest', bothThemes, (tester, v) async {
    final phone = await _settings(
      tester,
      v,
      BankShape(connections: [connection(links: [])])..brokerage = true,
    );
    await tapText(tester, 'Link more accounts');
    await useAs(tester, 'An investment', index: -1);
    await revealIn(tester, find.text('Investment name'));
    return phone;
  }),

  // A tracked brokerage on its connection: valued, no rows, a holding the bank sent unread.
  Scenario('bank-settings-investment', everyWay, (tester, v) async {
    final phone = await _settings(
      tester,
      v,
      BankShape(
        connections: [
          connection(investments: [investmentLink(holdingsSkipped: 1)]),
        ],
      ),
    );
    await revealIn(tester, find.text('Stop tracking'));
    return phone;
  }),

  // A new card from the bank: its opening balance is what it owes, with I owe this chosen (#147).
  Scenario('bank-link-new-card', bothThemes, (tester, v) async {
    final shape = BankShape(connections: [connection(links: [])])..savingsBalance = '-523.1000';
    final phone = await _settings(tester, v, shape);
    await tapText(tester, 'Link more accounts');
    await useAs(tester, 'A new account', index: -1);
    await tapVisible(tester, find.text('Type').last);
    await tester.tap(find.text('Credit card').last);
    await settle(tester);
    await tester.ensureVisible(find.text('I owe this').last);
    await settle(tester);
    return phone;
  }),

  // A new account from the bank, marked below zero: the plain-words pair inside the inset card.
  Scenario('bank-link-new-overdrawn', bothThemes, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(connections: [connection(links: [])]));
    await tapText(tester, 'Link more accounts');
    await useAs(tester, 'A new account', index: -1);
    await tapVisible(tester, find.text('Below zero (overdrawn)').last);
    await tester.ensureVisible(find.text('Money in it').last);
    await settle(tester);
    return phone;
  }),

  Scenario('bank-same-one', everyWay, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(questions: [question()]));
    return phone;
  }),

  // Rule 28c (ADR-0082): what the matcher paired, its question and a card payment asked about,
  // in Needs you, and Home's one line.
  Scenario('bank-pairs-needs-you', everyWay, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(pairs: busyPairs()));
    return phone;
  }),

  Scenario('bank-pairs-choose', bothThemes, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(pairs: busyPairs()));
    await revealIn(tester, find.text('Which account paid this?'));
    await tapVisible(tester, find.text('Choose the account'));
    await settle(tester);
    return phone;
  }),

  // Home as it opens: the line sits under the check-in card, above the month's cards.
  Scenario(
    'bank-pairs-home',
    bothThemes,
    (tester, v) => _phone(tester, v, BankShape(pairs: busyPairs())),
  ),

  Scenario(
    'bank-sync-held',
    bothThemes,
    (tester, v) => _settings(
      tester,
      v,
      BankShape(
        connections: [
          connection(
            syncNowBlockedReason: 'rate-limited',
            syncNowAllowedAt: '2026-08-20T12:10:00Z',
          ),
        ],
      ),
    ),
  ),

  Scenario('bank-not-moved', bothThemes, (tester, v) async {
    final shape = BankShape()
      ..linkedList = true
      ..notMovedRows = [
        {
          'id': 'tx-1',
          'date': '2026-08-10',
          'payee': 'Rent Co',
          'amount': '-900.0000',
          'currency': 'USD',
          'reason': 'ATTACHED',
        },
        {
          'id': 'tx-2',
          'date': '2026-08-09',
          'payee': null,
          'amount': '-20.0000',
          'currency': 'USD',
          'reason': 'TRANSFER',
        },
      ];
    final phone = await _settings(tester, v, shape);
    await tapText(tester, 'Link more accounts');
    await tapVisible(tester, find.text('Account').first);
    await tester.tap(find.text('Emergency Fund').last);
    await settle(tester);
    await tapText(tester, 'Save links');
    return phone;
  }),

  // With no step 1 of its own the check-in asks above its steps; here step 1 exists.
  Scenario('bank-check-in', bothThemes, (tester, v) async {
    final server = FixtureServer.load('check-in', state: 'prepaid')
      ..bank = BankShape(questions: [question()]).call;
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await tapText(tester, 'More');
    await tapText(tester, 'Check-in');
    await revealIn(tester, find.text('Same one'));
    return phone;
  }),

  // **Use the bank's row** (rule 30), on the sheets that record money.
  Scenario('bank-row-mark-paid', everyWay, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans');
    // A current server: the bill's picker is there, and suggests nothing already recorded.
    PlanLinkShape().on(server);
    BankRowServer().on(server);
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await openBillsTab(tester);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
    await tester.tap(find.textContaining('Everyday Checking').last);
    await settle(tester);
    await revealIn(tester, find.text('Record a new one'));
    return phone;
  }),

  Scenario('bank-row-pay-a-card', everyWay, (tester, v) async {
    final server = FixtureServer.load('cards', state: 'card');
    BankRowServer().on(server);
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await tapText(tester, 'Transactions');
    await moreAction(tester, 'Pay a card');
    await tapText(tester, 'Choose an account');
    await tapText(tester, 'Everyday Checking •4417');
    await tester.drag(
      find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last,
      const Offset(0, -500),
    );
    await settle(tester);
    return phone;
  }),

  Scenario('bank-row-debt-payment', bothThemes, (tester, v) async {
    final server = FixtureServer.load('debt', state: 'plans');
    BankRowServer().on(server);
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await tapText(tester, 'More');
    await tapText(tester, 'Debt plan');
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await tapText(tester, 'Log a payment');
    await settlePreview(tester);
    await tapText(tester, 'Not tracked here');
    await tapVisible(tester, find.textContaining('Everyday Checking').last);
    await tester.drag(
      find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last,
      const Offset(0, -350),
    );
    await settle(tester);
    return phone;
  }),

  // Recorded after the bank brought it in (rule 28a).
  Scenario(
    'bank-same-one-after',
    everyWay,
    (tester, v) => _settings(tester, v, BankShape(questions: [question(bankRowId: 'row-bank')])),
  ),

  Scenario('bank-account-difference', everyWay, (tester, v) async {
    final phone = await _phone(tester, v, BankShape(), transform: withBankOnChecking);
    await tapText(tester, 'Accounts');
    // The Cash & savings tab at the top: the linked row, the chip and the gap line under it.
    await _toTop(tester, find.text('Cash & savings').last);
    return phone;
  }),

  // Rule 32b: the line opened, listing what the bank has not matched yet.
  Scenario('bank-account-gap', everyWay, (tester, v) async {
    final phone = await _phone(
      tester,
      v,
      BankShape(),
      transform: withBankOnChecking,
      intercept: (method, uri, body) =>
          uri.path.endsWith('/bank-gap') ? (status: 200, body: gapBody()) : null,
    );
    await tapText(tester, 'Accounts');
    await revealIn(tester, find.textContaining('Your bank says'));
    await tester.tap(find.textContaining('Your bank says'));
    await settle(tester);
    // The opened line at the top, with what the bank lacks under it.
    await _toTop(tester, find.textContaining('Your bank says'));
    return phone;
  }),

  // Rule 22a: a tip, and a bill payment that keeps its amount.
  Scenario('bank-same-one-changed', everyWay, (tester, v) async {
    final phone = await _settings(
      tester,
      v,
      BankShape(
        questions: [
          question(recordedAmount: '-36.0000', adoptsAmount: true),
          question(id: 'q-2', recordedAmount: '-36.0000', sameOffered: false, amountHeldBy: 'BILL'),
        ],
      ),
    );
    await revealIn(tester, find.textContaining('\uFFFC').first);
    return phone;
  }),

  Scenario('bank-ledger-synced', bothThemes, (tester, v) async {
    final phone = await _phone(tester, v, BankShape(), transform: withSyncedRow);
    await tapText(tester, 'Transactions');
    return phone;
  }),

  // #184 (rules 18d, 32b, 32c, 33d to 33g): the account's one status line and what is pending.
  Scenario('bank-account-pending', everyWay, (tester, v) async {
    final phone = await _linked184(
      tester,
      v,
      bankStatusFields(pendingCount: 12, pendingTotal: '-200.0000'),
    );
    await revealIn(tester, find.text('Not in your balance until they post.'));
    return phone;
  }),

  Scenario('bank-account-new', bothThemes, (tester, v) async {
    final phone = await _linked184(
      tester,
      v,
      bankStatusFields(
        pendingCount: 2,
        newRows: newRowsField(count: 3, buried: true, latest: '2026-08-19'),
      ),
      pending: pendingBody(count: 2),
    );
    await revealIn(tester, find.text('Not in your balance until they post.'));
    return phone;
  }),

  Scenario('bank-account-quiet', bothThemes, (tester, v) async {
    final phone = await _linked184(tester, v, bankStatusFields(quietSince: '2026-08-18T09:00:00Z'));
    await revealIn(tester, find.text('You may need to sign in again at SimpleFIN Bridge.'));
    return phone;
  }),

  Scenario('bank-account-left-out', bothThemes, (tester, v) async {
    final phone = await _linked184(tester, v, bankStatusFields(leftOutRows: 4));
    await revealIn(tester, find.text('Change Sync from'));
    return phone;
  }),

  // Rule 32b with pending charges: they explain the rest, and one closing line says so.
  Scenario('bank-account-gap-pending', everyWay, (tester, v) async {
    final phone = await _linked184(
      tester,
      v,
      bankStatusFields(pendingCount: 2),
      pending: pendingBody(count: 2),
      // Charges: the entries and their total are negative, as the server sends them.
      gap: gapWithPending(pendingTotal: '-4.0000', unexplainedAfterPending: '1.0000'),
    );
    await tester.tap(find.textContaining('Your bank says'));
    await settle(tester);
    await revealIn(tester, find.text('Gas station hold'));
    return phone;
  }),

  // Rule 32c: said first, never a block.
  Scenario('bank-pending-warning', bothThemes, (tester, v) async {
    final phone = await _linked184(
      tester,
      v,
      bankStatusFields(pendingCount: 3),
      pending: pendingBody(),
      gap: gapWithPending(),
    );
    await tester.tap(find.textContaining('Your bank says'));
    await settle(tester);
    await tapVisible(tester, find.widgetWithText(TextButton, "Use the bank's balance"));
    return phone;
  }),

  Scenario('bank-ledger-new', everyWay, (tester, v) async {
    final phone = await _phone(
      tester,
      v,
      BankShape(),
      transform: (path, body) => withBankOnChecking(path, body) ?? withNewRows(path, body),
      intercept: (method, uri, body) =>
          uri.path == '/api/bank-rows/seen' ? (status: 204, body: null) : null,
    );
    await tapText(tester, 'Transactions');
    return phone;
  }),

  // 0.9.1: the header's sync line when a bank cannot be reached, with the way to Banks.
  Scenario('bank-ledger-sync-stale', bothThemes, (tester, v) async {
    final phone = await _phone(
      tester,
      v,
      BankShape(),
      transform: (path, body) => withBankOnChecking(
        path,
        body,
        checkFailing: true,
        lastSyncedAt: '2026-08-18T10:00:00Z',
        extra: const {'bankName': 'Riverbank'},
      ),
    );
    await tapText(tester, 'Transactions');
    return phone;
  }),

  // 0.9.1: a synced card payment still waiting for its bank side, opened: the bank is named, and
  // the sheet says how it gets paired and the day it asks.
  Scenario('bank-ledger-waiting-sheet', bothThemes, (tester, v) async {
    final page =
        fixtureBody('demo', state: 'demo', path: '/api/transactions?page=0&size=50')! as JsonMap;
    final first = (page['content']! as List<Object?>).first! as JsonMap;
    final phone = await _phone(
      tester,
      v,
      BankShape(
        pairs: pairOverview(
          waiting: [
            {'row': pairRow(first['id']! as String), 'state': 'WAITING', 'askFrom': '2026-08-26'},
          ],
        ),
      ),
      transform: (path, body) =>
          withBankOnChecking(path, body, extra: const {'bankName': 'Riverbank'}) ??
          withSyncedRow(path, body),
    );
    await tapText(tester, 'Transactions');
    await openRow(tester, first['payeeName']! as String);
    await settle(tester);
    return phone;
  }),

  Scenario('bank-settings-quiet', bothThemes, (tester, v) async {
    final phone = await _settings(
      tester,
      v,
      BankShape(
        connections: [
          connection(links: [bankLink(quietSince: '2026-08-18T09:00:00Z')]),
        ],
      ),
    );
    // The link's one line: the bank gone quiet, and what to do.
    await revealIn(
      tester,
      find.textContaining('You may need to sign in again at SimpleFIN Bridge.'),
    );
    return phone;
  }),
];

/// Accounts with the demo's checking linked and #184's [fields]; the pending and gap routes answer
/// [pending] (12 by default) and [gap].
Future<TestPhone> _linked184(
  WidgetTester tester,
  Variant v,
  Map<String, Object?> fields, {
  Map<String, Object?>? pending,
  Map<String, Object?>? gap,
}) async {
  final phone = await _phone(
    tester,
    v,
    BankShape(),
    transform: (path, body) => withBankOnChecking(path, body, extra: fields),
    intercept: (method, uri, body) {
      if (uri.path == '/api/bank-pending') {
        return (status: 200, body: pending ?? pendingBody(count: 12));
      }
      if (uri.path.endsWith('/bank-gap')) return (status: 200, body: gap ?? gapBody());
      return null;
    },
  );
  await tapText(tester, 'Accounts');
  await revealIn(tester, find.textContaining('Your bank says'));
  return phone;
}
