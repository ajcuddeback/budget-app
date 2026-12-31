import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { NonNullableFormBuilder } from '@angular/forms';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  BillFormValue,
  IncomeFormValue,
  ScheduleFormValue,
  buildBillCreate,
  buildBillPatch,
  buildIncomeCreate,
  buildIncomePatch,
  buildLinkRecord,
  buildMarkPaidRecord,
  payTermsChanged,
  buildPaidRecord,
  buildScheduleRequest,
  clearUnusedParameters,
  firstDateIsStart,
  markPaidAccount,
  patchIsEmpty,
  scheduleFormFrom,
} from './bill-patch';
import {
  Bill,
  BillOccurrence,
  IncomeSource,
  isNegative,
  occurrenceStatusKey,
  sourceOfTruthKey,
  statusSourceKey,
} from './bills.models';
import { BillsService } from './bills.service';
import { IncomeService } from './income.service';
import { applyScheduleKind, buildScheduleGroup } from './schedule-form';
import { scheduleSaid } from './schedule-text';
import {
  SCHEDULE_KINDS,
  Schedule,
  isoWeekday,
  nextEveryFewMonths,
  scheduleKindKey,
  weekdayOf,
} from './schedule.models';
import { PeriodSummaryService } from './summary.service';

const MONTHLY: Schedule = {
  kind: 'MONTHLY',
  dayOfMonth: 15,
  month: null,
  dayOfWeek: null,
  anchorDate: null,
};

const RENT: Bill = {
  id: 'b1',
  name: 'Rent',
  categoryId: 'c3',
  categoryName: 'Housing',
  categoryParentName: null,
  expectedAmount: '1200.0000',
  currency: 'GBP',
  schedule: MONTHLY,
  amountVaries: false,
  tolerance: null,
  active: true,
  occurrences: [],
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 1,
};

const OCCURRENCE: BillOccurrence = {
  billId: 'b1',
  dueDate: '2026-08-15',
  expectedAmount: '1200.0000',
  status: 'DUE',
  actualAmount: null,
  paidDate: null,
  transactionId: null,
  statusSource: 'MANUAL',
  recorded: false,
  overdue: false,
  surprising: false,
  version: null,
};

const TODAY = '2026-08-20';

const SALARY: IncomeSource = {
  id: 'i1',
  name: 'Salary',
  amount: '2400.0000',
  currency: 'GBP',
  payKind: 'FIXED',
  hourlyRate: null,
  minHours: null,
  maxHours: null,
  maxAmount: null,
  schedule: MONTHLY,
  accountId: 'a1',
  accountName: 'Everyday',
  sourceOfTruth: 'MANUAL_ESTIMATE',
  active: true,
  startDate: null,
  endDate: null,
  dates: ['2026-08-15'],
  paychecks: [
    {
      incomeSourceId: 'i1',
      payDate: '2026-08-15',
      plannedAmount: '2400.0000',
      receivedAmount: null,
      currency: 'GBP',
      transactionId: null,
      received: false,
    },
  ],
  expectedForPeriod: '2400.0000',
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 2,
};

const schedule = (overrides: Partial<ScheduleFormValue> = {}): ScheduleFormValue => ({
  kind: 'MONTHLY',
  dayOfMonth: '15',
  month: '',
  dayOfWeek: '',
  anchorDate: '',
  ...overrides,
});

const billForm = (overrides: Partial<BillFormValue> = {}): BillFormValue => ({
  name: 'Rent',
  expectedAmount: '1200',
  categoryId: 'c3',
  amountVaries: false,
  tolerance: '',
  schedule: schedule(),
  startDate: '',
  paidFromAccountId: '',
  ...overrides,
});

const incomeForm = (overrides: Partial<IncomeFormValue> = {}): IncomeFormValue => ({
  name: 'Salary',
  payKind: 'FIXED',
  amount: '2400',
  hourlyRate: '',
  minHours: '',
  maxHours: '',
  startDate: '',
  changeFrom: 'next',
  effectiveFrom: '',
  accountId: 'a1',
  schedule: schedule(),
  ...overrides,
});

