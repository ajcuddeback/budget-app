import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show below;
import '../../support/bank_row_shape.dart';
import '../../support/card_bill_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';
import '../plans_harness.dart';

/// A fixture bill made into one that pays the debt "Car loan". The recording's bills pay no debt,
/// so they carry `debtPrompt: false`; a server naming a debt says whether its box applies (#176,
/// L6), so the bill says [prompt] with it. Null is a server a release behind, which sends no
/// `debtPrompt` at all.
Map<String, Object?> carLoanBill(Map<String, Object?> bill, {required bool? prompt}) {
  final debtBill = {...bill, 'debtId': 'deb-1', 'debtName': 'Car loan'};
  if (prompt == null) {
    debtBill.remove('debtPrompt');
  } else {
    debtBill['debtPrompt'] = prompt;
  }
  return debtBill;
}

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
    // #176, G3: the server refuses to record this bill's payment from an account (pay-the-card).
    testWidgets('on a bill a card pays, names the card and offers Pay a card, recording nothing', (
      tester,
    ) async {
      final s = shape();
      await bills(tester, s, prepare: cardHeldBill);

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_markPaid_paysCard('Travel Card')), findsOneWidget);
      expect(find.text(l.bills_paidFrom), findsNothing);
      expect(find.widgetWithText(FilledButton, l.bills_recordIt), findsNothing);
      expect(find.widgetWithText(FilledButton, l.cardPay_action), findsOneWidget);
      // Linking a transaction already recorded still marks it paid without recording money.
      expect(find.widgetWithText(OutlinedButton, l.bills_useTransaction), findsOneWidget);
      expect(s.puts, isEmpty);

      // Pay a card opens on that card.
      await tapVisible(tester, find.widgetWithText(FilledButton, l.cardPay_action));
      expect(find.text(l.cardPay_title), findsWidgets);
      expect(find.textContaining('Travel Card'), findsWidgets);
    });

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

  group('Mark paid with a payment already recorded', () {
    /// Electricity pays from its own account, so Mark paid is the one tap.
    void ownAccount(FixtureServer server) => server.transform = (path, body) {
      if (!path.startsWith('/api/bills') || body is! Map<String, Object?>) return null;
      final content = body['content'];
      if (content is! List<Object?>) return null;
      for (final bill in content.whereType<Map<String, Object?>>()) {
        if (bill['id'] == 'bil-0003') {
          bill['paidFromAccountId'] = 'acc-0002';
          bill['paidFromAccountName'] = 'Emergency Fund';
        }
      }
      return body;
    };

    Map<String, Object?> metroPower({String? by = 'RULE_MATCH', String id = 'txn-a'}) => pick(
      id,
      payee: 'Metro Power',
      date: '2026-08-19',
      amount: '-92.1500',
      daysFromDue: 1,
      suggestedBy: by,
    );

    String offered() => l.bills_recorded_use(r'$92.15', 'Metro Power', 'Aug 19, 2026');

    bool chosen(WidgetTester tester, {required bool useIt}) =>
        tester.widget<RadioGroup<bool>>(find.byType(RadioGroup<bool>)).groupValue == useIt;

    testWidgets('the one tap records nothing: it offers the row, chosen, and links it', (
      tester,
    ) async {
      final s = shape(
        rows: [
          metroPower(),
          metroPower(by: null, id: 'txn-b'),
        ],
      );
      await bills(tester, s, prepare: ownAccount);

      await markPaid(tester, 'Electricity');
      expect(s.puts, isEmpty);
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsOneWidget);
      expect(find.text(offered()), findsOneWidget);
      expect(find.text(l.planLink_suggestedRule), findsOneWidget);
      expect(find.text(l.bank_row_recordNew), findsOneWidget);
      expect(chosen(tester, useIt: true), isTrue);
      // Asked about every account, not only the bill's own.
      expect(
        s.asked.where((q) => q.contains('transaction-candidates')).first,
        'GET /api/bills/bil-0003/occurrences/2026-08-18/transaction-candidates',
      );
      // Paid from is the other choice's.
      expect(find.text(l.bills_paidFrom), findsNothing);

      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_markPaid));
      expect(s.putRequests, ['PUT /api/bills/bil-0003/occurrences/2026-08-18']);
      expect(s.puts.single, {
        'status': 'PAID',
        'transactionId': 'txn-a',
        'requireTransaction': true,
      });
      expect(find.text(l.bills_useTransactionDone), findsOneWidget);
    });

    testWidgets("Record a new one is the Paid from form, on the bill's own account", (
      tester,
    ) async {
      final s = shape(rows: [metroPower(by: 'NAME_MATCH')]);
      await bills(tester, s, prepare: ownAccount);

      await markPaid(tester, 'Electricity');
      expect(find.text(l.planLink_suggestedName), findsOneWidget);
      await tapVisible(tester, find.text(l.bank_row_recordNew));
      expect(find.text(l.bills_paidFrom), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_recordIt));

      expect(s.puts.single, {
        'status': 'PAID',
        'today': '2026-08-20',
        'paidFromAccountId': 'acc-0002',
        'requireTransaction': true,
      });
    });

    testWidgets('no row suggested: the one tap records, as before', (tester) async {
      final s = shape(rows: [metroPower(by: null)]);
      await bills(tester, s, prepare: ownAccount);

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsNothing);
      expect(s.puts.single['paidFromAccountId'], 'acc-0002');
    });

    testWidgets('a read that fails: the one tap records, as before', (tester) async {
      final s = shape(rows: [metroPower()])..pickerNotFound = true;
      await bills(tester, s, prepare: ownAccount);

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsNothing);
      expect(s.puts.single['paidFromAccountId'], 'acc-0002');
    });

    testWidgets('a server a release behind: the one tap records, as before', (tester) async {
      final s = PlanLinkShape(answerPuts: true);
      await bills(
        tester,
        s,
        prepare: (server) {
          ownAccount(server);
          final answering = server.intercept!;
          server.intercept = (method, uri, body) =>
              uri.path.endsWith('/transaction-candidates') ? null : answering(method, uri, body);
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_phone_markPaidTitle('Electricity')), findsNothing);
      expect(s.puts.single['paidFromAccountId'], 'acc-0002');
    });

    testWidgets('the sheet that asks how offers it too, above Paid from', (tester) async {
      final s = shape(rows: [metroPower()]);
      await bills(tester, s);

      await markPaid(tester, 'Electricity');
      expect(find.text(offered()), findsOneWidget);
      expect(chosen(tester, useIt: true), isTrue);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_markPaid));

      expect(s.puts.single, {
        'status': 'PAID',
        'transactionId': 'txn-a',
        'requireTransaction': true,
      });
    });

    testWidgets("the bank's offer of the same row is the only offer", (tester) async {
      final s = shape(rows: [metroPower(id: 'tx-bank-0')]);
      final bank = BankRowServer();
      await bills(
        tester,
        s,
        prepare: (server) {
          ownAccount(server);
          bank.on(server, answerWrites: false);
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bank_row_heading), findsOneWidget);
      expect(find.text(offered()), findsNothing);
      expect(find.byType(RadioGroup<bool>), findsNothing);
    });

    testWidgets('a read the one tap saw fail is not asked again by the sheet', (tester) async {
      final s = shape(rows: [metroPower()])..pickerNotFound = true;
      final bank = BankRowServer();
      await bills(
        tester,
        s,
        prepare: (server) {
          ownAccount(server);
          bank.on(server, answerWrites: false);
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bank_row_heading), findsOneWidget);
      expect(s.asked.where((q) => q.contains('transaction-candidates')), hasLength(1));
    });

    testWidgets('a reason this phone has no words for still reads Suggested', (tester) async {
      final s = shape(rows: [metroPower(by: 'SOMETHING_NEW')]);
      await bills(tester, s, prepare: ownAccount);

      await markPaid(tester, 'Electricity');
      expect(find.text(offered()), findsOneWidget);
      expect(find.text(l.planLink_phone_suggested), findsOneWidget);
    });

    testWidgets("the bank's offer of another row leaves ours on top", (tester) async {
      final s = shape(rows: [metroPower()]);
      final bank = BankRowServer();
      await bills(
        tester,
        s,
        prepare: (server) {
          ownAccount(server);
          bank.on(server, answerWrites: false);
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(offered()), findsOneWidget);
      // The bank's row belongs to recording a new one.
      expect(find.text(l.bank_row_heading), findsNothing);
      await tapVisible(tester, find.text(l.bank_row_recordNew));
      expect(find.text(l.bank_row_heading), findsOneWidget);
    });

    testWidgets('a debt bill links it with the debt payment, as the picker does', (tester) async {
      final s = shape(rows: [metroPower()])
        ..pickerExtra = {'debtPrompt': true}
        ..putAnswer = {'debtPaymentRecorded': true};
      await bills(
        tester,
        s,
        prepare: (server) => server.transform = (path, body) {
          if (path != '/api/bills' || body is! Map<String, Object?>) return null;
          return {
            ...body,
            'content': [
              for (final bill in body['content']! as List<Object?>)
                carLoanBill(bill! as Map<String, Object?>, prompt: true),
            ],
          };
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_markPaid_recordDebt('Car loan')), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_markPaid));

      expect(s.puts.single, {
        'status': 'PAID',
        'transactionId': 'txn-a',
        'requireTransaction': true,
        'recordDebtPayment': true,
      });
      expect(find.text(l.planLink_doneBillDebt), findsOneWidget);
    });

    testWidgets('a debt held at a card is not asked about: Pay a card pays it (#176, L6)', (
      tester,
    ) async {
      final s = shape(rows: [metroPower()])..pickerExtra = {'debtPrompt': false};
      await bills(
        tester,
        s,
        prepare: (server) {
          debtsWithoutACard(server);
          server.transform = (path, body) {
            if (path != '/api/bills' || body is! Map<String, Object?>) return null;
            return {
              ...body,
              'content': [
                for (final bill in body['content']! as List<Object?>)
                  carLoanBill(bill! as Map<String, Object?>, prompt: false),
              ],
            };
          };
        },
      );

      await markPaid(tester, 'Electricity');
      expect(find.text(l.bills_markPaid_recordDebt('Car loan')), findsNothing);
      await tapVisible(tester, find.widgetWithText(FilledButton, l.bills_markPaid));

      expect(s.puts.single, isNot(contains('recordDebtPayment')));
    });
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
                carLoanBill(bill! as Map<String, Object?>, prompt: picker['debtPrompt'] as bool?),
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
      // Said out loud (0.8.2): an absent box now pays the loan down when certain.
      expect(s.bodies.single, containsPair('recordDebtPayment', false));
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

    testWidgets('a server without deposit-candidates: the ledger is read, nearest first', (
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

    Map<String, Object?> payroll({String? by = 'RULE_MATCH', String id = 'dep-near'}) =>
        pick(id, payee: 'Acme Payroll', date: '2026-08-14', amount: '1850.0000', suggestedBy: by);

    String offeredDeposit() =>
        l.bills_recorded_useDeposit(r'$1,850.00', 'Acme Payroll', 'Aug 14, 2026');

    testWidgets('a suggested deposit is chosen, and one confirm links it', (tester) async {
      final s = shape()..depositRows = [payroll(), payroll(by: null, id: 'dep-far')];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      expect(find.text(offeredDeposit()), findsOneWidget);
      expect(tester.widget<RadioGroup<bool>>(find.byType(RadioGroup<bool>)).groupValue, isTrue);
      // The amount is the deposit's: nothing to type.
      expect(find.text(l.bills_income_receivedAmount), findsNothing);
      expect(s.depositQueries.single['accountId'], isNotNull);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

      expect(s.putRequests, ['PUT /api/income/inc-0001/paychecks/2026-08-14']);
      expect(s.puts.single, {'transactionId': 'dep-near', 'requireDeposit': true});
      expect(find.text(l.bills_income_receivedDone), findsOneWidget);
    });

    testWidgets('Record a new one records the deposit, as before', (tester) async {
      final s = shape()..depositRows = [payroll()];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      await tapVisible(tester, find.text(l.bank_row_recordNew));
      expect(find.text(l.bills_phone_depositGoesTo('Everyday Checking')), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);

      expect(s.puts.single, {
        'receivedAmount': '1850',
        'recordDeposit': true,
        'requireDeposit': true,
      });
    });

    testWidgets('no deposit suggested: the sheet is as it was', (tester) async {
      final s = shape()..depositRows = [payroll(by: null)];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      expect(find.byType(RadioGroup<bool>), findsNothing);
      expect(find.text(l.bills_income_receivedAmount), findsOneWidget);
    });

    testWidgets('a source with no account can link the suggested deposit in one confirm', (
      tester,
    ) async {
      final s = shape()..depositRows = [payroll()];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Freelance');
      expect(find.text(offeredDeposit()), findsOneWidget);
      expect(s.depositQueries.single.containsKey('accountId'), isFalse);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Received').last);
      expect(s.puts.single, {'transactionId': 'dep-near', 'requireDeposit': true});
    });

    testWidgets('a source with no account: Record a new one says why it cannot', (tester) async {
      final s = shape()..depositRows = [payroll()];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Freelance');
      await tapVisible(tester, find.text(l.bank_row_recordNew));
      expect(find.text(l.bills_phone_noDepositAccount), findsOneWidget);
      final received = find.widgetWithText(FilledButton, 'Received').last;
      expect(tester.widget<FilledButton>(received).onPressed, isNull);
    });

    testWidgets('"Use a deposit already recorded" lists what the server lists', (tester) async {
      final s = shape()
        ..depositRows = [payroll(by: null), payroll(by: null, id: 'dep-far')]
        ..deposits = [ledgerRow('never-read', date: '2026-08-14', amount: '1.0000')];
      await bills(tester, s, state: 'unmapped');

      await receive(tester, 'Salary');
      await tapVisible(tester, find.widgetWithText(OutlinedButton, l.bills_income_useDeposit));

      expect(find.text(l.bills_useTransactionUse), findsNWidgets(2));
      // Read once, when Received opened, and handed on rather than asked again.
      expect(s.depositQueries.single['accountId'], isNotNull);
      // The ledger is not read when the server lists them.
      expect(s.asked.where((q) => q.startsWith('GET /api/transactions?')), isEmpty);
      await tapVisible(tester, find.text(l.bills_useTransactionUse).first);
      expect(s.puts.single, {'transactionId': 'dep-near', 'requireDeposit': true});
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
