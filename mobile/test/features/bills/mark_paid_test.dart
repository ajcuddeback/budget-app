import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';
import '../plans_harness.dart';

/// Marking paid on Budget always records or links (#115): *Paid from…* records a transaction,
/// *Use a transaction already recorded* links one, and no bare tick is ever sent. A paycheck
/// received does the same with a deposit. Against `bills.generated.json` for the plan and a
/// hand-written [PlanLinkShape] for the routes the recordings predate.
void main() {
  final l = AppLocalizationsEn();

  Future<Plans> bills(
    WidgetTester tester,
    PlanLinkShape shape, {
    String state = 'plans',
    bool nextMonth = false,
    void Function(FixtureServer server)? prepare,
  }) => Plans.open(
    tester,
    file: 'bills',
    state: state,
    prepare: (server) {
      shape.on(server);
      prepare?.call(server);
    },
    on: (p) async {
      await p.tap('Budget');
      if (nextMonth) await p.tapTooltip('Next month');
    },
  );

  PlanLinkShape shape({List<Map<String, Object?>> rows = const []}) =>
      PlanLinkShape(answerPuts: true, pickerRows: rows);

  Future<void> markPaid(WidgetTester tester, String anchor) =>
      tapVisible(tester, below(tester, find.text('Mark paid'), anchor));

  Future<void> chooseAccount(WidgetTester tester, String label) async {
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
    await tester.tap(find.textContaining(label).last);
    await settle(tester);
  }

  /// No accounts at all: cash only.
  void noAccounts(FixtureServer server) => server.transform = (path, body) {
    if (path == '/api/accounts' && body is Map<String, Object?>) {
      return {...body, 'content': <Object?>[], 'totalElements': 0};
    }
    return null;
  };

  group('Mark paid', () {
    testWidgets('with no account to record from, asks how: Paid from… records it', (tester) async {
      final s = shape();
      await bills(tester, s);

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsOneWidget);
      // Nothing is sent by the tap itself, and there is no "not from an account".
      expect(s.puts, isEmpty);
      expect(find.text(l.moneyFlow_notFromAnAccount), findsNothing);
      await chooseAccount(tester, 'Everyday Checking');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

      expect(s.putRequests, ['PUT /api/bills/bil-0003/occurrences/2026-08-18']);
      expect(s.puts.single, {
        'status': 'PAID',
        'today': '2026-08-20',
        'paidFromAccountId': 'acc-0001',
        'requireTransaction': true,
      });
      expect(find.text(l.bills_markedPaid), findsOneWidget);
    });

    testWidgets('the last account is pre-selected, never recorded into silently', (tester) async {
      final s = shape();
      await bills(tester, s);

      await markPaid(tester, 'Electricity');
      await chooseAccount(tester, 'Everyday Checking');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));
      s.puts.clear();

      await markPaid(tester, 'Internet');
      // The sheet opens, on the account last used; nothing is sent until it is confirmed.
      expect(find.text(l.bills_phone_markPaidTitle('Internet')), findsOneWidget);
      expect(find.textContaining('Everyday Checking'), findsWidgets);
      expect(s.puts, isEmpty);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));
      expect(s.puts.single, {
        'status': 'PAID',
        'today': '2026-08-20',
        'paidFromAccountId': 'acc-0001',
        'requireTransaction': true,
      });
    });

    testWidgets('a bill that names its own account is one tap, recorded there', (tester) async {
      final s = shape();
      await bills(
        tester,
        s,
        prepare: (server) => server.transform = (path, body) {
          if (path.startsWith('/api/bills') && body is Map<String, Object?>) {
            final bills = body['content'];
            if (bills is List<Object?>) {
              for (final bill in bills.cast<Map<String, Object?>>()) {
                if (bill['id'] == 'bil-0003') {
                  bill['paidFromAccountId'] = 'acc-0002';
                  bill['paidFromAccountName'] = 'Emergency Fund';
                }
              }
            }
          }
          return body;
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsNothing);
      expect(s.puts.single['paidFromAccountId'], 'acc-0002');
    });

    testWidgets('the account can be changed before it is recorded', (tester) async {
      final s = shape();
      await bills(tester, s);
      await markPaid(tester, 'Electricity');
      await chooseAccount(tester, 'Everyday Checking');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));
      s.puts.clear();

      await tapVisible(tester, below(tester, find.text('Correct this'), 'Internet'));
      await tester.tap(find.text(l.bills_paidFromOther));
      await settle(tester);
      await chooseAccount(tester, 'Emergency Fund');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

      expect(s.puts.single['paidFromAccountId'], 'acc-0002');
    });

    testWidgets('"Use a transaction already recorded" links it, and sends the transaction alone', (
      tester,
    ) async {
      final s = shape(
        rows: [
          pick(
            'txn-a',
            payee: 'Metro Power',
            date: '2026-08-19',
            amount: '-92.1500',
            daysFromDue: 1,
          ),
        ],
      );
      await bills(tester, s);

      await markPaid(tester, 'Electricity');
      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.bills_useTransaction));
      await tapVisible(tester, find.text(l.bills_useTransactionUse));

      expect(s.putRequests, ['PUT /api/bills/bil-0003/occurrences/2026-08-18']);
      expect(s.puts.single, {
        'status': 'PAID',
        'transactionId': 'txn-a',
        'requireTransaction': true,
      });
      expect(find.text(l.bills_useTransactionDone), findsOneWidget);
      // Both sheets closed: the person is back on Budget.
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsNothing);
    });

    testWidgets('no spending account: says to add one, links to adding it, and sends nothing', (
      tester,
    ) async {
      final s = shape();
      await bills(tester, s, prepare: noAccounts);

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_addAccountToRecord), findsOneWidget);
      expect(find.widgetWithText(FilledButton, l.bills_recordIt), findsNothing);
      expect(s.puts, isEmpty);

      await tapVisible(tester, find.widgetWithText(FilledButton, l.accounts_add));
      // The Accounts page, where one is added.
      expect(find.text(l.bills_addAccountToRecord), findsNothing);
      expect(find.byType(Scaffold), findsWidgets);
      expect(s.puts, isEmpty);
    });

    testWidgets('the different-amount form records too, and sends requireTransaction', (
      tester,
    ) async {
      final s = shape();
      await bills(tester, s);

      await tapVisible(tester, below(tester, find.text('Correct this'), 'Electricity'));
      await tester.tap(find.text(l.bills_otherAmount));
      await settle(tester);
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount paid'), '95.10');
      await chooseAccount(tester, 'Everyday Checking');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

      expect(s.puts.single, {
        'status': 'PAID',
        'actualAmount': '95.10',
        'paidDate': '2026-08-20',
        'paidFromAccountId': 'acc-0001',
        'requireTransaction': true,
      });
    });

    testWidgets('the different-amount form with no account to choose is not a bare tick', (
      tester,
    ) async {
      final s = shape();
      await bills(tester, s, prepare: noAccounts);

      await tapVisible(tester, below(tester, find.text('Correct this'), 'Electricity'));
      await tester.tap(find.text(l.bills_otherAmount));
      await settle(tester);

      expect(find.text(l.bills_addAccountToRecord), findsOneWidget);
      final record = find.widgetWithText(FilledButton, l.bills_recordIt);
      await tester.ensureVisible(record);
      expect(tester.widget<FilledButton>(record).onPressed, isNull);
      expect(s.puts, isEmpty);
    });

    for (final (code, text) in [
      ('bill-paid-needs-transaction', 'Marking a bill paid needs a payment'),
      ('plan-link-not-applicable', "can't be linked"),
      ('transaction-already-planned', 'already counts this transaction'),
    ]) {
      testWidgets('$code is said in plain words, and nothing looks saved', (tester) async {
        final s = shape()
          ..refuseNext = (status: 422, body: {'status': 422, 'code': code, 'title': 'Refused'});
        await bills(tester, s);
        await markPaid(tester, 'Electricity');
        await chooseAccount(tester, 'Everyday Checking');
        await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

        expect(find.textContaining(text), findsOneWidget);
        expect(find.text(l.bills_markedPaid), findsNothing);
        // The sheet is still open, so it can be tried again.
        expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsOneWidget);
      });
    }
  });

  group('Paid, no transaction', () {
    testWidgets('says so, and Link a transaction fills it through the attach', (tester) async {
      final s = shape(
        rows: [pick('txn-rent', payee: 'Landlord', date: '2026-08-01', amount: '-1450.0000')],
      );
      await bills(tester, s);

      // Fully paid bills sit behind the Paid line until it is opened.
      await tapVisible(tester, find.textContaining('Paid ('));
      expect(find.text(l.bills_paidNoTransaction), findsWidgets);
      await tapVisible(
        tester,
        below(tester, find.widgetWithText(OutlinedButton, l.bills_linkATransaction), 'Rent'),
      );
      expect(find.text(l.bills_useTransactionLede('Rent')), findsOneWidget);
      // Rent pays no debt, so there is no debt question.
      await tapVisible(tester, find.text(l.bills_useTransactionUse));

      expect(s.bodies.single, {'billId': 'bil-0001', 'dueDate': '2026-08-01'});
      expect(s.asked.last, 'POST /api/transactions/txn-rent/plan-link');
      // The attach, not a second PUT: the server fills the occurrence in.
      expect(s.puts, isEmpty);
      expect(find.text(l.bills_useTransactionDone), findsOneWidget);
    });

    Future<PlanLinkShape> openDebtFill(
      WidgetTester tester, {
      Map<String, Object?> picker = const {},
    }) async {
      final s = shape(
        rows: [pick('txn-rent', payee: 'Landlord', date: '2026-08-01', amount: '-1450.0000')],
      )..pickerExtra = picker;
      await bills(
        tester,
        s,
        prepare: (server) => server.transform = (path, body) {
          if (path != '/api/bills' || body is! Map<String, Object?>) return null;
          return {
            ...body,
            'content': [
              for (final bill in body['content']! as List<Object?>)
                {...bill! as Map<String, Object?>, 'debtId': 'deb-1', 'debtName': 'Car loan'},
            ],
          };
        },
      );
      await tapVisible(tester, find.textContaining('Paid ('));
      await tapVisible(
        tester,
        below(tester, find.widgetWithText(OutlinedButton, l.bills_linkATransaction), 'Rent'),
      );
      return s;
    }

    testWidgets('the fill asks the debt question ticked when the server asks, and sends it', (
      tester,
    ) async {
      final s = await openDebtFill(tester, picker: {'debtPrompt': true});
      expect(find.text(l.bills_markPaid_recordDebt('Car loan')), findsOneWidget);
      await tapVisible(tester, find.text(l.bills_useTransactionUse));
      expect(s.bodies.single, containsPair('recordDebtPayment', true));
    });

    testWidgets('a payment already logged unticks the box and says so', (tester) async {
      final s = await openDebtFill(
        tester,
        picker: {
          'debtPrompt': true,
          'existingPayment': {'amount': '445.0000', 'date': '2026-08-01'},
        },
      );
      expect(find.textContaining(r'$445.00 is already logged for this debt on'), findsOneWidget);
      expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isFalse);
      await tapVisible(tester, find.text(l.bills_useTransactionUse));
      expect(s.bodies.single, isNot(contains('recordDebtPayment')));
    });

    testWidgets('an older server is never asked about a paid occurrence', (tester) async {
      final s = await openDebtFill(tester);
      expect(find.byType(CheckboxListTile), findsNothing);
      await tapVisible(tester, find.text(l.bills_useTransactionUse));
      expect(s.bodies.single, isNot(contains('recordDebtPayment')));
    });

    testWidgets('an older server omits the field: nothing is said, nothing offered', (
      tester,
    ) async {
      final s = shape();
      await bills(
        tester,
        s,
        prepare: (server) => server.transform = (path, body) {
          if (!path.startsWith('/api/bills') || body is! Map<String, Object?>) return null;
          final content = body['content'];
          if (content is! List<Object?>) return null;
          for (final bill in content.whereType<Map<String, Object?>>()) {
            for (final o in (bill['occurrences'] as List<Object?>? ?? const [])) {
              (o! as Map<String, Object?>).remove('paidWithoutTransaction');
            }
          }
          return body;
        },
      );

      await tapVisible(tester, find.textContaining('Paid ('));
      expect(find.textContaining('Rent'), findsWidgets);
      expect(find.text(l.bills_paidNoTransaction), findsNothing);
      expect(find.text(l.bills_linkATransaction), findsNothing);
    });

    testWidgets('a VIEWER is told, and offered no link', (tester) async {
      final s = shape();
      await Plans.open(
        tester,
        file: 'bills',
        state: 'viewer',
        who: 'viewer',
        prepare: s.on,
        on: (p) => p.tap('Budget'),
      );

      await tapVisible(tester, find.textContaining('Paid ('));
      expect(find.text(l.bills_paidNoTransaction), findsWidgets);
      expect(find.text(l.bills_linkATransaction), findsNothing);
    });
  });

  group('a paycheck received', () {
    Future<void> receive(WidgetTester tester, String source) =>
        tapVisible(tester, below(tester, find.widgetWithText(FilledButton, 'Received'), source));

    testWidgets('records the deposit in the source account, and always asks for one', (
      tester,
    ) async {
      final s = shape();
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      expect(find.text(l.bills_phone_depositGoesTo('Everyday Checking')), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsNothing);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

      expect(s.putRequests, ['PUT /api/income/inc-0001/paychecks/2026-08-14']);
      expect(s.puts.single, {
        'receivedAmount': '1850',
        'recordDeposit': true,
        'requireDeposit': true,
      });
    });

    testWidgets('"Use a deposit already recorded" lists money in, nearest first, and links one', (
      tester,
    ) async {
      final s = shape()
        ..deposits = [
          ledgerRow('dep-far', date: '2026-08-02', amount: '1850.0000', payee: 'Acme'),
          ledgerRow('dep-near', date: '2026-08-14', amount: '1850.0000', payee: 'Acme Payroll'),
          // Never listed: spending, a transfer leg, another currency, and one a paycheck counts.
          ledgerRow('out', date: '2026-08-14', amount: '-20.0000'),
          ledgerRow('leg', date: '2026-08-14', amount: '50.0000', transfer: true),
          ledgerRow('eur', date: '2026-08-14', amount: '50.0000', currency: 'EUR'),
          ledgerRow(
            'owned',
            date: '2026-08-14',
            amount: '99.0000',
            income: {'incomeSourceId': 'x', 'name': 'Other', 'payDate': '2026-08-14'},
          ),
        ];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.bills_income_useDeposit));

      expect(find.text('Acme Payroll'), findsOneWidget);
      expect(find.text('Acme'), findsOneWidget);
      expect(find.text('Other'), findsNothing);
      expect(find.text(l.bills_useTransactionUse), findsNWidgets(2));
      // Nearest the pay date first.
      expect(
        tester.getTopLeft(find.text('Acme Payroll')).dy,
        lessThan(tester.getTopLeft(find.text('Acme')).dy),
      );

      await tapVisible(tester, find.text(l.bills_useTransactionUse).first);

      expect(s.putRequests, ['PUT /api/income/inc-0001/paychecks/2026-08-14']);
      expect(s.puts.single, {'transactionId': 'dep-near', 'requireDeposit': true});
      expect(find.text(l.bills_income_receivedDone), findsOneWidget);
    });

    testWidgets('a source with no account can only use a deposit already recorded', (tester) async {
      final s = shape()..deposits = <Map<String, Object?>>[];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Freelance');
      expect(find.text(l.bills_phone_noDepositAccount), findsOneWidget);
      // The Received button stays, off.
      final received = tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Received'));
      expect(received.onPressed, isNull);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.bills_income_useDeposit));
      expect(find.text(l.bills_phone_useDepositNone), findsOneWidget);
      // With no deposit either, it says what to do next.
      expect(find.text(l.bills_income_recordDepositFirst), findsOneWidget);
      await tapVisible(
        tester,
        find.widgetWithText(OutlinedButton, l.bills_income_openTransactions),
      );
      expect(find.text(l.bills_income_recordDepositFirst), findsNothing);
      expect(find.text('Record a transaction'), findsWidgets);
      expect(s.puts, isEmpty);
    });

    testWidgets('paycheck-needs-deposit is said in plain words', (tester) async {
      final s = shape()
        ..refuseNext = (
          status: 422,
          body: {'status': 422, 'code': 'paycheck-needs-deposit', 'title': 'Refused'},
        );
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

      expect(find.textContaining('needs a deposit'), findsOneWidget);
      expect(find.text(l.bills_income_receivedDone), findsNothing);
    });
  });
}
