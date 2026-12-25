import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/harness.dart';
import 'bank_test_support.dart';

void main() {
  Future<BankShape> open(WidgetTester tester, [BankShape? given]) async {
    final shape = given ?? BankShape(connections: [connection(links: [])]);
    await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text('Link accounts'));
    return shape;
  }

  Finder inCard(String key, Finder what) =>
      find.descendant(of: find.byKey(ValueKey(key)), matching: what);

  Map<String, Object?> sent(BankShape shape) =>
      shape.writes.lastWhere((w) => w.$1.endsWith('/links')).$2! as Map<String, Object?>;

  testWidgets("the default is don't sync, and saving that sends nothing", (tester) async {
    final shape = await open(tester);
    expect(find.text("Don't sync"), findsNWidgets(2));
    expect(find.text('Looks like Everyday Checking.'), findsOneWidget);
    expect(find.textContaining('Vaults not listed?'), findsOneWidget);
    await tapVisible(tester, find.text('Save links'));
    expect(shape.writes.map((w) => w.$1), ['POST /api/bank-connections/conn-1/provider-accounts']);
  });

  testWidgets('links the suggestion from today, and creates with the bank balance', (tester) async {
    final shape = await open(tester);
    await tapVisible(tester, inCard(checkingKey, find.text('Link to an existing account')));
    expect(inCard(checkingKey, find.text('Everyday Checking')), findsOneWidget);
    await tapVisible(tester, inCard(savingsKey, find.text('Create a new account')));
    // Nothing is picked for the type: SimpleFIN does not say.
    await tapVisible(tester, find.text('Save links'));
    expect(shape.writes, hasLength(1));
    await tapVisible(tester, inCard(savingsKey, find.text('Type')));
    await tester.tap(find.text('Savings').last);
    await settle(tester);
    await tapVisible(tester, find.text('Save links'));
    expect(sent(shape), {
      'links': [
        {'accountKey': checkingKey, 'action': 'LINK', 'accountId': 'acc-0001'},
        {
          'accountKey': savingsKey,
          'action': 'CREATE',
          'name': 'Vault savings',
          'type': 'SAVINGS',
          'openingBalance': '900.25',
        },
      ],
    });
  });

  group("a new account's opening balance is a figure and a side (#147)", () {
    final l = AppLocalizationsEn();

    Future<BankShape> creating(WidgetTester tester, String? balance, String type) async {
      final shape = BankShape(connections: [connection(links: [])])..savingsBalance = balance;
      await open(tester, shape);
      await tapVisible(tester, inCard(savingsKey, find.text('Create a new account')));
      await tapVisible(tester, inCard(savingsKey, find.text('Type')));
      await tester.tap(find.text(type).last);
      await settle(tester);
      return shape;
    }

    Finder segments() => inCard(savingsKey, find.byType(SegmentedButton<bool>));
    bool below(WidgetTester tester) =>
        tester.widget<SegmentedButton<bool>>(segments()).selected.single;
    Map<String, Object?> created(BankShape shape) =>
        (sent(shape)['links']! as List<Object?>).single! as Map<String, Object?>;

    testWidgets("a card the bank shows below zero opens as owed, and sends the ledger's negative", (
      tester,
    ) async {
      final shape = await creating(tester, '-523.1000', 'Credit card');
      expect(inCard(savingsKey, find.text(l.accounts_openingOwed)), findsOneWidget);
      expect(inCard(savingsKey, find.widgetWithText(TextFormField, '523.10')), findsOneWidget);
      expect(below(tester), isTrue, reason: 'owed');
      await tapVisible(tester, find.text('Save links'));
      expect(created(shape), containsPair('type', 'CREDIT_CARD'));
      expect(created(shape), containsPair('openingBalance', '-523.10'));
    });

    testWidgets('a card in credit is sent positive', (tester) async {
      final shape = await creating(tester, '-523.1000', 'Credit card');
      await tapVisible(tester, inCard(savingsKey, find.text(l.accounts_sign_inCredit)));
      await tapVisible(tester, find.text('Save links'));
      expect(created(shape), containsPair('openingBalance', '523.10'));
    });

    testWidgets('an overdrawn checking account is sent negative, without a minus key', (
      tester,
    ) async {
      final shape = await creating(tester, '900.2500', 'Current account');
      expect(inCard(savingsKey, find.text(l.accounts_openingBalance)), findsOneWidget);
      expect(below(tester), isFalse, reason: 'in the black, as the bank says');
      await tapVisible(tester, inCard(savingsKey, find.text(l.accounts_sign_overdrawn)));
      await tapVisible(tester, find.text('Save links'));
      expect(created(shape), containsPair('type', 'CHECKING'));
      expect(created(shape), containsPair('openingBalance', '-900.25'));
    });

    testWidgets('with no bank balance the side follows the type, and a typed minus moves', (
      tester,
    ) async {
      final shape = await creating(tester, null, 'Current account');
      final box = inCard(savingsKey, find.widgetWithText(TextFormField, l.accounts_openingBalance));
      await tester.enterText(box, '-80');
      await settle(tester);
      expect(inCard(savingsKey, find.widgetWithText(TextFormField, '80')), findsOneWidget);
      expect(below(tester), isTrue, reason: 'a typed minus is overdrawn');
      await tapVisible(tester, find.text('Save links'));
      expect(created(shape), containsPair('openingBalance', '-80'));
    });

    testWidgets('a figure typed before choosing a card is what it owes', (tester) async {
      final shape = BankShape(connections: [connection(links: [])])..savingsBalance = null;
      await open(tester, shape);
      await tapVisible(tester, inCard(savingsKey, find.text('Create a new account')));
      await tester.enterText(
        inCard(savingsKey, find.widgetWithText(TextFormField, l.accounts_openingBalance)),
        '400',
      );
      await tapVisible(tester, inCard(savingsKey, find.text('Type')));
      await tester.tap(find.text('Credit card').last);
      await settle(tester);
      expect(below(tester), isTrue, reason: 'owed');
      await tapVisible(tester, find.text('Save links'));
      expect(created(shape), containsPair('openingBalance', '-400'));
    });
  });

  testWidgets('only same-currency, free accounts are offered, one to one', (tester) async {
    await open(tester);
    await tapVisible(tester, inCard(checkingKey, find.text('Link to an existing account')));
    await tapVisible(tester, inCard(savingsKey, find.text('Link to an existing account')));
    await tapVisible(tester, inCard(savingsKey, find.text('Account')));
    expect(find.text('Berlin Savings'), findsNothing);
    // Held by the other card.
    expect(find.text('Everyday Checking'), findsOneWidget);
    expect(find.text('Emergency Fund'), findsWidgets);
  });

  testWidgets('relinking offers to move the synced rows', (tester) async {
    final shape = await open(tester, BankShape()..linkedList = true);
    expect(find.textContaining('Move rows already synced'), findsNothing);
    await tapVisible(tester, inCard(checkingKey, find.text('Account')));
    await tester.tap(find.text('Emergency Fund').last);
    await settle(tester);
    await tapVisible(
      tester,
      find.text('Move rows already synced from this bank account into Emergency Fund'),
    );
    await tapVisible(tester, find.text('Save links'));
    expect(sent(shape), {
      'links': [
        {
          'accountKey': checkingKey,
          'action': 'LINK',
          'accountId': 'acc-0002',
          'moveSyncedRows': true,
        },
      ],
    });
  });

  testWidgets("choosing don't sync on a linked account asks before unlinking", (tester) async {
    final shape = await open(tester, BankShape()..linkedList = true);
    await tapVisible(tester, inCard(checkingKey, find.text("Don't sync")));
    await tapVisible(tester, find.text('Save links'));
    expect(shape.writes, hasLength(1));
    await tester.tap(find.widgetWithText(OutlinedButton, "Don't sync"));
    await settle(tester);
    expect(sent(shape), {
      'links': [
        {'accountKey': checkingKey, 'action': 'SKIP'},
      ],
    });
  });

  testWidgets('saving is not retried when no answer comes', (tester) async {
    final shape = BankShape(connections: [connection(links: [])]);
    final (_, server) = await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text('Link accounts'));
    await tapVisible(tester, inCard(checkingKey, find.text('Link to an existing account')));
    server.noAnswer = true;
    await tapVisible(tester, find.text('Save links'));
    await revealIn(tester, find.text('No answer yet. Check the list before saving again.'));
    server.noAnswer = false;
    await tester.pump(const Duration(minutes: 3));
    await settle(tester);
    expect(shape.writes.where((w) => w.$1.endsWith('/links')), isEmpty);
  });

  testWidgets('rows a relink could not move are listed with why', (tester) async {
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
      ];
    await open(tester, shape);
    await tapVisible(tester, inCard(checkingKey, find.text('Account')));
    await tester.tap(find.text('Emergency Fund').last);
    await settle(tester);
    await tapVisible(tester, find.text('Save links'));
    expect(find.text('Some rows stayed where they were'), findsOneWidget);
    expect(find.text('Rent Co'), findsOneWidget);
    expect(find.text('Linked to something in your plan'), findsOneWidget);
    await tapVisible(tester, find.text('Done'));
    expect(find.text('Saved.'), findsOneWidget);
  });

  testWidgets('an account made by linking shows no sync-from date', (tester) async {
    final shape = BankShape()
      ..linkedList = true
      ..createdList = true;
    await open(tester, shape);
    expect(find.text('Starts after the opening balance.'), findsOneWidget);
    expect(find.text('Sync from'), findsNothing);
  });

  testWidgets('an account opened with the bank balance starts from that day, with no move', (
    tester,
  ) async {
    final shape = BankShape()
      ..linkedList = true
      ..openedOn = '2026-08-25';
    await open(tester, shape);
    await tapVisible(tester, inCard(checkingKey, find.text('Account')));
    await tester.tap(find.text('Emergency Fund').last);
    await settle(tester);
    expect(find.textContaining('Move rows already synced'), findsNothing);
    expect(find.textContaining("Opened with the bank's balance on Aug 25, 2026"), findsOneWidget);
    await tapVisible(tester, find.text('Save links'));
    expect(sent(shape), {
      'links': [
        {
          'accountKey': checkingKey,
          'action': 'LINK',
          'accountId': 'acc-0002',
          'syncFrom': '2026-08-25',
        },
      ],
    });
  });

  testWidgets('a date before the opening balance is refused under Sync from', (tester) async {
    final shape = BankShape()
      ..linkedList = true
      ..openedOn = '2026-08-25'
      ..refusals['/links'] = problem(
        400,
        'sync-from-before-opening',
        params: {'field': 'syncFrom', 'openedFromBankOn': '2026-08-30'},
      );
    await open(tester, shape);
    await tapVisible(tester, inCard(checkingKey, find.text('Account')));
    await tester.tap(find.text('Emergency Fund').last);
    await settle(tester);
    await tapVisible(tester, find.text('Save links'));
    // The refusal above, and under Sync from the day to choose.
    expect(find.text("Sync from can't be before the opening balance date."), findsOneWidget);
    expect(
      find.text('Choose Aug 30, 2026 or later, the date of the opening balance.'),
      findsOneWidget,
    );
  });

  testWidgets('a stale list asks to load it again, not by itself', (tester) async {
    final shape = BankShape(connections: [connection(links: [])])
      ..refusals['/links'] = problem(409, 'provider-list-stale');
    await open(tester, shape);
    await tapVisible(tester, inCard(checkingKey, find.text('Link to an existing account')));
    await tapVisible(tester, find.text('Save links'));
    await revealIn(tester, find.text('Load the list again'));
    expect(shape.writes.where((w) => w.$1.endsWith('/provider-accounts')), hasLength(1));
  });

  testWidgets('a brokerage is tracked as the investment chosen', (tester) async {
    final shape = await open(
      tester,
      BankShape(connections: [connection(links: [])])..brokerage = true,
    );
    await tapVisible(tester, inCard(brokerageKey, find.text('Track as an investment')));
    expect(
      inCard(
        brokerageKey,
        find.text('No transactions sync. Each sync records the bank’s balance as its value.'),
      ),
      findsOneWidget,
    );
    await tapVisible(tester, inCard(brokerageKey, find.text('Investment')));
    await tester.tap(find.text('Retirement brokerage').last);
    await settle(tester);
    await tapVisible(tester, find.text('Save links'));
    expect(sent(shape), {
      'links': [
        {'accountKey': brokerageKey, 'action': 'INVEST', 'assetId': 'ast-0201'},
      ],
    });
  });

  testWidgets('a brokerage can be tracked as a new investment, named here', (tester) async {
    final shape = await open(
      tester,
      BankShape(connections: [connection(links: [])])..brokerage = true,
    );
    await tapVisible(tester, inCard(brokerageKey, find.text('Track as an investment')));
    await tapVisible(tester, inCard(brokerageKey, find.text('Investment')));
    await tester.tap(find.text('A new investment').last);
    await settle(tester);
    await tester.enterText(
      inCard(brokerageKey, find.widgetWithText(TextFormField, 'Investment name')),
      'Kids college fund',
    );
    await tapVisible(tester, find.text('Save links'));
    expect(sent(shape), {
      'links': [
        {'accountKey': brokerageKey, 'action': 'INVEST', 'name': 'Kids college fund'},
      ],
    });
  });

  group('why SimpleFIN failed (rule 33a)', () {
    const words = {
      'provider-refused':
          'SimpleFIN refused this connection. Get a new setup token and connect again.',
      'provider-payment-required':
          'SimpleFIN says your subscription needs attention. Check your SimpleFIN account.',
      'provider-error': 'SimpleFIN answered with an error. Try again later.',
      'provider-unreadable':
          "Budget Owl couldn't read SimpleFIN's answer. Connect a bank there first, or try later.",
      'provider-redirected': 'SimpleFIN sent Budget Owl elsewhere. Get a new setup token at beta-bridge.simplefin.org.',
      'provider-unavailable': 'SimpleFIN could not be reached. Try again later.',
    };

    for (final entry in words.entries) {
      testWidgets('${entry.key} is said in its own words', (tester) async {
        final shape = BankShape(connections: [connection(links: [])])
          ..refusals['/provider-accounts'] = problem(502, entry.key);
        await open(tester, shape);
        expect(find.text(entry.value), findsOneWidget);
        expect(find.textContaining(entry.key), findsNothing);
        expect(find.text('Try again'), findsOneWidget);
      });
    }

    testWidgets("a newer server's code gets the generic words, never the code", (tester) async {
      final shape = BankShape(connections: [connection(links: [])])
        ..refusals['/provider-accounts'] = problem(502, 'provider-something-new');
      await open(tester, shape);
      expect(find.textContaining('provider-something-new'), findsNothing);
      expect(find.textContaining('Something went wrong'), findsOneWidget);
    });

    testWidgets("no accounts says so, how to connect a bank, and SimpleFIN's words", (
      tester,
    ) async {
      final shape = BankShape(connections: [connection(links: [])])
        ..listAnswer = {
          'accounts': <Object?>[],
          'linkableAccounts': <Object?>[],
          'messages': ['Connect a financial institution first'],
        };
      await open(tester, shape);
      expect(
        find.text(
          'No accounts from SimpleFIN yet. Connect a bank there under Financial Institutions.',
        ),
        findsOneWidget,
      );
      expect(find.text('SimpleFIN says: Connect a financial institution first'), findsOneWidget);
    });

    testWidgets("several of SimpleFIN's messages fold under one line", (tester) async {
      final shape = BankShape(connections: [connection(links: [])])
        ..listAnswer = {
          'accounts': <Object?>[],
          'linkableAccounts': <Object?>[],
          'messages': ['First', 'Second'],
        };
      await open(tester, shape);
      expect(find.text('SimpleFIN says (2)'), findsOneWidget);
      expect(find.text('First'), findsNothing);
    });

    testWidgets('says when the list came from SimpleFIN, and Refresh asks again', (tester) async {
      final shape = BankShape(connections: [connection(links: [])])
        ..listAnswer = {
          'accounts': <Object?>[],
          'linkableAccounts': <Object?>[],
          'messages': <Object?>[],
          'listedAt': '2026-08-20T09:15:00Z',
        };
      await open(tester, shape);
      expect(find.textContaining('From SimpleFIN at'), findsOneWidget);
      await tapVisible(tester, find.text('Refresh'));
      expect(
        shape.writes.map((w) => w.$1).last,
        'POST /api/bank-connections/conn-1/provider-accounts',
      );
      expect(shape.uris.last.query, 'refresh=true');
    });

    testWidgets('says whose limit stopped it, and when', (tester) async {
      final shape = BankShape(connections: [connection(links: [])])
        ..refusals['/provider-accounts'] = problem(
          429,
          'bank-calls-limited',
          params: {'retryAfterSeconds': 3600, 'retryAt': '2026-08-20T13:00:00Z'},
        );
      await open(tester, shape);
      expect(
        find.textContaining('Budget Owl asks SimpleFIN only so often, to keep your access safe.'),
        findsOneWidget,
      );
      expect(find.textContaining('Try again at Aug 20'), findsOneWidget);
    });
  });

  group('a loan from the bank (#165, rule 32b)', () {
    Map<String, Object?> loanList() => {
      'accounts': [
        {
          'accountKey': 'key-loan',
          'bankName': 'SoFi',
          'name': 'Personal Loan',
          'lastFour': null,
          'currency': 'USD',
          'balance': '-4800.0000',
          'balanceAsOf': '2026-08-20T09:00:00Z',
          'linkId': null,
          'linkedAccountId': null,
          'syncFrom': null,
          'suggestedAccountId': null,
          'syncedElsewhere': 0,
          'createdAccount': false,
        },
      ],
      'linkableAccounts': <Object?>[],
      'messages': <Object?>[],
      'linkableDebts': [
        {'debtId': 'deb-0002', 'name': 'Car loan', 'type': 'CAR_LOAN', 'currency': 'USD'},
        {'debtId': 'deb-9', 'name': 'Euro loan', 'type': 'OTHER', 'currency': 'EUR'},
      ],
    };

    testWidgets('keeps an existing debt, offering only those in its currency', (tester) async {
      final shape = BankShape(connections: [connection(links: [])])..listAnswer = loanList();
      await open(tester, shape);
      await tapVisible(tester, find.text('Track as a loan'));
      expect(find.textContaining('Each sync updates the debt’s balance'), findsOneWidget);
      await tapVisible(tester, find.text('A new debt'));
      expect(find.text('Car loan').last, findsOneWidget);
      expect(find.text('Euro loan'), findsNothing);
      await tester.tap(find.text('Car loan').last);
      await settle(tester);
      await tapVisible(tester, find.text('Save links'));
      expect(sent(shape), {
        'links': [
          {'accountKey': 'key-loan', 'action': 'LOAN', 'debtId': 'deb-0002'},
        ],
      });
    });

    testWidgets('a new debt asks for its rate and payment, as a Personal loan', (tester) async {
      final shape = BankShape(connections: [connection(links: [])])..listAnswer = loanList();
      await open(tester, shape);
      await tapVisible(tester, find.text('Track as a loan'));
      await tapVisible(tester, find.text('Save links'));
      expect(shape.writes.where((w) => w.$1.endsWith('/links')), isEmpty);
      await tester.enterText(find.widgetWithText(TextFormField, 'Interest rate (APR %)'), '11.9');
      await tester.enterText(find.widgetWithText(TextFormField, 'Monthly payment'), '310');
      await tapVisible(tester, find.text('Save links'));
      expect(sent(shape), {
        'links': [
          {
            'accountKey': 'key-loan',
            'action': 'LOAN',
            'name': 'Personal Loan',
            'debtType': 'PERSONAL_LOAN',
            'apr': '11.9',
            'minimumPayment': '310',
          },
        ],
      });
    });
  });
}
