import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ENGLISH, MessageKey, MessageParams } from '../../../core/i18n/messages';
import {
  HistoryWords,
  PlanHistory,
  PlanMilestone,
  actualSeries,
  hasActualLine,
  milestoneMarkers,
  paidMostRecentFirst,
  planChangeSaid,
  projectionPoints,
  todayMarker,
} from './debt-history.models';
import { DebtPlanService } from './debt-plan.service';
import { DebtsService } from './debts.service';

/** English, with `{name}` filled in, so a test reads what the household would. */
const words: HistoryWords = {
  t: (key: MessageKey, params: MessageParams = {}) =>
    ENGLISH[key].replace(/\{(\w+)\}/g, (_, name: string) => String(params[name] ?? '')),
  money: (amount) => `$${amount}`,
  date: (day) => `d:${day}`,
};

const HISTORY: PlanHistory = {
  currency: 'USD',
  startsOn: '2026-06-30',
  startsWith: { part: 'PLAN', name: null },
  points: [
    { day: '2026-06-30', balance: '28000.0000' },
    { day: '2026-12-02', balance: '26480.0000' },
  ],
  milestones: [],
  paidByMonth: [
    { month: '2026-10', paid: '645.0000' },
    { month: '2026-11', paid: '700.0000' },
  ],
};

const changed = (patch: Partial<PlanMilestone>): PlanMilestone => ({
  day: '2026-09-01',
  kind: 'PLAN_CHANGED',
  debtName: null,
  strategy: 'AVALANCHE',
  monthlyAmount: '645.0000',
  previousStrategy: 'AVALANCHE',
  previousMonthlyAmount: '645.0000',
  ...patch,
});

describe('the plan history and kept balance requests', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it.each(['1y', 'all'] as const)('asks for GET /api/debt-plan/history?range=%s', (range) => {
    TestBed.inject(DebtPlanService).history(range).subscribe();

    const request = http.expectOne((r) => r.url === '/api/debt-plan/history');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('range')).toBe(range);
    expect(request.request.params.keys()).toEqual(['range']);
    request.flush(HISTORY);
  });

  it('reads a debt’s kept balances, a page at a time', () => {
    TestBed.inject(DebtsService).keptBalances('d1', 2, 25).subscribe();

    const request = http.expectOne((r) => r.url === '/api/debts/d1/balances');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('25');
    request.flush({ content: [], page: 2, size: 25, totalElements: 0, totalPages: 0 });
  });

  it('adds an old statement with the balance as the string it was typed', () => {
    TestBed.inject(DebtsService)
      .addPastBalance('d1', { date: '2026-06-30', balance: '6720.50' })
      .subscribe();

    const request = http.expectOne('/api/debts/d1/past-balances');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ date: '2026-06-30', balance: '6720.50' });
    expect(typeof (request.request.body as { balance: unknown }).balance).toBe('string');
    request.flush(
      {
        id: 'a1',
        date: '2026-06-30',
        balance: '6720.5000',
        source: 'PAST_STATEMENT',
        removable: true,
      },
      { status: 201, statusText: 'Created' },
    );
  });

  it('removes an old statement by its own id', () => {
    TestBed.inject(DebtsService).removePastBalance('d1', 'a/1').subscribe();

    const request = http.expectOne('/api/debts/d1/past-balances/a%2F1');
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});

