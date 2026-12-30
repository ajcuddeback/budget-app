import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/harness.dart';
import 'bank_test_support.dart';

void main() {
  testWidgets('a server older than bank connections shows nothing new', (tester) async {
    await bankPhone(tester, null);
    await openTab(tester, 'More');
    expect(find.text('Banks'), findsNothing);
    await openTab(tester, 'Accounts');
    expect(find.textContaining('Bank balance'), findsNothing);
  });

  testWidgets('More lists it only where bank connections are in use, as the web does', (
    tester,
  ) async {
    // Switched off in Admin and never used here: nothing under More. Admin still has the switch.
    await bankPhone(tester, BankShape(enabled: false, acknowledged: false, connections: []));
    await openTab(tester, 'More');
    expect(find.text('Banks'), findsNothing);
    expect(find.text('Admin'), findsOneWidget);
  });

  testWidgets('switched off but already used here, More still lists it', (tester) async {
    await bankPhone(
      tester,
      BankShape(enabled: false, acknowledged: false, questions: [question()]),
    );
    await openTab(tester, 'More');
    expect(find.text('Banks'), findsOneWidget);
  });

  testWidgets('with no usable key, says why in one sentence and offers only Disconnect', (
    tester,
  ) async {
    await bankPhone(tester, BankShape(configured: false));
    await openBank(tester);
    expect(
      find.text(
        'Bank connections can’t be used until this server can make its key; its log says why.',
      ),
      findsOneWidget,
    );
    expect(find.textContaining('BUDGETOWL_CONNECTIONS_KEY'), findsNothing);
    expect(find.textContaining('upgrade.sh'), findsNothing);
    expect(find.text('Connect your bank'), findsNothing);
    await revealIn(tester, find.text('Disconnect'));
    expect(find.text('Check now'), findsNothing);
    expect(find.text('Reconnect'), findsNothing);
    expect(find.text('Link more accounts'), findsNothing);
  });

  testWidgets('with no key, a member is told who can turn it on', (tester) async {
    await bankPhone(tester, BankShape(configured: false, connections: []), who: 'member');
    await openBank(tester);
    // The demo owner also administers the instance; the member here does not.
    expect(
      find.text('Bank connections are off until whoever runs your server turns them on.'),
      findsOneWidget,
    );
  });

  testWidgets('switched off in Admin, one sentence names Admin, and only Disconnect is offered', (
    tester,
  ) async {
    await bankPhone(tester, BankShape(enabled: false));
    await openBank(tester);
    expect(find.text('Bank connections are off until you turn them on in Admin.'), findsOneWidget);
    expect(find.text('Connect your bank'), findsNothing);
    expect(find.textContaining('Everyone in your household sees everything'), findsNothing);
    // What is already connected is still listed, held.
    await revealIn(tester, find.text('Disconnect'));
    expect(find.text('Check now'), findsNothing);
    expect(find.text('Reconnect'), findsNothing);
    expect(find.text('Link more accounts'), findsNothing);
  });

  testWidgets('switched off, a member is told who can turn it on, with nothing to press', (
    tester,
  ) async {
    await bankPhone(tester, BankShape(enabled: false), who: 'member');
    await openBank(tester);
    expect(
      find.text('Bank connections are off until whoever runs your server turns them on.'),
      findsOneWidget,
    );
    expect(find.text('Check now'), findsNothing);
  });

  testWidgets('switched on, the owner is asked for the notice as before', (tester) async {
    await bankPhone(tester, BankShape(enabled: true, acknowledged: false, connections: []));
    await openBank(tester);
    expect(find.text('Bank connections are off'), findsNothing);
    expect(find.textContaining('Everyone in your household sees everything'), findsOneWidget);
  });

  testWidgets('an owner acknowledges before Connect is offered', (tester) async {
    final shape = BankShape(acknowledged: false, connections: []);
    await bankPhone(tester, shape);
    await openBank(tester);
    expect(find.text('Before you connect'), findsOneWidget);
    expect(find.text('Connect your bank'), findsNothing);
    await tapVisible(tester, find.text('I understand'));
    expect(shape.writes.single.$1, 'POST /api/bank-connections/acknowledgement');
    expect(shape.writes.single.$2, {'textVersion': 1});
    expect(find.text('Connect your bank'), findsOneWidget);
  });

  testWidgets('the card says the bridge, the state, the checks and the bank messages in words', (
    tester,
  ) async {
    await bankPhone(
      tester,
      BankShape(
        connections: [
          connection(
            status: 'PARTIAL',
            messages: ['Sign in at Riverbank again.'],
            links: [bankLink(flag: 'MISSING', unreadableRows: 1)],
          ),
        ],
      ),
    );
    await openBank(tester);
    expect(find.text('SimpleFIN Bridge'), findsOneWidget);
    expect(find.text('Your own SimpleFIN account · read-only'), findsOneWidget);
    expect(find.text("Can't reach the bank"), findsOneWidget);
    expect(
      find.text('Some accounts or rows could not be synced. The rest came in.'),
      findsOneWidget,
    );
    expect(find.text('Last checked'), findsOneWidget);
    expect(find.textContaining('Today, '), findsOneWidget);
    await revealIn(tester, find.text("Your bank's own data"));
    expect(find.textContaining('As of '), findsOneWidget);
    expect(find.text('Banks often lag a day.'), findsOneWidget);
    await revealIn(tester, find.text('Sign in at Riverbank again.'));
    await revealIn(tester, find.text('SimpleFIN no longer returns this account.'));
    await revealIn(tester, find.text("1 bank row couldn't be read. Type it by hand."));
    expect(find.text('Linked · new transactions come in'), findsOneWidget);
  });

  for (final (status, words) in [
    ('OK', 'Working'),
    ('SUSPENDED', 'Paused'),
    ('PROVIDER_DOWN', "Can't reach the bank"),
    ('NEEDS_RECONNECT', "Can't reach the bank"),
    ('PARTIAL', "Can't reach the bank"),
  ]) {
    testWidgets('a $status connection carries the chip "$words"', (tester) async {
      await bankPhone(
        tester,
        BankShape(
          connections: [
            connection(status: status, suspendReason: status == 'SUSPENDED' ? 'RESTORED' : null),
          ],
        ),
        who: 'viewer',
      );
      await openBank(tester);
      expect(find.text(words), findsOneWidget);
    });
  }

  testWidgets('opening the page never asks the bank for its accounts', (tester) async {
    final (_, server) = await bankPhone(tester, BankShape());
    await openBank(tester);
    await revealIn(tester, find.text('Link more accounts'));
    expect(server.served.where((line) => line.contains('/provider-accounts')), isEmpty);
  });

  testWidgets('an owner with a connection is offered Link another bank', (tester) async {
    await bankPhone(tester, BankShape());
    await openBank(tester);
    expect(find.text('Link another bank'), findsOneWidget);
    expect(find.text('Connect your bank'), findsNothing);
  });

  testWidgets('says when the bank is next checked, and nothing when none is scheduled (#174)', (
    tester,
  ) async {
    await bankPhone(tester, BankShape(connections: [connection()]));
    await openBank(tester);
    expect(find.text('Next check'), findsOneWidget);
    expect(find.textContaining('Around '), findsOneWidget);
  });

  testWidgets('a server that sends no schedule gets it in words (#174)', (tester) async {
    await bankPhone(tester, BankShape(connections: [connection(nextCheckAt: null)]));
    await openBank(tester);
    expect(find.text('About every 6 hours'), findsOneWidget);
    expect(find.textContaining('Around '), findsNothing);
  });

  testWidgets('nextSyncAt (API gap 1) is read first; a null one says no next check', (
    tester,
  ) async {
    await bankPhone(
      tester,
      BankShape(
        connections: [
          {...connection(), 'nextSyncAt': null},
        ],
      ),
    );
    await openBank(tester);
    expect(find.text('Next check'), findsNothing);
    expect(find.text('About every 6 hours'), findsNothing);
  });

  testWidgets('a restored connection says so and Resume asks first', (tester) async {
    final shape = BankShape(
      connections: [connection(status: 'SUSPENDED', suspendReason: 'RESTORED')],
    );
    await bankPhone(tester, shape);
    await openBank(tester);
    expect(find.text('Paused'), findsOneWidget);
    await revealIn(tester, find.text('Check now is off while the connection is paused.'));
    await tapVisible(tester, find.text('Resume'));
    expect(find.textContaining('removed since that backup'), findsOneWidget);
    await tester.tap(find.descendant(of: find.byType(AlertDialog), matching: find.text('Resume')));
    await settle(tester);
    expect(shape.writes.single.$1, 'POST /api/bank-connections/conn-1/resume');
  });

  testWidgets('a lost owner is never resumed, and reconnecting says whose it replaces', (
    tester,
  ) async {
    final shape = BankShape(
      connections: [connection(status: 'SUSPENDED', suspendReason: 'OWNER_LOST_ROLE', mine: false)],
    );
    await bankPhone(tester, shape);
    await openBank(tester);
    expect(find.text('Resume'), findsNothing);
    await tapVisible(tester, find.text('Reconnect'));
    expect(find.text('This replaces their SimpleFIN connection with yours.'), findsOneWidget);
    expect(find.byType(TextField), findsNothing);
    await tester.tap(find.widgetWithText(FilledButton, 'Reconnect'));
    await settle(tester);
    await tester.enterText(find.byType(TextField), 'new-token');
    await tester.pump();
    await tester.tap(find.widgetWithText(FilledButton, 'Connect'));
    await settle(tester);
    expect(shape.writes.single.$1, 'PUT /api/bank-connections/conn-1/credential');
    expect(shape.writes.single.$2, {'setupToken': 'new-token'});
  });

  testWidgets('a refused Check now says how long to wait', (tester) async {
    final shape = BankShape()
      ..refusals['/sync'] = problem(429, 'rate-limited', params: {'retryAfterSeconds': 600});
    await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text('Check now'));
    await revealIn(tester, find.text('Too many attempts. Wait 10 minutes and try again.'));
  });

  testWidgets('Check now is held, with the reason, until the server would take it', (tester) async {
    final shape = BankShape(
      connections: [
        connection(syncNowBlockedReason: 'rate-limited', syncNowAllowedAt: '2026-08-20T12:10:00Z'),
      ],
    );
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.textContaining('up to 4 times a day, 15 minutes apart. Next:'));
    final button = find.widgetWithText(OutlinedButton, 'Check now');
    expect(tester.widget<OutlinedButton>(button).onPressed, isNull);
  });

  testWidgets('a sync running elsewhere holds the button too', (tester) async {
    await bankPhone(
      tester,
      BankShape(connections: [connection(syncNowBlockedReason: 'sync-in-progress')]),
    );
    await openBank(tester);
    await revealIn(tester, find.text('A check is running now.'));
    final button = find.widgetWithText(OutlinedButton, 'Check now');
    expect(tester.widget<OutlinedButton>(button).onPressed, isNull);
  });

  testWidgets('Disconnect confirms, naming the token to disable', (tester) async {
    final shape = BankShape();
    await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text('Disconnect'));
    expect(find.textContaining('disable the token at SimpleFIN'), findsOneWidget);
    await tester.tap(
      find.descendant(of: find.byType(AlertDialog), matching: find.text('Disconnect')),
    );
    await settle(tester);
    expect(shape.writes.single.$1, 'DELETE /api/bank-connections/conn-1');
  });

  testWidgets('a member syncs and dismisses, and cannot connect or unlink', (tester) async {
    await bankPhone(
      tester,
      BankShape(
        connections: [
          connection(links: [bankLink(unreadableRows: 2)]),
        ],
      ),
      who: 'member',
    );
    await openBank(tester);
    await revealIn(tester, find.text('Check now'));
    expect(find.text('Dismiss'), findsOneWidget);
    expect(find.text('Connect your bank'), findsNothing);
    expect(find.text('Link another bank'), findsNothing);
    expect(find.text('Disconnect'), findsNothing);
    expect(find.text('Reconnect'), findsNothing);
    expect(find.text('Link more accounts'), findsNothing);
  });

  testWidgets('a viewer reads everything and has no control', (tester) async {
    await bankPhone(
      tester,
      BankShape(
        connections: [
          connection(links: [bankLink(unreadableRows: 2)]),
        ],
        questions: [question()],
      ),
      who: 'viewer',
    );
    await openBank(tester);
    await revealIn(tester, find.text("2 bank rows couldn't be read. Type them by hand."));
    for (final control in [
      'Check now',
      'Dismiss',
      'Disconnect',
      'Reconnect',
      'Link another bank',
      'Link more accounts',
      'Import',
      'Update the balance',
      'Same one',
      'New one',
      'Skip for good',
    ]) {
      expect(find.text(control), findsNothing);
    }
    expect(find.text('Skip keeps the bank row out for good.'), findsNothing);
  });

  testWidgets('a brokerage tracked as an investment is listed, valued and never synced', (
    tester,
  ) async {
    final shape = BankShape(
      connections: [
        connection(investments: [investmentLink(holdingsSkipped: 1)]),
      ],
    );
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text('Retirement brokerage'));
    expect(find.text('Linked · value only'), findsOneWidget);
    expect(find.text('1 of the bank’s holdings couldn’t be read.'), findsOneWidget);
    await tapVisible(tester, find.text('Stop tracking'));
    expect(shape.writes.single.$1, 'DELETE /api/bank-investment-links/inv-link-1');
  });

  group('the last failure, in words (rule 33a)', () {
    const cases = {
      'PAYMENT_REQUIRED': 'Last attempt failed: SimpleFIN says your subscription needs attention.',
      'PROVIDER_ERROR': 'Last attempt failed: SimpleFIN answered with error 503.',
      'REFUSED': 'Last attempt failed: SimpleFIN refused this connection.',
      'UNREADABLE': "Last attempt failed: Nightjar Budget couldn't read SimpleFIN's answer.",
      'REDIRECTED': 'Last attempt failed: SimpleFIN sent Nightjar Budget elsewhere.',
      'SOMETHING_NEW': 'Last attempt failed.',
    };
    for (final entry in cases.entries) {
      testWidgets(entry.key, (tester) async {
        await bankPhone(
          tester,
          BankShape(
            connections: [
              connection(lastFailure: {'reason': entry.key, 'httpStatus': 503}),
            ],
          ),
          who: 'viewer',
        );
        await openBank(tester);
        await revealIn(tester, find.text(entry.value));
      });
    }

    testWidgets('nothing is said after a success', (tester) async {
      await bankPhone(tester, BankShape());
      await openBank(tester);
      expect(find.textContaining('Last attempt failed'), findsNothing);
    });
  });

  testWidgets('a loan kept from the bank is listed as balance only, and no new button', (
    tester,
  ) async {
    await bankPhone(
      tester,
      BankShape(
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
      ),
      who: 'viewer',
    );
    await openBank(tester);
    await revealIn(tester, find.text('Car loan'));
    await revealIn(tester, find.text('Linked · balance only'));
  });

  group('Kept by hand', () {
    testWidgets('lists the accounts no bank is linked to, each with what it offers', (
      tester,
    ) async {
      await bankPhone(tester, BankShape());
      await openBank(tester);
      await revealIn(tester, find.text('Kept by hand'));
      await revealIn(tester, find.text('Import').first);
      await revealIn(tester, find.text('Update the balance').first);
    });

    testWidgets('says when each was last updated, and nothing for one with no rows yet', (
      tester,
    ) async {
      await bankPhone(tester, BankShape());
      await openBank(tester);
      await revealIn(tester, find.text('Travel Card'));
      // The demo's Travel Card's newest row is Aug 9; Berlin Savings has none.
      expect(find.text('Last updated Aug 9, 2026', skipOffstage: false), findsOneWidget);
      expect(find.textContaining('Last updated', skipOffstage: false), findsNWidgets(2));
    });

    testWidgets('an account a bank is linked to is not kept by hand', (tester) async {
      await bankPhone(tester, BankShape());
      await openBank(tester);
      await revealIn(tester, find.text('Kept by hand'));
      // Once, under Accounts from this bank; never again under Kept by hand.
      expect(find.text('Everyday Checking', skipOffstage: false), findsOneWidget);
    });

    testWidgets('Update the balance opens Correct balance', (tester) async {
      await bankPhone(tester, BankShape());
      await openBank(tester);
      await tapVisible(tester, find.text('Update the balance').first);
      expect(find.text('Correct balance'), findsWidgets);
    });

    testWidgets('a viewer sees the accounts and no action', (tester) async {
      await bankPhone(tester, BankShape(), who: 'viewer');
      await openBank(tester);
      await revealIn(tester, find.text('Kept by hand'));
      expect(find.text('Import'), findsNothing);
      expect(find.text('Update the balance'), findsNothing);
    });
  });

  testWidgets('a quiet bank says so on its link, to a viewer too (#184, rule 33f)', (tester) async {
    await bankPhone(
      tester,
      BankShape(
        connections: [
          connection(
            links: [
              bankLink(quietSince: '2026-08-18T09:00:00Z', leftOutRows: 3, pendingRows: 2),
              bankLink(id: 'link-2', accountId: 'acc-0002', accountName: 'Emergency Fund'),
            ],
          ),
        ],
      ),
      who: 'viewer',
    );
    await openBank(tester);
    // The link's one line; once, since the second link is not quiet. Rows left out are said on
    // the account, and pending charges only while the bank is not quiet.
    await revealIn(
      tester,
      find.text(
        "Riverbank hasn't sent anything new since Aug 18, 2026. "
        'You may need to sign in again at SimpleFIN Bridge.',
      ),
    );
    expect(find.textContaining('left out'), findsNothing);
    expect(find.textContaining('pending at the bank'), findsNothing);
  });

  testWidgets('a link that is not quiet, or from an older server, says nothing new', (
    tester,
  ) async {
    await bankPhone(tester, BankShape());
    await openBank(tester);
    await revealIn(tester, find.text('Everyday Checking'));
    expect(find.textContaining("hasn't sent anything new"), findsNothing);
  });

  testWidgets("a bank that is not quiet says its link's pending charges, as the web", (
    tester,
  ) async {
    await bankPhone(
      tester,
      BankShape(
        connections: [
          connection(links: [bankLink(pendingRows: 2)]),
        ],
      ),
    );
    await openBank(tester);
    await revealIn(
      tester,
      find.text("2 charges pending at the bank. They'll show up here once they post."),
    );
    expect(find.text('Linked · new transactions come in'), findsNothing);
  });
}