describe('buildScheduleRequest', () => {
  it('sends a monthly schedule as a day of the month and nothing else', () => {
    expect(buildScheduleRequest(schedule())).toEqual({ kind: 'MONTHLY', dayOfMonth: 15 });
  });

  it('sends a yearly schedule as a month and a day', () => {
    expect(buildScheduleRequest(schedule({ kind: 'YEARLY', month: '4', dayOfMonth: '6' }))).toEqual(
      { kind: 'YEARLY', month: 4, dayOfMonth: 6 },
    );
  });

  it('sends a fortnightly schedule as a weekday and the date to count from', () => {
    expect(
      buildScheduleRequest(
        schedule({ kind: 'FORTNIGHTLY', dayOfWeek: 'WEDNESDAY', anchorDate: '2026-08-05' }),
      ),
    ).toEqual({ kind: 'FORTNIGHTLY', dayOfWeek: 'WEDNESDAY', anchorDate: '2026-08-05' });
  });

  it('never sends a parameter the kind has no use for', () => {
    // The server refuses one rather than ignoring it, because ignoring it loses an edit. A form
    // that left a day of the month behind would be a 400 with nothing on screen to explain it.
    const stale = schedule({ kind: 'WEEKLY', dayOfMonth: '15', dayOfWeek: 'FRIDAY' });

    expect(buildScheduleRequest(stale)).toEqual({ kind: 'WEEKLY', dayOfWeek: 'FRIDAY' });
  });

  it('sends nothing but the kind for an irregular bill', () => {
    expect(buildScheduleRequest(schedule({ kind: 'IRREGULAR' }))).toEqual({ kind: 'IRREGULAR' });
  });

  it('omits a parameter nobody has filled in rather than sending a blank one', () => {
    expect(buildScheduleRequest(schedule({ dayOfMonth: '' }))).toEqual({ kind: 'MONTHLY' });
  });
});

describe('clearUnusedParameters', () => {
  it('empties the fields that stopped applying when the kind changes', () => {
    const now = clearUnusedParameters(schedule({ dayOfMonth: '15' }), 'WEEKLY');

    expect(now).toEqual({
      kind: 'WEEKLY',
      dayOfMonth: '',
      month: '',
      dayOfWeek: '',
      anchorDate: '',
      everyMonths: '',
    });
  });

  it('starts every few months at a quarter and keeps the date it counts from', () => {
    const now = clearUnusedParameters(
      schedule({ kind: 'FORTNIGHTLY', dayOfWeek: 'MONDAY', anchorDate: '2027-03-04' }),
      'EVERY_N_MONTHS',
    );

    expect(now).toEqual({
      kind: 'EVERY_N_MONTHS',
      dayOfMonth: '',
      month: '',
      dayOfWeek: '',
      anchorDate: '2027-03-04',
      everyMonths: '3',
    });
    expect(clearUnusedParameters({ ...now, everyMonths: '6' }, 'EVERY_N_MONTHS').everyMonths).toBe(
      '6',
    );
  });

  it('keeps the ones that still apply', () => {
    const yearly = schedule({ kind: 'YEARLY', month: '4', dayOfMonth: '6' });

    expect(clearUnusedParameters(yearly, 'MONTHLY')).toMatchObject({
      dayOfMonth: '6',
      month: '',
    });
  });
});

describe('weekdayOf', () => {
  it('names the weekday a first payment falls on', () => {
    expect(weekdayOf('2026-12-24')).toBe('THURSDAY');
    expect(weekdayOf('2026-11-30')).toBe('MONDAY');
    expect(weekdayOf('2026-11-29')).toBe('SUNDAY');
    expect(weekdayOf('')).toBeNull();
  });
});

describe('the schedule form group', () => {
  function group() {
    TestBed.configureTestingModule({});
    return buildScheduleGroup(TestBed.inject(NonNullableFormBuilder));
  }

  it('asks for the parameters the kind needs and nothing else', () => {
    const form = group();

    expect(form.controls.dayOfMonth.valid).toBe(false);
    form.controls.dayOfMonth.setValue('15');
    expect(form.valid).toBe(true);
  });

  it('clears and stops requiring a parameter the new kind does not use', () => {
    const form = group();
    form.controls.dayOfMonth.setValue('15');

    applyScheduleKind(form, 'WEEKLY');

    expect(form.controls.dayOfMonth.value).toBe('');
    expect(form.controls.dayOfMonth.valid).toBe(true);
    // And the weekday it now needs is required, so the person finds out here and not from a 400.
    expect(form.controls.dayOfWeek.valid).toBe(false);
  });

  it('requires nothing at all for an irregular bill', () => {
    const form = group();

    applyScheduleKind(form, 'IRREGULAR');

    expect(form.valid).toBe(true);
  });
});

