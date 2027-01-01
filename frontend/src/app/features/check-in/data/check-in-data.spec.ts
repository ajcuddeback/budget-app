import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../core/api-error';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { Choice, Figures, Item, Money, Step, Week } from './check-in.models';
import {
  Formatters,
  categoryChips,
  choiceEffect,
  dueNextWeekSaid,
  incomeSaid,
  isNegative,
  isPositive,
  isZero,
  magnitude,
  nextWeekFigure,
  nothingToAsk,
  progress,
  sameAmount,
  shownSteps,
  doneWell,
  staleItems,
  staleSaid,
  stepStatus,
  stepperSaid,
  streakSaid,
  summary,
  surplusSaid,
  weekNumber,
  weekResult,
  withVersion,
} from './check-in-text';

const usd = (amount: string): Money => ({ amount, currency: 'USD' });

/** Formatters that show their inputs, so a test reads which figure went where. */
const f: Formatters = {
  money: (money) => `$${money.amount}`,
  date: (iso) => `<${iso}>`,
  month: (period) => `[${period}]`,
  list: (parts) => parts.join(' & '),
  t: (key: MessageKey, params?: MessageParams) => `${key}${JSON.stringify(params ?? {})}`,
};

/** The canvas's step 4 figures, as the server computed them (CheckInIT reconciles them). */
const CANVAS: Figures = {
  weekTarget: usd('550.0000'),
  weekSpending: usd('487.0000'),
  surplus: usd('63.0000'),
  free: usd('611.5700'),
  base: usd('480.0000'),
  basePerDay: usd('68.5700'),
  rolledOver: usd('543.0000'),
  rolledPerDay: usd('77.5700'),
  surplusAllocatable: true,
  soFar: true,
};

function step(name: Step['step'], overrides: Partial<Step> = {}): Step {
  return {
    step: name,
    answered: false,
    questions: 0,
    answeredCount: 0,
    items: [],
    income: null,
    more: null,
    weekSpending: null,
    bills: null,
    stillToPay: null,
    billChoices: null,
    figures: null,
    choices: null,
    dueNextWeek: null,
    streak: null,
    ...overrides,
  };
}

function week(overrides: Partial<Week> = {}): Week {
  return {
    week: '2026-W34',
    weekStart: '2026-08-17',
    weekEnd: '2026-08-23',
    windowStart: '2026-08-17',
    status: 'DRAFT',
    version: 6,
    basis: 'a'.repeat(64),
    startedBy: null,
    completedAt: null,
    completedBy: null,
    currency: 'USD',
    otherCurrencyRows: 0,
    byRule: { categorized: 0, charges: 0 },
    steps: [],
    snapshot: null,
    outcome: [],
    ...overrides,
  };
}

describe('amounts are inspected, never computed', () => {
  it('reads the sign from the string, and a zero is neither sign', () => {
    expect(isNegative(usd('-31.1000'))).toBe(true);
    expect(isPositive(usd('63.0000'))).toBe(true);
    expect(isZero(usd('-0.0000'))).toBe(true);
    expect(isNegative(usd('-0.0000'))).toBe(false);
    expect(isPositive(usd('0'))).toBe(false);
  });

  it('drops the sign by string surgery and compares exactly at any scale', () => {
    expect(magnitude(usd('-126.0000')).amount).toBe('126.0000');
    expect(sameAmount(usd('2620'), usd('2620.0000'))).toBe(true);
    expect(sameAmount(usd('2620.0001'), usd('2620.0000'))).toBe(false);
    expect(sameAmount(usd('1'), { amount: '1', currency: 'EUR' })).toBe(false);
  });
});

describe('the week', () => {
  it('reads the week number, and nothing from a malformed one', () => {
    expect(weekNumber('2026-W34')).toBe(34);
    expect(weekNumber('2026-W3')).toBe(0);
  });

  it('orders the shown steps as the canvas does, and counts only those', () => {
    const shown = week({
      steps: [step('NEXT_WEEK'), step('WHATS_NEW', { answered: true }), step('CATEGORIZE')],
    });
    expect(shownSteps(shown).map((s) => s.step)).toEqual(['WHATS_NEW', 'CATEGORIZE', 'NEXT_WEEK']);
    expect(progress(shown)).toEqual({ answered: 1, shown: 3 });
  });

  it('says how much of a step is waiting', () => {
    expect(stepStatus(step('BILLS')).key).toBe('checkIn.status.nothingToAnswer');
    expect(stepStatus(step('WHATS_NEW', { questions: 2, answeredCount: 2 })).key).toBe(
      'checkIn.status.bothHandled',
    );
    expect(stepStatus(step('CATEGORIZE', { questions: 3, answeredCount: 3 })).key).toBe(
      'checkIn.status.allHandled',
    );
    expect(stepStatus(step('CATEGORIZE', { questions: 3, answeredCount: 2 })).key).toBe(
      'checkIn.status.waitingOne',
    );
    expect(stepStatus(step('CATEGORIZE', { questions: 3, answeredCount: 0 }))).toEqual({
      key: 'checkIn.status.waiting',
      params: { count: 3 },
    });
  });
});

