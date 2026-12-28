import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/bills_month.dart';
import 'package:flutter_test/flutter_test.dart';

/// The month as rows (bills-and-income.md, *Redesign (A)*): the same cases as the web's
/// `bills-month.spec.ts`, so the two clients order and count one way.
void main() {
  CalendarDate day(String iso) => CalendarDate.parse(iso);

  BillOccurrence occurrence({
    String dueDate = '2026-08-15',
    OccurrenceStatus status = OccurrenceStatus.due,
    bool overdue = false,
    String? paidDate,
  }) => BillOccurrence(
    billId: 'b',
    dueDate: day(dueDate),
    expectedAmount: '10.0000',
    status: status,
    statusSource: 'MANUAL',
    recorded: false,
    overdue: overdue,
    surprising: false,
    paidDate: paidDate == null ? null : day(paidDate),
  );

  Bill bill(
    String name,
    List<BillOccurrence> occurrences, {
    ScheduleKind kind = ScheduleKind.monthly,
  }) => Bill(
    id: name,
    name: name,
    expectedAmount: '10.0000',
    currency: 'USD',
    schedule: Schedule(kind: kind, dayOfMonth: 15),
    amountVaries: false,
    active: true,
    occurrences: occurrences,
    mappings: const [],
    version: 0,
  );

  Paycheck paycheck(String payDate, {required bool received}) => Paycheck(
    incomeSourceId: 's',
    payDate: day(payDate),
    plannedAmount: '100.0000',
    receivedAmount: received ? '100.0000' : null,
    received: received,
  );

  IncomeSource source(String name, List<Paycheck> paychecks) => IncomeSource(
    id: name,
    name: name,
    amount: '100.0000',
    currency: 'USD',
    schedule: const Schedule(kind: ScheduleKind.monthly, dayOfMonth: 5),
    sourceOfTruth: 'MANUAL',
    active: true,
    dates: const [],
    expectedForPeriod: '100.0000',
    version: 0,
    paychecks: paychecks,
  );

  group('the month as rows (bills-and-income.md, Redesign A)', () {
    test('orders what is still to pay overdue first, then by date, then by name', () {
      final rows = stillToPay([
        bill('Later', [occurrence(dueDate: '2026-08-20')]),
        bill('Late', [occurrence(dueDate: '2026-08-05', overdue: true)]),
        bill('Latest', [occurrence(dueDate: '2026-08-02', overdue: true)]),
        bill('Beta', [occurrence(dueDate: '2026-08-10')]),
        bill('Alpha', [
          occurrence(dueDate: '2026-08-10'),
          occurrence(status: OccurrenceStatus.paid),
        ]),
      ]);

      expect(rows.map((row) => row.bill.name), ['Latest', 'Late', 'Alpha', 'Beta', 'Later']);
    });

    test('puts the latest payment first, by paid date, else due date', () {
      final rows = paidRows([
        bill('Water', [occurrence(status: OccurrenceStatus.paid, paidDate: '2026-08-01')]),
        bill('Gym', [occurrence(status: OccurrenceStatus.paid, dueDate: '2026-08-09')]),
        bill('Power', [occurrence(status: OccurrenceStatus.paid, paidDate: '2026-08-12')]),
      ]);

      expect(rows.map((row) => row.bill.name), ['Power', 'Gym', 'Water']);
    });

    test('counts paid and due, and leaves skipped out of both numbers', () {
      final counts = billCounts([
        bill('Cleaner', [
          occurrence(status: OccurrenceStatus.paid),
          occurrence(status: OccurrenceStatus.paid),
          occurrence(),
          occurrence(status: OccurrenceStatus.skipped),
        ]),
        bill('Vet', []),
      ]);

      expect(counts, (paid: 2, count: 3));
    });

    test('lists skipped by date, and bills with nothing in the month', () {
      final bills = [
        bill('Gym', [occurrence(status: OccurrenceStatus.skipped, dueDate: '2026-08-20')]),
        bill('Rent', [occurrence(status: OccurrenceStatus.skipped, dueDate: '2026-08-01')]),
        bill('Vet', [], kind: ScheduleKind.irregular),
      ];

      expect(skippedRows(bills).map((row) => row.bill.name), ['Rent', 'Gym']);
      expect(notDueBills(bills).map((one) => one.name), ['Vet']);
      expect(hasNoSetDate(bills[2]), isTrue);
      expect(hasNoSetDate(bills[0]), isFalse);
    });

    test('a one-time bill with no date has no set date; with one, it has', () {
      expect(hasNoSetDate(bill('Repair', [], kind: ScheduleKind.oneTime)), isTrue);
      final dated = Bill(
        id: 'r',
        name: 'Registration',
        expectedAmount: '90.0000',
        currency: 'USD',
        schedule: Schedule(kind: ScheduleKind.oneTime, anchorDate: day('2026-10-01')),
        amountVaries: false,
        active: true,
        occurrences: const [],
        mappings: const [],
        version: 0,
      );
      expect(hasNoSetDate(dated), isFalse);
    });

    test('counts paychecks received over every source, and lists them by date', () {
      final sources = [
        source('Salary', [
          paycheck('2026-08-19', received: false),
          paycheck('2026-08-05', received: true),
        ]),
        source('Bonus', [paycheck('2026-08-05', received: false)]),
      ];

      expect(paycheckCounts(sources), (received: 1, count: 3));
      expect(paycheckRows(sources).map((row) => '${row.source.name} ${row.paycheck.payDate.iso}'), [
        'Bonus 2026-08-05',
        'Salary 2026-08-05',
        'Salary 2026-08-19',
      ]);
    });

    test('says how late and how near by the calendar', () {
      expect(daysLate(day('2026-08-05'), day('2026-08-15')), 10);
      expect(daysLate(day('2026-08-15'), day('2026-08-15')), 1);
      expect(nearDay(day('2026-08-15'), day('2026-08-15')), NearDay.today);
      expect(nearDay(day('2026-08-16'), day('2026-08-15')), NearDay.tomorrow);
      expect(nearDay(day('2026-09-01'), day('2026-08-15')), NearDay.date);
    });

    test('counts days across a month end and a daylight-saving change the same', () {
      expect(daysLate(day('2026-10-30'), day('2026-11-02')), 3);
      expect(daysLate(day('2026-03-07'), day('2026-03-09')), 2);
    });

    test('reads zero from the digits, never from a parse', () {
      expect(isZeroAmount('0.0000'), isTrue);
      expect(isZeroAmount('0'), isTrue);
      expect(isZeroAmount('-0.00'), isTrue);
      expect(isZeroAmount('186.0000'), isFalse);
      expect(isZeroAmount('0.0100'), isFalse);
    });

    test(
      'picks the questions about a bill still to pay, by bill and date, in the server order',
      () {
        BillAsk ask(String id, List<(String, String?)> choices) => BillAsk.fromJson({
          'id': id,
          'reason': 'OUT_OF_RANGE',
          'transactionId': 't-$id',
          'date': '2026-08-16',
          'amount': '10.0000',
          'payeeName': 'X',
          'accountName': 'A',
          'choices': [
            for (final (billId, dueDate) in choices)
              {
                'billId': billId,
                'billName': billId,
                'dueDate': dueDate,
                'low': '1.0000',
                'high': '1.0000',
                'amountVaries': false,
              },
          ],
        }, 'USD');
        final due = {dueKey('b1', day('2026-08-15')), dueKey('b2', day('2026-08-07'))};

        expect(
          asksAbout([
            ask('q1', [('b2', '2026-08-07')]),
            ask('q2', [('b1', '2026-07-15')]),
            ask('q3', [('b1', null)]),
            ask('q4', [('b9', '2026-08-01'), ('b1', '2026-08-15')]),
          ], due).map((a) => a.id),
          ['q1', 'q4'],
        );
      },
    );
  });
}
