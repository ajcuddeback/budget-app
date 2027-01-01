import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/auth/token_store.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/api_client.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/server/idempotency.dart';
import 'package:nightjar/core/server/server_address.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/domain/balance_correction.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/adapters.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// **Correct balance** (accounts.md, #133): the action's visibility, the sheet, and what is sent.
/// The recorded accounts are real; the two new routes are answered by hand, so each test reads the
/// body the phone sent and what it drew from the server's figures.
void main() {
  final l = AppLocalizationsEn();
  const checking = '/api/accounts/acc-everyday-checking';

  Map<String, Object?> figures({
    String balanceAsOf = '1200.0000',
    String stated = '1250.5000',
    String difference = '50.5000',
    String balance = '1250.5000',
    bool later = false,
  }) => {
    'currency': 'USD',
    'asOf': '2026-08-20',
    'balanceAsOf': balanceAsOf,
    'statedBalance': stated,
    'difference': difference,
    'balance': balance,
    'laterEntries': later,
  };

  final sent = <String, List<Object?>>{};

  Future<FixtureServer> open(
    WidgetTester tester, {
    String state = 'accounts',
    String who = 'owner',
    HistoryAnswer Function(String path, Object? body)? answer,
  }) async {
    sent.clear();
    final server = FixtureServer.load('accounts', state: state)
      ..intercept = (method, uri, body) {
        if (method != 'POST' || !uri.path.contains('/balance-corrections')) return null;
        sent.putIfAbsent(uri.path, () => []).add(body);
        return answer?.call(uri.path, body) ??
            (
              status: uri.path.endsWith('/preview') ? 200 : 201,
              body: uri.path.endsWith('/preview') ? figures() : figures(),
            );
      };
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('Accounts').last);
    return server;
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  Future<void> openSheet(WidgetTester tester) async {
    await tap(tester, 'Everyday Checking •4417');
    await tap(tester, l.accounts_correctBalance);
  }

  Future<void> type(WidgetTester tester, String amount) async {
    await tester.enterText(
      find.widgetWithText(TextFormField, l.accounts_correctBalance_stated),
      amount,
    );
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
  }

  Finder save() => find.widgetWithText(FilledButton, l.accounts_correctBalance_save);

  group('the action', () {
    testWidgets('an owner is offered it beside Edit on an active account', (tester) async {
      await open(tester);
      await tap(tester, 'Everyday Checking •4417');

      expect(find.text(l.accounts_correctBalance), findsOneWidget);
      expect(find.text(l.accounts_edit), findsOneWidget);
    });

    testWidgets('a hand-kept savings row is not offered it twice', (tester) async {
      await open(tester);
      // Its row already shows Update the balance, which opens the same sheet.
      expect(find.text(l.accounts_hand_update), findsWidgets);
      await tap(tester, 'Emergency Fund');

      expect(find.text(l.accounts_edit), findsOneWidget);
      expect(find.text(l.accounts_correctBalance), findsNothing);
    });

    testWidgets('a viewer is offered nothing to write', (tester) async {
      await open(tester, state: 'accounts-viewer', who: 'viewer');
      await tap(tester, 'Everyday Checking •4417');

      expect(find.text(l.accounts_correctBalance), findsNothing);
      expect(find.text(l.accounts_edit), findsNothing);
    });

    testWidgets('an archived account is not offered it', (tester) async {
      await open(tester);
      await tap(tester, 'Show 2 archived');
      await tap(tester, 'Old Joint Account');

      expect(find.text(l.accounts_unarchive), findsOneWidget);
      expect(find.text(l.accounts_correctBalance), findsNothing);
    });
  });

  group('the sheet', () {
    testWidgets('shows the server figures, and no later-entries line when there are none', (
      tester,
    ) async {
      final server = await open(tester);
      await openSheet(tester);
      expect(save().evaluate(), isNotEmpty);
      expect(tester.widget<FilledButton>(save()).onPressed, isNull, reason: 'nothing typed yet');

      await type(tester, '1250.50');

      expect(find.text(l.accounts_correctBalance_have(r'$1,200.00')), findsOneWidget);
      expect(find.text(l.accounts_correctBalance_difference(r'$50.50')), findsOneWidget);
      expect(find.textContaining('Entries after'), findsNothing);
      expect(tester.widget<FilledButton>(save()).onPressed, isNotNull);
      expect(sent['$checking/balance-corrections/preview'], [
        {'statedBalance': '1250.50', 'asOf': '2026-08-20'},
      ]);
      expect(server.served.where((s) => s.startsWith('POST')).length, 1, reason: 'preview only');
    });

    testWidgets("says when later entries still count, with today's balance from the server", (
      tester,
    ) async {
      await open(
        tester,
        answer: (path, body) => (status: 200, body: figures(later: true, balance: '1300.0000')),
      );
      await openSheet(tester);
      await type(tester, '-12.5');

      expect(
        find.text(l.accounts_correctBalance_later('Aug 20, 2026', r'$1,300.00')),
        findsOneWidget,
      );
    });

    testWidgets('waits for a pause in typing, and asks once for what was typed last', (
      tester,
    ) async {
      await open(tester);
      await openSheet(tester);
      final field = find.widgetWithText(TextFormField, l.accounts_correctBalance_stated);

      await tester.enterText(field, '1');
      await tester.pump(const Duration(milliseconds: 100));
      await tester.enterText(field, '12');
      await tester.pump(const Duration(milliseconds: 100));
      await tester.enterText(field, '123');
      expect(sent, isEmpty);
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      expect(sent['$checking/balance-corrections/preview'], [
        {'statedBalance': '123', 'asOf': '2026-08-20'},
      ]);
    });

    testWidgets('asks nothing of a figure that is not an amount', (tester) async {
      await open(tester);
      await openSheet(tester);

      await type(tester, '12,5x');

      expect(sent, isEmpty);
      expect(tester.widget<FilledButton>(save()).onPressed, isNull);
    });

    testWidgets('a zero difference says it matches and Save stays off', (tester) async {
      await open(
        tester,
        answer: (path, body) =>
            (status: 200, body: figures(stated: '1200.0000', difference: '0.0000')),
      );
      await openSheet(tester);
      await type(tester, '1200');

      expect(find.text(l.accounts_correctBalance_matches), findsOneWidget);
      expect(find.textContaining('Correction:'), findsNothing);
      expect(tester.widget<FilledButton>(save()).onPressed, isNull);
    });

    testWidgets('Save sends the stated balance, date and note, and tells the person', (
      tester,
    ) async {
      final server = await open(tester);
      await openSheet(tester);
      await tester.enterText(
        find.widgetWithText(TextFormField, l.accounts_correctBalance_note),
        '  Statement 20 Aug  ',
      );
      await type(tester, '1250.50');

      await tapVisible(tester, save());

      expect(sent['$checking/balance-corrections'], [
        {'statedBalance': '1250.50', 'asOf': '2026-08-20', 'note': 'Statement 20 Aug'},
      ]);
      expect(find.text(l.accounts_correctBalance_saved), findsOneWidget);
      // Every screen re-reads: the accounts list is asked for again after the write.
      final after = server.served
          .skipWhile((s) => !s.startsWith('POST $checking/balance-corrections'))
          .skip(1);
      expect(after.any((s) => s.startsWith('GET /api/accounts')), isTrue);
    });

    testWidgets('a note is left out when empty', (tester) async {
      await open(tester);
      await openSheet(tester);
      await type(tester, '1250.50');

      await tapVisible(tester, save());

      expect(sent['$checking/balance-corrections']!.single, isNot(contains('note')));
    });

    testWidgets('422 balance-already-matches on Save becomes the matches state', (tester) async {
      await open(
        tester,
        answer: (path, body) => path.endsWith('/preview')
            ? (status: 200, body: figures())
            : (status: 422, body: {'code': 'balance-already-matches'}),
      );
      await openSheet(tester);
      await type(tester, '1250.50');

      await tapVisible(tester, save());

      expect(find.text(l.accounts_correctBalance_matches), findsOneWidget);
      expect(find.text(l.error_balance_already_matches), findsNothing);
      expect(tester.widget<FilledButton>(save()).onPressed, isNull);
    });

    testWidgets('other refusals are said in the existing error text, and the form stays', (
      tester,
    ) async {
      await open(
        tester,
        answer: (path, body) => path.endsWith('/preview')
            ? (status: 200, body: figures())
            : (status: 422, body: {'code': 'balance-out-of-range'}),
      );
      await openSheet(tester);
      await type(tester, '1250.50');

      await tapVisible(tester, save());

      expect(find.text(l.error_balance_out_of_range), findsOneWidget);
      expect(find.text(l.accounts_correctBalance_saved), findsNothing);
      expect(find.widgetWithText(TextFormField, l.accounts_correctBalance_stated), findsOneWidget);
    });

    testWidgets('a server a release behind (404) is shown as the server answered', (tester) async {
      await open(tester, answer: (path, body) => (status: 404, body: {'code': 'not-found'}));
      await openSheet(tester);
      await type(tester, '1250.50');

      expect(find.text(l.error_not_found), findsOneWidget);
      expect(tester.widget<FilledButton>(save()).onPressed, isNull);
    });
  });

  group('a sign without a minus key (#147)', () {
    const card = '/api/accounts/acc-travel-card';

    Future<void> openCard(WidgetTester tester) async {
      await showAccountsTab(tester, 'Credit cards');
      await tap(tester, 'Travel Card •8820');
      await tap(tester, l.accounts_correctBalance);
    }

    Future<void> typeOwed(WidgetTester tester, String amount) async {
      await tester.enterText(
        find.widgetWithText(TextFormField, l.accounts_correctBalance_owed),
        amount,
      );
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);
    }

    bool chosen(WidgetTester tester) =>
        tester.widget<SegmentedButton<bool>>(find.byType(SegmentedButton<bool>)).selected.single;

    testWidgets("a card owing 523.10 is sent as the ledger's -523.10, and reads as owed", (
      tester,
    ) async {
      await open(
        tester,
        answer: (path, body) => (
          status: path.endsWith('/preview') ? 200 : 201,
          body: figures(
            balanceAsOf: '-500.0000',
            stated: '-523.1000',
            difference: '-23.1000',
            balance: '-530.0000',
            later: true,
          ),
        ),
      );
      await openCard(tester);
      expect(find.text(l.accounts_sign_owed), findsOneWidget);
      expect(chosen(tester), isTrue, reason: 'a card starts on owed');

      await typeOwed(tester, '523.10');

      expect(sent['$card/balance-corrections/preview'], [
        {'statedBalance': '-523.10', 'asOf': '2026-08-20'},
      ]);
      expect(find.text(l.accounts_correctBalance_haveOwed(r'$500.00')), findsOneWidget);
      expect(find.text(l.accounts_correctBalance_moreOwed(r'$23.10')), findsOneWidget);
      expect(
        find.text(l.accounts_correctBalance_laterOwed('Aug 20, 2026', r'$530.00')),
        findsOneWidget,
      );

      await tapVisible(tester, find.widgetWithText(FilledButton, l.accounts_correctBalance_save));
      expect(sent['$card/balance-corrections'], [
        {'statedBalance': '-523.10', 'asOf': '2026-08-20'},
      ]);
    });

    testWidgets(
      'a card in credit is sent as positive; a typed minus is owed, as the app shows it',
      (tester) async {
        await open(
          tester,
          answer: (path, body) => (
            status: 200,
            body: figures(
              balanceAsOf: '-500.0000',
              stated: '12.5000',
              difference: '512.5000',
              balance: '12.5000',
            ),
          ),
        );
        await openCard(tester);
        await tapVisible(tester, find.text(l.accounts_sign_inCredit));
        await typeOwed(tester, '12.50');

        expect(sent['$card/balance-corrections/preview']!.last, {
          'statedBalance': '12.50',
          'asOf': '2026-08-20',
        });
        expect(find.text(l.accounts_correctBalance_lessOwed(r'$512.50')), findsOneWidget);

        // Still on In credit, a typed minus is the app's own sign: -400 on a card is 400 owed.
        await typeOwed(tester, '-400');
        expect(chosen(tester), isTrue, reason: 'Owed, said in words before saving');
        expect(find.widgetWithText(TextFormField, '400'), findsOneWidget);
        expect(sent['$card/balance-corrections/preview']!.last, {
          'statedBalance': '-400',
          'asOf': '2026-08-20',
        });
      },
    );

    testWidgets('an overdrawn current account is sent as negative, chosen or typed', (
      tester,
    ) async {
      await open(tester);
      await openSheet(tester);
      expect(find.text(l.accounts_sign_held), findsOneWidget);
      expect(chosen(tester), isFalse, reason: 'an account starts on money in it');

      await tapVisible(tester, find.text(l.accounts_sign_overdrawn));
      await type(tester, '80');
      expect(sent['$checking/balance-corrections/preview']!.last, {
        'statedBalance': '-80',
        'asOf': '2026-08-20',
      });

      await tapVisible(tester, find.text(l.accounts_sign_held));
      await type(tester, '-75');
      expect(chosen(tester), isTrue);
      expect(sent['$checking/balance-corrections/preview']!.last, {
        'statedBalance': '-75',
        'asOf': '2026-08-20',
      });
    });
  });

  group('the model', () {
    test('reads the server figures as money and keeps the flags', () {
      final f = BalanceCorrectionFigures.fromJson(figures(later: true, difference: '-3.0000'));

      expect(f.asOf, CalendarDate.parse('2026-08-20'));
      expect(f.difference.amount.toString(), '-3');
      expect(f.laterEntries, isTrue);
      expect(f.matches, isFalse);
      expect(BalanceCorrectionFigures.fromJson(figures(difference: '0.0000')).matches, isTrue);
    });

    test('the body carries a trimmed note only when there is one', () {
      final day = CalendarDate.parse('2026-08-20');

      expect(balanceCorrectionBody(statedBalance: ' 5 ', asOf: day), {
        'statedBalance': '5',
        'asOf': '2026-08-20',
      });
      expect(
        balanceCorrectionBody(statedBalance: '5', asOf: day, note: '  \n '),
        isNot(contains('note')),
      );
      expect(balanceCorrectionBody(statedBalance: '5', asOf: day, note: ' hi ')['note'], 'hi');
    });
  });

  group('the requests', () {
    final server = (ServerAddress.parse(
      'owl.example.test',
      allowLocalCleartext: false,
    ) as AddressAccepted).address;
    late ScriptedAdapter adapter;

    Future<ProviderContainer> phone() async {
      adapter = ScriptedAdapter((options) async {
        if (options.path == '/api/release-notes') {
          return json(200, {
            'releases': [
              {
                'version': '0.6.9',
                'date': '2026-12-18',
                'whatsNew': <String>[],
                'fixed': <String>[],
              },
              {
                'version': '0.6.2',
                'date': '2026-12-05',
                'whatsNew': <String>[],
                'fixed': <String>[],
              },
            ],
          });
        }
        return json(options.path.endsWith('/preview') ? 200 : 201, {
          ...figures(),
          if (!options.path.endsWith('/preview')) 'transaction': {'balanceCorrection': true},
        });
      });
      final tokens = TokenStore(MemorySecureStore());
      await tokens.save('fixture-token-owner', origin: testServerOrigin);
      final api = ApiClient(
        server: server,
        adapter: adapter,
        tokens: tokens,
        onSessionEnded: () {},
        onOutcome: (_) {},
        versionConfirmed: () => true,
        logRequests: false,
      );
      final container = ProviderContainer(
        overrides: [
          apiClientProvider.overrideWithValue(api),
          clockProvider.overrideWithValue(() => demoNow),
        ],
      );
      addTearDown(container.dispose);
      container.read(reachabilityProvider.notifier)
        ..record(Reachability.reached)
        ..confirmVersion();
      return container;
    }

    final account = Account.fromJson({
      'id': 'acc-1',
      'name': 'Checking',
      'type': 'CHECKING',
      'currency': 'USD',
      'openingBalance': '0.0000',
      'balance': '10.0000',
      'archived': false,
      'version': 0,
    });
    final day = CalendarDate.parse('2026-08-20');

    test('the preview is a keyless POST of the body, and bumps nothing', () async {
      final container = await phone();
      final before = container.read(dataRevisionProvider);

      final f = await container
          .read(accountsWriterProvider)
          .previewCorrection(account, statedBalance: '1250.50', asOf: day);

      final request = adapter.requests.singleWhere((r) => r.path.endsWith('/preview'));
      expect(request.method, 'POST');
      expect(request.path, '/api/accounts/acc-1/balance-corrections/preview');
      expect(jsonDecode(request.data as String), {
        'statedBalance': '1250.50',
        'asOf': '2026-08-20',
      });
      expect(request.headers[idempotencyKeyHeader], isNull);
      expect(f.difference.amount.toString(), '50.5');
      expect(container.read(dataRevisionProvider), before);
    });

    test(
      'the write sends an Idempotency-Key, the same one on a resend, and bumps the revision',
      () async {
        final container = await phone();
        final before = container.read(dataRevisionProvider);
        final writer = container.read(accountsWriterProvider);

        await writer.correctBalance(account, statedBalance: '1250.50', asOf: day, note: 'n');

        final request = adapter.requests.singleWhere(
          (r) => r.method == 'POST' && r.path == '/api/accounts/acc-1/balance-corrections',
        );
        expect(jsonDecode(request.data as String), {
          'statedBalance': '1250.50',
          'asOf': '2026-08-20',
          'note': 'n',
        });
        expect(request.headers[idempotencyKeyHeader], matches(RegExp(r'^[A-Za-z0-9_-]{8,128}$')));
        expect(container.read(dataRevisionProvider), before + 1);
      },
    );

    test('offline, nothing is sent', () async {
      final container = await phone();
      container.read(reachabilityProvider.notifier).record(Reachability.offline);

      await expectLater(
        container
            .read(accountsWriterProvider)
            .correctBalance(account, statedBalance: '5', asOf: day),
        throwsA(isA<AppError>()),
      );
      expect(adapter.requests.where((r) => r.method == 'POST'), isEmpty);
    });
  });
}