describe('step 4, in the server’s figures', () => {
  it('names the week’s result from the surplus’s sign, and an overspend by its size', () => {
    expect(weekResult(CANVAS, f)).toEqual({
      key: 'checkIn.next.headingUnder',
      params: { amount: '$63.0000' },
    });
    expect(weekResult({ ...CANVAS, surplus: usd('-40.0000') }, f)).toEqual({
      key: 'checkIn.next.headingOver',
      params: { amount: '$40.0000' },
    });
    expect(weekResult({ ...CANVAS, surplus: usd('0.0000') }, f).key).toBe(
      'checkIn.next.headingOnTarget',
    );
    expect(weekResult({ ...CANVAS, weekTarget: null, surplus: null }, f).key).toBe(
      'checkIn.next.headingFirst',
    );
  });

  it('ticks a done week green only when it did not go over', () => {
    const next = (surplus: string | null) =>
      step('NEXT_WEEK', {
        answered: true,
        figures: { ...CANVAS, surplus: surplus === null ? null : usd(surplus) },
      });
    expect(doneWell(next('63.0000'))).toBe(true);
    expect(doneWell(next('0.0000'))).toBe(true);
    expect(doneWell(next(null))).toBe(true);
    expect(doneWell(next('-40.0000'))).toBe(false);
    expect(doneWell({ ...next('63.0000'), answered: false })).toBe(false);
    expect(doneWell(step('BILLS', { answered: true }))).toBe(true);
  });

  it('shows the rolled-over figure only when rolling over is the answer', () => {
    expect(nextWeekFigure(CANVAS, false)).toEqual({
      amount: usd('480.0000'),
      perDay: usd('68.5700'),
    });
    expect(nextWeekFigure(CANVAS, true)).toEqual({
      amount: usd('543.0000'),
      perDay: usd('77.5700'),
    });
  });

  it('describes each choice from its preview, and says nothing moves', () => {
    const goal: Choice = {
      choice: 'GOAL',
      debtId: null,
      debtName: null,
      payoffMonthNow: null,
      payoffMonthWith: null,
      goalId: 'g',
      goalName: 'Emergency fund',
      savedNow: usd('2340.0000'),
      savedWith: usd('2403.0000'),
      target: usd('6000.0000'),
    };
    const [moves, never] = choiceEffect(goal, CANVAS, f);
    expect(moves.params).toEqual({
      goal: 'Emergency fund',
      from: '$2340.0000',
      to: '$2403.0000',
      target: '$6000.0000',
    });
    expect(never.key).toBe('checkIn.choice.goalNeverMoves');
    // With a From account the line says where it comes from instead of "never moves money".
    expect(choiceEffect(goal, CANVAS, f, 'Checking')[1]).toEqual({
      key: 'checkIn.choice.goalSetAsideFrom',
      params: { amount: '$63.0000', goal: 'Emergency fund', account: 'Checking' },
    });

    const debt: Choice = {
      ...goal,
      choice: 'DEBT',
      debtId: 'd',
      debtName: 'Visa •8823',
      goalId: null,
      goalName: null,
      payoffMonthNow: '2027-04',
      payoffMonthWith: '2027-03',
    };
    expect(choiceEffect(debt, CANVAS, f)[0]).toEqual({
      key: 'checkIn.choice.debtMoves',
      params: { debt: 'Visa •8823', from: '[2027-04]', to: '[2027-03]' },
    });
    expect(choiceEffect({ ...debt, payoffMonthWith: '2027-04' }, CANVAS, f)[0].key).toBe(
      'checkIn.choice.debtSameMonth',
    );
    // Interest is charged once a month (ADR-0043): only when the server says the surplus would
    // carry the month's interest does the page say so, with the server's figure.
    expect(choiceEffect(debt, CANVAS, f).map((said) => said.key)).toEqual([
      'checkIn.choice.debtMoves',
      'checkIn.choice.debtNeverMoves',
    ]);
    expect(choiceEffect(debt, CANVAS, f, 'Checking')[1]).toEqual({
      key: 'checkIn.choice.debtTakenFrom',
      params: { amount: '$63.0000', debt: 'Visa •8823', account: 'Checking' },
    });
    expect(choiceEffect({ ...debt, monthInterest: usd('128.7000') }, CANVAS, f)[1]).toEqual({
      key: 'checkIn.choice.debtCarriesInterest',
      params: { debt: 'Visa •8823', interest: '$128.7000' },
    });
    // Rolling over plans a figure and moves no money, and says so (CLAUDE.md #13).
    expect(choiceEffect({ ...goal, choice: 'ROLL_OVER', goalId: null }, CANVAS, f)).toEqual([
      { key: 'checkIn.choice.rollOver', params: { amount: '$543.0000' } },
      { key: 'checkIn.choice.noMoneyMoves' },
    ]);
  });

  it('shows a streak only from two weeks, and its months only when they differ', () => {
    expect(streakSaid({ weeks: 1, debtFreeFrom: null, debtFreeTo: null }, f)).toBeNull();
    expect(streakSaid({ weeks: 4, debtFreeFrom: null, debtFreeTo: null }, f)?.key).toBe(
      'checkIn.next.streak',
    );
    expect(streakSaid({ weeks: 4, debtFreeFrom: '2027-07', debtFreeTo: '2027-03' }, f)).toEqual({
      key: 'checkIn.next.streakMoved',
      params: { count: 4, from: '[2027-07]', to: '[2027-03]' },
    });
  });

  it('counts and lists the bills due next week through the locale’s list', () => {
    expect(dueNextWeekSaid([], f)).toBeNull();
    expect(
      dueNextWeekSaid([{ billId: 'b', billName: 'Car payment', dueDate: '2026-08-24' }], f),
    ).toEqual({ key: 'checkIn.next.dueNextWeekOne', params: { bills: 'Car payment' } });
    expect(
      dueNextWeekSaid(
        [
          { billId: 'c', billName: 'Cleaner', dueDate: '2026-08-25' },
          { billId: 't', billName: 'Council tax', dueDate: '2026-08-27' },
        ],
        f,
      ),
    ).toEqual({
      key: 'checkIn.next.dueNextWeek',
      params: { count: 2, bills: 'Cleaner & Council tax' },
    });
  });

  it('measures the week against its figure from the server’s surplus alone', () => {
    expect(surplusSaid(null, f)).toBeNull();
    expect(surplusSaid({ ...CANVAS, surplus: null }, f)).toBeNull();
    expect(surplusSaid(CANVAS, f)).toEqual({
      said: { key: 'checkIn.surplus.under', params: { amount: '$63.0000' } },
      over: false,
    });
    // Not 550 − 487: whatever the server sent, by its sign and size.
    expect(surplusSaid({ ...CANVAS, surplus: usd('-40.0000') }, f)).toEqual({
      said: { key: 'checkIn.surplus.over', params: { amount: '$40.0000' } },
      over: true,
    });
    expect(surplusSaid({ ...CANVAS, surplus: usd('0.0000') }, f)?.said.key).toBe(
      'checkIn.surplus.onTarget',
    );
  });
});

