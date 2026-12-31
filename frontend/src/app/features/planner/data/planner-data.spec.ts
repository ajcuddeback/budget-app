import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { newScheduleForm } from '../../bills/data/bill-patch';
import {
  ChangeFormValue,
  addBase,
  buildPayload,
  clearingDates,
  canApply,
  changeLine,
  defaultMonth,
  directionOf,
  editBase,
  magnitude,
  monthOptions,
  needsVersion,
  pausesGoal,
  previewRows,
  stepInForce,
} from './planner-logic';
import { comparison } from '../../../testing/planner';
import { RealItem, ScenarioChange } from './planner.models';
import { PlannerService } from './planner.service';

const RENT: RealItem = {
  name: 'Rent',
  amount: '1450.0000',
  schedule: { kind: 'MONTHLY', dayOfMonth: 1, month: null, dayOfWeek: null, anchorDate: null },
  startDate: null,
  version: 3,
};

function form(overrides: Partial<ChangeFormValue> = {}): ChangeFormValue {
  return {
    name: 'Rent',
    amount: '1450',
    schedule: { ...newScheduleForm(), dayOfMonth: '1' },
    startDate: '',
    date: '2026-12-04',
    month: '2027-02',
    ...overrides,
  };
}

function change(overrides: Partial<ScenarioChange>): ScenarioChange {
  return {
    id: 'c1',
    seq: 1,
    kind: 'EDIT',
    targetType: 'BILL',
    targetId: 'b1',
    targetName: 'Rent',
    status: 'APPLIES',
    payload: {},
    createdAt: '2026-12-04T09:00:00Z',
    ...overrides,
  };
}

describe('the month picker', () => {
  it('runs from this month to 24 months ahead and opens on next month', () => {
    const months = monthOptions('2026-11');

    expect(months).toHaveLength(25);
    expect(months[0]).toBe('2026-11');
    expect(months[1]).toBe('2026-12');
    expect(months[24]).toBe('2028-11');
    expect(defaultMonth('2026-12')).toBe('2027-01');
  });
});

describe('a difference, as the server sent it', () => {
  it('reads its direction from the sign and never parses it', () => {
    expect(directionOf('120.0000')).toBe('more');
    expect(directionOf('-120.0000')).toBe('less');
    expect(directionOf('0.0000')).toBe('same');
    expect(directionOf('-0.0000')).toBe('same');
    expect(magnitude('-120.0000')).toBe('120.0000');
    expect(magnitude('120.0000')).toBe('120.0000');
  });
});

