import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/domain/accounts_overview.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/bank_shape.dart' as shape;
import '../../support/fixture_server.dart';

/// The web's `accounts-overview.spec.ts`, case for case: the three groups of the Accounts tab and
/// the facts beside them. Debts and connections are the generated and documented shapes, changed
/// only where a case needs it.
void main() {
  Account account(
    String id, {
    String name = 'Everyday Checking',
    String type = 'CHECKING',
    String currency = 'USD',
    String balance = '2480.1500',
    bool archived = false,
    AccountBank? bank,
  }) => Account(
    id: id,
    name: name,
    lastFour: '4412',
    type: type,
    currency: currency,
    balance: Money.fromWire(balance, currency),
    archived: archived,
    version: 0,
    bank: bank,
  );

  final linked = account(
    'chk',
    bank: AccountBank(
      openQuestions: 0,
      lastSyncedAt: DateTime.parse('2026-08-21T06:00:00Z'),
      difference: Money.fromWire('0.0000', 'USD'),
    ),
  );
  final card = account('card', name: 'Rewards Card', type: 'CREDIT_CARD', balance: '-318.4400');
  final euro = account('eur', name: 'Berlin Savings', type: 'SAVINGS', currency: 'EUR');
  final gone = account('old', name: 'Old', archived: true);

  // The debt plan's car loan, as DebtFixtureIT recorded it.
  final recorded =
      (fixtureBody('debt', state: 'plans', path: '/api/debts?includeArchived=false')!
              as JsonMap)['debts']!
          as List<Object?>;
  final carLoan = recorded.cast<JsonMap>().firstWhere((d) => d['type'] == 'CAR_LOAN');
  Debt debt([Map<String, Object?> overrides = const {}]) => Debt.fromJson({
    ...carLoan,
    'id': 'd1',
    'name': 'Car loan',
    'accountId': null,
    'balanceFromAccount': false,
    'archived': false,
    ...overrides,
  });

  BankConnection connection({
    String id = 'c1',
    List<Map<String, Object?>> links = const [],
    List<Map<String, Object?>> loans = const [],
    String? nextCheckAt,
  }) => BankConnection.fromJson({
    ...shape.connection(links: links, nextCheckAt: nextCheckAt),
    'id': id,
    'loans': loans,
  });

  group('groupAccounts', () {
    test(
      'puts each open account in Linked or Kept by hand, never both, and leaves archived out',
      () {
        final groups = groupAccounts([linked, card, euro, gone], [], []);
        expect(groups.linked.map((a) => a.id), ['chk']);
        expect(groups.byHand.map((a) => a.id), ['card', 'eur']);
      },
    );

    test('does not list a card debt that follows its account twice', () {
      final follows = debt({
        'id': 'd-card',
        'type': 'CREDIT_CARD',
        'accountId': 'card',
        'balanceFromAccount': true,
      });
      final groups = groupAccounts([card], [follows, debt()], []);
      expect(groups.byHand.map((a) => a.id), ['card']);
      expect(groups.owed.map((row) => row.debt.id), ['d1']);
    });

    test('keeps a debt whose account is archived, and leaves out archived and paid-off debts', () {
      final follows = debt({'id': 'd-card', 'accountId': 'old', 'balanceFromAccount': true});
      final groups = groupAccounts(
        [gone],
        [
          follows,
          debt({'id': 'gone', 'archived': true}),
          debt({'id': 'zero', 'balance': '0.0000'}),
        ],
        [],
      );
      expect(groups.owed.map((row) => row.debt.id), ['d-card']);
    });

    test('marks a debt a bank loan link names as from the bank, else by hand', () {
      final banked = connection(
        loans: [
          {
            'id': 'l1',
            'debtId': 'd1',
            'debtName': 'Car loan',
            'bankName': 'Ally',
            'bankAccountName': 'Auto',
            'createdDebt': false,
            'flag': null,
            'bankBalance': null,
            'currency': 'USD',
            'balanceAsOf': null,
          },
        ],
      );
      final groups = groupAccounts(
        [],
        [
          debt(),
          debt({'id': 'd2'}),
        ],
        [banked],
      );
      expect(groups.owed.map((row) => row.fromBank), [true, false]);
    });

    test('keeps the Estimate flag on an estimated balance', () {
      final groups = groupAccounts([], [
        debt({'balanceSource': 'ESTIMATED'}),
        debt({'id': 'd2'}),
      ], []);
      expect(groups.owed.map((row) => row.estimate), [true, false]);
    });
  });

  group('handActions', () {
    test(
      'offers Pay and Import on a card, Import on checking, Update the balance on savings and cash',
      () {
        expect(handActions('CREDIT_CARD'), (
          pay: true,
          importStatement: true,
          updateBalance: false,
        ));
        expect(handActions('CHECKING'), (pay: false, importStatement: true, updateBalance: false));
        expect(handActions('SAVINGS'), (pay: false, importStatement: false, updateBalance: true));
        expect(handActions('CASH'), (pay: false, importStatement: false, updateBalance: true));
        expect(handActions('INVESTMENT'), (
          pay: false,
          importStatement: false,
          updateBalance: false,
        ));
      },
    );
  });

  group('the bank facts', () {
    test('names the bank of the link that feeds an account', () {
      final feeds = connection(
        links: [
          {...shape.bankLink(accountId: 'chk'), 'bankName': 'SimpleFIN'},
        ],
      );
      expect(bankNameOf('chk', [feeds]), 'SimpleFIN');
      expect(bankNameOf('other', [feeds]), isNull);
      expect(connectionsToCheck([feeds, connection(id: 'empty')]).map((c) => c.id), ['c1']);
    });

    test('takes the newest last check and the soonest next check', () {
      final later = account(
        'later',
        bank: AccountBank(openQuestions: 0, lastSyncedAt: DateTime.parse('2026-08-21T07:00:00Z')),
      );
      expect(newestSync([linked, later]), DateTime.parse('2026-08-21T07:00:00Z'));
      expect(newestSync([]), isNull);
      expect(
        soonestCheck([
          connection(nextCheckAt: '2026-08-21T12:00:00Z'),
          connection(nextCheckAt: '2026-08-21T11:00:00Z'),
          connection(),
        ]),
        DateTime.parse('2026-08-21T11:00:00Z'),
      );
      expect(soonestCheck([connection()]), isNull);
    });
  });

  group('currencyCard', () {
    test('counts the open base-currency accounts and names the others, never summing them', () {
      final said = currencyCard([linked, card, euro, gone], 'USD');
      expect(said.count, 2);
      expect(said.apart, ['Berlin Savings']);
    });
  });

  group('icons', () {
    test("draws each account and debt type with the design's icon", () {
      expect(['CHECKING', 'SAVINGS', 'CREDIT_CARD', 'CASH', 'INVESTMENT', 'NEW'].map(accountIcon), [
        'bank',
        'piggy',
        'card',
        'wallet',
        'chart',
        'wallet',
      ]);
      expect(debtIcon('CAR_LOAN'), 'car');
      expect(debtIcon('LINE_OF_CREDIT'), 'card');
      expect(debtIcon('SOMETHING_NEW'), 'receipt');
    });
  });
}