describe('the stepper', () => {
  const steps = [
    step('WHATS_NEW', { answered: true, questions: 1, answeredCount: 1 }),
    step('CATEGORIZE', { questions: 3 }),
    step('NEXT_WEEK', { questions: 1 }),
  ];

  it('names the step on screen among those shown, and how many are done', () => {
    expect(stepperSaid(steps, 1, f)).toEqual({
      key: 'checkIn.stepper',
      params: { current: 2, total: 3, name: 'checkIn.step.CATEGORIZE{}', done: 1 },
    });
    expect(stepperSaid([], 0, f)).toBeNull();
  });

  it('is nothing to ask only when no step and no other list has a question', () => {
    expect(nothingToAsk([step('NEXT_WEEK')], 0)).toBe(true);
    expect(nothingToAsk([step('NEXT_WEEK')], 1)).toBe(false);
    expect(nothingToAsk(steps, 0)).toBe(false);
  });
});

describe('category chips', () => {
  const row = {
    itemKey: 'cat.t',
    ruleCategoryId: null,
    ruleCategoryName: null,
    preAnswer: null,
    answer: null,
  } as unknown as Item;

  it('offers the chosen category, then the rule’s, never more than two and never a guess', () => {
    expect(categoryChips(row)).toEqual([]);
    const ruled = { ...row, ruleCategoryId: 'c1', ruleCategoryName: 'Dining' } as Item;
    expect(categoryChips(ruled)).toEqual([{ id: 'c1', name: 'Dining' }]);
    const chosen = {
      ...ruled,
      answer: { choice: 'CATEGORY', categoryId: 'c2', categoryName: 'Groceries' },
    } as unknown as Item;
    expect(categoryChips(chosen)).toEqual([
      { id: 'c2', name: 'Groceries' },
      { id: 'c1', name: 'Dining' },
    ]);
    const same = {
      ...ruled,
      answer: { choice: 'CATEGORY', categoryId: 'c1', categoryName: 'Dining' },
    } as unknown as Item;
    expect(categoryChips(same)).toEqual([{ id: 'c1', name: 'Dining' }]);
  });
});