describe('building a change payload', () => {
  it('sends everything for an added bill, with the amount a string', () => {
    const payload = buildPayload(
      'BILL',
      'ADD',
      form({ name: ' Gym ', amount: '35.00', startDate: '2027-01-01' }),
      null,
      '2027-01',
    );

    expect(payload).toEqual({
      name: 'Gym',
      expectedAmount: '35.00',
      schedule: { kind: 'MONTHLY', dayOfMonth: 1 },
      startDate: '2027-01-01',
    });
    expect(typeof payload?.expectedAmount).toBe('string');
  });

  it('sends an income amount under amount, with the date it applies from', () => {
    const real: RealItem = { ...RENT, name: 'Salary', amount: '3200.0000' };
    const payload = buildPayload(
      'INCOME',
      'EDIT',
      form({ name: 'Salary', amount: '3500' }),
      real,
      '2027-01',
    );

    expect(payload).toEqual({ amount: '3500', effectiveFrom: '2026-12-04' });
  });

  it('sends only what differs from the real item, so the rest keeps following it', () => {
    expect(buildPayload('BILL', 'EDIT', form({ amount: '1500' }), RENT, '2027-01')).toEqual({
      expectedAmount: '1500',
      // From a date, by the real bill's rule (#85): the months before it keep their amount.
      effectiveFrom: '2026-12-04',
    });
    expect(buildPayload('BILL', 'EDIT', form({ name: 'Flat' }), RENT, '2027-01')).toEqual({
      name: 'Flat',
    });
  });

  it('says nothing differs rather than sending an empty edit', () => {
    // 1450 and 1450.0000 are the same amount.
    expect(buildPayload('BILL', 'EDIT', form(), RENT, '2027-01')).toBeNull();
  });

  it('changes a schedule by the whole schedule', () => {
    const payload = buildPayload(
      'BILL',
      'EDIT',
      form({ schedule: { ...newScheduleForm(), dayOfMonth: '15' } }),
      RENT,
      '2027-01',
    );

    expect(payload).toEqual({ schedule: { kind: 'MONTHLY', dayOfMonth: 15 } });
  });

  it('retires income with a last pay date and removes a bill with nothing', () => {
    expect(buildPayload('INCOME', 'REMOVE', form({ date: '2027-02-28' }), RENT, '2027-01')).toEqual(
      {
        endDate: '2027-02-28',
      },
    );
    expect(buildPayload('BILL', 'REMOVE', form(), RENT, '2027-01')).toEqual({});
  });

  it('adds an envelope for the month on screen and edits only its amount', () => {
    expect(
      buildPayload('ENVELOPE', 'ADD', form({ name: 'Gifts', amount: '80' }), null, '2027-03'),
    ).toEqual({
      name: 'Gifts',
      month: '2027-03',
      amount: '80',
    });
    const real: RealItem = { ...RENT, name: 'Gifts', amount: '80.0000', schedule: null };
    expect(
      buildPayload('ENVELOPE', 'EDIT', form({ name: 'Gifts', amount: '120' }), real, '2027-03'),
    ).toEqual({
      amount: '120',
    });
  });

  it('sets the debt plan extra, and allows zero', () => {
    const real: RealItem = { ...RENT, name: '', amount: '100.0000', schedule: null };

    expect(buildPayload('DEBT_PLAN', 'EDIT', form({ amount: '250' }), real, '2027-01')).toEqual({
      extraAmount: '250',
    });
    expect(buildPayload('DEBT_PLAN', 'EDIT', form({ amount: '0' }), real, '2027-01')).toEqual({
      extraAmount: '0',
    });
  });
});

describe('a dated bill change (#85)', () => {
  it('sends a bill amount with the date it applies from, and an end date on its own', () => {
    expect(
      buildPayload('BILL', 'EDIT', form({ amount: '1500', date: '2027-03-01' }), RENT, '2027-01'),
    ).toEqual({ expectedAmount: '1500', effectiveFrom: '2027-03-01' });
    expect(buildPayload('BILL', 'EDIT', form({ endDate: '2027-06-30' }), RENT, '2027-01')).toEqual({
      endDate: '2027-06-30',
    });
    // The end the real bill already has is not a change.
    expect(
      buildPayload(
        'BILL',
        'EDIT',
        form({ endDate: '2027-06-30' }),
        { ...RENT, endDate: '2027-06-30' },
        '2027-01',
      ),
    ).toBeNull();
  });

  it('lets an added bill end, and never a one-time one or income', () => {
    expect(
      buildPayload('BILL', 'ADD', form({ name: 'Gym', endDate: '2027-06-30' }), null, '2027-01'),
    ).toMatchObject({ endDate: '2027-06-30' });
    const once = form({
      name: 'Fee',
      endDate: '2027-06-30',
      schedule: { ...newScheduleForm(), kind: 'ONE_TIME', anchorDate: '2027-02-01' },
    });
    expect(buildPayload('BILL', 'ADD', once, null, '2027-01')).not.toHaveProperty('endDate');
    expect(
      buildPayload('INCOME', 'ADD', form({ name: 'Pay', endDate: '2027-06-30' }), null, '2027-01'),
    ).not.toHaveProperty('endDate');
  });

  it('words a bill end as its own field on apply, with the real end beside it', () => {
    const rows = previewRows(change({ payload: { endDate: '2027-06-30' } }), {
      ...RENT,
      endDate: '2027-09-30',
    });
    expect(rows).toEqual([{ field: 'endsOn', from: '2027-09-30', to: '2027-06-30' }]);
    const income = previewRows(
      change({ kind: 'REMOVE', targetType: 'INCOME', payload: { endDate: '2027-06-30' } }),
      RENT,
    );
    expect(income).toEqual([{ field: 'endDate', from: null, to: '2027-06-30' }]);
  });

  it('starts an edit from the end the change sets, else the real one', () => {
    expect(editBase({ ...RENT, endDate: '2027-09-30' }, { endDate: '2027-06-30' }).endDate).toBe(
      '2027-06-30',
    );
    expect(editBase({ ...RENT, endDate: '2027-09-30' }, { name: 'Flat' }).endDate).toBe(
      '2027-09-30',
    );
  });
});

