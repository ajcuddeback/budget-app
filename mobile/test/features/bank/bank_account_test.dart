import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bank/domain/bank_status.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/status.dart' show isolated;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';

void main() {
  Future<FixtureServer> accounts(
    WidgetTester tester, {
    String difference = '46.6000',
    int open = 0,
    String who = 'owner',
    String asOfDate = '2026-08-20',
    String lastSyncedAt = '2026-08-20T10:00:00Z',
    bool checkFailing = false,
    void Function(FixtureServer)? also,
  }) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = ((path, body) =>
          withBankOnChecking(
            path,
            body,
            difference: difference,
            open: open,
            asOfDate: asOfDate,
            lastSyncedAt: lastSyncedAt,
            checkFailing: checkFailing,
          ) ??
          withSyncedRow(path, body))
      ..intercept = (method, uri, body) => meAs(who, method, uri);
    also?.call(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Accounts');
    return server;
  }

  testWidgets('says how much more the bank has, and opening it lists what the bank lacks', (
    tester,
  ) async {
    final asked = <String>[];
    await accounts(
      tester,
      also: (server) => server.intercept = (method, uri, body) {
        if (uri.path == '/api/transactions/tx-gap') {
          asked.add('$method ${uri.path}');
          return problem(404, 'not-found');
        }
        if (!uri.path.endsWith('/bank-gap')) return null;
        asked.add('$method ${uri.path}');
        return (status: 200, body: gapBody());
      },
    );
    await revealIn(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.textContaining(r'Bank balance $3,650.00 as of'), findsNothing);
    expect(asked, isEmpty);

    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));

    expect(asked, ['GET /api/accounts/acc-0001/bank-gap']);
    expect(find.text("1 charge you have isn't at the bank yet."), findsOneWidget);
    expect(find.text('Corner Diner'), findsOneWidget);
    expect(find.text(r"These don't explain $4.00 of it."), findsOneWidget);
    expect(find.textContaining('Entered after'), findsOneWidget);
    expect(find.text('And 2 more in Transactions.'), findsOneWidget);
    // The fix sits under what explains the difference, not on the row.
    final rest = tester.getTopLeft(find.text(r"These don't explain $4.00 of it.")).dy;
    final use = find.widgetWithText(TextButton, "Use the bank's balance");
    expect(use, findsOneWidget);
    expect(tester.getTopLeft(use).dy, greaterThan(rest));
    expect(
      tester.getTopLeft(use).dy,
      lessThan(tester.getTopLeft(find.textContaining('Entered after')).dy),
    );

    // The ledger is asked to open on that row, where its usual actions are.
    await tapVisible(tester, find.text('Corner Diner'));
    expect(asked.last, 'GET /api/transactions/tx-gap');
  });

  testWidgets('Correct balance opens with the bank figure and date, and writes nothing', (
    tester,
  ) async {
    final asked = <Object?>[];
    await accounts(
      tester,
      also: (server) => server.intercept = (method, uri, body) {
        if (uri.path.endsWith('/bank-gap')) return (status: 200, body: gapBody());
        if (!uri.path.endsWith('/preview')) return null;
        asked.add(body);
        return (
          status: 200,
          body: {
            'currency': 'USD',
            'asOf': '2026-08-20',
            'balanceAsOf': '3603.4000',
            'statedBalance': '3650.0000',
            'difference': '46.6000',
            'balance': '3650.0000',
            'laterEntries': false,
          },
        );
      },
    );
    // Not on the row: under the reasons, once the line is opened (0.8.0).
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    await tapVisible(tester, find.widgetWithText(TextButton, "Use the bank's balance"));
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
    expect(find.text('3650.00'), findsOneWidget);
    expect(asked.single, {'statedBalance': '3650.00', 'asOf': '2026-08-20'});
  });

  testWidgets('with questions open it says to answer them first', (tester) async {
    await accounts(tester, open: 2);
    await revealIn(tester, find.text('Answer the bank questions first.'));
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });

  testWidgets('a matching balance says it matches, and offers no correction', (tester) async {
    await accounts(tester, difference: '0.0000');
    await revealIn(tester, find.text('Matches your bank'));
    // The two agree, so the bank's figure is not repeated (0.8.0).
    expect(find.textContaining('Bank balance'), findsNothing);
    expect(find.textContaining('Your bank says'), findsNothing);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
    // When it was checked is the row's chip and the group's heading, not a line under the row.
    // intl puts a narrow no-break space before AM; the chip isolates the time, so a mirrored layout
    // keeps it in its own order.
    expect(find.text(isolated('10:00\u202FAM')), findsOneWidget);
    expect(find.textContaining('Last check today at 10:00\u202FAM.'), findsOneWidget);
    expect(find.textContaining('Checked with your bank'), findsNothing);
  });

  testWidgets('a balance from an earlier day says its day apart from the last check (#174)', (
    tester,
  ) async {
    await accounts(tester, difference: '0.0000', asOfDate: '2026-08-18');
    await revealIn(tester, find.text("Your bank's latest figure is from Aug 18, 2026"));
    // The check itself is the row's chip.
    await revealIn(tester, find.text(isolated('10:00\u202FAM')));
  });

  testWidgets('a bank that cannot be reached says so in place of the check (#174)', (tester) async {
    await accounts(tester, lastSyncedAt: '2026-08-18T10:00:00Z', checkFailing: true);
    await revealIn(
      tester,
      find.text("Couldn't reach your bank since Aug 18, 2026. See Bank connections."),
    );
    expect(find.textContaining('Checked with your bank', skipOffstage: false), findsNothing);
  });

  testWidgets('accounts no bank keeps say so once one is linked, to a viewer too (#174)', (
    tester,
  ) async {
    await accounts(tester, who: 'viewer');
    // Each of the other three carries By hand (dated once it has activity), on its type's tab:
    // the two savings accounts beside the linked checking, the card on Credit cards.
    expect(find.textContaining(RegExp(r'^By hand($| · )')), findsNWidgets(2));
    await showAccountsTab(tester, 'Credit cards');
    expect(find.textContaining(RegExp(r'^By hand($| · )')), findsOneWidget);
    await showAccountsTab(tester, 'Cash & savings');
    // Everyday Checking is linked and says when it was checked instead.
    await revealIn(tester, find.text(isolated('10:00\u202FAM')));
  });

  testWidgets('a viewer sees the figures and their reasons, and no correction', (tester) async {
    await accounts(
      tester,
      who: 'viewer',
      also: (server) => server.intercept = (method, uri, body) => uri.path.endsWith('/bank-gap')
          ? (status: 200, body: gapBody())
          : meAs('viewer', method, uri),
    );
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text('Corner Diner'), findsOneWidget);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });

  testWidgets('a synced row is marked in the ledger, and its sheet says it came from the bank', (
    tester,
  ) async {
    await accounts(tester);
    await openTab(tester, 'Transactions');
    // The avatar's corner badge: a link for the bank's row, a pencil for every typed one.
    expect(
      find.byWidgetPredicate((w) => w is PayeeAvatar && w.source == AvatarSource.bank),
      findsOneWidget,
    );
    expect(
      find.byWidgetPredicate((w) => w is PayeeAvatar && w.source == AvatarSource.hand),
      findsWidgets,
    );

    await openRow(tester, 'Greenfield Market');
    // Named: which bank it was synced from, and when Nightjar Budget last checked (0.9.1).
    expect(inDetail(find.textContaining('Synced from ')), findsOneWidget);
    expect(inDetail(find.textContaining(' · checked today at ')), findsOneWidget);
    expect(inDetail(find.textContaining('From your bank')), findsNothing);
    expect(inDetail(find.text('Typed by hand.')), findsNothing);
  });

  testWidgets('Transactions says when the banks were last synced, under its header', (
    tester,
  ) async {
    await accounts(tester);
    await openTab(tester, 'Transactions');
    final line = find.byKey(const Key('sync-line'));
    expect(line, findsOneWidget);
    expect(tester.widget<Text>(line).data, startsWith('Synced '));
    expect(find.text('See Bank connections'), findsNothing);
  });

  testWidgets('deleting a linked account says to unlink it first, and goes there', (tester) async {
    final shape = BankShape();
    final server = await accounts(
      tester,
      also: (server) => server
        ..bank = shape.call
        ..transform = ((path, body) => path == '/api/accounts' && body is Map
            ? {
                ...body as Map<String, Object?>,
                'content': [
                  for (final a in body['content']! as List<Object?>)
                    {...a! as Map<String, Object?>, 'empty': true},
                ],
              }
            : null)
        ..intercept = (method, uri, body) =>
            method == 'DELETE' && uri.path == '/api/accounts/acc-0002'
            ? problem(409, 'account-bank-linked')
            : null,
    );
    await tapVisible(tester, find.text('Emergency Fund'));
    await tester.tap(find.text('Delete').last);
    await settle(tester);
    await tester.tap(find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')));
    await settle(tester);
    expect(
      find.textContaining('Unlink it from the bank first, in Bank connections.'),
      findsOneWidget,
    );
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Bank connections'));
    expect(find.text('Link more accounts'), findsOneWidget);
    expect(server.misses, isEmpty);
  });

  // ---- #184: pending at the bank, new rows, rows left out, a quiet bank (rules 18d, 32b, 32c,
  // 33d to 33g).

  /// The demo's checking linked, with #184's [extra] fields, a viewer or the owner; the pending
  /// and gap routes answer [pending] and [gap]. Every request is in the server's `served`.
  Future<FixtureServer> linked(
    WidgetTester tester, {
    Map<String, Object?> extra = const {},
    String who = 'owner',
    Map<String, Object?>? pending,
    Map<String, Object?>? gap,
    String difference = '46.6000',
    List<Object?>? previews,
    List<Uri>? asked,
    BankShape? shape,
  }) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..bank = shape?.call
      ..transform = ((path, body) =>
          withBankOnChecking(path, body, difference: difference, extra: extra))
      ..intercept = (method, uri, body) {
        // The ledger filtered to New rows: no recording asks it, so an empty page.
        if (uri.path == '/api/transactions' && uri.queryParameters['newFromBank'] == 'true') {
          asked?.add(uri);
          return (
            status: 200,
            body: {
              'content': <Object?>[],
              'page': 0,
              'size': 50,
              'totalElements': 0,
              'totalPages': 0,
            },
          );
        }
        if (uri.path == '/api/bank-pending') {
          return pending == null ? problem(404, 'not-found') : (status: 200, body: pending);
        }
        if (uri.path.endsWith('/bank-gap')) return (status: 200, body: gap ?? gapBody());
        if (uri.path.endsWith('/preview')) {
          previews?.add(body);
          return (
            status: 200,
            body: {
              'currency': 'USD',
              'asOf': '2026-08-20',
              'balanceAsOf': '3603.4000',
              'statedBalance': '3650.0000',
              'difference': '46.6000',
              'balance': '3650.0000',
              'laterEntries': false,
            },
          );
        }
        return meAs(who, method, uri);
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Accounts');
    return server;
  }

  group('parsing', () {
    JsonMap bankJson([Map<String, Object?> extra = const {}]) => {
      'balance': '3650.0000',
      'asOfDate': '2026-08-20',
      'openQuestions': 0,
      ...extra,
    };

    test('a server a release behind sends none of the new fields, and nothing new is said', () {
      final bank = AccountBank.fromJson(bankJson(), 'USD');
      expect(bank.pendingCount, 0);
      expect(bank.pendingTotal, isNull);
      expect(bank.newRows, isNull);
      expect(bank.leftOutRows, 0);
      expect(bank.syncFrom, isNull);
      expect(bank.quietSince, isNull);
      expect(bankStatusOf(bank), isA<StatusNone>());

      final link = BankLink.fromJson(bankLink());
      expect((link.leftOutRows, link.pendingRows, link.quietSince), (0, 0, null));

      final gap = BankGap.fromJson(gapBody());
      expect(gap.pendingAtBank, isNull);
      expect(gap.afterPending, gap.unexplained);
    });

    test('reads every #184 field, amounts as decimals', () {
      final bank = AccountBank.fromJson(
        bankJson(
          bankStatusFields(
            pendingCount: 3,
            pendingTotal: '-37.5000',
            newRows: newRowsField(buried: true, latest: '2026-08-18'),
            leftOutRows: 4,
            quietSince: '2026-08-18T09:00:00Z',
          ),
        ),
        'USD',
      );
      expect(bank.pendingCount, 3);
      expect(bank.pendingTotal!.amount.toString(), '-37.5');
      expect(bank.newRows!.count, 2);
      expect(bank.newRows!.buried, isTrue);
      expect(bank.newRows!.earliest.iso, '2026-08-17');
      expect(bank.newRows!.latest.iso, '2026-08-18');
      expect(bank.leftOutRows, 4);
      expect(bank.syncFrom!.iso, '2026-08-01');
      expect(bank.bankName, 'SoFi');
      expect(bank.quietSince, DateTime.utc(2026, 8, 18, 9));

      final link = BankLink.fromJson(
        bankLink(quietSince: '2026-08-18T09:00:00Z', leftOutRows: 4, pendingRows: 2),
      );
      expect((link.leftOutRows, link.pendingRows), (4, 2));
      expect(link.quietSince, DateTime.utc(2026, 8, 18, 9));

      final gap = BankGap.fromJson(gapWithPending(unexplainedAfterPending: '-1.2500'));
      expect(gap.pendingAtBank!.count, 2);
      expect(gap.pendingAtBank!.entries.last.payeeName, isNull);
      expect(gap.afterPending.amount.toString(), '-1.25');

      final pending = PendingAtBank.fromJson(pendingBody(count: 12, listed: 11));
      expect(pending.count, 12);
      expect(pending.entries.first.amount.amount.toString(), '-12.5');
      expect(pending.entries.first.amount.currency, 'USD');
    });

    test('the status line: quiet, then new, then left out, then pending, then nothing', () {
      AccountBankStatus of(Map<String, Object?> fields) =>
          bankStatusOf(AccountBank.fromJson(bankJson(fields), 'USD'));
      final all = bankStatusFields(
        pendingCount: 3,
        newRows: newRowsField(),
        leftOutRows: 4,
        quietSince: '2026-08-18T09:00:00Z',
      );
      expect(of(all), isA<StatusQuiet>());
      expect(of({...all}..remove('quietSince')), isA<StatusNew>());
      expect(
        of({...all, 'newRows': newRowsField(count: 0)}..remove('quietSince')),
        isA<StatusLeftOut>(),
      );
      expect(
        of(
          {...all, 'leftOutRows': 0}
            ..remove('quietSince')
            ..remove('newRows'),
        ),
        isA<StatusPending>(),
      );
      expect(of(bankStatusFields()), isA<StatusNone>());
      // Rows left out need the date they were left out before.
      expect(of({...bankStatusFields(leftOutRows: 2)}..remove('syncFrom')), isA<StatusNone>());
      // A bank with no name of its own is "Your bank".
      expect(
        (of(
          bankStatusFields(bankName: ' ', quietSince: '2026-08-18T09:00:00Z'),
        ) as StatusQuiet).bankName,
        isNull,
      );
    });
  });

  testWidgets('a quiet bank says so, by name, in place of every other status line', (tester) async {
    await linked(
      tester,
      extra: bankStatusFields(
        quietSince: '2026-08-18T09:00:00Z',
        newRows: newRowsField(),
        pendingCount: 1,
      ),
    );
    await revealIn(tester, find.text("SoFi hasn't sent anything new since Aug 18, 2026."));
    expect(find.text('You may need to sign in again at SimpleFIN Bridge.'), findsOneWidget);
    expect(find.textContaining('new transaction'), findsNothing);
    expect(find.textContaining('pending at the bank.'), findsNothing);
  });

  testWidgets('a quiet bank with no name is "Your bank"', (tester) async {
    await linked(
      tester,
      extra: bankStatusFields(bankName: null, quietSince: '2026-08-18T09:00:00Z'),
    );
    await revealIn(tester, find.text("Your bank hasn't sent anything new since Aug 18, 2026."));
  });

  testWidgets('new rows open Transactions on that account and its new rows', (tester) async {
    final asked = <Uri>[];
    await linked(
      tester,
      extra: bankStatusFields(newRows: newRowsField()),
      asked: asked,
    );
    final line = find.widgetWithText(TextButton, '2 new transactions from your bank');
    await revealIn(tester, line);
    // Not buried: no line saying where.
    expect(find.textContaining('Filed under'), findsNothing);
    await tapVisible(tester, line);
    await settle(tester);
    expect(asked.single.queryParameters['accountId'], 'acc-0001');
    // The filter is on, and can be taken off.
    expect(
      tester.widget<FilterChip>(find.widgetWithText(FilterChip, 'New from your bank')).selected,
      isTrue,
    );
  });

  testWidgets('one new row, filed under an earlier date, says where', (tester) async {
    await linked(tester, extra: bankStatusFields(newRows: newRowsField(count: 1, buried: true)));
    await revealIn(tester, find.text('1 new transaction from your bank'));
    expect(find.text('Filed under Aug 17, 2026, the date the bank gave it.'), findsOneWidget);
  });

  testWidgets('new rows filed under several earlier dates say the range', (tester) async {
    await linked(
      tester,
      extra: bankStatusFields(newRows: newRowsField(buried: true, latest: '2026-08-19')),
    );
    await revealIn(
      tester,
      find.text('Filed under Aug 17, 2026 to Aug 19, 2026, the dates the bank gave them.'),
    );
  });

  testWidgets('rows left out by sync-from say so, and offer to change it', (tester) async {
    await linked(
      tester,
      shape: BankShape(),
      extra: bankStatusFields(leftOutRows: 4, pendingCount: 2),
      pending: pendingBody(count: 2),
    );
    await revealIn(
      tester,
      find.text(
        "4 bank rows from before Aug 1, 2026 were left out because you'd recorded up to then.",
      ),
    );
    // One status line: the pending line waits its turn, though the list still shows.
    expect(find.textContaining("They'll show up here"), findsNothing);
    await revealIn(tester, find.text('Pending at the bank'));
    await tapVisible(tester, find.widgetWithText(TextButton, 'Change Sync from'));
    await settle(tester);
    // Banks, where Link more accounts changes it.
    await revealIn(tester, find.text('Link more accounts'));
  });

  testWidgets('one row left out is said in the singular', (tester) async {
    await linked(tester, extra: bankStatusFields(leftOutRows: 1));
    await revealIn(
      tester,
      find.text(
        "1 bank row from before Aug 1, 2026 was left out because you'd recorded up to then.",
      ),
    );
  });

  testWidgets('pending charges: one line, then the list, at most 10, muted and not counted', (
    tester,
  ) async {
    final server = await linked(
      tester,
      extra: bankStatusFields(pendingCount: 12, pendingTotal: '-200.0000'),
      pending: pendingBody(count: 12),
    );
    await revealIn(
      tester,
      find.text("12 charges pending at the bank. They'll show up here once they post."),
    );
    expect(server.served, contains('GET /api/bank-pending?accountId=acc-0001'));
    await revealIn(tester, find.text('Pending at the bank'));
    expect(find.text('Pending shop 1'), findsOneWidget);
    // The one with no payee says what the ledger says.
    expect(find.text('No payee'), findsWidgets);
    expect(find.text('Pending shop 10'), findsOneWidget);
    expect(find.text('Pending shop 11'), findsNothing);
    expect(find.text('And 2 more.'), findsOneWidget);
    await revealIn(tester, find.text('Not in your balance until they post.'));
    // Not links: there is no row to open.
    expect(
      find.ancestor(of: find.text('Pending shop 1'), matching: find.byType(InkWell)),
      findsNothing,
    );
  });

  testWidgets('one pending charge is said in the singular; no more line when all are shown', (
    tester,
  ) async {
    await linked(tester, extra: bankStatusFields(pendingCount: 1), pending: pendingBody(count: 1));
    await revealIn(
      tester,
      find.text("1 charge pending at the bank. It'll show up here once it posts."),
    );
    await revealIn(tester, find.text('Not in your balance until they post.'));
    expect(find.textContaining(RegExp(r'^And \d+ more\.$')), findsNothing);
  });

  testWidgets('no pending charges reads no pending list', (tester) async {
    final server = await linked(tester, extra: bankStatusFields());
    await revealIn(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text('Pending at the bank'), findsNothing);
    expect(server.served.where((s) => s.contains('bank-pending')), isEmpty);
  });

  testWidgets('a pending list that cannot be read shows none of it; the line still counts them', (
    tester,
  ) async {
    await linked(tester, extra: bankStatusFields(pendingCount: 2));
    await revealIn(
      tester,
      find.text("2 charges pending at the bank. They'll show up here once they post."),
    );
    expect(find.text('Pending at the bank'), findsNothing);
  });

  testWidgets('why they differ: pending charges explain the rest, and together are the whole', (
    tester,
  ) async {
    await linked(
      tester,
      extra: bankStatusFields(pendingCount: 2),
      pending: pendingBody(count: 2),
      gap: gapWithPending(),
    );
    // Before the reasons are opened, the account lists what is pending on its own.
    await revealIn(tester, find.text('Pending shop 1'));
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text('Corner Diner'), findsOneWidget);
    expect(find.text('Gas station hold'), findsOneWidget);
    // Opened, the reasons list the pending charges, so the account's own list steps aside.
    expect(find.text('Pending shop 1', skipOffstage: false), findsNothing);
    expect(find.text('Not in your balance until they post.', skipOffstage: false), findsNothing);
    expect(find.text(r'Pending charges explain $4.00.'), findsOneWidget);
    expect(find.text('Together, these are the whole difference.'), findsOneWidget);
    // The old closing line is replaced, not added to.
    expect(find.textContaining("don't explain"), findsNothing);
    expect(find.text("That's the whole difference."), findsNothing);
    // The pending group is not a link.
    expect(
      find.ancestor(of: find.text('Gas station hold'), matching: find.byType(InkWell)),
      findsNothing,
    );
    // Closed again, it comes back.
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    await revealIn(tester, find.text('Pending shop 1'));
  });

  testWidgets('why they differ: what pending charges leave is still unexplained', (tester) async {
    await linked(
      tester,
      gap: gapWithPending(
        pendingCount: 1,
        pendingTotal: '3.0000',
        unexplainedAfterPending: '1.0000',
      ),
    );
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text(r'Pending charges explain $3.00.'), findsOneWidget);
    expect(find.text(r'$1.00 is still unexplained.'), findsOneWidget);
  });

  testWidgets('why they differ: only pending charges, with nothing recorded unmatched', (
    tester,
  ) async {
    await linked(tester, gap: gapWithPending(notAtBank: false));
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text('Not at the bank yet, often still pending'), findsNothing);
    expect(find.text('Nothing you entered explains it.'), findsNothing);
    expect(find.text('Gas station hold'), findsOneWidget);
    expect(find.text('Together, these are the whole difference.'), findsOneWidget);
  });

  testWidgets('why they differ: an empty pending group reads as before', (tester) async {
    await linked(tester, gap: gapWithPending(pendingCount: 0, unexplainedAfterPending: '4.0000'));
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text('Pending at the bank'), findsNothing);
    expect(find.text(r'$4.00 is still unexplained.'), findsOneWidget);
  });

  testWidgets("with pending charges, Use the bank's balance warns first; Correct anyway goes on", (
    tester,
  ) async {
    final previews = <Object?>[];
    await linked(
      tester,
      extra: bankStatusFields(pendingCount: 3),
      pending: pendingBody(),
      gap: gapWithPending(),
      previews: previews,
    );
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    await tapVisible(tester, find.widgetWithText(TextButton, "Use the bank's balance"));
    expect(find.text('3 charges are still pending at the bank.'), findsOneWidget);
    expect(find.text("They'll arrive on their own once they post."), findsOneWidget);
    expect(find.text('Correcting now would count them twice.'), findsOneWidget);
    expect(previews, isEmpty);
    // In place of the button, not over the page.
    expect(find.byType(AlertDialog), findsNothing);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Correct anyway'));
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
    expect(find.text('3650.00'), findsOneWidget);
    expect(previews.single, {'statedBalance': '3650.00', 'asOf': '2026-08-20'});
  });

  testWidgets('Cancel on the warning opens nothing', (tester) async {
    final previews = <Object?>[];
    await linked(
      tester,
      extra: bankStatusFields(pendingCount: 1),
      pending: pendingBody(count: 1),
      gap: gapWithPending(pendingCount: 1),
      previews: previews,
    );
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    await tapVisible(tester, find.widgetWithText(TextButton, "Use the bank's balance"));
    expect(find.text('1 charge is still pending at the bank.'), findsOneWidget);
    expect(find.text("It'll arrive on its own once it posts."), findsOneWidget);
    expect(find.text('Correcting now would count it twice.'), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(TextButton, 'Cancel'));
    expect(find.text('1 charge is still pending at the bank.'), findsNothing);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsOneWidget);
    expect(find.text('3650.00'), findsNothing);
    expect(previews, isEmpty);
  });

  testWidgets("with nothing pending, Use the bank's balance opens Correct balance at once", (
    tester,
  ) async {
    final previews = <Object?>[];
    await linked(tester, extra: bankStatusFields(), previews: previews);
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    await tapVisible(tester, find.widgetWithText(TextButton, "Use the bank's balance"));
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
    expect(find.textContaining('still pending at the bank'), findsNothing);
    expect(previews, hasLength(1));
  });

  testWidgets('a viewer sees the status line, the pending list and their reasons; no correction', (
    tester,
  ) async {
    await linked(
      tester,
      who: 'viewer',
      extra: bankStatusFields(newRows: newRowsField(), pendingCount: 2),
      pending: pendingBody(count: 2),
      gap: gapWithPending(),
    );
    await revealIn(tester, find.text('2 new transactions from your bank'));
    await revealIn(tester, find.text('Pending shop 1'));
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text(r'Pending charges explain $4.00.'), findsOneWidget);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });
}