describe('income reads from its receipt, with the deposit as a hint', () => {
  const line = {
    incomeSourceId: 'i',
    name: 'Northwind Systems',
    expectedDate: '2026-08-20',
    expected: usd('2620.0000'),
    received: false,
    receivedAmount: null,
    transactionId: 't',
    date: '2026-08-19',
    actual: usd('2620'),
    accountId: 'a',
    accountName: 'Northbank',
    accountLastFour: '4412',
  };

  it('says a received paycheck arrived, at what was received', () => {
    expect(incomeSaid({ ...line, received: true, receivedAmount: usd('2580') }, f)).toEqual([
      {
        key: 'checkIn.income.landed',
        params: { name: 'Northwind Systems', date: '<2026-08-20>', amount: '$2580' },
      },
    ]);
  });

  it('gives a paycheck not received its plan, and a matching deposit only as a hint', () => {
    const said = incomeSaid(line, f);
    expect(said[0]).toEqual({
      key: 'checkIn.income.notYet',
      params: { name: 'Northwind Systems', date: '<2026-08-20>', amount: '$2620.0000' },
    });
    expect(said[1].key).toBe('checkIn.income.hint');
    expect(said[1].params?.['date']).toBe('<2026-08-19>');
    expect(incomeSaid({ ...line, transactionId: null, actual: null, date: null }, f)).toHaveLength(
      1,
    );
  });
});

describe('answers', () => {
  it('sends the answer’s version only when it replaces one', () => {
    const item = { answer: null } as unknown as Item;
    expect(withVersion(item, { choice: 'LEAVE' })).toEqual({ choice: 'LEAVE' });
    const answered = { answer: { version: 3 } } as unknown as Item;
    expect(withVersion(answered, { choice: 'LEAVE' })).toEqual({ choice: 'LEAVE', version: 3 });
  });
});

describe('a stale refusal', () => {
  it('reads every item and its reason, and nothing from another error', () => {
    const error = new ApiError(409, 'check-in-stale', {
      items: [
        { itemKey: 'cat.1', reason: 'subject-changed' },
        { reason: 'basis-changed' },
        'nonsense',
      ],
    });
    expect(staleItems(error)).toEqual([
      { itemKey: 'cat.1', reason: 'subject-changed' },
      { itemKey: null, reason: 'basis-changed' },
    ]);
    expect(staleItems(new ApiError(409, 'stale-version', { items: [] }))).toEqual([]);
  });

  it('gives every reason a sentence, and an unknown one the generic sentence', () => {
    for (const reason of [
      'subject-changed',
      'subject-gone',
      'target-archived',
      'already-recorded',
      'bill-inactive',
      'transaction-attached-elsewhere',
      'goal-archived',
      'debt-paid-off',
      'limit-reached',
      'surplus-changed',
      'basis-changed',
      'pay-the-card',
    ]) {
      expect(staleSaid(reason).key).toBe(`checkIn.stale.${reason}`);
    }
    expect(staleSaid('from-a-newer-server').key).toBe('checkIn.stale.unknown');
  });
});

describe('the completed summary', () => {
  it('says what was written, linking each record to where it lives', () => {
    const base = {
      byRule: false,
      transactionId: null,
      payeeName: null,
      categoryId: null,
      categoryName: null,
      billId: null,
      billName: null,
      dueDate: null,
      goalId: null,
      goalName: null,
      debtId: null,
      debtName: null,
      amount: null,
      remember: false,
      recordDebtPayment: false,
    };
    const done = week({
      status: 'COMPLETED',
      snapshot: {
        weekTarget: usd('550.0000'),
        weekSpending: usd('487.0000'),
        rolledOver: null,
        nextWeekTarget: usd('480.0000'),
        debtFreeMonth: null,
      },
      outcome: [
        { ...base, kind: 'CATEGORIZE', choice: 'CATEGORY', remember: true },
        { ...base, kind: 'CATEGORIZE', choice: 'CATEGORY', byRule: true },
        { ...base, kind: 'BILL_CHARGE', choice: 'ATTACH', billName: 'Internet', remember: true },
        {
          ...base,
          kind: 'ALLOCATION',
          choice: 'GOAL',
          goalId: 'g',
          goalName: 'Emergency fund',
          amount: usd('63.0000'),
        },
      ],
    });

    const lines = summary(done, f);

    expect(lines.map((line) => line.said.key)).toEqual([
      'checkIn.summary.filed',
      'checkIn.summary.byRule',
      'checkIn.summary.rememberedOne',
      'checkIn.summary.attachedRemembered',
      'checkIn.summary.goal',
      'checkIn.summary.nextWeek',
    ]);
    expect(lines[4].link).toEqual(['/goals', 'g']);
    expect(lines[5].said.params).toEqual({ amount: '$480.0000' });
  });
});