describe('scheduleSaid', () => {
  let words: I18nService;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    words = TestBed.inject(I18nService);
    await words.use('en-GB');
  });

  it('names the weekday rather than printing a code', () => {
    const weekly: Schedule = {
      kind: 'WEEKLY',
      dayOfMonth: null,
      month: null,
      dayOfWeek: 'WEDNESDAY',
      anchorDate: null,
    };

    expect(scheduleSaid(weekly, words)).toBe('Every Wednesday');
  });

  it('says which Wednesdays a fortnightly schedule means', () => {
    const fortnightly: Schedule = {
      kind: 'FORTNIGHTLY',
      dayOfMonth: null,
      month: null,
      dayOfWeek: 'WEDNESDAY',
      anchorDate: '2026-08-05',
    };

    expect(scheduleSaid(fortnightly, words)).toContain('Every other Wednesday');
    expect(scheduleSaid(fortnightly, words)).toContain('2026');
  });

  it('gives a yearly schedule a month and a day in the locale’s own order', () => {
    const yearly: Schedule = {
      kind: 'YEARLY',
      dayOfMonth: 6,
      month: 4,
      dayOfWeek: null,
      anchorDate: null,
    };

    expect(scheduleSaid(yearly, words)).toBe('Every year on 6 April');
  });

  it('says an irregular bill has no date, which is the point of it', () => {
    const irregular: Schedule = {
      kind: 'IRREGULAR',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: null,
    };

    expect(scheduleSaid(irregular, words)).toContain('no set date');
  });

  it('describes a monthly schedule by its day', () => {
    expect(scheduleSaid(MONTHLY, words)).toBe('Every month on day 15');
  });
});

describe('buildBillCreate', () => {
  it('sends the amount as a string and the schedule the form built', () => {
    expect(buildBillCreate(billForm({ name: '  Rent  ' }))).toEqual({
      name: 'Rent',
      // A string, never a number: an amount that has been through a double has already lost
      // whatever it lost (ADR-0006).
      expectedAmount: '1200',
      schedule: { kind: 'MONTHLY', dayOfMonth: 15 },
      categoryId: 'c3',
    });
  });

  it('omits an absent category rather than sending an empty string', () => {
    expect('categoryId' in buildBillCreate(billForm({ categoryId: '' }))).toBe(false);
  });

  it('sends a tolerance only alongside the flag that gives it meaning', () => {
    const varies = buildBillCreate(billForm({ amountVaries: true, tolerance: '22' }));

    expect(varies).toMatchObject({ amountVaries: true, tolerance: '22' });
    expect('tolerance' in buildBillCreate(billForm())).toBe(false);
    expect('amountVaries' in buildBillCreate(billForm())).toBe(false);
  });

  it('sends a start date, and none for a fortnightly bill, which starts on its first payment', () => {
    expect(buildBillCreate(billForm({ startDate: '2026-12-05' }))).toMatchObject({
      startDate: '2026-12-05',
    });
    expect('startDate' in buildBillCreate(billForm())).toBe(false);
    const fortnightly = billForm({
      startDate: '2026-12-05',
      schedule: schedule({ kind: 'FORTNIGHTLY', dayOfWeek: 'THURSDAY', anchorDate: '2026-12-24' }),
    });
    expect('startDate' in buildBillCreate(fortnightly)).toBe(false);
  });
});

describe('Paid from on a bill', () => {
  it('is sent when chosen, and set and cleared by a patch', () => {
    expect(buildBillCreate(billForm({ paidFromAccountId: 'citi' }))).toMatchObject({
      paidFromAccountId: 'citi',
    });
    expect('paidFromAccountId' in buildBillCreate(billForm())).toBe(false);
    expect(buildBillPatch(RENT, billForm({ paidFromAccountId: 'citi' }))).toEqual({
      version: 1,
      paidFromAccountId: 'citi',
    });
    expect(buildBillPatch({ ...RENT, paidFromAccountId: 'citi' }, billForm())).toEqual({
      version: 1,
      paidFromAccountId: null,
    });
  });

  it('is what Mark paid uses, ahead of the last account, and asks again once archived', () => {
    expect(markPaidAccount({ ...RENT, paidFromAccountId: 'citi' }, 'checking')).toBe('citi');
    expect(markPaidAccount(RENT, 'checking')).toBe('checking');
    expect(
      markPaidAccount(
        { ...RENT, paidFromAccountId: 'citi', paidFromAccountArchived: true },
        'checking',
      ),
    ).toBeNull();
  });
});