describe('replacing a dated bill change (#85)', () => {
  const dated = change({
    payload: { expectedAmount: '1500', effectiveFrom: '2027-03-01', endDate: '2027-06-30' },
  });

  it('clears a date the form now leaves empty with an explicit null, and keeps the rest out', () => {
    expect(
      clearingDates(
        { expectedAmount: '1600' },
        dated,
        form({ amount: '1600', date: '', endDate: '' }),
      ),
    ).toEqual({ expectedAmount: '1600', effectiveFrom: null, endDate: null });
    // Dates still on the form are already in the payload, or are the server's to keep.
    expect(
      clearingDates(
        { expectedAmount: '1600', effectiveFrom: '2027-04-01' },
        dated,
        form({ amount: '1600', date: '2027-04-01', endDate: '2027-06-30' }),
      ),
    ).toEqual({ expectedAmount: '1600', effectiveFrom: '2027-04-01' });
  });

  it('touches nothing but a bill edit', () => {
    const income = change({
      targetType: 'INCOME',
      payload: { amount: '1', effectiveFrom: '2027-03-01' },
    });
    expect(clearingDates({ amount: '2' }, income, form({ date: '' }))).toEqual({ amount: '2' });
    expect(clearingDates({ name: 'x' }, null, form())).toEqual({ name: 'x' });
  });

  it('starts the form from the date the change already has', () => {
    expect(
      editBase(RENT, { expectedAmount: '1500', effectiveFrom: '2027-03-01' }).effectiveFrom,
    ).toBe('2027-03-01');
  });
});

describe('starting an edit', () => {
  it('lays the scenario change over the real item', () => {
    const base = editBase(RENT, { expectedAmount: '1500', name: 'Flat' });

    expect(base.name).toBe('Flat');
    expect(base.amount).toBe('1500');
    expect(base.schedule).toEqual(RENT.schedule);
    expect(editBase(RENT, null)).toBe(RENT);
  });

  it('starts an added item from what its change sets', () => {
    const base = addBase({
      name: 'Gym',
      expectedAmount: '35.00',
      schedule: { kind: 'WEEKLY', dayOfWeek: 'FRIDAY' },
    });

    expect(base.name).toBe('Gym');
    expect(base.amount).toBe('35.00');
    expect(base.schedule).toEqual({
      kind: 'WEEKLY',
      dayOfMonth: null,
      month: null,
      dayOfWeek: 'FRIDAY',
      anchorDate: null,
      everyMonths: null,
    });
  });
});

describe('what an apply will write', () => {
  it('shows the real value beside the new one, per field', () => {
    const rows = previewRows(change({ payload: { expectedAmount: '1500', name: 'Flat' } }), RENT);

    expect(rows).toEqual([
      { field: 'name', from: 'Rent', to: 'Flat' },
      { field: 'amount', from: '1450.0000', to: '1500' },
    ]);
  });

  it('has no real value for an add', () => {
    const rows = previewRows(
      change({ kind: 'ADD', payload: { name: 'Gym', expectedAmount: '35' } }),
      null,
    );

    expect(rows.every((row) => row.from === null)).toBe(true);
  });

  it('applies only changes whose target is still there, and carries a version for all but adds', () => {
    expect(canApply(change({ status: 'APPLIES' }))).toBe(true);
    expect(canApply(change({ status: 'TARGET_CHANGED' }))).toBe(true);
    expect(canApply(change({ status: 'TARGET_GONE' }))).toBe(false);
    expect(canApply(change({ status: 'UNREADABLE' }))).toBe(false);
    expect(needsVersion(change({ kind: 'EDIT' }))).toBe(true);
    expect(needsVersion(change({ kind: 'REMOVE' }))).toBe(true);
    expect(needsVersion(change({ kind: 'ADD' }))).toBe(false);
  });
});

