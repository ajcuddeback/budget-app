import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/bank_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';

/// Bank connections: settings, linking, "Same one?", the account's bank figures and a synced row.
/// The recordings are the demo's; the bank routes are written by hand (`bank_shape.dart`).
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<TestPhone> _phone(
  WidgetTester tester,
  Variant v,
  BankShape shape, {
  Object? Function(String path, Object? body)? transform,
}) {
  final server = FixtureServer.load('demo', state: 'demo')
    ..bank = shape.call
    ..transform = transform;
  return pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
}

Future<TestPhone> _settings(WidgetTester tester, Variant v, BankShape shape) async {
  final phone = await _phone(tester, v, shape);
  await tapText(tester, 'More');
  await tapText(tester, 'Bank connections');
  return phone;
}

Future<void> _down(WidgetTester tester, double by) async {
  await tester.drag(find.byType(Scrollable).last, Offset(0, -by));
  await settle(tester);
}

BankShape _connected() => BankShape(
  connections: [
    connection(
      status: 'PARTIAL',
      messages: ['Sign in at SoFi again to keep this account updating.'],
      links: [
        bankLink(unreadableRows: 1),
        bankLink(
          id: 'link-2',
          accountId: 'acc-0002',
          accountName: 'Emergency Fund',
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
    await tapText(tester, 'Link accounts');
    return phone;
  }),

  Scenario('bank-link-choices', bothThemes, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(connections: [connection(links: [])]));
    await tapText(tester, 'Link accounts');
    await tapVisible(tester, find.text('Link to an existing account').first);
    await tapVisible(tester, find.text('Create a new account').last);
    await _down(tester, 300);
    return phone;
  }),

  Scenario('bank-same-one', everyWay, (tester, v) async {
    final phone = await _settings(tester, v, BankShape(questions: [question()]));
    return phone;
  }),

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
    await tapText(tester, 'Link accounts');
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

  Scenario('bank-account-difference', everyWay, (tester, v) async {
    final phone = await _phone(tester, v, BankShape(), transform: withBankOnChecking);
    await tapText(tester, 'Accounts');
    await revealIn(tester, find.textContaining('Difference'));
    return phone;
  }),

  Scenario('bank-ledger-synced', bothThemes, (tester, v) async {
    final phone = await _phone(tester, v, BankShape(), transform: withSyncedRow);
    await tapText(tester, 'Transactions');
    return phone;
  }),
];