describe('This bill pays off a debt', () => {
  const debt = {
    mode: 'create' as const,
    debtId: '',
    name: ' Car loan ',
    type: 'CAR_LOAN',
    balance: ' 18400 ',
    balanceDate: '2026-11-29',
    apr: '6.4',
  };

  it('creates the debt from the bill, sending only what the household adds', () => {
    expect(buildBillCreate(billForm({ debt })).paysOffDebt).toEqual({
      create: {
        name: 'Car loan',
        type: 'CAR_LOAN',
        balance: '18400',
        balanceDate: '2026-11-29',
        apr: '6.4',
      },
    });
  });

  it('links an existing debt by id alone, and sends nothing when the box is not ticked', () => {
    expect(
      buildBillCreate(billForm({ debt: { ...debt, mode: 'link', debtId: 'd1' } })).paysOffDebt,
    ).toEqual({
      debtId: 'd1',
    });
    expect('paysOffDebt' in buildBillCreate(billForm({ debt: { ...debt, mode: 'none' } }))).toBe(
      false,
    );
  });

  it('is not offered again on an edit of a bill that already pays off a debt', () => {
    const linked = { ...RENT, debtId: 'd1', debtName: 'Car loan' };
    expect('paysOffDebt' in buildBillPatch(linked, billForm({ debt }))).toBe(false);
    expect(buildBillPatch(RENT, billForm({ debt })).paysOffDebt?.create?.type).toBe('CAR_LOAN');
  });
});

describe('a bill end date (#85)', () => {
  it('is sent on create when chosen, and never for a one-time item', () => {
    expect(buildBillCreate(billForm({ endDate: '2027-06-30' }))).toMatchObject({
      endDate: '2027-06-30',
    });
    expect('endDate' in buildBillCreate(billForm({ endDate: '' }))).toBe(false);
    const once = billForm({
      endDate: '2027-06-30',
      schedule: schedule({ kind: 'ONE_TIME', anchorDate: '2027-02-01' }),
    });
    expect('endDate' in buildBillCreate(once)).toBe(false);
  });

  it('is set, moved and removed by a patch, and left out when it did not change', () => {
    expect(buildBillPatch(RENT, billForm({ endDate: '2027-06-30' }))).toEqual({
      version: 1,
      endDate: '2027-06-30',
    });
    expect(buildBillPatch({ ...RENT, endDate: '2027-06-30' }, billForm({ endDate: '' }))).toEqual({
      version: 1,
      endDate: null,
    });
    // An edit that leaves it says nothing about it, as an older phone's edit does.
    expect(
      patchIsEmpty(
        buildBillPatch({ ...RENT, endDate: '2027-06-30' }, billForm({ endDate: '2027-06-30' })),
      ),
    ).toBe(true);
    expect('endDate' in buildBillPatch({ ...RENT, endDate: '2027-06-30' }, billForm())).toBe(false);
  });
});

describe('buildBillPatch', () => {
  it('sets and clears a start date', () => {
    expect(buildBillPatch(RENT, billForm({ startDate: '2026-12-05' }))).toEqual({
      version: 1,
      startDate: '2026-12-05',
    });
    expect(buildBillPatch({ ...RENT, startDate: '2026-12-05' }, billForm())).toEqual({
      version: 1,
      startDate: null,
    });
    expect(patchIsEmpty(buildBillPatch({ ...RENT, startDate: null }, billForm()))).toBe(true);
  });

  it('sends only what changed', () => {
    expect(buildBillPatch(RENT, billForm({ expectedAmount: '1250' }))).toEqual({
      version: 1,
      expectedAmount: '1250',
    });
  });

  it('treats 1200 and 1200.0000 as the same amount', () => {
    // The server echoes the stored scale, so a string comparison would send a pointless patch —
    // and bump the version — after every edit.
    expect(patchIsEmpty(buildBillPatch(RENT, billForm()))).toBe(true);
    expect(patchIsEmpty(buildBillPatch(RENT, billForm({ expectedAmount: '1200.00' })))).toBe(true);
  });

  it('sends the whole schedule when any part of it moved', () => {
    const patch = buildBillPatch(RENT, billForm({ schedule: schedule({ dayOfMonth: '20' }) }));

    expect(patch.schedule).toEqual({ kind: 'MONTHLY', dayOfMonth: 20 });
  });

  it('sends no schedule when it did not move', () => {
    expect('schedule' in buildBillPatch(RENT, billForm())).toBe(false);
  });

  it('sends an explicit null to clear the category and omits it when untouched', () => {
    expect(buildBillPatch(RENT, billForm({ categoryId: '' })).categoryId).toBeNull();
    expect('categoryId' in buildBillPatch(RENT, billForm())).toBe(false);
  });

  it('sends amountVaries and tolerance together, or neither', () => {
    const varies = buildBillPatch(RENT, billForm({ amountVaries: true, tolerance: '22' }));
    expect(varies).toMatchObject({ amountVaries: true, tolerance: '22' });

    const fixed = buildBillPatch(
      { ...RENT, amountVaries: true, tolerance: '22.0000' },
      billForm({ amountVaries: false }),
    );
    // Going back to a fixed amount sends the flag alone: a fixed bill with a tolerance is a 400.
    expect(fixed).toEqual({ version: 1, amountVaries: false });

    const unchanged = buildBillPatch(
      { ...RENT, amountVaries: true, tolerance: '22.0000' },
      billForm({ amountVaries: true, tolerance: '22' }),
    );
    expect(patchIsEmpty(unchanged)).toBe(true);
  });
});

