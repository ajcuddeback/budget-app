import 'package:budget_owl/core/json/json.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show below, settlePreview;
import '../../support/bank_row_shape.dart';
import '../../support/bank_shape.dart' show problem;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';
import '../plans_harness.dart';

/// **Use the bank's row** (rule 30), on every sheet that records money the bank may already have
/// brought in. Each test reads the body the phone sent.
void main() {
  Future<Plans> open(
    WidgetTester tester,
    BankRowServer bank, {
    required String file,
    required String state,
    required Future<void> Function(Plans p) on,
  }) => Plans.open(tester, file: file, state: state, prepare: bank.on, on: on);

  Future<Plans> bills(WidgetTester tester, BankRowServer bank, {String state = 'plans'}) =>
      open(tester, bank, file: 'bills', state: state, on: (p) => p.openBills());

  Future<void> choose(WidgetTester tester, Finder field, String item) async {
    await tapVisible(tester, field);
    await tester.tap(find.textContaining(item).last);
    await settle(tester);
  }

  Future<void> fromChecking(WidgetTester tester) =>
      choose(tester, find.byType(DropdownButtonFormField<String>).first, 'Everyday Checking');

  JsonMap sent(BankRowServer bank) => bank.writes.single.$2! as JsonMap;

  Finder bankRow(String payee) => find.text(payee);

  /// Scrolls the sheet itself: with the picker the button can be below what is built, and a text
  /// field has a scrollable of its own.
  Future<void> submit(WidgetTester tester, String label) async {
    final button = find.widgetWithText(FilledButton, label);
    if (button.evaluate().isEmpty) {
      await tester.scrollUntilVisible(
        button,
        200,
        scrollable: find
            .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
            .last,
        maxScrolls: 30,
      );
    }
    await tapVisible(tester, button);
  }

  testWidgets("Mark paid offers the bank's row and sends its token with the amount", (
    tester,
  ) async {
    final bank = BankRowServer();
    await bills(tester, bank);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await fromChecking(tester);
    expect(find.text("Use the bank's row"), findsOneWidget);
    await revealIn(tester, bankRow('ACH DEBIT 0'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record it'));

    expect(sent(bank)['bankMatchToken'], 'tok-0');
    expect(sent(bank)['actualAmount'], isNotNull);
    expect(sent(bank)['paidFromAccountId'], 'acc-0001');
    expect(sent(bank).containsKey('transactionId'), isFalse);
    expect((bank.asked.last.single! as JsonMap)['amount'], '-${sent(bank)['actualAmount']}');
  });

  testWidgets('Record a new one sends the body without a token', (tester) async {
    final bank = BankRowServer();
    await bills(tester, bank);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await fromChecking(tester);
    await tapVisible(tester, find.text('Record a new one'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record it'));

    expect(sent(bank).containsKey('bankMatchToken'), isFalse);
    expect(sent(bank).containsKey('actualAmount'), isFalse);
    // The bank had it and the person said no: "Same one?" is not asked (rule 28a).
    expect(sent(bank)['bankRowsDeclined'], isTrue);
  });

  testWidgets('a stale row is asked for again and said, and nothing is retried', (tester) async {
    final bank = BankRowServer()..refuse = problem(409, 'bank-match-stale');
    await bills(tester, bank);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await fromChecking(tester);
    final asked = bank.asked.length;
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record it'));

    expect(find.textContaining('The bank rows changed.'), findsOneWidget);
    expect(bank.asked.length, asked + 1);
    expect(bank.writes, hasLength(1));
  });

  testWidgets('an older server shows no picker and no error, and records as before', (
    tester,
  ) async {
    final bank = BankRowServer(status: 404);
    await bills(tester, bank);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await fromChecking(tester);
    expect(find.text("Use the bank's row"), findsNothing);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record it'));
    expect(sent(bank).containsKey('bankMatchToken'), isFalse);
    expect(sent(bank).containsKey('bankRowsDeclined'), isFalse);
  });

  testWidgets('an account no longer linked still asks, while a bank is connected', (tester) async {
    final bank = BankRowServer(linked: false);
    await bills(tester, bank);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await fromChecking(tester);
    expect(bank.connectionReads, greaterThan(0));
    expect(find.text("Use the bank's row"), findsOneWidget);
  });

  testWidgets('with no bank connection nothing is asked', (tester) async {
    final bank = BankRowServer(connected: false, linked: false);
    await bills(tester, bank);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    await fromChecking(tester);
    expect(bank.asked, isEmpty);
    expect(find.text("Use the bank's row"), findsNothing);
  });

  for (final linked in [true, false]) {
    testWidgets('a one-tap Mark paid asks the bank first (account linked: $linked)', (
      tester,
    ) async {
      final bank = BankRowServer(linked: linked);
      await Plans.open(
        tester,
        file: 'bills',
        prepare: (server) {
          // A bill that names its own account: otherwise one tap would record at once.
          server.transform = (path, body) {
            if (!path.startsWith('/api/bills') || body is! JsonMap) return null;
            return {
              ...body,
              'content': [
                for (final bill in body['content']! as List<Object?>)
                  {...bill! as JsonMap, 'paidFromAccountId': 'acc-0001'},
              ],
            };
          };
          bank.on(server);
        },
        on: (p) => p.openBills(),
      );
      await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));

      expect(bank.writes, isEmpty);
      expect(find.text('How was Electricity paid?'), findsOneWidget);
    });
  }

  // Record a new one on each money sheet says the bank's rows were declined.
  testWidgets('a paycheck recorded anew says the bank row was declined', (tester) async {
    final bank = BankRowServer();
    await bills(tester, bank, state: 'unmapped');
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Received'), 'Salary'),
    );
    await tapVisible(tester, find.text('Record a new one'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

    expect(sent(bank)['bankRowsDeclined'], isTrue);
    expect(sent(bank)['recordDeposit'], isTrue);
  });

  testWidgets('a debt payment recorded anew says so too', (tester) async {
    final bank = BankRowServer();
    final p = await open(
      tester,
      bank,
      file: 'debt',
      state: 'plans',
      on: (p) async {
        await p.tap('More');
        await p.tap('Debt plan');
      },
    );
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await p.tap('Log a payment');
    await settlePreview(tester);
    await tapVisible(tester, find.text('Not tracked here'));
    await tapVisible(tester, find.textContaining('Everyday Checking').last);
    await tapVisible(tester, find.text('Record a new one'));
    await p.tap('Record it');

    expect(sent(bank)['bankRowsDeclined'], isTrue);
    expect(sent(bank)['recordTransaction'], isTrue);
  });

  testWidgets('one leg declined out of a card payment is declined', (tester) async {
    final bank = BankRowServer();
    final server = FixtureServer.load('cards', state: 'card');
    bank.on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await openTab(tester, 'Transactions');
    await moreAction(tester, 'Pay a card');
    await tapVisible(tester, find.text('Choose an account'));
    await tapVisible(tester, find.text('Everyday Checking •4417').last);
    await revealIn(tester, find.text('Record a new one').first);
    await tapVisible(tester, find.text('Record a new one').first);
    await submit(tester, 'Record payment');

    expect(sent(bank)['bankRowsDeclined'], isTrue);
    expect(sent(bank)['bankMatchTokens'], ['tok-1']);
  });

  testWidgets('a paycheck uses the deposit the bank brought in', (tester) async {
    final bank = BankRowServer();
    await bills(tester, bank, state: 'unmapped');
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Received'), 'Salary'),
    );
    await revealIn(tester, bankRow('ACH DEBIT 0'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

    expect(sent(bank)['bankMatchToken'], 'tok-0');
    expect(sent(bank)['requireDeposit'], isTrue);
    expect(sent(bank).containsKey('recordDeposit'), isFalse);
  });

  testWidgets("a debt payment uses the bank's row instead of recording one", (tester) async {
    final bank = BankRowServer();
    final p = await open(
      tester,
      bank,
      file: 'debt',
      state: 'plans',
      on: (p) async {
        await p.tap('More');
        await p.tap('Debt plan');
      },
    );
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await p.tap('Log a payment');
    await settlePreview(tester);
    await tapVisible(tester, find.text('Not tracked here'));
    await tapVisible(tester, find.textContaining('Everyday Checking').last);
    await revealIn(tester, bankRow('ACH DEBIT 0'));
    // The bank's row already took it out: nothing to record.
    expect(find.textContaining('Take it out of'), findsNothing);
    await p.tap('Record it');

    expect(sent(bank)['bankMatchToken'], 'tok-0');
    expect(sent(bank).containsKey('recordTransaction'), isFalse);
  });

  testWidgets('money taken out offers a row for each leg', (tester) async {
    final bank = BankRowServer();
    final p = await open(
      tester,
      bank,
      file: 'goals',
      state: 'set-aside',
      on: (p) async {
        await p.tap('More');
        await p.tap('Goals');
      },
    );
    await tapVisible(
      tester,
      find.byWidgetPredicate((w) => w is Semantics && w.properties.label == 'Open Emergency fund'),
    );
    await p.tap('Take some out');
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '50');
    await tester.pump();
    await choose(tester, find.byType(DropdownButtonFormField<String>).last, 'Everyday Checking');
    await revealIn(tester, find.text("Use the bank's row: Everyday Checking"));
    await p.tap('Take out');

    expect(sent(bank)['bankMatchTokens'], ['tok-0', 'tok-1']);
    expect(bank.asked.last.map((l) => (l! as JsonMap)['amount']), ['-50', '50']);
  });

  testWidgets('Pay from on a card sends a token for each side', (tester) async {
    final bank = BankRowServer();
    final server = FixtureServer.load('cards', state: 'card');
    bank.on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await openTab(tester, 'Accounts');
    await showAccountsTab(tester, 'Credit cards');
    await tapVisible(tester, find.textContaining('Travel Card').first);
    await tapVisible(tester, find.text('Open the card').last);
    await tapVisible(tester, find.text('Pay from…'));
    await choose(tester, find.byType(DropdownButtonFormField<String>).first, 'Everyday Checking');
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '80.00');
    await tester.pump();
    await settle(tester);
    await submit(tester, 'Record payment');

    expect(sent(bank)['bankMatchTokens'], ['tok-0', 'tok-1']);
  });

  testWidgets('Pay a card sends the bank rows it was offered', (tester) async {
    final bank = BankRowServer();
    final server = FixtureServer.load('cards', state: 'card');
    bank.on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await openTab(tester, 'Transactions');
    await moreAction(tester, 'Pay a card');
    await tapVisible(tester, find.text('Choose an account'));
    await tapVisible(tester, find.text('Everyday Checking •4417').last);
    await submit(tester, 'Record payment');

    expect(sent(bank)['bankMatchTokens'], ['tok-0', 'tok-1']);
  });

  testWidgets('undoing a card payment says bank rows stay', (tester) async {
    final bank = BankRowServer();
    final server = FixtureServer.load('cards', state: 'card-paid');
    bank.on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await openTab(tester, 'Accounts');
    await showAccountsTab(tester, 'Credit cards');
    await tapVisible(tester, find.textContaining('Travel Card').first);
    await tapVisible(tester, find.text('Open the card').last);
    await tapVisible(tester, find.text('Undo').first);
    expect(
      find.textContaining('Rows that came from the bank stay, as ordinary rows.'),
      findsOneWidget,
    );
  });
}
