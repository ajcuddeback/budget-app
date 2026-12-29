import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/domain/requests.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// The Accounts tab against `accounts.generated.json`: what is shown, what is sent, and what is
/// refused before anything is sent. The redesign's three groups (accounts.md, *Redesign (A)*) read
/// `/api/debts` and `/api/bank-connections` too, which that recording predates: debts answer as a
/// server a release behind does (404) unless a test hands over the debt recording's own body, and
/// bank connections come from `bank_shape.dart`.
void main() {
  final l = AppLocalizationsEn();
  final household =
      ((fixtureBody('accounts', state: 'accounts', path: '/api/auth/me')!
                  as Map<String, Object?>)['household']!
              as Map<String, Object?>)['householdId']!
          as String;

  /// `/api/debts` as a server older than the plan answers it, unless [debts] is a recorded body.
  HistoryAnswer? Function(String, Uri, Object?) answering({
    Object? debts,
    HistoryAnswer? Function(String, Uri, Object?)? also,
  }) => (method, uri, body) {
    final taken = also?.call(method, uri, body);
    if (taken != null) return taken;
    if (method == 'GET' && uri.path == '/api/debts') {
      return debts == null
          ? (status: 404, body: {'status': 404, 'code': 'request-rejected'})
          : (status: 200, body: debts);
    }
    return null;
  };

  Future<(FixtureServer, ProviderContainer)> open(
    WidgetTester tester, {
    String state = 'accounts',
    String who = 'owner',
    Object? debts,
    HistoryAnswer? Function(String, Uri, Object?)? also,
    BankShape? bank,
    Size size = const Size(390, 844),
  }) async {
    final server = FixtureServer.load('accounts', state: state)
      ..intercept = answering(debts: debts, also: also)
      ..bank = bank?.call;
    final container = await pumpApp(tester, TestPhone(server: server)..signedIn(who), size: size);
    await tapVisible(tester, find.text('Accounts').last);
    return (server, container);
  }

  /// The debt recording's list in [state], each debt changed by [change].
  JsonMap debtsIn(String state, [JsonMap? Function(JsonMap debt)? change]) {
    final page =
        fixtureBody('debt', state: state, path: '/api/debts?includeArchived=false')! as JsonMap;
    return {
      ...page,
      'debts': [
        for (final d in (page['debts']! as List<Object?>).cast<JsonMap>()) change?.call(d) ?? d,
      ],
    };
  }

  double top(WidgetTester tester, String text) => tester.getTopLeft(find.text(text).first).dy;

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  /// Opens a type tab by its label (the tab, not the panel heading under it).
  Future<void> showTab(WidgetTester tester, String label) =>
      tapVisible(tester, find.text(label).first);

  Future<void> dismissSheet(WidgetTester tester) async {
    await tester.tapAt(const Offset(20, 20));
    await settle(tester);
  }

  Finder field(String label) => find.widgetWithText(TextFormField, label);

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  testWidgets("each balance is the server's, in its own currency, and nothing is totalled", (
    tester,
  ) async {
    await open(tester);

    expect(find.text('€1,200.00'), findsOneWidget);
    expect(find.text(r'$4,755.35'), findsOneWidget);
    expect(find.textContaining('Subtotal'), findsNothing);
    // The old per-currency and per-type headings are gone: the currency card replaces them.
    expect(find.text('EUR'), findsNothing);
    expect(find.text('CURRENT ACCOUNTS'), findsNothing);
    expect(find.text('CREDIT CARDS'), findsNothing);
    // The type tabs, after the currency card: only those that hold something, the first open.
    expect(find.text(l.accounts_tab_cash), findsNWidgets(2), reason: 'the tab and its heading');
    expect(find.text(l.accounts_tab_cards), findsOneWidget);
    expect(find.text(l.accounts_tab_investments), findsNothing);
    expect(top(tester, 'Accounts in USD'), lessThan(top(tester, l.accounts_tab_cash)));
    expect(top(tester, l.accounts_tab_cash), lessThan(top(tester, 'Berlin Savings')));
    expect(find.text('Travel Card •8820'), findsNothing, reason: 'the card is on its own tab');
    // An older server has no debts route: no Loans tab, and no error.
    expect(find.text(l.accounts_tab_loans), findsNothing);
    expect(find.text(l.accounts_groupFailed), findsNothing);
    await showTab(tester, l.accounts_tab_cards);
    expect(find.text('\u2212\u2060\$256.44'), findsOneWidget);
    expect(find.text('Travel Card •8820'), findsOneWidget);
    expect(find.text('Berlin Savings'), findsNothing);
    // The archived ones are behind the toggle, not mixed in.
    expect(find.text('Gift Card'), findsNothing);
  });

  group('the currency card', () {
    final recorded = fixtureBody('accounts', state: 'accounts', path: '/api/net-worth')! as JsonMap;

    testWidgets(
      'shows the server figure for the base currency, and names the other, never adding it',
      (tester) async {
        // A figure no sum of the rows makes, so the card can only be showing the server's.
        await open(
          tester,
          also: (method, uri, body) => uri.path == '/api/net-worth'
              ? (status: 200, body: {...recorded, 'accounts': '9999.0100', 'netWorth': '8888.0200'})
              : null,
        );

        expect(find.text('Accounts in USD'), findsOneWidget);
        expect(find.text(r'$9,999.01'), findsOneWidget);
        expect(find.text('Across 3 accounts.'), findsOneWidget);
        expect(
          find.text("Berlin Savings is in another currency, so it's kept apart."),
          findsOneWidget,
        );
        expect(find.text(l.accounts_currencyCard_netWorth), findsOneWidget);
        expect(find.text(r'$8,888.02'), findsOneWidget);
        // Neither the base currency's rows added up, nor every row with the euros in.
        expect(find.text(r'$10,118.91'), findsNothing);
        expect(find.text(r'$11,318.91'), findsNothing);
      },
    );

    testWidgets('names how many accounts are apart when there are several', (tester) async {
      final accounts =
          fixtureBody(
                'accounts',
                state: 'accounts',
                path: '/api/accounts?includeArchived=true&page=0&size=200',
              )!
              as JsonMap;
      await open(
        tester,
        also: (method, uri, body) => method == 'GET' && uri.path == '/api/accounts'
            ? (
                status: 200,
                body: {
                  ...accounts,
                  'content': [
                    for (final a in (accounts['content']! as List<Object?>).cast<JsonMap>())
                      if (a['id'] == 'acc-emergency-fund') {...a, 'currency': 'GBP'} else a,
                  ],
                },
              )
            : null,
      );

      expect(find.text('Across 2 accounts.'), findsOneWidget);
      expect(find.text('2 accounts in other currencies are kept apart.'), findsOneWidget);
      expect(find.textContaining('Berlin Savings is in'), findsNothing);
    });

    testWidgets('is left out when net worth cannot be read, and the rows stay', (tester) async {
      await open(
        tester,
        also: (method, uri, body) => uri.path == '/api/net-worth'
            ? (status: 500, body: {'status': 500, 'code': 'internal-error'})
            : null,
      );

      expect(find.text('Accounts in USD'), findsNothing);
      expect(find.text(r'$4,755.35'), findsOneWidget);
    });
  });

  group('no accounts yet', () {
    final recorded =
        fixtureBody(
              'accounts',
              state: 'accounts',
              path: '/api/accounts?includeArchived=true&page=0&size=200',
            )!
            as JsonMap;
    HistoryAnswer? none(String method, Uri uri, Object? body) =>
        method == 'GET' && uri.path == '/api/accounts'
        ? (status: 200, body: {...recorded, 'content': <Object?>[], 'totalElements': 0})
        : null;

    testWidgets('says what to do, and offers Link a bank where bank connections are on', (
      tester,
    ) async {
      await open(
        tester,
        also: none,
        bank: BankShape(connections: []),
      );

      expect(find.text(l.accounts_empty_title), findsOneWidget);
      expect(find.text(l.accounts_empty_body), findsOneWidget);
      expect(find.text('Add an account'), findsOneWidget);
      expect(find.text(l.accounts_empty_linkBank), findsOneWidget);
      // No figure to show beside nothing.
      expect(find.text('Accounts in USD'), findsNothing);
    });

    testWidgets('leaves Link a bank out on a server without bank connections', (tester) async {
      await open(tester, also: none);

      expect(find.text(l.accounts_empty_title), findsOneWidget);
      expect(find.text(l.accounts_empty_linkBank), findsNothing);
    });
  });

  testWidgets('a kept-by-hand row says one fact, carries By hand, and offers what fits its type', (
    tester,
  ) async {
    await open(tester);

    expect(find.text('Savings · in EUR, kept apart from USD totals'), findsOneWidget);
    expect(find.text('Current account'), findsOneWidget);
    // Dated where the account has a row (lastActivityOn); plain By hand where it has none.
    int chips() =>
        find.text(l.accounts_hand_chip).evaluate().length +
        find.text(l.accounts_owed_byHandOn('Aug 3')).evaluate().length +
        find.text(l.accounts_owed_byHandOn('Aug 9')).evaluate().length;
    final cashChips = chips();
    // Every hand-kept account takes a row in the open: checking is imported, savings updated.
    expect(find.text(l.accounts_hand_add), findsNWidgets(3));
    expect(find.text(l.accounts_hand_pay), findsNothing);
    expect(find.text(l.accounts_hand_import), findsOneWidget);
    expect(find.text(l.accounts_hand_update), findsNWidgets(2));

    // A card is paid and imported, and says its due day and rate.
    await showTab(tester, l.accounts_tab_cards);
    expect(find.text(r'Credit card · you owe $256.44'), findsOneWidget);
    expect(find.text(l.accounts_hand_add), findsOneWidget);
    expect(find.text(l.accounts_hand_pay), findsOneWidget);
    expect(find.text(l.accounts_hand_import), findsOneWidget);
    expect(find.text(l.accounts_hand_update), findsNothing);
    expect(cashChips + chips(), 4);
  });

  testWidgets('Add spending opens the Add spending sheet on that account', (tester) async {
    await open(
      tester,
      // The ledger opens filtered to the account, behind the form.
      also: (method, uri, body) => method == 'GET' && uri.path == '/api/transactions'
          ? (
              status: 200,
              body: {
                'content': <Object?>[],
                'page': 0,
                'size': 50,
                'totalElements': 0,
                'totalPages': 0,
              },
            )
          : null,
    );

    // Rows keep the server's order: Berlin Savings, then Emergency Fund.
    await tapVisible(tester, find.text(l.accounts_hand_add).at(1));

    expect(find.widgetWithText(AppBar, l.transactions_addSpending), findsOneWidget);
    // The account field starts on the row's account.
    expect(find.text('Emergency Fund (USD)'), findsOneWidget);
  });

  testWidgets('Update the balance opens Correct balance on that account', (tester) async {
    await open(tester);

    // Rows keep the server's order: Berlin Savings, then Emergency Fund.
    await tapVisible(tester, find.text(l.accounts_hand_update).at(1));

    expect(find.text(l.accounts_correctBalance_heading('Emergency Fund')), findsOneWidget);
  });

  testWidgets('Delete is offered only where the server said the account is empty', (tester) async {
    await open(tester);

    await tap(tester, 'Everyday Checking •4417');
    expect(find.text('Edit'), findsOneWidget);
    expect(find.text('Delete'), findsNothing, reason: 'it has history');
    await dismissSheet(tester);

    await tap(tester, 'Emergency Fund');
    expect(find.text('Delete'), findsOneWidget);
    await dismissSheet(tester);

    await tap(tester, 'Show 2 archived');
    await tap(tester, 'Old Joint Account');
    // Its history nets to $0.00 and it is still not empty: no Delete, and no Edit while archived.
    expect(find.text('Bring back'), findsOneWidget);
    expect(find.text('Delete'), findsNothing);
    expect(find.text('Edit'), findsNothing);
  });

  testWidgets("adding sends the web's body, and the list re-reads", (tester) async {
    final (server, _) = await open(tester);

    await tap(tester, 'Add an account');
    // The household's base currency, in the UI only (accounts.md).
    expect(find.widgetWithText(TextFormField, 'USD'), findsOneWidget);
    await tester.enterText(field('Name'), 'Cash Tin');
    await tap(tester, 'Current account');
    await tap(tester, 'Cash');
    await tester.enterText(field('Opening balance'), '40.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));

    expect(writes(server), ['POST /api/accounts']);
    expect(server.state, 'account-added');
    expect(find.text('Account added.'), findsOneWidget);
    expect(find.text('Cash Tin'), findsOneWidget);
    expect(server.served.where((line) => line.contains(household)), isEmpty);
  });

  group('a balance without a minus key (#147)', () {
    final travelCard =
        ((fixtureBody(
                      'accounts',
                      state: 'accounts',
                      path: '/api/accounts?includeArchived=true&page=0&size=200',
                    )!
                    as Map<String, Object?>)['content']!
                as List<Object?>)
            .cast<Map<String, Object?>>()
            .firstWhere((a) => a['type'] == 'CREDIT_CARD');

    Future<List<Object?>> creating(WidgetTester tester) async {
      final (server, _) = await open(tester);
      final bodies = <Object?>[];
      server.intercept = answering(
        also: (method, uri, body) {
          if (method != 'POST' || uri.path != '/api/accounts') return null;
          bodies.add(body);
          return (status: 201, body: travelCard);
        },
      );
      await tap(tester, 'Add an account');
      return bodies;
    }

    bool chosen(WidgetTester tester) =>
        tester.widget<SegmentedButton<bool>>(find.byType(SegmentedButton<bool>)).selected.single;

    testWidgets("a new card is asked what it owed, and sends the ledger's negative", (
      tester,
    ) async {
      final bodies = await creating(tester);
      await tester.enterText(field('Name'), 'Travel Card');
      // Typed before the type: the side follows the type until somebody picks one.
      await tester.enterText(field('Opening balance'), '523.10');
      await tap(tester, 'Current account');
      await tap(tester, 'Credit card');

      expect(field(l.accounts_openingOwed), findsOneWidget);
      expect(find.text(l.accounts_sign_owed), findsOneWidget);
      expect(chosen(tester), isTrue);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));

      expect(bodies, [
        {
          'name': 'Travel Card',
          'type': 'CREDIT_CARD',
          'currency': 'USD',
          'openingBalance': '-523.10',
        },
      ]);
    });

    testWidgets('a card in credit, and an overdrawn account, need no minus key', (tester) async {
      final bodies = await creating(tester);
      await tester.enterText(field('Name'), 'Current');
      expect(chosen(tester), isFalse, reason: 'an account starts on money in it');
      await tapVisible(tester, find.text(l.accounts_sign_overdrawn));
      await tester.enterText(field('Opening balance'), '35.20');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));

      expect(bodies.single, containsPair('openingBalance', '-35.20'));
    });

    testWidgets('editing a card shows what it owed, and an untouched figure is not sent', (
      tester,
    ) async {
      final (server, _) = await open(tester);
      final bodies = <Object?>[];
      server.intercept = answering(
        also: (method, uri, body) {
          if (method != 'PATCH' || uri.path != '/api/accounts/acc-travel-card') return null;
          bodies.add(body);
          return (status: 200, body: {...travelCard, 'name': 'Travel Rewards'});
        },
      );
      await showTab(tester, l.accounts_tab_cards);
      await tap(tester, 'Travel Card •8820');
      await tap(tester, 'Edit');

      // The server's string without its sign, beside Owed.
      expect(field(l.accounts_openingOwed), findsOneWidget);
      expect(find.widgetWithText(TextFormField, '215.2400'), findsOneWidget);
      expect(chosen(tester), isTrue, reason: 'the server sent -215.2400: owed');

      await tester.enterText(field('Name'), 'Travel Rewards');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));
      expect(bodies.single, isNot(contains('openingBalance')));
      expect(bodies.single, containsPair('name', 'Travel Rewards'));
    });
  });

  testWidgets('a field the server refused is marked until it is edited', (tester) async {
    final (server, _) = await open(tester);

    await tap(tester, 'Add an account');
    await tester.enterText(field('Name'), 'Cash Tin');
    await tap(tester, 'Current account');
    await tap(tester, 'Cash');
    await tester.enterText(field('Currency'), 'zzz');
    await tester.enterText(field('Opening balance'), '40.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));

    expect(server.state, 'accounts');
    expect(find.text(l.error_validation_failed), findsOneWidget);
    expect(find.text(l.validation_server), findsOneWidget);
    await tester.enterText(field('Currency'), 'ZZY');
    await tester.pumpAndSettle();
    expect(find.text(l.validation_server), findsNothing);
  });

  testWidgets('an edit sends only what changed, and an emptied digits box clears them', (
    tester,
  ) async {
    final (server, _) = await open(tester, state: 'account-added');

    await showTab(tester, l.accounts_tab_cards);
    await tap(tester, 'Travel Card •8820');
    await tap(tester, 'Edit');
    await tester.enterText(field('Name'), 'Travel Rewards');
    await tester.enterText(field('Last four digits'), '');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));

    expect(writes(server), ['PATCH /api/accounts/acc-travel-card']);
    expect(server.state, 'account-edited');
    expect(find.text('Account saved.'), findsOneWidget);
    expect(find.text('Travel Rewards'), findsOneWidget);
    expect(find.textContaining('8820'), findsNothing);
  });

  testWidgets('an untouched edit sends nothing', (tester) async {
    final (server, _) = await open(tester);

    await tap(tester, 'Everyday Checking •4417');
    await tap(tester, 'Edit');
    // The currency is locked, with the reason beside it rather than the field vanishing.
    expect(find.text(l.accounts_currencyLocked), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));

    expect(writes(server), isEmpty);
    expect(find.text('Edit account'), findsNothing);
  });

  testWidgets('archiving asks first, says what it does, then archives', (tester) async {
    final (server, _) = await open(tester, state: 'account-edited');

    await tap(tester, 'Emergency Fund');
    await tap(tester, 'Archive');
    expect(find.text('Archive Emergency Fund?'), findsOneWidget);
    expect(find.text(l.accounts_archiveMessagePhone), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Archive'));

    expect(writes(server), ['POST /api/accounts/acc-emergency-fund/archive']);
    expect(server.state, 'account-archived');
    expect(find.text(l.accounts_archivedNotice), findsOneWidget);
  });

  testWidgets('bringing one back does not ask', (tester) async {
    final (server, _) = await open(tester, state: 'account-archived');

    await tap(tester, 'Show 3 archived');
    await tap(tester, 'Old Joint Account');
    await tap(tester, 'Bring back');

    expect(writes(server), ['POST /api/accounts/acc-old-joint-account/unarchive']);
    expect(server.state, 'account-unarchived');
    expect(find.text(l.accounts_unarchivedNotice), findsOneWidget);
  });

  testWidgets('deleting says "permanently", then deletes', (tester) async {
    final (server, _) = await open(tester, state: 'account-unarchived');

    await tap(tester, 'Show 2 archived');
    await tap(tester, 'Gift Card');
    await tap(tester, 'Delete');
    expect(find.textContaining('Permanently'), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete'));

    expect(writes(server), ['DELETE /api/accounts/acc-gift-card']);
    expect(server.state, 'account-deleted');
    expect(find.text(l.accounts_deletedNotice), findsOneWidget);
  });

  group('somebody else saved first', () {
    Future<FixtureServer> conflict(WidgetTester tester) async {
      final (server, _) = await open(tester, state: 'account-deleted');
      await tap(tester, 'Everyday Checking •4417');
      await tap(tester, 'Edit');
      await tester.enterText(field('Opening balance'), '1700.00');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save account'));
      return server;
    }

    Future<void> toTop(WidgetTester tester) async {
      await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
      await settle(tester);
    }

    testWidgets('says what moved, re-reads, and stops with Save off', (tester) async {
      final server = await conflict(tester);

      expect(server.state, 'account-conflict');
      expect(server.served, contains('GET /api/accounts/acc-everyday-checking'));
      // To the bottom of the sheet, where Save is.
      await tester.drag(find.byType(Scrollable).last, const Offset(0, -3000));
      await settle(tester);
      final save = tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Save account'));
      expect(save.onPressed, isNull);
      await toTop(tester);
      expect(find.text(l.accounts_conflictTitle), findsOneWidget);
      expect(find.text('Name: Everyday Joint'), findsOneWidget);
    });

    testWidgets('"keep mine" sends the same form at the version just shown', (tester) async {
      final server = await conflict(tester);
      await toTop(tester);

      await tap(tester, l.accounts_conflictOverwrite);

      expect(writes(server), [
        'PATCH /api/accounts/acc-everyday-checking',
        'PATCH /api/accounts/acc-everyday-checking',
      ]);
      expect(server.state, 'account-overwritten');
      expect(find.text('Account saved.'), findsOneWidget);
    });

    testWidgets('"use theirs" reloads the form and sends nothing', (tester) async {
      final server = await conflict(tester);
      await toTop(tester);

      await tap(tester, l.accounts_conflictUseLatest);

      expect(writes(server), ['PATCH /api/accounts/acc-everyday-checking']);
      expect(find.text(l.accounts_conflictTitle), findsNothing);
      expect(find.widgetWithText(TextFormField, 'Everyday Joint'), findsOneWidget);
    });
  });

  group('roles', () {
    testWidgets('a VIEWER sees every account and no write control', (tester) async {
      await open(tester, state: 'accounts-viewer', who: 'viewer');

      expect(find.text(r'$4,755.35'), findsOneWidget);
      expect(find.text('Add an account'), findsNothing);
      // Reads everything, and no row offers a write.
      expect(find.text(l.accounts_hand_chip), findsWidgets);
      expect(find.text(l.accounts_hand_pay), findsNothing);
      expect(find.text(l.accounts_hand_import), findsNothing);
      expect(find.text(l.accounts_hand_update), findsNothing);
      await tap(tester, 'Everyday Checking •4417');
      expect(find.text('Edit'), findsNothing);
      expect(find.text('Archive'), findsNothing);
      await tap(tester, 'Show 2 archived');
      expect(find.text(l.accounts_archivedNote), findsOneWidget);
      await tap(tester, 'Gift Card');
      expect(find.text('Delete'), findsNothing);
      expect(find.text('Bring back'), findsNothing);
    });

    testWidgets("a VIEWER's forced write gets the translated 403, not a crash", (tester) async {
      final (server, container) = await open(tester, state: 'accounts-viewer', who: 'viewer');

      // A real round trip through the shared transport: run outside the test's fake clock.
      final refusal = await tester.runAsync(
        () => container
            .read(accountsWriterProvider)
            .create(
              const AccountForm(
                name: 'Cash Tin',
                type: 'CASH',
                currency: 'USD',
                openingBalance: '40.00',
              ),
            )
            .then<AppError?>((_) => null, onError: (Object e) => e as AppError),
      );

      expect(refusal?.status, 403);
      expect(errorText(l, refusal!, 'en'), 'Your role in this household is read-only.');
      expect(server.state, 'accounts-viewer');
    });
  });

  group('linked to your bank', () {
    Future<(FixtureServer, BankShape)> linked(
      WidgetTester tester, {
      String difference = '46.6000',
      BankShape? bank,
      String who = 'owner',
    }) async {
      final shape = bank ?? BankShape();
      final server = FixtureServer.load('demo', state: 'demo')
        ..transform = ((path, body) => withBankOnChecking(path, body, difference: difference))
        ..bank = shape.call
        ..intercept = (method, uri, body) => meAs(who, method, uri);
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await openTab(tester, 'Accounts');
      return (server, shape);
    }

    testWidgets('a linked row names its bank, and the gap says how much more the bank has', (
      tester,
    ) async {
      await linked(tester);

      // Linked and kept by hand share the tab; the bank's line says when it was last asked.
      expect(find.textContaining(l.accounts_linked_every), findsOneWidget);
      expect(find.text('Current account · SoFi'), findsOneWidget);
      expect(find.text(r'Your bank says $3,650.00, which is $46.60 more.'), findsOneWidget);
      expect(find.text(l.accounts_linked_matches), findsNothing);
      // A hand chip is dated once the account has activity: the two savings accounts here.
      expect(find.textContaining(RegExp(r'^By hand($| · )')), findsNWidgets(2));
    });

    testWidgets('a bank with less says less', (tester) async {
      await linked(tester, difference: '-46.6000');

      expect(find.text(r'Your bank says $3,650.00, which is $46.60 less.'), findsOneWidget);
    });

    testWidgets('no difference reads "Matches your bank", with no gap to open', (tester) async {
      await linked(tester, difference: '0.0000');

      expect(find.text(l.accounts_linked_matches), findsOneWidget);
      expect(find.textContaining('Your bank says'), findsNothing);
    });

    testWidgets('Check now asks the bank once for the connection that feeds the account', (
      tester,
    ) async {
      final (_, shape) = await linked(tester);

      await tapVisible(tester, find.text(l.accounts_linked_checkNow));

      expect(shape.writes.map((w) => w.$1), ['POST /api/bank-connections/conn-1/sync']);
      expect(find.text(l.accounts_linked_checked), findsOneWidget);
    });

    testWidgets('Check now is held, with its reason, and sends nothing', (tester) async {
      final (_, shape) = await linked(
        tester,
        bank: BankShape(connections: [connection(syncNowBlockedReason: 'sync-in-progress')]),
      );

      expect(find.text(l.bank_syncBlocked_inProgress), findsOneWidget);
      await tapVisible(tester, find.text(l.accounts_linked_checkNow));
      expect(shape.writes, isEmpty);
    });

    testWidgets('a VIEWER reads the groups, with no Add, Check now or row actions', (tester) async {
      await linked(tester, who: 'viewer');

      expect(find.textContaining(l.accounts_linked_every), findsOneWidget);
      expect(find.text('Add an account'), findsNothing);
      expect(find.text(l.accounts_linked_checkNow), findsNothing);
      expect(find.text(l.accounts_hand_pay), findsNothing);
      expect(find.text(l.accounts_hand_import), findsNothing);
      expect(find.text(l.accounts_hand_update), findsNothing);
    });
  });

  group('what you owe', () {
    testWidgets(
      'lists each debt with its lender, rate and payment, and where its balance is from',
      (tester) async {
        await open(
          tester,
          debts: debtsIn('plans'),
          bank: BankShape(
            connections: [
              {
                ...connection(links: []),
                'loans': [
                  {
                    'id': 'lln-1',
                    'debtId': 'deb-0002',
                    'debtName': 'Car loan',
                    'bankName': 'SoFi',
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
        );

        // Loans: the installment debts, with the way to the Debt plan.
        await showTab(tester, l.accounts_tab_loans);
        expect(find.text(l.accounts_owed_plan), findsOneWidget);
        expect(find.text(r'Ally · 6.4% · $342.00 a month'), findsOneWidget);
        expect(find.text(r'Nelnet · 4.5% · $118.00 a month'), findsOneWidget);
        expect(find.text(r'$10,650.00'), findsOneWidget);
        // The car loan is kept from the bank; the student loan by hand, with the statement's day.
        expect(find.text(l.accounts_owed_bank), findsOneWidget);
        expect(find.textContaining('By hand · '), findsOneWidget);
        expect(find.text(l.accounts_owed_estimate), findsNothing);
        // A debt no bank sends is kept up from its own page, said in the open; the bank's is not.
        expect(find.text(l.accounts_hand_update), findsOneWidget);
        // The Visa debt with no card behind it is a card: on Credit cards, by hand.
        await showTab(tester, l.accounts_tab_cards);
        expect(find.text(r'Chase · 22.9% · $445.00 a month'), findsOneWidget);
        expect(find.text(l.accounts_owed_plan), findsNothing);
      },
    );

    testWidgets('Update the balance on a debt kept by hand opens its page', (tester) async {
      final opened = <String>[];
      await open(
        tester,
        debts: debtsIn('plans'),
        // The debt's page is its own screen's to test: here, only that it is the one asked for.
        also: (method, uri, body) {
          if (method == 'GET' && uri.path == '/api/bills') {
            return (status: 404, body: {'status': 404, 'code': 'request-rejected'});
          }
          if (method != 'GET' || !uri.path.startsWith('/api/debts/')) return null;
          opened.add(uri.path);
          return (status: 404, body: {'status': 404, 'code': 'not-found'});
        },
      );

      // Loans: Car loan, the first debt.
      await showTab(tester, l.accounts_tab_loans);
      await tapVisible(tester, find.text(l.accounts_hand_update).first);

      expect(opened, isNotEmpty);
      expect(opened.first, startsWith('/api/debts/deb-0002'));
      expect(find.text(l.accounts_tab_loansLede), findsNothing);
    });

    testWidgets('a viewer is offered no Add spending and no Update the balance', (tester) async {
      await open(tester, state: 'accounts-viewer', who: 'viewer', debts: debtsIn('plans'));

      expect(find.text(l.accounts_hand_add), findsNothing);
      expect(find.text(l.accounts_hand_update), findsNothing);
      await showTab(tester, l.accounts_tab_loans);
      expect(find.text(l.accounts_hand_update), findsNothing);
    });

    testWidgets('an estimated balance keeps its Estimate chip', (tester) async {
      await open(tester, debts: debtsIn('debt-added'));

      await showTab(tester, l.accounts_tab_cards);
      expect(find.text('Store card'), findsOneWidget);
      expect(find.text(l.accounts_owed_estimate), findsOneWidget);
    });

    testWidgets('a card debt that follows its account is listed once, with the account', (
      tester,
    ) async {
      await open(
        tester,
        debts: debtsIn(
          'plans',
          (d) => d['name'] == 'Visa'
              ? {...d, 'accountId': 'acc-travel-card', 'balanceFromAccount': true}
              : null,
        ),
      );

      await showTab(tester, l.accounts_tab_cards);
      expect(find.text('Travel Card •8820'), findsOneWidget);
      expect(find.text('Visa'), findsNothing);
      await showTab(tester, l.accounts_tab_loans);
      expect(find.text('Car loan'), findsOneWidget);
    });

    testWidgets('a debts read that fails says so in its own card, and nothing else goes', (
      tester,
    ) async {
      await open(
        tester,
        also: (method, uri, body) => uri.path == '/api/debts'
            ? (status: 500, body: {'status': 500, 'code': 'internal-error'})
            : null,
      );

      // Loans stays, to say it failed there; the accounts are untouched.
      expect(find.text('Accounts in USD'), findsOneWidget);
      expect(find.text(r'$4,755.35'), findsOneWidget);
      await showTab(tester, l.accounts_tab_loans);
      expect(find.text(l.accounts_groupFailed), findsOneWidget);
    });
  });

  group('writes are refused before anything is sent', () {
    const cashTin = AccountForm(
      name: 'Cash Tin',
      type: 'CASH',
      currency: 'USD',
      openingBalance: '40.00',
    );

    testWidgets('offline: the control says so, and the writer sends nothing', (tester) async {
      final (server, container) = await open(tester);
      // The server is still answering: only the phone's own gate can stop the request.
      container.read(reachabilityProvider.notifier).record(Reachability.offline);
      await tester.pump();

      await tap(tester, 'Add an account');
      expect(find.text('Add an account'), findsOneWidget, reason: 'no sheet opened');
      expect(find.text(l.offline_write), findsOneWidget);

      expect(
        await attempt(tester, () => container.read(accountsWriterProvider).create(cashTin)),
        isA<AppError>().having((e) => e.kind, 'kind', AppErrorKind.offline),
      );
      expect(writes(server), isEmpty);
      expect(server.state, 'accounts');
    });

    testWidgets('version unconfirmed: it says why, and nothing is sent', (tester) async {
      final (server, container) = await open(tester);
      container.read(reachabilityProvider.notifier).unconfirmVersion();
      await tester.pump();

      await tap(tester, 'Add an account');
      expect(find.text(l.offline_versionUnconfirmed), findsOneWidget);

      await tap(tester, 'Emergency Fund');
      await tap(tester, 'Archive');
      expect(find.text('Archive Emergency Fund?'), findsNothing, reason: 'the action is off');
      expect(find.text(l.offline_versionUnconfirmed), findsWidgets);

      expect(
        await attempt(tester, () => container.read(accountsWriterProvider).create(cashTin)),
        isA<AppError>(),
      );
      expect(writes(server), isEmpty);
    });
  });

  group('the mascot note', () {
    testWidgets('is left out on a phone', (tester) async {
      await open(tester);

      expect(find.byType(MascotNote), findsNothing);
      expect(find.text(l.accounts_owl_title, skipOffstage: false), findsNothing);
    });

    testWidgets('says linked or by hand on a screen as wide as a tablet', (tester) async {
      await open(tester, size: const Size(820, 1180));

      await revealIn(tester, find.byType(MascotNote));
      expect(find.text(l.accounts_owl_title), findsOneWidget);
      expect(find.text('${l.accounts_owl_linked} ${l.accounts_owl_hand}'), findsOneWidget);
    });
  });
}

/// A write attempted directly, under real time: if the gate failed and the request went out, it
/// completes (or fails) for real and the test says so, instead of hanging on the fake clock.
Future<Object?> attempt(WidgetTester tester, Future<Object?> Function() write) => tester
    .runAsync<Object?>(() => write().then<Object?>((_) => null, onError: (Object error) => error));