describe('buildIncomeCreate and buildIncomePatch', () => {
  it('sends what arrives each time, as a string', () => {
    expect(buildIncomeCreate(incomeForm())).toEqual({
      name: 'Salary',
      payKind: 'FIXED',
      amount: '2400',
      schedule: { kind: 'MONTHLY', dayOfMonth: 15 },
      accountId: 'a1',
    });
  });

  it('omits the account when none was chosen', () => {
    expect('accountId' in buildIncomeCreate(incomeForm({ accountId: '' }))).toBe(false);
  });

  it('clears the account with an explicit null and leaves it alone otherwise', () => {
    expect(buildIncomePatch(SALARY, incomeForm({ accountId: '' }), TODAY).accountId).toBeNull();
    expect(patchIsEmpty(buildIncomePatch(SALARY, incomeForm(), TODAY))).toBe(true);
  });

  it('dates a pay change from the next paycheck, which is today, unless a date is chosen', () => {
    expect(buildIncomePatch(SALARY, incomeForm({ amount: '2500' }), TODAY)).toEqual({
      version: 2,
      payKind: 'FIXED',
      amount: '2500',
      effectiveFrom: TODAY,
    });
    expect(
      buildIncomePatch(
        SALARY,
        incomeForm({ amount: '2500', changeFrom: 'date', effectiveFrom: '2027-01-01' }),
        TODAY,
      ).effectiveFrom,
    ).toBe('2027-01-01');
  });

  it('sends hourly pay as the rate and hours alone, with no amount', () => {
    const hourly = incomeForm({
      payKind: 'HOURLY',
      amount: '2400',
      hourlyRate: '18.50',
      minHours: '20',
      maxHours: '40',
    });
    const { name, schedule: sent, ...terms } = buildIncomeCreate(hourly);
    expect(name).toBe('Salary');
    expect(sent).toEqual({ kind: 'MONTHLY', dayOfMonth: 15 });
    expect(terms).toEqual({
      payKind: 'HOURLY',
      hourlyRate: '18.50',
      minHours: '20',
      maxHours: '40',
      accountId: 'a1',
    });
  });

  it('reads 20 hours and 20.00 hours as the same pay, so nothing is re-dated', () => {
    const hourly: IncomeSource = {
      ...SALARY,
      payKind: 'HOURLY',
      hourlyRate: '18.5000',
      minHours: '20.00',
      maxHours: '40.00',
    };
    const form = incomeForm({
      payKind: 'HOURLY',
      hourlyRate: '18.5',
      minHours: '20',
      maxHours: '40',
    });
    expect(payTermsChanged(hourly, form)).toBe(false);
    expect(payTermsChanged(hourly, { ...form, maxHours: '38' })).toBe(true);
  });

  it('sends a start date, and clears it with an explicit null', () => {
    expect(buildIncomeCreate(incomeForm({ startDate: '2026-09-01' })).startDate).toBe('2026-09-01');
    const started: IncomeSource = { ...SALARY, startDate: '2026-09-01' };
    expect(buildIncomePatch(started, incomeForm(), TODAY).startDate).toBeNull();
  });
});