describe('PlannerService', () => {
  function setup(): { service: PlannerService; http: HttpTestingController } {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    return { service: TestBed.inject(PlannerService), http: TestBed.inject(HttpTestingController) };
  }

  it('reads the comparison for one month', () => {
    const { service, http } = setup();
    service.comparison('s1', '2027-03').subscribe();

    const request = http.expectOne((r) => r.url === '/api/scenarios/s1/comparison');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('month')).toBe('2027-03');
    http.verify();
  });

  it('adds a change with money as a string and no household id', () => {
    const { service, http } = setup();
    service
      .addChange('s1', {
        kind: 'EDIT',
        targetType: 'BILL',
        targetId: 'b1',
        payload: { expectedAmount: '1500.00' },
      })
      .subscribe();

    const request = http.expectOne('/api/scenarios/s1/changes');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      kind: 'EDIT',
      targetType: 'BILL',
      targetId: 'b1',
      payload: { expectedAmount: '1500.00' },
    });
    http.verify();
  });

  it('applies one change with the real version and the device date', () => {
    const { service, http } = setup();
    service.apply('s1', 'c1', { targetVersion: 3, today: '2026-12-04' }).subscribe();

    const request = http.expectOne('/api/scenarios/s1/changes/c1/apply');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ targetVersion: 3, today: '2026-12-04' });
    http.verify();
  });

  it('renames with the version it read, and duplicates through copyOf', () => {
    const { service, http } = setup();
    service.rename('s1', { name: 'Raise', version: 2 }).subscribe();
    service.create({ name: 'Raise copy', copyOf: 's1' }).subscribe();

    expect(http.expectOne('/api/scenarios/s1').request.body).toEqual({ name: 'Raise', version: 2 });
    expect(http.expectOne('/api/scenarios').request.body).toEqual({
      name: 'Raise copy',
      copyOf: 's1',
    });
    http.verify();
  });

  it('replaces a change by sending its payload', () => {
    const { service, http } = setup();
    service.replaceChange('s1', 'c1', { amount: '90' }).subscribe();

    const request = http.expectOne('/api/scenarios/s1/changes/c1');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ payload: { amount: '90' } });
    http.verify();
  });
});

describe('a goal change (#136)', () => {
  const GOAL: RealItem = {
    name: 'Japan',
    amount: '110.0000',
    schedule: null,
    startDate: null,
    version: 4,
    period: '2027-02',
  };

  it('sends the month and the amount as the strings typed', () => {
    expect(buildPayload('GOAL', 'EDIT', form({ amount: '200.50' }), GOAL, '2027-01')).toEqual({
      fromPeriod: '2027-02',
      monthlyAmount: '200.50',
    });
  });

  it('sends 0 to pause, and still sends the month with it', () => {
    expect(buildPayload('GOAL', 'EDIT', form({ amount: '0' }), GOAL, '2027-01')).toEqual({
      fromPeriod: '2027-02',
      monthlyAmount: '0',
    });
  });

  it('sends nothing when the amount and month are what the real plan has in force', () => {
    expect(buildPayload('GOAL', 'EDIT', form({ amount: '110.00' }), GOAL, '2027-01')).toBeNull();
    // A different month is a change even at the same amount: it dates a step.
    expect(
      buildPayload('GOAL', 'EDIT', form({ amount: '110', month: '2027-03' }), GOAL, '2027-01'),
    ).not.toBeNull();
  });

  it('reads the amount, the pause and the month a change carries', () => {
    const paused = change({
      targetType: 'GOAL',
      payload: { fromPeriod: '2027-03', monthlyAmount: '0.00' },
    });
    expect(pausesGoal(paused)).toBe(true);
    expect(
      pausesGoal(
        change({ targetType: 'GOAL', payload: { fromPeriod: '2027-03', monthlyAmount: '5' } }),
      ),
    ).toBe(false);
    expect(addBase(paused.payload).period).toBe('2027-03');
    expect(editBase(GOAL, paused.payload)).toMatchObject({ amount: '0.00', period: '2027-03' });
  });

  it('says what the apply will write: the amount real to new, and the month', () => {
    const rows = previewRows(
      change({ targetType: 'GOAL', payload: { fromPeriod: '2027-03', monthlyAmount: '200' } }),
      GOAL,
    );

    expect(rows).toEqual([
      { field: 'amount', from: '110.0000', to: '200' },
      { field: 'fromPeriod', from: null, to: '2027-03' },
    ]);
  });

  it('picks the step in force, the latest at or before the month, and zero before the first', () => {
    const steps = [
      { fromPeriod: '2027-06', monthlyAmount: '300.0000' },
      { fromPeriod: '2026-12', monthlyAmount: '110.0000' },
    ];

    expect(stepInForce(steps, '2026-11')).toBe('0');
    expect(stepInForce(steps, '2026-12')).toBe('110.0000');
    expect(stepInForce(steps, '2027-05')).toBe('110.0000');
    expect(stepInForce(steps, '2027-06')).toBe('300.0000');
    expect(stepInForce(steps, '2029-01')).toBe('300.0000');
  });
});

