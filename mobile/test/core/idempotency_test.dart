import 'dart:async';
import 'dart:convert';
import 'dart:math';

import 'package:budget_owl/core/auth/token_store.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/server/idempotency.dart';
import 'package:budget_owl/core/server/server_address.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/data/cards.dart';
import 'package:budget_owl/features/accounts/domain/card_payment.dart';
import 'package:budget_owl/features/accounts/domain/requests.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/data/metal_history_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/check_in/data/check_in_repository.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/envelopes/domain/requests.dart';
import 'package:budget_owl/features/goals/data/goals_repository.dart';
import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/features/transactions/data/transactions_repository.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../features/recorded.dart';
import '../support/adapters.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';

/// Retry-safe money writes on the phone (#55, ADR-0063): one `Idempotency-Key` per user action,
/// the same on every send of that action, and only to a server that has the header.
void main() {
  final server = (ServerAddress.parse(
    'owl.example.test',
    allowLocalCleartext: false,
  ) as AddressAccepted).address;

  /// `GET /api/release-notes` for a server on [versions], or a failure when [versions] is null.
  Future<ResponseBody> releaseNotes(List<String>? versions) async => versions == null
      ? json(500, {'code': 'internal-error'})
      : json(200, {
          'releases': [
            for (final v in versions)
              {'version': v, 'date': '2026-12-05', 'whatsNew': <String>[], 'fixed': <String>[]},
          ],
        });

  /// What a test's server does with a write, in order; the last answer repeats.
  late List<Future<ResponseBody> Function()> writeAnswers;
  late List<String>? serverVersions;
  late ScriptedAdapter adapter;

  /// While set, the release-notes answer waits for it: a slow server.
  Completer<void>? gateHold;

  setUp(() {
    serverVersions = ['0.6.2', '0.6.1', '0.6.0'];
    writeAnswers = [
      () async => json(200, {'ok': true}),
    ];
    adapter = ScriptedAdapter((options) {
      if (options.method == 'GET' && options.path == '/api/release-notes') {
        return () async {
          await gateHold?.future;
          return await releaseNotes(serverVersions);
        }();
      }
      final answer = writeAnswers.length > 1 ? writeAnswers.removeAt(0) : writeAnswers.single;
      return answer();
    });
  });

  Future<ApiClient> client({
    bool versionConfirmed = true,
    Duration gateWait = const Duration(seconds: 5),
  }) async {
    final tokens = TokenStore(MemorySecureStore());
    await tokens.save('fixture-token-owner', origin: testServerOrigin);
    return ApiClient(
      server: server,
      adapter: adapter,
      tokens: tokens,
      onSessionEnded: () {},
      onOutcome: (_) {},
      versionConfirmed: () => versionConfirmed,
      logRequests: false,
      idempotencyGateWait: gateWait,
    );
  }

  List<RequestOptions> writes() => [
    for (final r in adapter.requests)
      if (r.method != 'GET') r,
  ];

  String? keyOf(RequestOptions request) => request.headers[idempotencyKeyHeader] as String?;

  Future<void> attempt(Future<Object?> call) async {
    try {
      await call;
    } on Object {
      // The answers here are not every endpoint's real shape: what a test asserts is what was sent.
    }
  }

  const body = {'amount': '10.00', 'date': '2026-12-05'};

  group('IdempotencyKeys', () {
    test('a key is a UUID v4, which the server accepts (8 to 128 of A-Za-z0-9_-)', () {
      final key = IdempotencyKeys(random: Random(1)).keyFor('POST', '/api/transfers', body);

      expect(
        key,
        matches(RegExp(r'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$')),
      );
      expect(key, matches(RegExp(r'^[A-Za-z0-9_-]{8,128}$')));
    });

    test('the same action keeps its key; another body, path or method has its own', () {
      final keys = IdempotencyKeys();

      final first = keys.keyFor('POST', '/api/transfers', body);

      expect(keys.keyFor('POST', '/api/transfers', {...body}), first);
      expect(keys.keyFor('POST', '/api/transfers', {...body, 'amount': '12.00'}), isNot(first));
      expect(keys.keyFor('POST', '/api/transactions', body), isNot(first));
      expect(keys.keyFor('PUT', '/api/transfers', body), isNot(first));
    });

    test('a success ends the action, so the next identical one is a new payment', () {
      final keys = IdempotencyKeys();
      final first = keys.keyFor('POST', '/api/transfers', body);

      keys.succeeded('POST', '/api/transfers', body);

      expect(keys.keyFor('POST', '/api/transfers', body), isNot(first));
    });

    test('it never remembers more than a person could have unanswered', () {
      final keys = IdempotencyKeys();
      final first = keys.keyFor('POST', '/api/transfers', {'n': 0});
      for (var n = 1; n <= 40; n++) {
        keys.keyFor('POST', '/api/transfers', {'n': n});
      }

      expect(keys.keyFor('POST', '/api/transfers', {'n': 0}), isNot(first));
    });
  });

  group('the gate', () {
    test('a server a release behind gets no key, and its write is exactly what it was', () async {
      serverVersions = ['0.6.1', '0.6.0'];

      await (await client()).write('POST', '/api/transfers', body: body, idempotent: true);

      expect(keyOf(writes().single), isNull);
      expect(
        writes().single.headers.keys.map((k) => k.toLowerCase()),
        isNot(contains('idempotency-key')),
      );
      expect(jsonDecode(writes().single.data as String), body);
    });

    test('a server that cannot say which release it is gets no key', () async {
      serverVersions = null;

      await (await client()).write('POST', '/api/transfers', body: body, idempotent: true);

      expect(keyOf(writes().single), isNull);
    });

    test('release notes this phone cannot read count as unknown', () {
      expect(serverHasIdempotency('not json'), isFalse);
      expect(serverHasIdempotency('{"releases": "no"}'), isFalse);
      expect(serverHasIdempotency('{"releases": []}'), isFalse);
      expect(
        serverHasIdempotency('{"releases":[{"version":"0.6.2"},{"version":"0.6.1"}]}'),
        isTrue,
      );
    });

    test(
      'a server on a later release gets a key, a write not marked idempotent never does',
      () async {
        final api = await client();

        await api.write('POST', '/api/transfers', body: body, idempotent: true);
        await api.write('POST', '/api/categories', body: {'name': 'Gifts'});

        expect(keyOf(writes().first), isNotNull);
        expect(keyOf(writes().last), isNull);
      },
    );

    test('a read that failed is asked again by the next write, a yes is not asked twice', () async {
      serverVersions = null;
      final api = await client();
      await api.write('POST', '/api/transfers', body: body, idempotent: true);
      serverVersions = ['0.6.2'];

      await api.write(
        'POST',
        '/api/transfers',
        body: {...body, 'amount': '1.00'},
        idempotent: true,
      );
      await api.write(
        'POST',
        '/api/transfers',
        body: {...body, 'amount': '2.00'},
        idempotent: true,
      );

      expect(keyOf(writes()[0]), isNull);
      expect(keyOf(writes()[1]), isNotNull);
      expect(keyOf(writes()[2]), isNotNull);
      final asked = adapter.requests.where((r) => r.path == '/api/release-notes').length;
      expect(asked, 2);
    });

    test('a slow but successful read still means the key is sent', () async {
      gateHold = Completer<void>();
      final api = await client();

      final sent = api.write('POST', '/api/transfers', body: body, idempotent: true);
      await Future<void>.delayed(const Duration(milliseconds: 100));
      expect(writes(), isEmpty, reason: 'the write waits for the read');
      gateHold!.complete();
      await sent;

      expect(keyOf(writes().single), isNotNull);
    });

    test('a failed read means no key, and the write still goes', () async {
      serverVersions = null;

      await (await client()).write('POST', '/api/transfers', body: body, idempotent: true);

      expect(writes(), hasLength(1));
      expect(keyOf(writes().single), isNull);
    });

    test('a read that takes too long means no key, and the write still goes', () async {
      gateHold = Completer<void>();
      final api = await client(gateWait: const Duration(milliseconds: 50));

      await api.write('POST', '/api/transfers', body: body, idempotent: true);

      expect(writes(), hasLength(1));
      expect(keyOf(writes().single), isNull);
      gateHold!.complete();
    });

    test('concurrent writes share one read', () async {
      gateHold = Completer<void>();
      final api = await client();

      final all = Future.wait([
        api.write('POST', '/api/transfers', body: body, idempotent: true),
        api.write('POST', '/api/transactions', body: body, idempotent: true),
        api.write('POST', '/api/envelopes/e/entries', body: body, idempotent: true),
      ]);
      await Future<void>.delayed(const Duration(milliseconds: 50));
      gateHold!.complete();
      await all;

      expect(adapter.requests.where((r) => r.path == '/api/release-notes'), hasLength(1));
      expect(writes().map(keyOf), everyElement(isNotNull));
    });

    test('a write that is not covered never waits for the read', () async {
      gateHold = Completer<void>();
      final api = await client();

      await api.write('POST', '/api/categories', body: {'name': 'Gifts'});

      expect(adapter.requests.where((r) => r.path == '/api/release-notes'), isEmpty);
      gateHold!.complete();
    });

    test('before the version check has passed nothing is sent, not even the question', () async {
      final api = await client(versionConfirmed: false);

      await expectLater(
        api.write('POST', '/api/transfers', body: body, idempotent: true),
        throwsA(isA<AppError>()),
      );

      expect(adapter.requests, isEmpty);
    });
  });

  group('one key per user action', () {
    test('a tap sent again after the connection dropped carries the same key', () async {
      writeAnswers = [
        () async => throw DioException(
          requestOptions: RequestOptions(),
          type: DioExceptionType.receiveTimeout,
        ),
        () async => json(200, {'ok': true}),
      ];
      final api = await client();

      await attempt(api.write('POST', '/api/transfers', body: body, idempotent: true));
      await api.write('POST', '/api/transfers', body: body, idempotent: true);

      expect(writes(), hasLength(2));
      expect(keyOf(writes()[0]), isNotNull);
      expect(keyOf(writes()[1]), keyOf(writes()[0]));
    });

    test(
      'one that the server refused is the same action too, as the server rolled it back',
      () async {
        writeAnswers = [
          () async => json(503, {'code': 'internal-error'}),
          () async => json(200, {'ok': true}),
        ];
        final api = await client();

        await attempt(api.write('POST', '/api/transfers', body: body, idempotent: true));
        await api.write('POST', '/api/transfers', body: body, idempotent: true);

        expect(keyOf(writes()[1]), keyOf(writes()[0]));
      },
    );

    test('the next tap after a success is another action with another key', () async {
      final api = await client();

      await api.write('POST', '/api/transfers', body: body, idempotent: true);
      await api.write('POST', '/api/transfers', body: body, idempotent: true);

      expect(keyOf(writes()[1]), isNot(keyOf(writes()[0])));
    });

    test('a form the person edited after a failure is another action with another key', () async {
      writeAnswers = [
        () async => json(500, {'code': 'internal-error'}),
        () async => json(200, {'ok': true}),
      ];
      final api = await client();

      await attempt(api.write('POST', '/api/transfers', body: body, idempotent: true));
      await api.write(
        'POST',
        '/api/transfers',
        body: {...body, 'amount': '12.00'},
        idempotent: true,
      );

      expect(keyOf(writes()[1]), isNot(keyOf(writes()[0])));
    });

    test('two different actions have different keys', () async {
      final api = await client();

      await api.write('POST', '/api/transfers', body: body, idempotent: true);
      await api.write('POST', '/api/transactions', body: body, idempotent: true);

      expect(keyOf(writes()[1]), isNot(keyOf(writes()[0])));
    });
  });

  group('every call that records money sends the key', () {
    final recordedDebts = Recorded('debt');
    final recordedGoals = Recorded('goals');
    final recordedCheckIn = Recorded('check-in');

    final debt = DebtList.fromJson(
      recordedDebts.answer('plans', '/api/debts?includeArchived=false'),
    ).debts.firstWhere((d) => d.id == 'deb-0001');
    final goal = GoalPage.fromJson(
      recordedGoals.answer('plans', '/api/goals?includeArchived=true&page=0&size=200'),
    ).content.firstWhere((g) => g.id == 'gol-0001');
    final week = Week.fromJson(recordedCheckIn.answer('draft', '/api/check-ins/current'));
    final day = CalendarDate.parse('2026-12-05');

    final calls = <(String, String, String, Future<Object?> Function(ProviderContainer))>[
      (
        'POST /api/transactions',
        'POST',
        '/api/transactions',
        (c) => c
            .read(transactionsWriterProvider)
            .create(
              TransactionForm(
                accountId: 'acc-1',
                date: day,
                direction: Direction.out,
                amount: const ValidAmount('4.50'),
              ),
            ),
      ),
      (
        'POST /api/transfers',
        'POST',
        '/api/transfers',
        (c) => c
            .read(transactionsWriterProvider)
            .createTransfer(
              TransferForm(
                fromAccountId: 'acc-1',
                toAccountId: 'acc-2',
                date: day,
                amount: const ValidAmount('25.00'),
              ),
              crossCurrency: false,
            ),
      ),
      (
        'POST /api/envelopes/{id}/entries',
        'POST',
        '/api/envelopes/env-1/entries',
        (c) => c.read(envelopesWriterProvider).putIn('env-1', 'txn-1'),
      ),
      (
        'POST /api/envelopes/{id}/entries (log spend)',
        'POST',
        '/api/envelopes/env-1/entries',
        (c) => c
            .read(envelopesWriterProvider)
            .logEntry(_envelope, EntryForm(amount: '4.50', date: day)),
      ),
      (
        'POST /api/goals/{id}/contributions',
        'POST',
        '/api/goals/gol-0001/contributions',
        (c) => c.read(goalsWriterProvider).contribute(goal, {'amount': '50.00', 'date': day.iso}),
      ),
      (
        'PUT /api/income/{id}/paychecks/{payDate}',
        'PUT',
        '/api/income/inc-1/paychecks/2026-12-05',
        (c) => c.read(billsWriterProvider).receive('inc-1', day, '1500.00'),
      ),
      (
        'PUT /api/bills/{id}/occurrences/{dueDate}',
        'PUT',
        '/api/bills/bil-1/occurrences/2026-12-05',
        (c) => c.read(billsWriterProvider).markPaid('bil-1', day, paidFromAccountId: 'acc-1'),
      ),
      (
        'POST /api/debts/{id}/payments',
        'POST',
        '/api/debts/deb-0001/payments',
        (c) => c
            .read(debtWriterProvider)
            .logPayment(debt, PaymentForm(paidDate: day, amount: '100.00')),
      ),
      (
        'POST /api/accounts/{id}/card-payments',
        'POST',
        '/api/accounts/crd-1/card-payments',
        (c) => c
            .read(cardsWriterProvider)
            .pay(
              'crd-1',
              fromAccountId: 'acc-1',
              amount: '40.00',
              date: day,
              itemIds: const ['itm-1'],
            ),
      ),
      (
        'POST /api/card-payments',
        'POST',
        '/api/card-payments',
        (c) => c
            .read(cardsWriterProvider)
            .payCards(
              fromAccountId: 'acc-1',
              date: day,
              cards: const [CardAmount(accountId: 'crd-1', amount: '40.00')],
            ),
      ),
      (
        'POST /api/accounts/{id}/card-charges',
        'POST',
        '/api/accounts/crd-1/card-charges',
        (c) => c
            .read(cardsWriterProvider)
            .charge('crd-1', kind: 'INTEREST', amount: '12.34', date: day),
      ),
      (
        'POST /api/assets',
        'POST',
        '/api/assets',
        (c) => c
            .read(assetsWriterProvider)
            .create(
              const AssetForm(
                name: 'Guitar',
                kind: 'OTHER',
                valuation: 'MANUAL',
                value: '800.00',
                valueAsOf: '2026-12-05',
              ),
            ),
      ),
      (
        'POST /api/assets/{id}/metal-entries',
        'POST',
        '/api/assets/ast-1/metal-entries',
        (c) =>
            c.read(metalEntriesWriterProvider).add('ast-1', {'kind': 'PURCHASE', 'quantity': '1'}),
      ),
      (
        'POST /api/assets/{id}/sale',
        'POST',
        '/api/assets/ast-1/sale',
        (c) => c.read(assetsWriterProvider).sell('ast-1', {'amount': '800.00', 'date': day.iso}),
      ),
      (
        'POST /api/check-ins/{week}/complete',
        'POST',
        '/api/check-ins/${week.week}/complete',
        (c) => c.read(checkInWriterProvider).complete(week),
      ),
      (
        'POST /api/debts/{id}/past-balances',
        'POST',
        '/api/debts/deb-0001/past-balances',
        (c) => c
            .read(debtWriterProvider)
            .addPastBalance(debt, PastBalanceForm(date: day, balance: '4000.00')),
      ),
      (
        'POST /api/accounts',
        'POST',
        '/api/accounts',
        (c) => c
            .read(accountsWriterProvider)
            .create(
              const AccountForm(
                name: 'Checking',
                type: 'CHECKING',
                currency: 'USD',
                openingBalance: '100.00',
              ),
            ),
      ),
      (
        'POST /api/debts',
        'POST',
        '/api/debts',
        (c) => c
            .read(debtWriterProvider)
            .create(
              DebtForm(name: 'Car', balance: '5000.00', balanceDate: day, minimumPayment: '150.00'),
            ),
      ),
      (
        'POST /api/accounts/{id}/debt (card to plan)',
        'POST',
        '/api/accounts/crd-1/debt',
        (c) => c.read(cardsWriterProvider).addToPlan('crd-1', minimumPayment: '25.00', apr: '19.9'),
      ),
    ];

    Future<ProviderContainer> phone() async {
      final api = await client();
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

    for (final (name, method, path, call) in calls) {
      test('$name sends a key, and the same one when it is sent again', () async {
        writeAnswers = [
          () async => json(503, {'code': 'internal-error'}),
          () async => json(200, {'ok': true}),
        ];
        final container = await phone();

        await attempt(call(container));
        await attempt(call(container));

        final sent = writes();
        expect(sent, hasLength(2), reason: 'two sends of one action');
        expect(sent.map((r) => r.method).toSet(), {method});
        expect(sent.map((r) => r.path).toSet(), {path});
        expect(keyOf(sent[0]), matches(RegExp(r'^[A-Za-z0-9_-]{8,128}$')));
        expect(keyOf(sent[1]), keyOf(sent[0]));
      });

      test('$name sends no key to a server a release behind', () async {
        serverVersions = ['0.6.1', '0.6.0'];
        final container = await phone();

        await attempt(call(container));

        expect(writes(), hasLength(1));
        expect(keyOf(writes().single), isNull);
      });
    }

    test('the writes that move no money send none', () async {
      final container = await phone();

      await attempt(container.read(billsWriterProvider).forget('bil-1', day));
      await attempt(container.read(billsWriterProvider).undoReceipt('inc-1', day));

      expect(writes().map(keyOf), everyElement(isNull));
      expect(writes(), hasLength(2));
    });
  });
}

final Envelope _envelope = Envelope.fromJson({
  'id': 'env-1',
  'name': 'Groceries',
  'period': '2026-12',
  'amount': '400.00',
  'spent': '0.00',
  'remaining': '400.00',
  'currency': 'USD',
  'entryCount': 0,
  'archived': false,
  'version': 1,
});