describe('buildPaidRecord', () => {
  it('records what really left and the date it went', () => {
    expect(
      buildPaidRecord({
        dueDate: '2026-08-15',
        actualAmount: '1300.50',
        paidDate: '2026-08-14',
        paidFromAccountId: '',
      }),
    ).toEqual({
      status: 'PAID',
      requireTransaction: true,
      actualAmount: '1300.50',
      paidDate: '2026-08-14',
    });
  });

  it('omits what was left blank rather than sending an empty figure', () => {
    expect(
      buildPaidRecord({
        dueDate: '2026-08-15',
        actualAmount: '',
        paidDate: '',
        paidFromAccountId: '',
      }),
    ).toEqual({ status: 'PAID', requireTransaction: true });
  });

  it('names the account it was paid from', () => {
    expect(
      buildPaidRecord({
        dueDate: '2026-08-15',
        actualAmount: '',
        paidDate: '',
        paidFromAccountId: 'acc-1',
      }),
    ).toEqual({ status: 'PAID', requireTransaction: true, paidFromAccountId: 'acc-1' });
  });
});

describe('buildMarkPaidRecord', () => {
  it("sends the device's own date, which is the 1st on the morning of the 1st", () => {
    // 07:30 on Sep 1 in the viewer's calendar: east of UTC the server is still on Aug 31.
    expect(buildMarkPaidRecord(new Date(2026, 8, 1, 7, 30))).toEqual({
      status: 'PAID',
      today: '2026-09-01',
      requireTransaction: true,
    });
  });

  it('never ticks a bill with nothing behind it: the flag goes on every paid request', () => {
    expect(buildMarkPaidRecord(new Date(2026, 8, 1), '').requireTransaction).toBe(true);
    expect(buildLinkRecord('t1', new Date(2026, 8, 1))).toEqual({
      status: 'PAID',
      today: '2026-09-01',
      transactionId: 't1',
      requireTransaction: true,
    });
  });

  it('pays from the account this person used last, when there is one', () => {
    expect(buildMarkPaidRecord(new Date(2026, 8, 1), 'acc-1').paidFromAccountId).toBe('acc-1');
    expect('paidFromAccountId' in buildMarkPaidRecord(new Date(2026, 8, 1), '')).toBe(false);
  });
});

describe('the display helpers', () => {
  it('reads a negative figure from its sign, never from a parse', () => {
    expect(isNegative('-180.0000')).toBe(true);
    expect(isNegative('0.0000')).toBe(false);
    expect(isNegative('180.0000')).toBe(false);
  });

  it('gives a neutral word for anything this client has never heard of', () => {
    expect(occurrenceStatusKey('CANCELLED')).toBe('bills.status.unknown');
    expect(statusSourceKey('IMPORTED')).toBe('bills.source.unknown');
    expect(sourceOfTruthKey('GUESSED')).toBe('bills.truth.unknown');
    expect(scheduleKindKey('QUARTERLY')).toBe('bills.kind.unknown');
  });

  it('numbers the weekdays the way Intl does, Monday first', () => {
    expect(isoWeekday('MONDAY')).toBe(1);
    expect(isoWeekday('SUNDAY')).toBe(7);
  });

  it('fills a form from the schedule the server reported', () => {
    expect(scheduleFormFrom(MONTHLY)).toEqual({
      kind: 'MONTHLY',
      dayOfMonth: '15',
      month: '',
      dayOfWeek: '',
      anchorDate: '',
      everyMonths: '',
    });
    expect(
      scheduleFormFrom({
        kind: 'EVERY_N_MONTHS',
        dayOfMonth: null,
        month: null,
        dayOfWeek: null,
        anchorDate: '2027-03-04',
        everyMonths: 6,
      }).everyMonths,
    ).toBe('6');
  });
});