describe('composing the Balance to zero chart', () => {
  it('draws the Actual line day by day, apart from the projections, as the server sent it', () => {
    const line = actualSeries(HISTORY, words);

    expect(line).not.toBeNull();
    expect(line?.role).toBe('selected');
    expect(line?.apart).toBe(true);
    expect(line?.points).toEqual([
      { month: '2026-06', day: '2026-06-30', label: 'd:2026-06-30', amount: '28000.0000' },
      { month: '2026-12', day: '2026-12-02', label: 'd:2026-12-02', amount: '26480.0000' },
    ]);
    // Said in words, from the same strings: it is the chart's text alternative.
    expect(line?.said).toBe('Actual: $28000.0000 on d:2026-06-30, $26480.0000 on d:2026-12-02.');
  });

  it('has no Actual line before there is history, or with a single point', () => {
    const none: PlanHistory = { ...HISTORY, startsOn: null, startsWith: null, points: [] };
    const one: PlanHistory = { ...HISTORY, points: [HISTORY.points[1]] };

    expect(hasActualLine(none)).toBe(false);
    expect(actualSeries(none, words)).toBeNull();
    expect(actualSeries(one, words)).toBeNull();
    expect(actualSeries(null, words)).toBeNull();
  });

  it('starts each projection at today and puts every later month on its first day', () => {
    const placed = projectionPoints(
      [
        { month: '2026-12', balance: '26480.0000' },
        { month: '2027-01', balance: '25700.0000' },
        { month: '2027-02', balance: '24900.0000' },
      ],
      '2026-12-02',
      (month) => `m:${month}`,
    );

    expect(placed.map((point) => point.day)).toEqual(['2026-12-02', '2027-01-01', '2027-02-01']);
    expect(placed.map((point) => point.amount)).toEqual(['26480.0000', '25700.0000', '24900.0000']);
    expect(placed[0].label).toBe('m:2026-12');
  });

  it('never places a projection before today, even from a first month that is already past', () => {
    const [point] = projectionPoints(
      [{ month: '2026-11', balance: '1.0000' }],
      '2026-12-02',
      (month) => month,
    );
    expect(point.day).toBe('2026-12-02');
  });

  it('drops months already over instead of stacking them on today', () => {
    const placed = projectionPoints(
      [
        { month: '2026-10', balance: '3.0000' },
        { month: '2026-11', balance: '2.0000' },
        { month: '2026-12', balance: '1.0000' },
        { month: '2027-01', balance: '0.0000' },
      ],
      '2026-12-02',
      (month) => month,
    );
    expect(placed.map((point) => [point.day, point.amount])).toEqual([
      ['2026-12-02', '1.0000'],
      ['2027-01-01', '0.0000'],
    ]);
  });

  it('keeps only the latest past month at today when none opens this month', () => {
    const placed = projectionPoints(
      [
        { month: '2026-10', balance: '3.0000' },
        { month: '2026-11', balance: '2.0000' },
        { month: '2027-01', balance: '0.0000' },
      ],
      '2026-12-02',
      (month) => month,
    );
    expect(placed.map((point) => [point.day, point.amount])).toEqual([
      ['2026-12-02', '2.0000'],
      ['2027-01-01', '0.0000'],
    ]);
  });

  it('labels the Today marker on its own day, short on the plot', () => {
    expect(todayMarker('2026-12-02', words)).toEqual({
      month: '2026-12',
      day: '2026-12-02',
      label: 'Today',
      short: 'Today',
    });
  });

  it('words a paid-off milestone with its debt, and its date for a reader without the picture', () => {
    const [marker] = milestoneMarkers(
      [changed({ kind: 'PAID_OFF', day: '2026-10-01', debtName: 'Visa', strategy: null })],
      words,
    );

    expect(marker).toEqual({
      month: '2026-10',
      day: '2026-10-01',
      label: 'Visa paid off · d:2026-10-01',
    });
  });

  describe('wording a plan change from what the server reports', () => {
    it('a different strategy is a switch', () => {
      expect(
        planChangeSaid(changed({ strategy: 'SNOWBALL', previousStrategy: 'AVALANCHE' }), words),
      ).toBe('Switched to snowball');
      expect(
        planChangeSaid(changed({ strategy: 'AVALANCHE', previousStrategy: 'SNOWBALL' }), words),
      ).toBe('Switched to avalanche');
      expect(
        planChangeSaid(changed({ strategy: 'CUSTOM', previousStrategy: 'SNOWBALL' }), words),
      ).toBe('Switched to your own order');
    });

    it('a different monthly total says both figures, as the server wrote them', () => {
      expect(
        planChangeSaid(
          changed({ monthlyAmount: '745.0000', previousMonthlyAmount: '645.0000' }),
          words,
        ),
      ).toBe('Monthly total $645.0000 → $745.0000');
    });

    it('says both when both moved, and nothing about a total with the same value', () => {
      expect(
        planChangeSaid(
          changed({
            strategy: 'SNOWBALL',
            previousStrategy: 'AVALANCHE',
            monthlyAmount: '745.0000',
            previousMonthlyAmount: '645.0000',
          }),
          words,
        ),
      ).toBe('Switched to snowball · Monthly total $645.0000 → $745.0000');
      expect(
        planChangeSaid(changed({ monthlyAmount: '645', previousMonthlyAmount: '645.0000' }), words),
      ).toBe('Plan changed');
    });

    it('a custom plan whose strategy and total did not move changed its order', () => {
      expect(
        planChangeSaid(changed({ strategy: 'CUSTOM', previousStrategy: 'CUSTOM' }), words),
      ).toBe('Your own order changed');
    });

    it('an unknown strategy from a newer server is a plain change, never its raw code', () => {
      expect(
        planChangeSaid(changed({ strategy: 'FUTURE', previousStrategy: 'AVALANCHE' }), words),
      ).toBe('Plan changed');
    });
  });

  it('lists passed months most recent first without touching the server’s order', () => {
    const sent = HISTORY.paidByMonth;
    expect(paidMostRecentFirst(sent).map((row) => row.month)).toEqual(['2026-11', '2026-10']);
    expect(sent.map((row) => row.month)).toEqual(['2026-10', '2026-11']);
  });
});
