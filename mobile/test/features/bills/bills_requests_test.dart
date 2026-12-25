import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:flutter_test/flutter_test.dart';

import '../recorded.dart';

/// Every body Bills & income sends, against the body the real API accepted in
/// `bills.generated.json`. A builder that drifts from the API fails here before it fails a phone.
void main() {
  final recorded = Recorded('bills');
  const billsPath = '/api/bills?period=2026-08&includeInactive=true';
  const incomePath = '/api/income?period=2026-08&includeInactive=true';

  Bill bill(String state, String id) =>
      BillsPage.fromJson(recorded.answer(state, billsPath)).content.firstWhere((b) => b.id == id);

  IncomeSource income(String state, String id) =>
      IncomeList.fromJson(recorded.answer(state, incomePath)).content.firstWhere((s) => s.id == id);

  BillForm formOf(Bill b, {String? expectedAmount, String? name, CalendarDate? from}) => BillForm(
    effectiveFrom: from,
    name: name ?? b.name,
    expectedAmount: expectedAmount ?? b.expectedAmount,
    schedule: ScheduleForm.of(b.schedule),
    categoryId: b.categoryId,
    amountVaries: b.amountVaries,
    tolerance: b.tolerance ?? '',
  );

  group('occurrences', () {
    test("Mark paid sends the phone's own date, the account, and requireTransaction (#115)", () {
      final body = markPaidBody(CalendarDate.parse('2026-08-20'), paidFromAccountId: 'acc-0001');
      // The real API took this with its account; the flag is the one thing recorded before it.
      expect(
        Recorded.withoutFlags(body),
        recorded.sent('paid-from', 'PUT', '/api/bills/bil-0009/occurrences/2026-08-09'),
      );
      expect(body['requireTransaction'], isTrue);
      expect(markPaidBody(CalendarDate.parse('2026-09-01'), paidFromAccountId: 'acc-9'), {
        'status': 'PAID',
        'today': '2026-09-01',
        'paidFromAccountId': 'acc-9',
        'requireTransaction': true,
      });
    });

    test('"Use a transaction already recorded" sends the transaction alone (#115)', () {
      expect(linkPaidBody('txn-1'), {
        'status': 'PAID',
        'transactionId': 'txn-1',
        'requireTransaction': true,
      });
      // Nothing else: the amount and the date are the transaction's, and the server refuses more.
      expect(
        linkPaidBody('txn-1').keys,
        unorderedEquals(['status', 'transactionId', 'requireTransaction']),
      );
    });

    test('Skip and Mark as due send the status alone, with no version', () {
      expect(
        statusBody(OccurrenceStatus.skipped),
        recorded.sent('paid-other', 'PUT', '/api/bills/bil-0004/occurrences/2026-08-25'),
      );
      expect(
        statusBody(OccurrenceStatus.due),
        recorded.sent('skipped', 'PUT', '/api/bills/bil-0001/occurrences/2026-08-01'),
      );
    });

    test('a different amount sends the figure and the date, trimmed', () {
      final body = paidBody(actualAmount: ' 14.50 ', paidDate: CalendarDate.parse('2026-08-20'));
      expect(
        Recorded.withoutFlags(body),
        recorded.sent('paid', 'PUT', '/api/bills/bil-0005/occurrences/2026-08-17'),
      );
      expect(body['requireTransaction'], isTrue);
      expect(
        Recorded.withoutFlags(
          paidBody(actualAmount: '25', paidDate: CalendarDate.parse('2026-08-20')),
        ),
        recorded.sent('forgotten', 'PUT', '/api/bills/bil-0008/occurrences/2026-08-20'),
      );
    });

    test('an empty amount is left out, not sent as zero', () {
      expect(paidBody(actualAmount: '  '), {'status': 'PAID', 'requireTransaction': true});
    });
  });

  group('bills', () {
    test('adding sends the kind and only its parameters', () {
      final body = createBillBody(
        const BillForm(
          name: ' Water ',
          expectedAmount: '38.50',
          schedule: ScheduleForm(dayOfMonth: 22, dayOfWeek: DayOfWeek.monday),
        ),
      );
      expect(body, recorded.sent('recorded', 'POST', '/api/bills'));
    });

    test('changing the kind clears what the new kind does not use', () {
      final weekly = const ScheduleForm(dayOfMonth: 22).withKind(ScheduleKind.weekly);
      expect(weekly.dayOfMonth, isNull);
      expect(weekly.missing, {ScheduleParameter.dayOfWeek});
      expect(scheduleBody(weekly), {'kind': 'WEEKLY'});
      final yearly = const ScheduleForm(dayOfMonth: 1).withKind(ScheduleKind.yearly);
      expect(yearly.dayOfMonth, 1, reason: 'a yearly bill keeps its day');
      expect(yearly.missing, {ScheduleParameter.month});
    });

    test('a varying amount and its tolerance travel together', () {
      final body = createBillBody(
        const BillForm(
          name: 'Gas',
          expectedAmount: '80',
          schedule: ScheduleForm(dayOfMonth: 3),
          amountVaries: true,
          tolerance: ' 15 ',
        ),
      );
      expect(body['amountVaries'], true);
      expect(body['tolerance'], '15');
      expect(
        createBillBody(
          const BillForm(
            name: 'Gas',
            expectedAmount: '80',
            schedule: ScheduleForm(dayOfMonth: 3),
            tolerance: '15',
          ),
        ).containsKey('tolerance'),
        isFalse,
      );
    });

    test('an edit sends the version and only what changed', () {
      final phone = bill('bill-added', 'bil-0002');
      expect(
        billPatch(
          phone,
          formOf(phone, expectedAmount: '48', from: CalendarDate.parse('2026-07-01')),
        ),
        recorded.sent('bill-added', 'PATCH', '/api/bills/bil-0002'),
      );
    });

    test('the same figure typed differently is no change', () {
      final phone = bill('plans', 'bil-0002');
      final patch = billPatch(phone, formOf(phone, expectedAmount: '45.00'));
      expect(patchIsEmpty(patch), isTrue);
    });

    test('turning the variation off sends the flag alone', () {
      final electricity = bill('plans', 'bil-0003');
      expect(electricity.amountVaries, isTrue);
      final patch = billPatch(
        electricity,
        BillForm(
          name: electricity.name,
          expectedAmount: electricity.expectedAmount,
          schedule: ScheduleForm.of(electricity.schedule),
          categoryId: electricity.categoryId,
          tolerance: electricity.tolerance ?? '',
        ),
      );
      expect(patch, {'version': electricity.version, 'amountVaries': false});
    });

    test('clearing the category sends null, which the server reads as "clear"', () {
      final rent = bill('plans', 'bil-0001');
      expect(rent.categoryId, isNotNull);
      final patch = billPatch(
        rent,
        BillForm(
          name: rent.name,
          expectedAmount: rent.expectedAmount,
          schedule: ScheduleForm.of(rent.schedule),
        ),
      );
      expect(patch, {'version': rent.version, 'categoryId': null});
    });

    test('a start date is sent, set and cleared, except for a fortnightly bill', () {
      final start = CalendarDate.parse('2026-12-05');
      const monthly = ScheduleForm(dayOfMonth: 5);
      expect(
        createBillBody(
          BillForm(name: 'Gym', expectedAmount: '50', schedule: monthly, startDate: start),
        )['startDate'],
        '2026-12-05',
      );
      final fortnightly = createBillBody(
        BillForm(
          name: 'Childcare',
          expectedAmount: '90',
          schedule: ScheduleForm(
            kind: ScheduleKind.fortnightly,
            dayOfWeek: DayOfWeek.thursday,
            anchorDate: CalendarDate.parse('2026-12-24'),
          ),
          startDate: start,
        ),
      );
      expect(
        fortnightly.containsKey('startDate'),
        isFalse,
        reason: 'its first payment is its start',
      );

      final rent = bill('plans', 'bil-0001');
      BillForm withStart(CalendarDate? date) => BillForm(
        name: rent.name,
        expectedAmount: rent.expectedAmount,
        schedule: ScheduleForm.of(rent.schedule),
        categoryId: rent.categoryId,
        startDate: date,
      );
      expect(billPatch(rent, withStart(start)), {
        'version': rent.version,
        'startDate': '2026-12-05',
      });
      expect(patchIsEmpty(billPatch(rent, withStart(null))), isTrue);
    });

    test('an end date is sent, moved and removed, and never dropped by an edit (#85)', () {
      final end = CalendarDate.parse('2027-06-30');
      const monthly = ScheduleForm(dayOfMonth: 5);
      expect(
        createBillBody(
          BillForm(name: 'Gym', expectedAmount: '50', schedule: monthly, endDate: end),
        )['endDate'],
        '2027-06-30',
      );
      final once = createBillBody(
        BillForm(
          name: 'Passport',
          expectedAmount: '90',
          schedule: ScheduleForm(
            kind: ScheduleKind.oneTime,
            anchorDate: CalendarDate.parse('2027-02-01'),
          ),
          endDate: end,
        ),
      );
      expect(once.containsKey('endDate'), isFalse, reason: 'its date is its end');

      final rent = bill('plans', 'bil-0001');
      expect(rent.endDate, isNull, reason: 'an existing bill has none');
      expect(rent.ended, isFalse);
      BillForm withEnd(Bill b, CalendarDate? date) => BillForm(
        name: b.name,
        expectedAmount: b.expectedAmount,
        schedule: ScheduleForm.of(b.schedule),
        categoryId: b.categoryId,
        startDate: b.startDate,
        endDate: date,
      );
      expect(billPatch(rent, withEnd(rent, end)), {
        'version': rent.version,
        'endDate': '2027-06-30',
      });

      final ending = Bill.fromJson({
        ...recorded.answer('plans', billsPath).objects('content').first,
        'endDate': '2027-06-30',
        'ended': false,
      });
      expect(ending.endDate, end);
      // The sheet starts from the bill's own end, so a rename sends nothing about it.
      expect(billPatch(ending, withEnd(ending, end)).containsKey('endDate'), isFalse);
      expect(billPatch(ending, withEnd(ending, null)), {
        'version': ending.version,
        'endDate': null,
      });
    });

    test("a bill's Paid from is sent, set and cleared, and Mark paid uses it first", () {
      const monthly = ScheduleForm(dayOfMonth: 5);
      expect(
        createBillBody(
          const BillForm(
            name: 'Netflix',
            expectedAmount: '15',
            schedule: monthly,
            paidFromAccountId: 'amex',
          ),
        )['paidFromAccountId'],
        'amex',
      );
      final rent = bill('plans', 'bil-0001');
      BillForm paidFrom(String? id) => BillForm(
        name: rent.name,
        expectedAmount: rent.expectedAmount,
        schedule: ScheduleForm.of(rent.schedule),
        categoryId: rent.categoryId,
        paidFromAccountId: id,
      );
      expect(billPatch(rent, paidFrom('amex')), {
        'version': rent.version,
        'paidFromAccountId': 'amex',
      });
      expect(patchIsEmpty(billPatch(rent, paidFrom(null))), isTrue);

      expect(rent.markPaidAccount('checking'), 'checking', reason: 'no account of its own');
      final onAmex = Bill.fromJson({
        ...recorded.answer('plans', billsPath).objects('content').first,
        'paidFromAccountId': 'amex',
        'paidFromAccountName': 'AMEX',
      });
      expect(onAmex.markPaidAccount('checking'), 'amex');
      final archived = Bill.fromJson({
        ...recorded.answer('plans', billsPath).objects('content').first,
        'paidFromAccountId': 'amex',
        'paidFromAccountName': 'AMEX',
        'paidFromAccountArchived': true,
      });
      expect(archived.markPaidAccount('checking'), isNull, reason: 'ask for another');
    });

    test('a bill that pays off a debt creates it from the bill, or links one by id', () {
      final created = createBillBody(
        BillForm(
          name: 'Car payment',
          expectedAmount: '342',
          schedule: const ScheduleForm(dayOfMonth: 5),
          debt: BillDebtForm.create(
            name: ' Car loan ',
            type: 'CAR_LOAN',
            balance: ' 18400 ',
            balanceDate: CalendarDate.parse('2026-11-29'),
            apr: '6.4',
          ),
        ),
      );
      expect(created['paysOffDebt'], {
        'create': {
          'name': 'Car loan',
          'type': 'CAR_LOAN',
          'balance': '18400',
          'balanceDate': '2026-11-29',
          'apr': '6.4',
        },
      });
      final rent = bill('plans', 'bil-0001');
      final linked = billPatch(
        rent,
        BillForm(
          name: rent.name,
          expectedAmount: rent.expectedAmount,
          schedule: ScheduleForm.of(rent.schedule),
          categoryId: rent.categoryId,
          debt: const BillDebtForm.link('deb-1'),
        ),
      );
      expect(linked, {
        'version': rent.version,
        'paysOffDebt': {'debtId': 'deb-1'},
      });
    });

    test('retiring and restoring send the version and the flag', () {
      expect(
        activePatch(bill('bill-edited', 'bil-0005').version, active: false),
        recorded.sent('bill-edited', 'PATCH', '/api/bills/bil-0005'),
      );
      expect(
        activePatch(bill('bill-retired', 'bil-0009').version, active: true),
        recorded.sent('bill-retired', 'PATCH', '/api/bills/bil-0009'),
      );
    });
  });

  group('income', () {
    test('adding a weekly source sends its weekday and nothing else', () {
      final body = createIncomeBody(
        const IncomeForm(
          name: 'Tutoring',
          amount: '60',
          schedule: ScheduleForm(kind: ScheduleKind.weekly, dayOfWeek: DayOfWeek.saturday),
        ),
      );
      expect(body, recorded.sent('bill-deleted', 'POST', '/api/income'));
    });

    test('a pay change sends the version and the terms, from the next paycheck: today', () {
      final tutoring = income('income-added', 'inc-0004');
      final patch = incomePatch(
        tutoring,
        IncomeForm(
          name: tutoring.name,
          amount: '65',
          schedule: ScheduleForm.of(tutoring.schedule),
          accountId: tutoring.accountId,
        ),
        CalendarDate(2026, 8, 20),
      );
      expect(patch, recorded.sent('income-added', 'PATCH', '/api/income/inc-0004'));
    });

    test('a pay change from a chosen date carries that date', () {
      final tutoring = income('income-added', 'inc-0004');
      final patch = incomePatch(
        tutoring,
        IncomeForm(
          name: tutoring.name,
          amount: '65',
          effectiveFrom: CalendarDate(2026, 9, 1),
          schedule: ScheduleForm.of(tutoring.schedule),
          accountId: tutoring.accountId,
        ),
        CalendarDate(2026, 8, 20),
      );
      expect(patch['effectiveFrom'], '2026-09-01');
    });

    test('hourly pay is the rate and hours alone, and 20 hours is 20.00 hours', () {
      final tutoring = income('income-added', 'inc-0004');
      final form = IncomeForm(
        name: tutoring.name,
        amount: '60',
        hourly: true,
        hourlyRate: '18.50',
        minHours: '20',
        maxHours: '40',
        schedule: ScheduleForm.of(tutoring.schedule),
      );
      expect(payTermsBody(form), {
        'payKind': 'HOURLY',
        'hourlyRate': '18.50',
        'minHours': '20',
        'maxHours': '40',
      });
      final hourly = IncomeSource.fromJson({
        ...recorded.answer('income-added', incomePath).objects('content').last,
        'payKind': 'HOURLY',
        'hourlyRate': '18.5000',
        'minHours': '20.00',
        'maxHours': '40.00',
      });
      expect(payTermsChanged(hourly, form), isFalse);
    });

    test('marking a paycheck received sends what arrived and no version', () {
      expect(
        Recorded.withoutFlags(receiveBody('1812.40')),
        recorded.sent('unmapped', 'PUT', '/api/income/inc-0001/paychecks/2026-08-14'),
      );
      expect(receiveBody('1812.40')['requireDeposit'], isTrue);
    });

    test('a receipt records the deposit or leaves it out, and always asks for one (#87, #115)', () {
      expect(receiveBody('1812.40', recordDeposit: true), {
        'receivedAmount': '1812.40',
        'recordDeposit': true,
        'requireDeposit': true,
      });
      expect(receiveBody('1812.40'), {'receivedAmount': '1812.40', 'requireDeposit': true});
    });

    test('"Use a deposit already recorded" sends the transaction alone (#115)', () {
      expect(linkDepositBody('txn-9'), {'transactionId': 'txn-9', 'requireDeposit': true});
    });

    test('a paycheck from an older server reads as nothing recorded, nothing linked', () {
      final old = Paycheck.fromJson({
        'incomeSourceId': 'inc-0001',
        'payDate': '2026-08-14',
        'plannedAmount': '1850.0000',
        'received': true,
        'receivedAmount': '1850.0000',
      });
      expect(old.recordedTransaction, isFalse);
      expect(old.transactionId, isNull);
      expect(old.linkedElsewhere, isFalse);
      expect(old.receivedWithoutDeposit, isFalse);
    });

    test('a paycheck received with no deposit says so (#116)', () {
      final bare = Paycheck.fromJson({
        'incomeSourceId': 'inc-0001',
        'payDate': '2026-08-14',
        'plannedAmount': '1850.0000',
        'received': true,
        'receivedAmount': '1850.0000',
        'receivedWithoutDeposit': true,
      });
      expect(bare.receivedWithoutDeposit, isTrue);
    });

    test('a received paycheck linked to a deposit it did not record is linkedElsewhere', () {
      Paycheck with_({required bool recorded, String? txn = 'txn-1', bool received = true}) =>
          Paycheck.fromJson({
            'incomeSourceId': 'inc-0001',
            'payDate': '2026-08-14',
            'plannedAmount': '1850.0000',
            'received': received,
            'transactionId': txn,
            'recordedTransaction': recorded,
          });
      expect(with_(recorded: false).linkedElsewhere, isTrue);
      expect(with_(recorded: true).linkedElsewhere, isFalse);
      expect(with_(recorded: false, txn: null).linkedElsewhere, isFalse);
      expect(with_(recorded: false, received: false).linkedElsewhere, isFalse);
    });

    test('retiring with its last day, and restoring', () {
      expect(
        retireIncomePatch(income('income-edited', 'inc-0002').version, CalendarDate(2026, 8, 1)),
        recorded.sent('income-edited', 'PATCH', '/api/income/inc-0002'),
      );
      expect(
        activePatch(income('income-retired', 'inc-0003').version, active: true),
        recorded.sent('income-retired', 'PATCH', '/api/income/inc-0003'),
      );
    });

    test('a fortnightly source needs its anchor date', () {
      final salary = income('plans', 'inc-0001');
      expect(salary.schedule.kind, ScheduleKind.fortnightly);
      final cleared = ScheduleForm.of(salary.schedule).withKind(ScheduleKind.monthly);
      expect(scheduleBody(cleared).containsKey('anchorDate'), isFalse);
    });
  });
}