describe('BillsService', () => {
  let service: BillsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(BillsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks for one month at a time, retired bills included', () => {
    service.list('2026-08').subscribe();

    const request = http.expectOne((candidate) => candidate.url === '/api/bills');
    expect(request.request.params.get('period')).toBe('2026-08');
    expect(request.request.params.get('includeInactive')).toBe('true');
    request.flush({ content: [], total: '0', outstanding: '0', overdue: '0', currency: 'GBP' });
  });

  it('records a status against a date, with PUT, and carries no version', () => {
    // The URL is valid before anything exists at it, and recording the same status twice is the
    // same request twice (ADR-0032).
    service.record('b1', '2026-08-15', { status: 'PAID' }).subscribe();

    const request = http.expectOne('/api/bills/b1/occurrences/2026-08-15');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ status: 'PAID' });
    request.flush(OCCURRENCE);
  });

  it('forgets a record by deleting the date, not by recording DUE', () => {
    service.forget('b1', '2026-08-15').subscribe();

    const request = http.expectOne('/api/bills/b1/occurrences/2026-08-15');
    expect(request.request.method).toBe('DELETE');
    request.flush(null);
  });

  it('asks for one bill with the month it wants the occurrences of', () => {
    // A bill on its own has no occurrences: which month the client is looking at is the client's
    // question, so the server requires it here too.
    service.get('b1', '2026-08').subscribe();

    const request = http.expectOne((candidate) => candidate.url === '/api/bills/b1');
    expect(request.request.params.get('period')).toBe('2026-08');
    request.flush(RENT);
  });

  it('creates, patches and deletes a bill with the method each one means', () => {
    service
      .create({ name: 'Rent', expectedAmount: '1200', schedule: { kind: 'IRREGULAR' } })
      .subscribe();
    const created = http.expectOne('/api/bills');
    expect(created.request.method).toBe('POST');
    created.flush(RENT);

    service.update('b1', { version: 1, expectedAmount: '1250' }).subscribe();
    const patched = http.expectOne('/api/bills/b1');
    expect(patched.request.method).toBe('PATCH');
    // The version is what makes a concurrent edit a 409 instead of a silent loss.
    expect(patched.request.body).toEqual({ version: 1, expectedAmount: '1250' });
    patched.flush(RENT);

    service.remove('b1').subscribe();
    const removed = http.expectOne('/api/bills/b1');
    expect(removed.request.method).toBe('DELETE');
    removed.flush(null);
  });

  it('encodes ids and dates so they cannot alter the path they are placed in', () => {
    service.forget('../../accounts', '2026-08-15').subscribe();

    const request = http.expectOne('/api/bills/..%2F..%2Faccounts/occurrences/2026-08-15');
    request.flush(null);
  });
});

describe('IncomeService and PeriodSummaryService', () => {
  let income: IncomeService;
  let summaries: PeriodSummaryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    income = TestBed.inject(IncomeService);
    summaries = TestBed.inject(PeriodSummaryService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks income for one month at a time', () => {
    income.list('2026-08').subscribe();

    const request = http.expectOne((candidate) => candidate.url === '/api/income');
    expect(request.request.params.get('period')).toBe('2026-08');
    request.flush({ content: [SALARY], total: '2400.0000', currency: 'GBP' });
  });

  it('creates, patches and deletes an income source', () => {
    income
      .create({
        name: 'Salary',
        payKind: 'FIXED',
        amount: '2400',
        schedule: { kind: 'MONTHLY', dayOfMonth: 15 },
      })
      .subscribe();
    const created = http.expectOne('/api/income');
    expect(created.request.method).toBe('POST');
    created.flush(SALARY);

    income.update('i1', { version: 2, active: false }).subscribe();
    const patched = http.expectOne('/api/income/i1');
    expect(patched.request.method).toBe('PATCH');
    patched.flush(SALARY);

    income.remove('i1').subscribe();
    const removed = http.expectOne('/api/income/i1');
    expect(removed.request.method).toBe('DELETE');
    removed.flush(null);
  });

  it('marks a paycheck received with a PUT to its date, and undoes it with a DELETE', () => {
    income.receive('i1', '2026-08-15', { receivedAmount: '2390.00' }).subscribe();
    const put = http.expectOne('/api/income/i1/paychecks/2026-08-15');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ receivedAmount: '2390.00' });

    income.undo('i1', '2026-08-15').subscribe();
    expect(http.expectOne('/api/income/i1/paychecks/2026-08-15').request.method).toBe('DELETE');
  });

  it('asks for one income source with the month it wants the dates of', () => {
    income.get('i1', '2026-08').subscribe();

    const request = http.expectOne((candidate) => candidate.url === '/api/income/i1');
    expect(request.request.params.get('period')).toBe('2026-08');
    request.flush(SALARY);
  });

  it('asks the server for the subtraction rather than doing it here', () => {
    summaries.get('2026-08').subscribe();

    const request = http.expectOne('/api/periods/2026-08/summary');
    expect(request.request.method).toBe('GET');
    request.flush({
      period: '2026-08',
      income: '2400.0000',
      bills: '1200.0000',
      billsOutstanding: '0',
      billsOverdue: '0',
      envelopesAllocated: '400.0000',
      left: '800.0000',
      currency: 'GBP',
    });
  });
});

