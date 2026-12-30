import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/overdue_week.dart';
import '../../support/plan_link_shape.dart';

/// The weekly check-in's *Mark paid* on an overdue bill records or links (#115): it asks how, sends
/// `paidFromAccountId` or `transactionId` with `requireTransaction`, shows the saved choice from the
/// answer the server returned, and says plainly why a Finish was refused. The recorded week has no
/// overdue bill, so one is added to it, and the answer route is answered by hand.
void main() {
  final l = AppLocalizationsEn();
  Future<({FixtureServer server, List<Map<String, Object?>> sent, PlanLinkShape shape})> open(
    WidgetTester tester, {
    String? debt,
    List<Map<String, Object?>> rows = const [],
    HistoryAnswer? refuse,
    HistoryAnswer? finish,
  }) async {
    final server = FixtureServer.load('check-in', state: 'draft');
    final shape = PlanLinkShape(pickerRows: rows);
    final sent = <Map<String, Object?>>[];
    answerOverdueWeek(server, shape, sent, debt: debt, refuse: refuse, finish: finish);
    final phone = TestPhone(server: server)
      ..signedIn('owner')
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpApp(tester, phone);
    await tester.tap(find.text('More'));
    await settle(tester);
    await tester.tap(find.text('Check-in'));
    await settle(tester);
    return (server: server, sent: sent, shape: shape);
  }

  Future<void> chooseAccount(WidgetTester tester, String label) async {
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
    await tester.tap(find.textContaining(label).last);
    await settle(tester);
  }

  testWidgets('Mark paid asks how; Paid from sends the account and requireTransaction', (
    tester,
  ) async {
    final o = await open(tester);

    await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
    expect(find.text(l.bills_phone_markPaidTitle('Rent')), findsOneWidget);
    // Nothing is written by opening it, and there is no bare tick to choose.
    expect(o.sent, isEmpty);
    expect(find.text(l.moneyFlow_notFromAnAccount), findsNothing);

    await chooseAccount(tester, 'Northbank');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.checkIn_overdue_markPaid));

    expect(o.sent.single, {
      'choice': 'MARK_PAID',
      'recordDebtPayment': false,
      'paidFromAccountId': 'acc-northbank',
      'requireTransaction': true,
    });
    // The saved choice, read back from the answer the server returned.
    expect(find.textContaining('Finish records it from Northbank'), findsOneWidget);
  });

  testWidgets('Use a transaction already recorded sends the transaction instead', (tester) async {
    final o = await open(
      tester,
      rows: [
        pick(
          'txn-rent',
          payee: 'Landlord',
          date: '2026-08-11',
          amount: '-1450.0000',
          daysFromDue: 1,
        ),
      ],
    );

    await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, l.bills_useTransaction));
    expect(
      o.shape.asked.last,
      'GET /api/bills/bill-rent/occurrences/2026-08-10/transaction-candidates',
    );
    expect(find.text('Landlord'), findsOneWidget);
    await tapVisible(tester, find.text(l.bills_useTransactionUse));

    expect(o.sent.single, {
      'choice': 'MARK_PAID',
      'recordDebtPayment': false,
      'transactionId': 'txn-rent',
      'requireTransaction': true,
    });
    expect(find.text(l.checkIn_phone_usingTransaction), findsOneWidget);
  });

  testWidgets(
    'the debt prompt starts ticked, as Bills, and re-sends the answer without forgetting how it '
    'was paid (#176)',
    (tester) async {
      final o = await open(tester, debt: 'Car loan');

      await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
      await chooseAccount(tester, 'Northbank');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.checkIn_overdue_markPaid));

      expect(o.sent.single['recordDebtPayment'], isTrue);

      await tapVisible(tester, find.text(l.checkIn_recordAgainst('Car loan')));

      expect(o.sent, hasLength(2));
      expect(o.sent.last, {
        'choice': 'MARK_PAID',
        'recordDebtPayment': false,
        'paidFromAccountId': 'acc-northbank',
        'requireTransaction': true,
        'version': 0,
      });
    },
  );

  testWidgets('a Mark paid answer refused for want of a payment says so', (tester) async {
    final o = await open(
      tester,
      refuse: (
        status: 422,
        body: {'status': 422, 'code': 'bill-paid-needs-transaction', 'title': 'Refused'},
      ),
    );

    await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
    await chooseAccount(tester, 'Northbank');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.checkIn_overdue_markPaid));

    expect(find.textContaining('Marking a bill paid needs a payment'), findsOneWidget);
    expect(o.sent, isEmpty);
  });

  for (final (name, refusal, said) in [
    (
      'another answer already uses the transaction',
      (
        status: 409,
        body: {'status': 409, 'code': 'transaction-already-planned', 'title': 'Conflict'},
      ),
      'Another answer this week already uses that transaction.',
    ),
    (
      'the card the bill pays is not a place to pay it from',
      (
        status: 400,
        body: {
          'status': 400,
          'code': 'validation-failed',
          'title': 'Invalid',
          'params': {'reason': 'pay-the-card'},
        },
      ),
      'This bill pays a credit card.',
    ),
  ]) {
    testWidgets('$name: said in plain words, and nothing is saved', (tester) async {
      final o = await open(tester, refuse: refusal);

      await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
      await chooseAccount(tester, 'Northbank');
      await tapVisible(tester, find.widgetWithText(FilledButton, l.checkIn_overdue_markPaid));

      expect(find.textContaining(said), findsOneWidget);
      expect(o.sent, isEmpty);
    });
  }

  testWidgets('Finish refused because of the card it pays is said on the item', (tester) async {
    await open(
      tester,
      finish: (
        status: 409,
        body: {
          'status': 409,
          'code': 'check-in-stale',
          'title': 'Stale',
          'params': {
            'items': [
              {'itemKey': overdueItemKey, 'reason': 'pay-the-card'},
            ],
          },
        },
      ),
    );
    await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
    await chooseAccount(tester, 'Northbank');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.checkIn_overdue_markPaid));
    for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
      await tapVisible(tester, find.text(next).last);
    }
    await tapVisible(tester, find.text('Finish check-in').last);

    expect(find.text(l.checkIn_stale_pay_the_card), findsOneWidget);
  });

  testWidgets('a charge taken elsewhere before Finish is said in plain words', (tester) async {
    final o = await open(
      tester,
      finish: (
        status: 409,
        body: {
          'status': 409,
          'code': 'check-in-stale',
          'title': 'Stale',
          'params': {
            'items': [
              {'itemKey': overdueItemKey, 'reason': 'transaction-attached-elsewhere'},
            ],
          },
        },
      ),
    );
    await tapVisible(tester, find.text(l.checkIn_overdue_markPaid).first);
    await chooseAccount(tester, 'Northbank');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.checkIn_overdue_markPaid));
    for (final next in ['Next: categorize', 'Next: bills', 'Next: next week']) {
      await tapVisible(tester, find.text(next).last);
    }

    await tapVisible(tester, find.text('Finish check-in').last);

    expect(find.text(l.checkIn_stale_transaction_attached_elsewhere), findsOneWidget);
    expect(o.sent, hasLength(1));
  });

  testWidgets('a VIEWER is offered no Mark paid', (tester) async {
    final server = FixtureServer.load('check-in', state: 'viewer-draft');
    final phone = TestPhone(server: server)
      ..signedIn('viewer')
      ..now = DateTime.utc(2026, 8, 21, 12);
    await pumpApp(tester, phone);
    await tester.tap(find.text('More'));
    await settle(tester);
    await tester.tap(find.text('Check-in'));
    await settle(tester);

    expect(find.text(l.checkIn_overdue_markPaid), findsNothing);
  });
}
