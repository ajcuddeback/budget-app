import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../../support/plan_link_shape.dart';
import '../bills_finders.dart';
import '../plans_harness.dart';

/// "Use a transaction already recorded" on Bills (#112): the bill's own picker, against
/// `bills.generated.json` for the plan and a hand-written [PlanLinkShape] for the picker.
void main() {
  final l = AppLocalizationsEn();

  Future<Plans> bills(
    WidgetTester tester,
    PlanLinkShape? shape, {
    String state = 'plans',
    String who = 'owner',
    bool nextMonth = false,
  }) => Plans.open(
    tester,
    file: 'bills',
    state: state,
    who: who,
    prepare: shape?.on,
    on: (p) async {
      await p.openBills();
      if (nextMonth) {
        await p.tapTooltip('Next month');
      }
    },
  );

  /// Opens the [index]th *More* for [name]: a weekly bill has one per date, Still to pay first.
  Future<void> correct(WidgetTester tester, String name, {int index = 0}) =>
      tapVisible(tester, more(name).at(index));

  PlanLinkShape shapeWith({bool truncated = false, bool debt = false}) => PlanLinkShape(
    answerPuts: true,
    pickerRows: [
      pick('txn-a', payee: 'Metro Power', date: '2026-08-15', amount: '-128.3000', daysFromDue: -3),
      pick(
        'txn-b',
        payee: 'Metro Power',
        date: '2026-08-19',
        amount: '-92.1500',
        accountId: 'acc-0003',
        accountName: 'Travel Card',
        daysFromDue: 1,
      ),
    ],
    pickerTruncated: truncated,
    debtPaymentRecorded: debt,
  );

  testWidgets('lists what the server found, nearest first, and links the one chosen', (
    tester,
  ) async {
    final shape = shapeWith(truncated: true);
    final p = await bills(tester, shape);

    await correct(tester, 'Electricity');
    await p.tap(l.bills_useTransaction);

    expect(
      shape.asked.single,
      'GET /api/bills/bil-0003/occurrences/2026-08-18/transaction-candidates',
    );
    expect(find.text(l.bills_useTransactionLede('Electricity')), findsOneWidget);
    expect(find.textContaining('128.30'), findsOneWidget);
    expect(find.text('Aug 15, 2026 · Everyday Checking'), findsOneWidget);
    expect(find.text(l.planLink_truncated), findsOneWidget);
    // The bill pays no debt: nothing to ask.
    expect(find.textContaining('Also record this against'), findsNothing);

    await tapVisible(tester, find.text(l.bills_useTransactionUse).first);

    // An unpaid occurrence is marked paid with the transaction alone (#115).
    expect(shape.puts.single, {
      'status': 'PAID',
      'transactionId': 'txn-a',
      'requireTransaction': true,
    });
    expect(shape.bodies, isEmpty);
    expect(shape.putRequests.single, 'PUT /api/bills/bil-0003/occurrences/2026-08-18');
    expect(find.text(l.bills_useTransactionDone), findsOneWidget);
  });

  testWidgets('each Use button names who, when and which bill for a screen reader', (tester) async {
    final handle = tester.ensureSemantics();
    final p = await bills(tester, shapeWith());
    await correct(tester, 'Electricity');
    await p.tap(l.bills_useTransaction);
    await settle(tester);
    for (final (payee, date) in [
      ('Metro Power', 'Aug 15, 2026'),
      ('Metro Power', 'Aug 19, 2026'),
    ]) {
      final label = l.bills_useTransactionUseFor(payee, date, 'Electricity');
      expect(
        find.byWidgetPredicate((w) => w is Semantics && w.properties.label == label),
        findsOneWidget,
        reason: label,
      );
    }
    handle.dispose();
  });

  testWidgets('the account filter narrows the server query', (tester) async {
    final shape = shapeWith();
    final p = await bills(tester, shape);
    await correct(tester, 'Electricity');
    await p.tap(l.bills_useTransaction);

    expect(find.text(l.bills_useTransactionAccount), findsWidgets);
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).last);
    await tester.tap(find.textContaining('Everyday Checking').last);
    await settle(tester);

    expect(
      shape.asked.last,
      'GET /api/bills/bil-0003/occurrences/2026-08-18/transaction-candidates?accountId=acc-0001',
    );
  });

  testWidgets('nothing near the due date says so and points at Paid from', (tester) async {
    final shape = PlanLinkShape();
    final p = await bills(tester, shape);
    await correct(tester, 'Electricity');
    await p.tap(l.bills_useTransaction);

    expect(find.text(l.bills_useTransactionNone), findsOneWidget);
    expect(find.text(l.bills_useTransactionUse), findsNothing);
  });

  testWidgets('a bill that pays a debt asks, ticked, and the one request carries it', (
    tester,
  ) async {
    final shape = shapeWith(debt: true)..putAnswer = {'debtPaymentRecorded': true};
    final p = await bills(tester, shape, nextMonth: true);
    await correct(tester, 'Car payment');
    await p.tap(l.bills_useTransaction);

    expect(find.text(l.bills_markPaid_recordDebt('Car loan')), findsOneWidget);
    await p.tap(l.bills_useTransactionUse);

    // #127: the PUT itself takes the debt payment; no second call to the hand attach.
    expect(shape.puts.single, containsPair('recordDebtPayment', true));
    expect(shape.puts.single, contains('transactionId'));
    expect(shape.bodies, isEmpty);
    expect(find.text(l.planLink_doneBillDebt), findsOneWidget);
  });

  testWidgets('says what the server did on the loan, never the box as sent (0.8.2)', (
    tester,
  ) async {
    final shape = shapeWith(debt: true)
      ..putAnswer = {'debtPaymentRecorded': false, 'debtPaymentSkipped': 'ALREADY_LOGGED'};
    final p = await bills(tester, shape, nextMonth: true);
    await correct(tester, 'Car payment');
    await p.tap(l.bills_useTransaction);

    await p.tap(l.bills_useTransactionUse);

    expect(shape.puts.single, containsPair('recordDebtPayment', true));
    expect(shape.puts.single, isNot(contains('secondDebtPayment')));
    expect(find.text(l.planLink_doneBillAlreadyLogged), findsOneWidget);
    expect(find.text(l.planLink_doneBillDebt), findsNothing);
  });

  testWidgets('claims no debt payment when an older server says nothing (0.8.2)', (tester) async {
    final shape = shapeWith(debt: true);
    final p = await bills(tester, shape, nextMonth: true);
    await correct(tester, 'Car payment');
    await p.tap(l.bills_useTransaction);

    await p.tap(l.bills_useTransactionUse);

    expect(find.text(l.planLink_doneBillDebt), findsNothing);
    expect(find.text(l.bills_useTransactionDone), findsOneWidget);
  });

  testWidgets('the row the loan already has starts the box unticked; a tick is a second (0.8.2)', (
    tester,
  ) async {
    final shape = shapeWith(debt: true)
      ..pickerRows = [
        pick(
          'txn-a',
          payee: 'Metro Power',
          date: '2026-08-15',
          amount: '-128.3000',
          suggestedBy: 'NAME_MATCH',
          existingPayment: {'amount': '128.3000', 'date': '2026-08-15'},
        ),
      ]
      ..putAnswer = {'debtPaymentRecorded': true};
    final p = await bills(tester, shape, nextMonth: true);
    await correct(tester, 'Car payment');
    await p.tap(l.bills_useTransaction);

    final box = tester.widget<CheckboxListTile>(
      find.widgetWithText(CheckboxListTile, l.bills_markPaid_recordDebt('Car loan')),
    );
    expect(box.value, isFalse);
    expect(find.textContaining('is already logged for this debt'), findsOneWidget);

    await p.tap(l.bills_markPaid_recordDebt('Car loan'));
    await p.tap(l.bills_useTransactionUse);

    expect(shape.puts.single, containsPair('recordDebtPayment', true));
    expect(shape.puts.single, containsPair('secondDebtPayment', true));
    expect(find.text(l.planLink_doneBillDebt), findsOneWidget);
  });

  testWidgets('a payment that only may be on the loan leaves the box ticked, as everywhere else', (
    tester,
  ) async {
    final shape = shapeWith(debt: true)
      ..pickerRows = [
        pick(
          'txn-a',
          payee: 'Metro Power',
          date: '2026-08-15',
          amount: '-128.3000',
          suggestedBy: 'NAME_MATCH',
          existingPayment: {'amount': '128.3000', 'date': '2026-08-15', 'mayBe': true},
        ),
      ]
      ..putAnswer = {'debtPaymentRecorded': false, 'debtPaymentSkipped': 'ASKED'};
    final p = await bills(tester, shape, nextMonth: true);
    await correct(tester, 'Car payment');
    await p.tap(l.bills_useTransaction);

    final box = tester.widget<CheckboxListTile>(
      find.widgetWithText(CheckboxListTile, l.bills_markPaid_recordDebt('Car loan')),
    );
    expect(box.value, isTrue, reason: 'a maybe is not a fact: the server asks in Needs you');

    await p.tap(l.bills_useTransactionUse);

    expect(shape.puts.single, containsPair('recordDebtPayment', true));
    expect(shape.puts.single.containsKey('secondDebtPayment'), isFalse);
  });

  testWidgets('unticking the debt box says no out loud (0.8.2)', (tester) async {
    final shape = shapeWith(debt: true);
    final p = await bills(tester, shape, nextMonth: true);
    await correct(tester, 'Car payment');
    await p.tap(l.bills_useTransaction);

    await p.tap(l.bills_markPaid_recordDebt('Car loan'));
    await p.tap(l.bills_useTransactionUse);

    expect(shape.puts.single['recordDebtPayment'], isFalse);
  });

  testWidgets('also offered beside Paid from, on the different-amount form', (tester) async {
    final shape = shapeWith();
    final p = await bills(tester, shape);
    await correct(tester, 'Electricity');
    await p.tap(l.bills_otherAmount);

    await p.press(l.bills_useTransaction);
    expect(find.text(l.bills_useTransactionLede('Electricity')), findsOneWidget);
    await p.tap(l.bills_useTransactionUse);

    expect(find.text(l.bills_useTransactionDone), findsOneWidget);
    // Both sheets closed: the person is back on the Budget page.
    expect(find.text(l.bills_useTransactionLede('Electricity')), findsNothing);
  });

  testWidgets('a paid occurrence is not offered it', (tester) async {
    final p = await bills(tester, shapeWith());
    // Gym's three due dates come first; its fourth More is the paid 3 August one, whose
    // corrections hold no picker.
    await correct(tester, 'Gym', index: 3);
    expect(find.text(l.bills_useTransaction), findsNothing);
    expect(p.writes, isEmpty);
  });

  testWidgets('a server a release behind has no picker: the control is not offered', (
    tester,
  ) async {
    // No shape installed: the picker route answers 404, as an older server does.
    final p = await bills(tester, null);
    await correct(tester, 'Electricity');
    await p.tap(l.bills_otherAmount);
    await p.press(l.bills_useTransaction);
    expect(find.text(l.bills_useTransactionNone), findsNothing);
    // It was tried once, learned, and the correction menu no longer lists it.
    await tester.tap(find.byTooltip(l.common_cancel).last);
    await settle(tester);
    await tester.tap(find.byTooltip(l.common_cancel).last);
    await settle(tester);
    await correct(tester, 'Electricity');
    expect(find.text(l.bills_useTransaction), findsNothing);
  });

  testWidgets('a 404 not-found for the bill says so and keeps the picker offered', (tester) async {
    final shape = shapeWith()..pickerNotFound = true;
    final p = await bills(tester, shape);
    await correct(tester, 'Electricity');
    await p.tap(l.bills_useTransaction);
    expect(find.text('That could not be found. It may have been removed.'), findsOneWidget);

    await tester.tap(find.byTooltip(l.common_cancel).last);
    await settle(tester);
    await correct(tester, 'Electricity');
    expect(find.text(l.bills_useTransaction), findsOneWidget);
  });

  testWidgets('a VIEWER sees no control to link anything', (tester) async {
    final shape = shapeWith();
    final p = await bills(tester, shape, state: 'viewer', who: 'viewer');
    await correct(tester, 'Electricity');
    expect(find.text(l.bills_useTransaction, skipOffstage: false), findsNothing);
    expect(find.text(l.bills_otherAmount, skipOffstage: false), findsNothing);
    expect(shape.asked, isEmpty);
    expect(p.writes, isEmpty);
  });
}