describe('every few months (#210)', () => {
  const quarterly: Schedule = {
    kind: 'EVERY_N_MONTHS',
    dayOfMonth: null,
    month: null,
    dayOfWeek: null,
    anchorDate: '2027-01-31',
    everyMonths: 3,
  };

  it('is offered right after Every year', () => {
    expect(SCHEDULE_KINDS.indexOf('EVERY_N_MONTHS')).toBe(SCHEDULE_KINDS.indexOf('YEARLY') + 1);
    expect(scheduleKindKey('EVERY_N_MONTHS')).toBe('bills.kind.EVERY_N_MONTHS');
  });

  it('sends the count and the first due date, and nothing else', () => {
    expect(
      buildScheduleRequest(
        schedule({
          kind: 'EVERY_N_MONTHS',
          dayOfMonth: '',
          anchorDate: '2027-03-04',
          everyMonths: '6',
        }),
      ),
    ).toEqual({ kind: 'EVERY_N_MONTHS', anchorDate: '2027-03-04', everyMonths: 6 });
    // Another kind never sends a count, even one left in the form.
    expect(buildScheduleRequest(schedule({ everyMonths: '3' }))).toEqual({
      kind: 'MONTHLY',
      dayOfMonth: 15,
    });
  });

  it('needs a count of 2 to 11 and a first due date', () => {
    const group = buildScheduleGroup(TestBed.inject(NonNullableFormBuilder));
    group.controls.kind.setValue('EVERY_N_MONTHS');
    applyScheduleKind(group, 'EVERY_N_MONTHS');

    expect(group.controls.everyMonths.value).toBe('3');
    expect(group.controls.anchorDate.hasError('required')).toBe(true);
    group.controls.anchorDate.setValue('2027-03-04');
    expect(group.valid).toBe(true);
    for (const wrong of ['1', '12', '2.5', 'x']) {
      group.controls.everyMonths.setValue(wrong);
      expect(group.controls.everyMonths.hasError('everyMonths'), wrong).toBe(true);
    }
    group.controls.everyMonths.setValue('11');
    expect(group.valid).toBe(true);
  });

  it('offers no Starts on, because the first due date is the start', () => {
    expect(firstDateIsStart('EVERY_N_MONTHS')).toBe(true);
    expect(firstDateIsStart('FORTNIGHTLY')).toBe(true);
    expect(firstDateIsStart('MONTHLY')).toBe(false);
    const created = buildBillCreate(
      billForm({
        schedule: schedule({
          kind: 'EVERY_N_MONTHS',
          dayOfMonth: '',
          anchorDate: '2027-03-04',
          everyMonths: '3',
        }),
        startDate: '2027-01-01',
      }),
    );
    expect(created.startDate).toBeUndefined();
    expect(created.schedule).toEqual({
      kind: 'EVERY_N_MONTHS',
      anchorDate: '2027-03-04',
      everyMonths: 3,
    });
  });

  it('finds the next due date, clamped to the month as the server does', () => {
    expect(nextEveryFewMonths('2027-01-31', 3, '2026-12-31')).toBe('2027-01-31');
    expect(nextEveryFewMonths('2027-01-31', 3, '2027-01-31')).toBe('2027-01-31');
    expect(nextEveryFewMonths('2027-01-31', 3, '2027-02-01')).toBe('2027-04-30');
    expect(nextEveryFewMonths('2027-01-31', 3, '2027-05-01')).toBe('2027-07-31');
    expect(nextEveryFewMonths('2027-08-31', 6, '2027-09-01')).toBe('2028-02-29');
    expect(nextEveryFewMonths('2027-08-31', 6, '2028-03-01')).toBe('2028-08-31');
    expect(nextEveryFewMonths('2026-11-30', 3, '2027-02-01')).toBe('2027-02-28');
    expect(nextEveryFewMonths('not a date', 3, '2027-02-01')).toBeNull();
  });

  describe('in words', () => {
    let words: I18nService;

    beforeEach(async () => {
      TestBed.configureTestingModule({
        providers: [provideHttpClient(), provideHttpClientTesting()],
      });
      words = TestBed.inject(I18nService);
      await words.use('en-US');
    });

    it('says how often and the next date, in one short line', () => {
      expect(scheduleSaid(quarterly, words, '2027-02-10')).toBe('Every 3 months · next Apr 30');
      expect(scheduleSaid(quarterly, words, '2026-12-31')).toBe('Every 3 months · next Jan 31');
      // With no today, the first due date.
      expect(scheduleSaid(quarterly, words)).toBe('Every 3 months · next Jan 31');
    });
  });
});
