import { Bill, BillOccurrence, IncomeSource, Paycheck } from './bills.models';
import {
  asksAbout,
  billCounts,
  daysLate,
  hasNoSetDate,
  isZeroAmount,
  nearDay,
  noSetDateBills,
  notDueBills,
  notDueDatedBills,
  paidRows,
  paycheckCounts,
  paycheckRows,
  skippedRows,
  stillToPay,
} from './bills-month';

const occurrence = (overrides: Partial<BillOccurrence>): BillOccurrence => ({
  billId: 'b',
  dueDate: '2026-08-15',
  expectedAmount: '10.0000',
  status: 'DUE',
  actualAmount: null,
  paidDate: null,
  transactionId: null,
  statusSource: 'MANUAL',
  recorded: false,
  overdue: false,
  surprising: false,
  version: null,
  ...overrides,
});

const bill = (name: string, occurrences: BillOccurrence[], kind = 'MONTHLY'): Bill =>
  ({
    id: name,
    name,
    schedule: { kind, dayOfMonth: 15, month: null, dayOfWeek: null, anchorDate: null },
    occurrences,
  }) as unknown as Bill;

const paycheck = (payDate: string, received: boolean): Paycheck => ({
  incomeSourceId: 's',
  payDate,
  plannedAmount: '100.0000',
  receivedAmount: received ? '100.0000' : null,
  currency: 'USD',
  transactionId: null,
  received,
});

const source = (name: string, paychecks: Paycheck[]): IncomeSource =>
  ({ id: name, name, paychecks }) as unknown as IncomeSource;

describe('the month as rows (bills-and-income.md, Redesign A)', () => {
  it('orders what is still to pay overdue first, then by date, then by name', () => {
    const rows = stillToPay([
      bill('Later', [occurrence({ dueDate: '2026-08-20' })]),
      bill('Late', [occurrence({ dueDate: '2026-08-05', overdue: true })]),
      bill('Latest', [occurrence({ dueDate: '2026-08-02', overdue: true })]),
      bill('Beta', [occurrence({ dueDate: '2026-08-10' })]),
      bill('Alpha', [occurrence({ dueDate: '2026-08-10' }), occurrence({ status: 'PAID' })]),
    ]);

    expect(rows.map((row) => row.bill.name)).toEqual(['Latest', 'Late', 'Alpha', 'Beta', 'Later']);
  });

  it('puts the latest payment first, by paid date, else due date', () => {
    const rows = paidRows([
      bill('Water', [occurrence({ status: 'PAID', paidDate: '2026-08-01' })]),
      bill('Gym', [occurrence({ status: 'PAID', paidDate: null, dueDate: '2026-08-09' })]),
      bill('Power', [occurrence({ status: 'PAID', paidDate: '2026-08-12' })]),
    ]);

    expect(rows.map((row) => row.bill.name)).toEqual(['Power', 'Gym', 'Water']);
  });

  it('counts paid and due, and leaves skipped out of both numbers', () => {
    const counts = billCounts([
      bill('Cleaner', [
        occurrence({ status: 'PAID' }),
        occurrence({ status: 'PAID' }),
        occurrence({ status: 'DUE' }),
        occurrence({ status: 'SKIPPED' }),
      ]),
      bill('Vet', []),
    ]);

    expect(counts).toEqual({ paid: 2, count: 3 });
  });

  it('lists skipped by date, and bills with nothing in the month', () => {
    const bills = [
      bill('Gym', [occurrence({ status: 'SKIPPED', dueDate: '2026-08-20' })]),
      bill('Rent', [occurrence({ status: 'SKIPPED', dueDate: '2026-08-01' })]),
      bill('Vet', [], 'IRREGULAR'),
    ];

    expect(skippedRows(bills).map((row) => row.bill.name)).toEqual(['Rent', 'Gym']);
    expect(notDueBills(bills).map((one) => one.name)).toEqual(['Vet']);
    expect(hasNoSetDate(bills[2])).toBe(true);
    expect(hasNoSetDate(bills[0])).toBe(false);
  });

  it('lists an irregular bill with the bills to pay until it is paid, and the rest as not due (#210)', () => {
    const bills = [
      bill('Insurance', [], 'YEARLY'),
      bill('Vet', [], 'IRREGULAR'),
      bill('Dentist', [occurrence({ status: 'PAID', dueDate: '2026-08-03' })], 'IRREGULAR'),
      bill('Water', [], 'EVERY_N_MONTHS'),
    ];

    expect(noSetDateBills(bills).map((one) => one.name)).toEqual(['Vet']);
    expect(notDueDatedBills(bills).map((one) => one.name)).toEqual(['Insurance', 'Water']);
    // Paid this month: a Paid row like any other, and never also waiting to be paid.
    expect(paidRows(bills).map((row) => row.bill.name)).toEqual(['Dentist']);
    // Still to pay's rows and count are the dated ones alone: an irregular bill counts nothing.
    expect(stillToPay(bills)).toEqual([]);
    expect(billCounts(bills)).toEqual({ paid: 1, count: 1 });
  });

  it('counts paychecks received over every source, and lists them by date', () => {
    const sources = [
      source('Salary', [paycheck('2026-08-19', false), paycheck('2026-08-05', true)]),
      source('Bonus', [paycheck('2026-08-05', false)]),
    ];

    expect(paycheckCounts(sources)).toEqual({ received: 1, count: 3 });
    expect(
      paycheckRows(sources).map((row) => `${row.source.name} ${row.paycheck.payDate}`),
    ).toEqual(['Bonus 2026-08-05', 'Salary 2026-08-05', 'Salary 2026-08-19']);
  });

  it('says how late and how near by the calendar', () => {
    expect(daysLate('2026-08-05', '2026-08-15')).toBe(10);
    expect(daysLate('2026-08-15', '2026-08-15')).toBe(1);
    expect(nearDay('2026-08-15', '2026-08-15')).toBe('today');
    expect(nearDay('2026-08-16', '2026-08-15')).toBe('tomorrow');
    expect(nearDay('2026-09-01', '2026-08-15')).toBe('date');
  });

  it('reads zero from the digits, never from a parse', () => {
    expect(isZeroAmount('0.0000')).toBe(true);
    expect(isZeroAmount('0')).toBe(true);
    expect(isZeroAmount('-0.00')).toBe(true);
    expect(isZeroAmount('186.0000')).toBe(false);
    expect(isZeroAmount('0.0100')).toBe(false);
  });

  it('picks the questions about a bill still to pay, by bill and date, in the server’s order', () => {
    const ask = (id: string, billId: string, dueDate: string | null) => ({
      id,
      choices: [{ billId, dueDate }],
    });
    const due = new Set(['b1:2026-08-15', 'b2:2026-08-07']);

    expect(
      asksAbout(
        [
          ask('q1', 'b2', '2026-08-07'),
          ask('q2', 'b1', '2026-07-15'),
          ask('q3', 'b1', null),
          {
            id: 'q4',
            choices: [
              { billId: 'b9', dueDate: '2026-08-01' },
              { billId: 'b1', dueDate: '2026-08-15' },
            ],
          },
        ],
        due,
      ).map((one) => one.id),
    ).toEqual(['q1', 'q4']);
  });
});