describe('changeLine', () => {
  const base: ScenarioChange = {
    id: 'c1',
    seq: 1,
    kind: 'EDIT',
    targetType: 'BILL',
    targetId: 'b1',
    targetName: 'Rent',
    status: 'APPLIES',
    payload: { expectedAmount: '1250.0000' },
    createdAt: '2026-12-04T09:00:00Z',
  };

  it('puts the real figure beside an edit, and when it starts', () => {
    expect(
      changeLine(
        { ...base, payload: { ...base.payload, effectiveFrom: '2027-10-01' } },
        comparison(),
      ),
    ).toEqual({
      key: 'planner.change.line.fromToFrom',
      params: {
        from: { money: '1450.0000' },
        to: { money: '1250.0000' },
        when: { date: '2027-10-01' },
      },
    });
  });

  it('gives the new figure alone when the real one is not in the month shown', () => {
    expect(changeLine(base, null)).toEqual({
      key: 'planner.change.line.amount',
      params: { amount: { money: '1250.0000' } },
    });
  });

  it('says an added envelope is once, in its month', () => {
    const added: ScenarioChange = {
      ...base,
      kind: 'ADD',
      targetType: 'ENVELOPE',
      targetId: null,
      payload: { name: 'Moving costs', amount: '600.0000', month: '2027-09' },
    };
    expect(changeLine(added, comparison())).toEqual({
      key: 'planner.change.line.amountIn',
      params: { amount: { money: '600.0000' }, when: { month: '2027-09' } },
    });
  });

  it('reads the debt plan extra from its own line', () => {
    const extra: ScenarioChange = {
      ...base,
      targetType: 'DEBT_PLAN',
      targetId: null,
      payload: { extraAmount: '300.0000' },
    };
    expect(changeLine(extra, comparison())?.params).toEqual({
      from: { money: '0.0000' },
      to: { money: '300.0000' },
    });
  });

  it('says a removal leaves the item out, and retired income its last pay', () => {
    expect(changeLine({ ...base, kind: 'REMOVE', payload: {} }, comparison())?.key).toBe(
      'planner.change.line.leftOut',
    );
    expect(
      changeLine(
        { ...base, kind: 'REMOVE', targetType: 'INCOME', payload: { endDate: '2027-03-31' } },
        comparison(),
      ),
    ).toEqual({ key: 'planner.change.line.lastPay', params: { date: { date: '2027-03-31' } } });
  });

  it('says a goal pause from its month', () => {
    const pause: ScenarioChange = {
      ...base,
      targetType: 'GOAL',
      targetId: 'g1',
      payload: { fromPeriod: '2027-03', monthlyAmount: '0.0000' },
    };
    expect(changeLine(pause, comparison())?.key).toBe('planner.change.line.pause');
  });

  it('has no line for a change that sets no amount', () => {
    expect(changeLine({ ...base, payload: { name: 'Flat' } }, comparison())).toBeNull();
  });
});
