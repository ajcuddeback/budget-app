import 'dart:convert';
import 'dart:io';

import 'package:budget_owl/app.dart' show noRetry;
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/envelopes/presentation/budget_cards.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../goldens/plans_golden_helpers.dart' show below;
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import 'bills_finders.dart';

/// Money flow, step 1 (money-flow.md): a payment recorded once, from the plan or from the ledger,
/// against the exchanges `MobileAccountsFixtureIT` (envelopes) and `MobilePlansFixtureIT` (bills)
/// recorded. Every write starts in the state its recording was made from and must leave the
/// server in the state that write produced.
void main() {
  final l = AppLocalizationsEn();
  const everyday = 'Everyday Checking •4417';

  String ownerId(String file, String state) =>
      (fixtureBody(file, state: state, path: '/api/auth/me')! as Map<String, Object?>)['id']!
          as String;

  Future<(FixtureServer, TestPhone, ProviderContainer)> open(
    WidgetTester tester,
    String file,
    String state, {
    Map<String, Object?>? remembered,
  }) async {
    final server = FixtureServer.load(file, state: state);
    final phone = TestPhone(server: server)..signedIn('owner');
    if (remembered != null) {
      File('${phone.supportDirectory.path}/${LastAccountNotifier.fileName}')
          .writeAsStringSync(jsonEncode(remembered));
    }
    final container = await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    return (server, phone, container);
  }

  Map<String, Object?> rememberedOn(TestPhone phone) => jsonDecode(
    File('${phone.supportDirectory.path}/${LastAccountNotifier.fileName}').readAsStringSync(),
  ) as Map<String, Object?>;

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  /// Chooses [item] from the open drop-down menu, which builds its items lazily.
  Future<void> pick(WidgetTester tester, String opener, String item) async {
    await tapVisible(tester, find.text(opener).last);
    await revealIn(tester, find.text(item).last);
    await tester.tap(find.text(item).last);
    await settle(tester);
  }

  Future<void> envelopes(WidgetTester tester) => openTab(tester, 'Budget');

  group('envelopes: Paid with', () {
    testWidgets('records the spending in the account, and the next log opens on it', (
      tester,
    ) async {
      final (server, phone, _) = await open(tester, 'envelopes', 'money-flow');
      await envelopes(tester);
      expect(find.text(l.budget_lede), findsOneWidget);

      await tapVisible(tester, find.widgetWithText(EnvelopeCard, 'Groceries'));
      await tap(tester, l.envelopes_logSpend);
      // Nothing remembered yet: "Not from an account" is the default, and always offered.
      expect(find.text(l.envelopes_paidWith), findsOneWidget);
      expect(find.text(l.moneyFlow_notFromAnAccount), findsOneWidget);
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '12.50');
      await pick(tester, l.moneyFlow_notFromAnAccount, everyday);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.envelopes_logIt));

      expect(writes(server), ['POST /api/envelopes/env-2026-08-01-groceries/entries']);
      expect(server.state, 'paid-with');
      expect(find.text(l.envelopes_logged), findsOneWidget);
      // Kept on this phone, under this person, and nowhere else.
      expect(rememberedOn(phone), {
        ownerId('envelopes', 'money-flow'): {'envelope-entry': 'acc-everyday-checking'},
      });

      // The log stays open after a spend: Log spend again, from it.
      await tap(tester, l.envelopes_logSpend);
      expect(find.text(everyday), findsOneWidget, reason: 'the account used last');
      expect(find.text(l.moneyFlow_notFromAnAccount), findsNothing);
    });

    testWidgets('"Paid from" on the entry opens its transaction in the ledger', (tester) async {
      final (server, _, _) = await open(tester, 'envelopes', 'paid-with');
      await envelopes(tester);
      await tapVisible(tester, find.widgetWithText(EnvelopeCard, 'Groceries'));

      await tapVisible(
        tester,
        below(tester, find.text(l.moneyFlow_paidFrom('Everyday Checking')), r'$12.50'),
      );

      expect(
        server.served,
        containsAll([
          'GET /api/transactions/txn-2026-08-20-everyday-checking-12-5000',
          'GET /api/transactions?${['page=0', 'size=50', 'accountId=acc-everyday-checking', 'from=2026-08-20', 'to=2026-08-20'].join('&')}',
        ]),
      );
      expect(find.text(l.transactions_balanceOf(everyday)), findsOneWidget);
      // The row's one chip: filed under Groceries, so what it fulfils.
      expect(find.text(l.transactions_chip_envelope('Groceries')), findsOneWidget);
      expect(writes(server), isEmpty);
    });

    testWidgets('a recorded entry says its account is fixed, and that deleting takes the '
        'transaction too; one only linked keeps it', (tester) async {
      final (server, _, _) = await open(tester, 'envelopes', 'paid-with');
      await envelopes(tester);
      await tapVisible(tester, find.widgetWithText(EnvelopeCard, 'Groceries'));

      await tap(tester, r'$12.50');
      await tap(tester, 'Edit');
      expect(find.text(l.envelopes_paidFromFixed('Everyday Checking')), findsOneWidget);
      expect(find.text(l.envelopes_paidWith), findsNothing);
      await tapVisible(tester, find.byTooltip(l.common_cancel));

      await tap(tester, r'$12.50');
      await tap(tester, 'Delete');
      expect(
        find.text(l.envelopes_deleteRecordedEntryMessage('Groceries', 'Everyday Checking')),
        findsOneWidget,
      );
      await tap(tester, l.common_cancel);

      // Put in the envelope from the ledger, not recorded by it: deleting leaves the transaction.
      await tap(tester, r'$54.20');
      await tap(tester, 'Delete');
      expect(find.text(l.envelopes_deleteEntryMessage('Groceries')), findsOneWidget);
      await tap(tester, l.common_cancel);

      expect(writes(server), isEmpty);
    });
  });

  group('transactions', () {
    testWidgets('the ledger says what is for, and each row what it fulfils', (tester) async {
      await open(tester, 'envelopes', 'paid-with');

      expect(find.text(l.transactions_lede), findsOneWidget);
      // The entry Paid with recorded, and the purchase put in an envelope before it.
      expect(find.text(l.transactions_chip_envelope('Groceries')), findsNWidgets(2));
    });

    testWidgets('Put in envelope: the person chooses, and the row then says where it went', (
      tester,
    ) async {
      final (server, _, _) = await open(tester, 'envelopes', 'paid-with');

      await openRow(tester, 'Corner Kitchen');
      expect(inDetail(find.text(l.transactions_panel_chooseEnvelope)), findsOneWidget);
      await inSheet(tester, l.transactions_panel_putInEnvelope);
      expect(
        find.text(l.transactions_putInEnvelopeLede(r'$23.80', 'Corner Kitchen')),
        findsOneWidget,
      );
      // Nothing is chosen for the person.
      await tapVisible(tester, find.widgetWithText(FilledButton, l.transactions_putInEnvelope));
      expect(find.text(l.validation_required), findsOneWidget);
      expect(writes(server), isEmpty);

      await pick(tester, l.transactions_chooseEnvelope, 'Eating Out');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.transactions_putInEnvelope));

      expect(writes(server), ['POST /api/envelopes/env-2026-08-01-eating-out/entries']);
      expect(server.state, 'put-in');
      expect(find.text(l.transactions_putInEnvelopeDone), findsOneWidget);
      // Still with no category, which is its chip; the sheet says where it went.
      await openRow(tester, 'Corner Kitchen');
      expect(inDetail(find.text(l.transactions_chip_envelope('Eating Out'))), findsOneWidget);
    });

    testWidgets('a purchase in an envelope cannot move to a month the envelope has no copy in, '
        'and the sheet says so', (tester) async {
      final (server, _, _) = await open(tester, 'envelopes', 'put-in');

      await editRow(tester, 'Corner Kitchen');
      await tapVisible(tester, find.byIcon(Icons.calendar_today_outlined));
      await tester.tap(find.byIcon(Icons.edit_outlined));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).last, '06/18/2026');
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
      await tapVisible(tester, find.widgetWithText(FilledButton, l.common_save));

      expect(writes(server), ['PATCH /api/transactions/txn-2026-08-18-everyday-checking-23-8000']);
      expect(
        find.text(
          'Eating Out has no envelope in June 2026. Take this out of it first, or add one.',
        ),
        findsOneWidget,
      );
      expect(server.state, 'put-in', reason: 'nothing was written');
    });

    testWidgets('a row already in an envelope is not offered Put in envelope', (tester) async {
      await open(tester, 'envelopes', 'paid-with');

      await openRow(tester, 'Corner Grocer');

      // The row says where it is, and offers nothing there to press.
      final inEnvelope = inDetail(find.text(l.transactions_chip_envelope('Groceries')));
      expect(inEnvelope, findsOneWidget);
      expect(find.ancestor(of: inEnvelope, matching: find.byType(InkWell)), findsNothing);
      expect(inDetail(find.text(l.transactions_panel_extras)), findsOneWidget);
    });

    testWidgets('"Envelope" on a new transaction files spending in the same save, and only '
        'money leaving is offered it', (tester) async {
      final (server, phone, _) = await open(tester, 'envelopes', 'put-in');

      await addSpending(tester);
      expect(find.text(l.transactions_add_whichEnvelope), findsOneWidget);
      await tap(tester, l.transactions_directionIn);
      expect(find.text(l.transactions_add_whichEnvelope), findsNothing);
      await tap(tester, l.transactions_directionOut);

      await tester.enterText(
        find.widgetWithText(TextFormField, l.transactions_add_howMuch),
        '9.75',
      );
      await tapVisible(tester, find.textContaining('Eating Out ·'));
      await tapVisible(tester, find.widgetWithText(FilledButton, l.common_save));

      expect(writes(server), ['POST /api/transactions']);
      expect(server.state, 'recorded-in-envelope');
      expect(find.text(l.transactions_created), findsOneWidget);
      expect(rememberedOn(phone), {
        ownerId('envelopes', 'put-in'): {'transaction': 'acc-everyday-checking'},
      });
    });
  });

  group('bills: Paid from', () {
    Future<void> billsTab(WidgetTester tester) => openBillsTab(tester);

    // The oldest paid rows sit behind Show all until it is opened.
    Future<void> openPaid(WidgetTester tester) => showAllPaid(tester);

    /// A bill's corrections, and its facts, are in its More.
    Future<void> correct(WidgetTester tester, String name) => tapVisible(tester, more(name).first);

    testWidgets('the payment sheet records it in the account, and the next Mark paid opens on it '
        'to confirm', (tester) async {
      final (server, phone, _) = await open(tester, 'bills', 'paycheck-undone');
      await billsTab(tester);
      await openPaid(tester);
      expect(find.text(l.bills_lede), findsOneWidget);

      await correct(tester, 'Phone');
      await tap(tester, l.bills_otherAmount);
      expect(find.text(l.bills_paidFrom), findsOneWidget);
      // The budgeted figure, written as somebody about to edit it would write it.
      expect(find.widgetWithText(TextFormField, '48'), findsOneWidget);
      // Marking paid always records or links: there is no "not from an account" (#115).
      expect(find.text(l.moneyFlow_notFromAnAccount), findsNothing);
      await pick(tester, l.transfers_chooseAccount, everyday);
      await tap(tester, l.bills_recordIt);

      expect(writes(server), ['PUT /api/bills/bil-0002/occurrences/2026-08-12']);
      expect(server.state, 'paid-from');
      await correct(tester, 'Phone');
      expect(find.text(l.moneyFlow_paidFrom('Everyday Checking')), findsOneWidget);
      await closeSheet(tester);
      expect(rememberedOn(phone), {
        ownerId('bills', 'paid-from'): {'bill-payment': 'acc-0001'},
      });

      final before = writes(server).length;
      await tapVisible(tester, below(tester, find.text(l.bills_markPaid), 'Streaming'));
      // Not recorded silently: the sheet opens on the account last used, and one more tap confirms.
      expect(writes(server).length, before);
      expect(find.text(l.bills_phone_markPaidTitle('Streaming')), findsOneWidget);
      expect(find.textContaining('Everyday Checking'), findsWidgets);
      await tap(tester, l.bills_recordIt);

      expect(writes(server).last, 'PUT /api/bills/bil-0009/occurrences/2026-08-09');
      expect(server.state, 'marked-from');
    });

    testWidgets("another person's account, or one no longer offered, is never the default", (
      tester,
    ) async {
      final (server, _, _) = await open(
        tester,
        'bills',
        'plans',
        remembered: {
          'someone-else': {'bill-payment': 'acc-0001'},
          ownerId('bills', 'plans'): {'bill-payment': 'acc-closed-long-ago'},
        },
      );
      await billsTab(tester);

      await tapVisible(tester, below(tester, find.text(l.bills_markPaid), 'Electricity'));

      // Neither is offered as the account to record from: the person is asked, and nothing is sent.
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsOneWidget);
      expect(find.text(l.transfers_chooseAccount), findsOneWidget);
      expect(find.text(everyday), findsNothing);
      expect(writes(server), isEmpty);
    });

    testWidgets('"Paid from" opens the transaction, whose detail says which bill it paid', (
      tester,
    ) async {
      final (server, _, _) = await open(tester, 'bills', 'paid-from');
      await billsTab(tester);
      await openPaid(tester);

      await correct(tester, 'Phone');
      await tap(tester, l.moneyFlow_paidFrom('Everyday Checking'));

      expect(server.served, contains('GET /api/transactions/gen-0006'));
      expect(
        server.served,
        contains(
          'GET /api/transactions?page=0&size=50&accountId=acc-0001&from=2026-08-20&to=2026-08-20',
        ),
      );
      // No category yet, which is the row's one chip; its sheet's Match row names the bill.
      expect(find.text(l.transactions_needsCategory), findsOneWidget);
      await openRow(tester, 'Phone');
      expect(inDetail(find.text(l.transactions_chip_paidBill('Phone'))), findsOneWidget);
      expect(writes(server), isEmpty);
    });

    testWidgets('a recorded payment reopens on its account, and Forget says the transaction goes '
        'with it', (tester) async {
      final (server, _, _) = await open(tester, 'bills', 'paid-from');
      await billsTab(tester);
      await openPaid(tester);

      await correct(tester, 'Phone');
      await tap(tester, l.bills_otherAmount);
      expect(find.text(everyday), findsOneWidget);
      await tapVisible(tester, find.byTooltip(l.common_cancel));

      await correct(tester, 'Phone');
      await tap(tester, l.bills_forget);
      expect(find.text(l.bills_forgetRecordedMessage('Everyday Checking')), findsOneWidget);
      await tap(tester, l.common_cancel);

      expect(writes(server), isEmpty);
    });
  });

  test('signing out forgets the accounts this person last used, on disk and in memory', () async {
    final phone = TestPhone(server: FixtureServer.load('demo', state: 'demo'))..signedIn('owner');
    final file = File('${phone.supportDirectory.path}/${LastAccountNotifier.fileName}')
      ..writeAsStringSync(
        jsonEncode({
          ownerId('demo', 'demo'): {'envelope-entry': 'acc-0001'},
        }),
      );
    final c = ProviderContainer(overrides: phone.overrides, retry: noRetry);
    addTearDown(c.dispose);
    for (var i = 0; i < 400 && c.read(lastAccountProvider).isEmpty; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 5));
    }
    expect(c.read(sessionProvider), isA<SessionSignedIn>());
    expect(
      c.read(lastAccountProvider.notifier).pick(AccountAction.envelopeEntry, ['acc-0001']),
      'acc-0001',
    );

    await c.read(sessionProvider.notifier).signOut();

    expect(file.existsSync(), isFalse);
    expect(c.read(lastAccountProvider), isEmpty);
  });
}
