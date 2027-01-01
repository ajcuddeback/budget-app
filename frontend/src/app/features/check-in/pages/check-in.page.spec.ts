import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
} from '../../../testing/helpers';
import { IncomeService } from '../../bills/data/income.service';
import { TransactionCandidate } from '../../transactions/data/plan-link.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Account } from '../../accounts/data/account.models';
import { GoalsService } from '../../goals/data/goals.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { IncomeLine, Item, Money, Step, Week } from '../data/check-in.models';
import { CheckInService } from '../data/check-in.service';
import { PlanLinkService } from '../../transactions/data/plan-link.service';
import { CheckInPage } from './check-in.page';

const usd = (amount: string): Money => ({ amount, currency: 'USD' });

const ITEM: Item = {
  itemKey: 'cat.t1',
  kind: 'CATEGORIZE',
  question: true,
  transactionId: 't1',
  transactionVersion: 0,
  date: '2026-08-19',
  amount: usd('-18.5000'),
  payeeName: 'SQ *BLUE BOTTLE',
  accountId: 'a1',
  accountName: 'Northbank',
  accountLastFour: '4412',
  billId: null,
  billName: null,
  dueDate: null,
  expected: null,
  usual: null,
  multiple: null,
  skips: null,
  reason: null,
  suggestedBillId: null,
  suggestedDueDate: null,
  debtPrompt: null,
  ruleCategoryId: null,
  ruleCategoryName: null,
  preAnswer: null,
  answer: null,
};

const ALLOC: Item = { ...ITEM, itemKey: 'alloc', kind: 'ALLOCATION', payeeName: null };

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

const NEXT_WEEK = step('NEXT_WEEK', {
  questions: 1,
  items: [ALLOC],
  figures: {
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
  },
  choices: [
    {
      choice: 'GOAL',
      debtId: null,
      debtName: null,
      payoffMonthNow: null,
      payoffMonthWith: null,
      goalId: 'g1',
      goalName: 'Emergency fund',
      savedNow: usd('2340.0000'),
      savedWith: usd('2403.0000'),
      target: usd('6000.0000'),
    },
    {
      choice: 'ROLL_OVER',
      debtId: null,
      debtName: null,
      payoffMonthNow: null,
      payoffMonthWith: null,
      goalId: null,
      goalName: null,
      savedNow: null,
      savedWith: null,
      target: null,
    },
  ],
});

const DRAFT: Week = {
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
  steps: [step('CATEGORIZE', { questions: 1, items: [ITEM] }), NEXT_WEEK],
  snapshot: null,
  outcome: [],
};

describe('CheckInPage', () => {
  const service = {
    current: vi.fn(),
    get: vi.fn(),
    start: vi.fn(),
    answer: vi.fn(),
    clearAnswer: vi.fn(),
    complete: vi.fn(),
    discard: vi.fn(),
  };
  const categories = { list: vi.fn() };
  const income = { receive: vi.fn(), get: vi.fn() };
  const accountsService = { list: vi.fn() };
  const planLinks = { deposits: vi.fn(), billTransactions: vi.fn() };
  const goalsService = { list: vi.fn() };

  async function render(
    options: {
      week?: Week;
      role?: HouseholdRole;
      accounts?: readonly Partial<Account>[];
      goals?: readonly { id: string; accountId: string | null }[];
    } = {},
  ): Promise<ComponentFixture<CheckInPage>> {
    for (const fn of [
      ...Object.values(service),
      categories.list,
      income.receive,
      income.get,
      accountsService.list,
      goalsService.list,
      planLinks.deposits,
      planLinks.billTransactions,
    ]) {
      fn.mockReset();
    }
    accountsService.list.mockReturnValue(of({ content: options.accounts ?? [] }));
    goalsService.list.mockReturnValue(of({ content: options.goals ?? [] }));
    planLinks.deposits.mockReturnValue(of([]));
    localStorage.clear();
    service.current.mockReturnValue(of(options.week ?? DRAFT));
    categories.list.mockReturnValue(
      of({
        content: [
          {
            id: 'c8',
            name: 'Eating Out',
            kind: 'EXPENSE',
            parentId: null,
            parentName: null,
            archived: false,
            createdAt: '',
            updatedAt: '',
            version: 0,
          },
          {
            id: 'c9',
            name: 'Old',
            kind: 'EXPENSE',
            parentId: null,
            parentName: null,
            archived: true,
            createdAt: '',
            updatedAt: '',
            version: 0,
          },
        ],
        page: 0,
        size: 200,
        totalElements: 2,
        totalPages: 1,
      }),
    );
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: fakeAuth({
            ...OWNER,
            household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD', role: options.role ?? 'OWNER' },
          }),
        },
        { provide: CheckInService, useValue: service },
        { provide: CategoriesService, useValue: categories },
        { provide: IncomeService, useValue: income },
        { provide: AccountsService, useValue: accountsService },
        { provide: PlanLinkService, useValue: planLinks },
        { provide: GoalsService, useValue: goalsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(CheckInPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<CheckInPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<CheckInPage>): string => root(fixture).textContent ?? '';

  it('opens the current week and shows the server’s figure in a live region', async () => {
    const fixture = await render();

    expect(service.current).toHaveBeenCalled();
    expect(text(fixture)).toContain("Four small steps, then you're done");
    const live = root(fixture).querySelector('[aria-live="polite"]');
    expect(live?.textContent).toContain('$480.00');
    expect(live?.textContent).toContain('About $68.57 a day');
  });

  it('preselects nothing in step 4', async () => {
    const fixture = await render();

    const radios = [...root(fixture).querySelectorAll<HTMLInputElement>('input[type="radio"]')];
    expect(radios).toHaveLength(2);
    expect(radios.some((radio) => radio.checked)).toBe(false);
  });

  it('renders each payee in its own dir="auto" element', async () => {
    const fixture = await render();

    const payee = [...root(fixture).querySelectorAll('[dir="auto"]')].find((node) =>
      node.textContent?.includes('SQ *BLUE BOTTLE'),
    );
    expect(payee).toBeDefined();
  });

  it('offers only active categories', async () => {
    const fixture = await render();

    const options = [...root(fixture).querySelectorAll('select option')].map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toContain('Eating Out');
    expect(options).not.toContain('Old');
  });

  it('sends the server’s own surplus as the allocation and shows the week it answers with', async () => {
    const fixture = await render();
    const answered: Week = {
      ...DRAFT,
      steps: [
        DRAFT.steps[0],
        {
          ...NEXT_WEEK,
          items: [
            {
              ...ALLOC,
              answer: {
                choice: 'ROLL_OVER',
                categoryId: null,
                categoryName: null,
                billId: null,
                billName: null,
                dueDate: null,
                goalId: null,
                debtId: null,
                amount: usd('63.0000'),
                remember: false,
                recordDebtPayment: false,
                byRule: false,
                answeredBy: null,
                version: 0,
              },
            },
          ],
        },
      ],
    };
    service.answer.mockReturnValue(of(answered));

    const roll = root(fixture).querySelectorAll<HTMLInputElement>('input[type="radio"]')[1];
    roll.click();
    roll.dispatchEvent(new Event('change'));
    await settle(fixture);

    expect(service.answer).toHaveBeenCalledWith('2026-W34', 'alloc', {
      choice: 'ROLL_OVER',
      amount: '63.0000',
    });
    expect(root(fixture).querySelector('[aria-live="polite"]')?.textContent).toContain('$543.00');
  });

  describe('the surplus’s From account (#88, #89)', () => {
    const account = (id: string, name: string, currency = 'USD'): Partial<Account> => ({
      id,
      name,
      currency,
      archived: false,
    });
    const goalRadio = (fixture: ComponentFixture<CheckInPage>) =>
      root(fixture).querySelectorAll<HTMLInputElement>('input[type="radio"]')[0];
    const pick = async (fixture: ComponentFixture<CheckInPage>) => {
      service.answer.mockReturnValue(of(DRAFT));
      goalRadio(fixture).click();
      goalRadio(fixture).dispatchEvent(new Event('change'));
      await settle(fixture);
    };
    /** The week as the server answers once the goal is chosen, with the account it echoes. */
    const answeredWith = (accountId: string | null): Week => ({
      ...DRAFT,
      steps: [
        DRAFT.steps[0],
        {
          ...NEXT_WEEK,
          items: [
            {
              ...ALLOC,
              answer: {
                choice: 'GOAL',
                categoryId: null,
                categoryName: null,
                billId: null,
                billName: null,
                dueDate: null,
                goalId: 'g1',
                debtId: null,
                amount: usd('63.0000'),
                remember: false,
                recordDebtPayment: false,
                byRule: false,
                answeredBy: null,
                version: 0,
                accountId,
              },
            },
          ],
        },
      ],
    });

    it('preselects the one open account in the surplus’s currency and sends it', async () => {
      const fixture = await render({
        accounts: [account('a1', 'Checking'), account('a2', 'Euro', 'EUR')],
        goals: [{ id: 'g1', accountId: 'a9' }],
      });

      await pick(fixture);

      expect(service.answer).toHaveBeenCalledWith('2026-W34', 'alloc', {
        choice: 'GOAL',
        goalId: 'g1',
        amount: '63.0000',
        accountId: 'a1',
      });
    });

    it('shows Choose an account when there are several, and sends the one picked', async () => {
      const fixture = await render({
        accounts: [account('a1', 'Checking'), account('a3', 'Savings')],
        goals: [{ id: 'g1', accountId: 'a9' }],
      });
      await pick(fixture);
      expect(service.answer).toHaveBeenCalledWith('2026-W34', 'alloc', {
        choice: 'GOAL',
        goalId: 'g1',
        amount: '63.0000',
      });

      service.answer.mockReturnValue(of(answeredWith(null)));
      goalRadio(fixture).click();
      goalRadio(fixture).dispatchEvent(new Event('change'));
      await settle(fixture);
      const select = root(fixture).querySelector<HTMLSelectElement>('#surplus-from')!;
      expect(root(fixture).querySelector('label[for="surplus-from"]')?.textContent).toContain(
        'From',
      );
      expect(select.options[0].textContent).toContain('Choose an account');
      expect(select.value).toBe('');

      select.value = 'a3';
      select.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);

      expect(service.answer).toHaveBeenLastCalledWith('2026-W34', 'alloc', {
        choice: 'GOAL',
        goalId: 'g1',
        amount: '63.0000',
        accountId: 'a3',
        version: 0,
      });
    });

    it('offers no picker for a goal kept in no account, and sends the older body', async () => {
      const fixture = await render({
        accounts: [account('a1', 'Checking')],
        goals: [{ id: 'g1', accountId: null }],
      });
      service.answer.mockReturnValue(of(answeredWith(null)));

      goalRadio(fixture).click();
      goalRadio(fixture).dispatchEvent(new Event('change'));
      await settle(fixture);

      expect(service.answer).toHaveBeenCalledWith('2026-W34', 'alloc', {
        choice: 'GOAL',
        goalId: 'g1',
        amount: '63.0000',
      });
      expect(root(fixture).querySelector('#surplus-from')).toBeNull();
    });

    it('stops saying it moves no money once an account is chosen', async () => {
      const fixture = await render({
        accounts: [account('a1', 'Checking')],
        goals: [{ id: 'g1', accountId: 'a9' }],
        week: answeredWith('a1'),
      });

      expect(text(fixture)).toContain(
        'Records $63.00 set aside for Emergency fund today, from Checking.',
      );
      expect(text(fixture)).not.toContain('Move the money yourself');
    });

    it('still says it moves no money while no account is chosen', async () => {
      const fixture = await render({
        accounts: [account('a1', 'Checking')],
        goals: [{ id: 'g1', accountId: 'a9' }],
        week: answeredWith(null),
      });

      expect(text(fixture)).toContain('Move the money yourself');
    });

    it('offers no picker to a viewer', async () => {
      const fixture = await render({
        role: 'VIEWER',
        accounts: [account('a1', 'Checking')],
        goals: [{ id: 'g1', accountId: 'a9' }],
        week: answeredWith('a1'),
      });

      expect(root(fixture).querySelector('#surplus-from')).toBeNull();
    });
  });

  describe('step 1 keeps questions apart from information', () => {
    const paycheck: IncomeLine = {
      incomeSourceId: 'i1',
      name: 'Northwind Systems',
      expectedDate: '2026-08-20',
      expected: usd('2620.0000'),
      received: false,
      receivedAmount: null,
      transactionId: 't9',
      date: '2026-08-20',
      actual: usd('2620.0000'),
      accountId: 'a1',
      accountName: 'Northbank',
      accountLastFour: '4412',
    };
    const overdue: Item = {
      ...ITEM,
      itemKey: 'bill.b1.2026-08-18',
      kind: 'OVERDUE_BILL',
      payeeName: null,
      billName: 'Internet',
    };
    const whatsNew = (lines: IncomeLine[]): Week => ({
      ...DRAFT,
      steps: [step('WHATS_NEW', { questions: 1, items: [overdue], income: lines }), NEXT_WEEK],
    });

    it('counts only the questions, and lists the paychecks under For your information', async () => {
      const fixture = await render({
        week: whatsNew([paycheck, { ...paycheck, incomeSourceId: 'i2', name: 'Side gig' }]),
      });

      const section = root(fixture).querySelector('#step-whats-new') ?? root(fixture);
      const headings = [...section.querySelectorAll('h3')].map((h) => h.textContent?.trim());
      expect(headings).toEqual(['Needs you', 'For your information']);
      expect(section.textContent).toContain('One thing to look at');
      expect(section.textContent).not.toContain('Nothing to do');
      expect(section.textContent).toContain('A deposit of $2,620.00 on Aug 20, 2026');
    });

    it('shows a received paycheck as received, with no action', async () => {
      const fixture = await render({
        week: whatsNew([{ ...paycheck, received: true, receivedAmount: usd('2580.0000') }]),
      });

      expect(text(fixture)).toContain('Paycheck received');
      expect(text(fixture)).toContain('$2,580.00');
      expect(root(fixture).textContent).not.toContain('Mark received');
    });

    it('marks a paycheck received through Bills & Income’s action, then reads the week again', async () => {
      const fixture = await render({ week: whatsNew([paycheck]) });
      income.receive.mockReturnValue(of({}));
      income.get.mockReturnValue(of({ accountName: 'Riverbank' }));
      service.current.mockReturnValue(
        of(whatsNew([{ ...paycheck, received: true, receivedAmount: usd('2620.0000') }])),
      );

      buttonNamed(root(fixture), 'Mark received').click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('app-paycheck-dialog form');
      expect(dialog).not.toBeNull();
      dialog?.dispatchEvent(new Event('submit'));
      await settle(fixture);

      // The source's own account is where the deposit is recorded, and it is the choice on open.
      expect(dialog?.textContent).toContain('Add to Riverbank');
      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-20', {
        receivedAmount: '2620',
        recordDeposit: true,
        requireDeposit: true,
      });
      expect(service.current).toHaveBeenCalledTimes(2);
      expect(text(fixture)).toContain('Paycheck received');
    });

    it('offers only a deposit already recorded when the source has no account', async () => {
      const fixture = await render({ week: whatsNew([paycheck]) });
      income.receive.mockReturnValue(of({}));
      income.get.mockReturnValue(of({ accountName: null }));

      buttonNamed(root(fixture), 'Mark received').click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('app-paycheck-dialog form');
      expect(dialog?.querySelector('input[value=record]')).toBeNull();
      expect(dialog?.textContent).toContain('This income has no account');
      // No bare tick: submitting with no deposit chosen sends nothing.
      dialog?.dispatchEvent(new Event('submit'));
      await settle(fixture);

      expect(income.receive).not.toHaveBeenCalled();
    });

    it('drops a deposit list that answers after the dialog moved to another paycheck', async () => {
      const bonus: IncomeLine = {
        ...paycheck,
        incomeSourceId: 'i2',
        name: 'Bonus',
        expectedDate: '2026-08-21',
        transactionId: null,
      };
      const fixture = await render({ week: whatsNew([paycheck, bonus]) });
      income.get.mockReturnValue(of({ accountId: 'a1', accountName: 'Riverbank' }));
      const first = new Subject<TransactionCandidate[]>();
      planLinks.deposits.mockReturnValueOnce(first).mockReturnValue(of([]));
      const receive = () =>
        [...root(fixture).querySelectorAll('button')].filter(
          (button) => button.textContent?.trim() === 'Mark received',
        );

      receive()[0].click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('app-paycheck-dialog')!, 'Cancel').click();
      await settle(fixture);
      receive()[1].click();
      await settle(fixture);
      first.next([
        {
          id: 'dep-a',
          accountId: 'a1',
          accountName: 'Riverbank',
          date: '2026-08-20',
          amount: '2620.0000',
          currency: 'USD',
          payeeName: 'Northwind Systems',
          daysFromDue: 0,
          suggestedBy: 'RULE_MATCH',
        },
      ]);
      first.complete();
      await settle(fixture);

      const dialog = root(fixture).querySelector('app-paycheck-dialog')!;
      expect(dialog.textContent).toContain('Bonus');
      expect(dialog.querySelector<HTMLInputElement>('input[value=record]')!.checked).toBe(true);
      expect(dialog.querySelector('#paycheck-deposit')).toBeNull();
    });

    it('gives a viewer the paychecks and no Mark received', async () => {
      const fixture = await render({ week: whatsNew([paycheck]), role: 'VIEWER' });

      expect(text(fixture)).toContain('Paycheck not marked received yet');
      expect(text(fixture)).not.toContain('Mark received');
    });
  });

  it('finishes with the version and basis it last read', async () => {
    const fixture = await render();
    service.complete.mockReturnValue(of({ ...DRAFT, status: 'COMPLETED', outcome: [] }));

    buttonNamed(root(fixture), 'Finish check-in').click();
    await settle(fixture);

    expect(service.complete).toHaveBeenCalledWith('2026-W34', 6, 'a'.repeat(64));
    expect(text(fixture)).toContain('Done for week 34.');
  });

  it('re-reads after a stale refusal and marks the item with its reason', async () => {
    const fixture = await render();
    service.complete.mockReturnValue(
      throwError(() =>
        apiError(409, 'check-in-stale', {
          items: [{ itemKey: 'cat.t1', reason: 'subject-changed' }],
        }),
      ),
    );
    service.current.mockReturnValue(of(DRAFT));

    buttonNamed(root(fixture), 'Finish check-in').click();
    await settle(fixture);

    expect(service.current).toHaveBeenCalledTimes(2);
    expect(text(fixture)).toContain('Something changed, so nothing was recorded');
    const item = root(fixture).querySelector('#item-cat-t1');
    expect(item?.classList).toContain('is-stale');
    expect(item?.textContent).toContain('This changed in the ledger after you answered.');
  });

  it('offers to discard the other week’s draft when one is open', async () => {
    const fixture = await render({ week: { ...DRAFT, status: 'NOT_STARTED', version: null } });
    service.start.mockReturnValue(
      throwError(() => apiError(409, 'check-in-draft-open', { week: '2026-W33' })),
    );

    buttonNamed(root(fixture), 'Start check-in').click();
    await settle(fixture);

    expect(text(fixture)).toContain('A check-in for 2026-W33 is unfinished');
    expect(buttonNamed(root(fixture), 'Discard it')).toBeTruthy();
  });

  it('gives a viewer every figure and no control', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('You can read this check-in.');
    expect(root(fixture).querySelector('select')).toBeNull();
    expect(() => buttonNamed(root(fixture), 'Finish check-in')).toThrow();
    expect(() => buttonNamed(root(fixture), 'Discard this draft')).toThrow();
    for (const radio of root(fixture).querySelectorAll<HTMLInputElement>('input[type="radio"]')) {
      expect(radio.disabled).toBe(true);
    }
    expect(root(fixture).querySelector('[aria-live="polite"]')?.textContent).toContain('$480.00');
  });

  describe('every kind of question', () => {
    const ODD: Item = {
      ...ITEM,
      itemKey: 'odd.t2',
      kind: 'UNUSUAL_CHARGE',
      payeeName: 'Mountain Strength Co',
      amount: usd('-126.0000'),
      billId: 'b-gym',
      billName: 'Gym',
      usual: usd('42.0000'),
      multiple: 3,
      skips: 2,
    };
    const OVERDUE: Item = {
      ...ITEM,
      itemKey: 'bill.b-store.2026-08-19',
      kind: 'OVERDUE_BILL',
      transactionId: null,
      payeeName: null,
      amount: null,
      billId: 'b-store',
      billName: 'Store card',
      dueDate: '2026-08-19',
      expected: usd('25.0000'),
      debtPrompt: { debtId: 'd-store', debtName: 'Store card' },
    };
    const CHARGE: Item = {
      ...ITEM,
      itemKey: 'chg.t3',
      kind: 'BILL_CHARGE',
      payeeName: 'COMCAST XFINITY',
      amount: usd('-71.9900'),
      billId: 'b-net',
      billName: 'Internet',
      dueDate: '2026-08-25',
      expected: usd('71.9900'),
      reason: 'RECURRING',
      suggestedBillId: 'b-net',
      suggestedDueDate: '2026-08-25',
    };
    const FULL: Week = {
      ...DRAFT,
      steps: [
        step('WHATS_NEW', { questions: 2, items: [ODD, OVERDUE] }),
        DRAFT.steps[0],
        step('BILLS', {
          questions: 1,
          items: [CHARGE],
          bills: [
            {
              billId: 'b-net',
              billName: 'Internet',
              dueDate: '2026-08-25',
              status: 'DUE',
              amount: usd('71.9900'),
              overdue: false,
            },
          ],
          stillToPay: usd('71.9900'),
          billChoices: [
            {
              billId: 'b-net',
              name: 'Internet',
              expected: usd('71.9900'),
              amountVaries: false,
              tolerance: null,
              dueDates: ['2026-08-25'],
            },
            {
              billId: 'b-car',
              name: 'Car payment',
              expected: usd('342.0000'),
              amountVaries: false,
              tolerance: null,
              dueDates: ['2026-08-24'],
            },
          ],
        }),
        NEXT_WEEK,
      ],
    };

    const CHECKING: Partial<Account> = {
      id: 'acc1',
      name: 'Checking',
      currency: 'USD',
      archived: false,
    };

    const sent = (): unknown[] => service.answer.mock.calls.map((call) => [call[1], call[2]]);

    it('leaves the debt box unticked when a payment is already logged that month (#176)', async () => {
      const logged: Week = {
        ...FULL,
        steps: FULL.steps.map((step) => ({
          ...step,
          items: step.items.map((item) =>
            item.debtPrompt
              ? {
                  ...item,
                  debtPrompt: {
                    ...item.debtPrompt,
                    existingPayment: { amount: usd('25.0000'), date: '2026-08-10' },
                  },
                }
              : item,
          ),
        })),
      };
      const fixture = await render({ week: logged, accounts: [CHECKING] });

      const prompt = root(fixture).querySelector<HTMLInputElement>(
        `#item-bill-b-store-2026-08-19 input[type="checkbox"]`,
      );

      expect(prompt?.checked).toBe(false);
    });

    it('sends each answer in exactly the shape its kind takes', async () => {
      const fixture = await render({ week: FULL, accounts: [CHECKING] });
      service.answer.mockReturnValue(of(FULL));
      const page = root(fixture);

      buttonNamed(page, 'Yes, prepaid').click();
      await settle(fixture);
      // The debt box starts ticked for a debt's bill, as Bills ticks it (#176): nothing to click.
      const prompt = page.querySelector<HTMLInputElement>(
        `#item-bill-b-store-2026-08-19 input[type="checkbox"]`,
      );
      expect(prompt?.checked).toBe(true);
      buttonNamed(page, 'Mark paid').click();
      await settle(fixture);
      // Money moved, so it says how: from an account, never a bare tick.
      const from = page.querySelector<HTMLSelectElement>('#paid-from-bill\\.b-store\\.2026-08-19');
      from!.value = 'acc1';
      from!.dispatchEvent(new Event('change'));
      await settle(fixture);
      buttonNamed(page, 'Record it').click();
      await settle(fixture);
      buttonNamed(page, 'Skip this month').click();
      await settle(fixture);
      buttonNamed(page, 'Yes, add it').click();
      await settle(fixture);
      buttonNamed(page, 'Not a bill').click();
      await settle(fixture);

      expect(sent()).toEqual([
        ['odd.t2', { choice: 'PREPAID' }],
        [
          'bill.b-store.2026-08-19',
          {
            choice: 'MARK_PAID',
            recordDebtPayment: true,
            paidFromAccountId: 'acc1',
            requireTransaction: true,
          },
        ],
        ['bill.b-store.2026-08-19', { choice: 'SKIP' }],
        [
          'chg.t3',
          {
            choice: 'ATTACH',
            billId: 'b-net',
            dueDate: '2026-08-25',
            remember: true,
            recordDebtPayment: false,
          },
        ],
        ['chg.t3', { choice: 'NOT_A_BILL' }],
      ]);
      expect(text(fixture)).toContain('$71.99 still to pay this month.');
    });

    describe('Mark paid records or links (#115)', () => {
      const rowSelector = '#paid-from-bill\\.b-store\\.2026-08-19';

      it('says to add an account when there is none, and sends nothing', async () => {
        const fixture = await render({ week: FULL });
        service.answer.mockReturnValue(of(FULL));

        buttonNamed(root(fixture), 'Mark paid').click();
        await settle(fixture);

        expect(text(fixture)).toContain('Add an account to record this payment');
        expect(root(fixture).querySelector('a[href="/accounts"]')).not.toBeNull();
        expect(root(fixture).querySelector(rowSelector)).toBeNull();
        expect(service.answer).not.toHaveBeenCalled();
      });

      it('links a transaction already recorded, from the bill’s own list, and sends its id', async () => {
        const fixture = await render({ week: FULL, accounts: [CHECKING] });
        service.answer.mockReturnValue(of(FULL));
        planLinks.billTransactions.mockReturnValue(
          of({
            currency: 'USD',
            transactions: [
              {
                id: 'tx9',
                accountId: 'acc1',
                accountName: 'Checking',
                date: '2026-08-18',
                amount: '-25.0000',
                currency: 'USD',
                payeeName: 'STORE CARD PMT',
                daysFromDue: -1,
              },
            ],
            truncated: false,
          }),
        );

        buttonNamed(root(fixture), 'Mark paid').click();
        await settle(fixture);
        buttonNamed(root(fixture), 'Use a transaction already recorded').click();
        await settle(fixture);
        expect(planLinks.billTransactions).toHaveBeenCalledWith('b-store', '2026-08-19');
        buttonNamed(root(fixture), 'Use this one').click();
        await settle(fixture);

        expect(service.answer).toHaveBeenCalledWith('2026-W34', 'bill.b-store.2026-08-19', {
          choice: 'MARK_PAID',
          recordDebtPayment: true,
          transactionId: 'tx9',
          requireTransaction: true,
        });
      });

      it('says plainly when another answer already uses the transaction, or the card is the account', async () => {
        const fixture = await render({ week: FULL, accounts: [CHECKING] });
        service.answer.mockReturnValueOnce(
          throwError(() => apiError(409, 'transaction-already-planned')),
        );
        buttonNamed(root(fixture), 'Mark paid').click();
        await settle(fixture);
        const from = root(fixture).querySelector<HTMLSelectElement>(rowSelector)!;
        from.value = 'acc1';
        from.dispatchEvent(new Event('change'));
        await settle(fixture);
        buttonNamed(root(fixture), 'Record it').click();
        await settle(fixture);
        expect(text(fixture)).toContain('Another answer this week already uses that transaction.');

        service.answer.mockReturnValueOnce(
          throwError(() => apiError(400, 'validation-failed', { reason: 'pay-the-card' })),
        );
        buttonNamed(root(fixture), 'Record it').click();
        await settle(fixture);
        expect(text(fixture)).toContain("can't be paid from the card it pays");
      });

      it('shows the saved choice from the answer, and keeps it when the debt box changes', async () => {
        const saved: Week = {
          ...FULL,
          steps: FULL.steps.map((step) => ({
            ...step,
            items: step.items.map((item) =>
              item.itemKey === OVERDUE.itemKey
                ? {
                    ...item,
                    answer: {
                      choice: 'MARK_PAID',
                      recordDebtPayment: false,
                      paidFromAccountId: 'acc1',
                      transactionId: null,
                      version: 1,
                    } as Item['answer'],
                  }
                : item,
            ),
          })),
        };
        const fixture = await render({ week: saved, accounts: [CHECKING] });
        service.answer.mockReturnValue(of(saved));

        expect(text(fixture)).toContain('Paid from Checking.');
        root(fixture)
          .querySelector<HTMLInputElement>('#item-bill-b-store-2026-08-19 input[type="checkbox"]')!
          .click();
        await settle(fixture);

        expect(service.answer).toHaveBeenCalledWith(
          '2026-W34',
          'bill.b-store.2026-08-19',
          expect.objectContaining({
            choice: 'MARK_PAID',
            recordDebtPayment: true,
            paidFromAccountId: 'acc1',
            requireTransaction: true,
          }),
        );
      });
    });

    it('attaches a charge to a different bill, chosen with its date', async () => {
      const fixture = await render({ week: FULL });
      service.answer.mockReturnValue(of(FULL));
      const page = root(fixture);

      buttonNamed(page, 'Different bill').click();
      await settle(fixture);
      const bill = page.querySelector<HTMLSelectElement>('#item-chg-t3-bill');
      expect(bill).not.toBeNull();
      if (bill) {
        bill.value = 'b-car';
        bill.dispatchEvent(new Event('change'));
      }
      await settle(fixture);
      const remember = page.querySelector<HTMLInputElement>('#item-chg-t3-picker input');
      remember?.click();
      await settle(fixture);
      buttonNamed(page, 'Attach to this bill').click();
      await settle(fixture);

      expect(sent()).toEqual([
        [
          'chg.t3',
          {
            choice: 'ATTACH',
            billId: 'b-car',
            dueDate: '2026-08-24',
            remember: false,
            recordDebtPayment: false,
          },
        ],
      ]);
    });

    it('files a row, remembers it, leaves another, and clears an answer', async () => {
      const answered: Week = {
        ...FULL,
        steps: FULL.steps.map((s) =>
          s.step === 'CATEGORIZE'
            ? {
                ...s,
                items: [
                  {
                    ...ITEM,
                    answer: {
                      choice: 'CATEGORY',
                      categoryId: 'c8',
                      categoryName: 'Eating Out',
                      billId: null,
                      billName: null,
                      dueDate: null,
                      goalId: null,
                      debtId: null,
                      amount: null,
                      remember: false,
                      recordDebtPayment: false,
                      byRule: false,
                      answeredBy: { id: 'u1', name: 'Ada' },
                      version: 2,
                    },
                  },
                ],
              }
            : s,
        ),
      };
      const fixture = await render({ week: answered });
      service.answer.mockReturnValue(of(answered));
      service.clearAnswer.mockReturnValue(of(undefined));
      const page = root(fixture);

      expect(text(fixture)).toContain('Answered by Ada');
      const chip = buttonNamed(page.querySelector('#item-cat-t1') as HTMLElement, 'Eating Out');
      expect(chip.getAttribute('aria-pressed')).toBe('true');
      // The step's one switch gives Always file to every row filed so far.
      page.querySelector<HTMLInputElement>('#step-categorize input[role="switch"]')?.click();
      await settle(fixture);
      // The picker is behind Other… once the row has a chip.
      expect(page.querySelector('#item-cat-t1-category')).toBeNull();
      buttonNamed(page.querySelector('#item-cat-t1') as HTMLElement, 'Other…').click();
      await settle(fixture);
      const select = page.querySelector<HTMLSelectElement>('#item-cat-t1-category');
      if (select) {
        select.value = '';
        select.dispatchEvent(new Event('change'));
      }
      await settle(fixture);
      buttonNamed(page.querySelector('#item-cat-t1') as HTMLElement, 'Leave it').click();
      await settle(fixture);

      expect(sent()[0]).toEqual([
        'cat.t1',
        { choice: 'CATEGORY', categoryId: 'c8', remember: true, version: 2 },
      ]);
      expect(service.clearAnswer).toHaveBeenCalledWith('2026-W34', 'cat.t1');
      expect(sent()[1]).toEqual(['cat.t1', { choice: 'LEAVE', version: 2 }]);
    });

    it('tells the person when someone else answered first, and re-reads', async () => {
      const fixture = await render({ week: FULL });
      service.answer.mockReturnValue(throwError(() => apiError(409, 'stale-version')));

      buttonNamed(root(fixture), 'Yes, prepaid').click();
      await settle(fixture);

      expect(text(fixture)).toContain('Someone else answered this first.');
      expect(service.current).toHaveBeenCalledTimes(2);
    });

    it('moves between screens with Back and Next, naming the next step', async () => {
      const fixture = await render({ week: FULL });
      const page = root(fixture);

      buttonNamed(page, 'Next: categorize').click();
      await settle(fixture);
      expect(page.querySelector('#step-categorize')?.classList).toContain('is-current');
      buttonNamed(page, 'Next: bills').click();
      await settle(fixture);
      expect(page.querySelector('#step-bills')?.classList).toContain('is-current');
      buttonNamed(page.querySelector('#step-bills') as HTMLElement, 'Back').click();
      await settle(fixture);
      expect(page.querySelector('#step-categorize')?.classList).toContain('is-current');
    });
  });

  it('discards a draft only after asking, and reads the week again', async () => {
    const fixture = await render();
    service.discard.mockReturnValue(of(undefined));

    buttonNamed(root(fixture), 'Discard this draft').click();
    await settle(fixture);
    expect(service.discard).not.toHaveBeenCalled();
    const dialog = root(fixture).querySelector('dialog');
    expect(dialog).not.toBeNull();
    buttonNamed(dialog as HTMLElement, 'Discard this draft').click();
    await settle(fixture);

    expect(service.discard).toHaveBeenCalledWith('2026-W34');
    expect(text(fixture)).toContain('The draft was discarded.');
  });

  it('discards the other week’s blocking draft when asked', async () => {
    const fixture = await render({ week: { ...DRAFT, status: 'NOT_STARTED', version: null } });
    service.start.mockReturnValue(
      throwError(() => apiError(409, 'check-in-draft-open', { week: '2026-W33' })),
    );
    service.discard.mockReturnValue(of(undefined));

    buttonNamed(root(fixture), 'Start check-in').click();
    await settle(fixture);
    buttonNamed(root(fixture), 'Discard it').click();
    await settle(fixture);

    expect(service.discard).toHaveBeenCalledWith('2026-W33');
    expect(text(fixture)).toContain('The draft was discarded.');
  });

  it('shows what a completed week wrote, each line linking to where it lives', async () => {
    const fixture = await render({
      week: {
        ...DRAFT,
        status: 'COMPLETED',
        steps: [],
        completedAt: '2026-08-21T12:00:00Z',
        completedBy: { id: 'u1', name: 'Ada' },
        snapshot: {
          weekTarget: usd('550.0000'),
          weekSpending: usd('487.0000'),
          rolledOver: null,
          nextWeekTarget: usd('480.0000'),
          debtFreeMonth: null,
        },
        outcome: [],
      },
    });

    expect(root(fixture).querySelector('h1')?.textContent).toContain('Done for week 34.');
    expect(text(fixture)).toContain('Finished by Ada');
    expect(text(fixture)).toContain('Next week: $480.00.');
  });

  describe('Did you pay a card?', () => {
    const WITH_CARD: Week = {
      ...DRAFT,
      steps: [
        step('BILLS', {
          answered: true,
          cardsDue: [
            {
              accountId: 'citi',
              name: 'Citi',
              dueDate: '2026-08-22',
              owed: usd('250.0000'),
              minimumPayment: usd('35.0000'),
              currency: 'USD',
            },
          ],
        }),
        NEXT_WEEK,
      ],
    };

    it('asks about the card with what it owes and its minimum', async () => {
      const fixture = await render({ week: WITH_CARD });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('Did you pay Citi?');
      expect(text).toContain('$250.00');
      expect(text).toContain('The minimum is $35.00.');
    });

    it('lets Not yet put the question away for this visit and stores nothing', async () => {
      const fixture = await render({ week: WITH_CARD });
      const root = fixture.nativeElement as HTMLElement;
      buttonNamed(root, /Not yet/).click();
      await settle(fixture);

      expect(root.textContent).not.toContain('Did you pay Citi?');
      expect(service.answer).not.toHaveBeenCalled();
    });

    it('opens Pay a card from Pay it now', async () => {
      const fixture = await render({ week: WITH_CARD });
      const root = fixture.nativeElement as HTMLElement;
      buttonNamed(root, /Pay it now/).click();
      await settle(fixture);

      expect(root.querySelector('app-pay-a-card-sheet')).not.toBeNull();
    });

    it('shows a viewer the question and neither button', async () => {
      const fixture = await render({ week: WITH_CARD, role: 'VIEWER' });
      const root = fixture.nativeElement as HTMLElement;
      expect(root.textContent).toContain('Did you pay Citi?');
      expect(() => buttonNamed(root, /Pay it now/)).toThrow();
      expect(() => buttonNamed(root, /Not yet/)).toThrow();
    });

    it('draws nothing for a server that sends no cardsDue', async () => {
      const fixture = await render({
        week: { ...WITH_CARD, steps: [step('BILLS', { answered: true }), NEXT_WEEK] },
      });
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Did you pay');
    });
  });

  describe('the stepper, the headings and the states', () => {
    const ODD: Item = {
      ...ITEM,
      itemKey: 'odd.t2',
      kind: 'UNUSUAL_CHARGE',
      payeeName: 'Mountain Strength Co',
      amount: usd('-126.0000'),
      billId: 'b-gym',
      billName: 'Gym',
      usual: usd('42.0000'),
      multiple: 3,
      skips: 2,
    };
    const OVERDUE: Item = {
      ...ITEM,
      itemKey: 'bill.b1.2026-08-18',
      kind: 'OVERDUE_BILL',
      transactionId: null,
      payeeName: null,
      amount: null,
      billId: 'b1',
      billName: 'Internet',
      dueDate: '2026-08-18',
      expected: usd('71.9900'),
    };
    const answer = (choice: 'PREPAID' | 'CATEGORY'): Item['answer'] => ({
      choice,
      categoryId: null,
      categoryName: null,
      billId: null,
      billName: null,
      dueDate: null,
      goalId: null,
      debtId: null,
      amount: null,
      remember: false,
      recordDebtPayment: false,
      byRule: false,
      answeredBy: null,
      version: 1,
    });
    const THREE: Week = {
      ...DRAFT,
      steps: [
        step('WHATS_NEW', {
          answered: true,
          questions: 2,
          answeredCount: 2,
          items: [{ ...ODD, answer: answer('PREPAID') }, OVERDUE],
        }),
        step('CATEGORIZE', {
          questions: 3,
          items: [ITEM],
          weekSpending: usd('487.0000'),
        }),
        NEXT_WEEK,
      ],
    };

    it('draws a pill per shown step, done ones ticked, and says where you are', async () => {
      const fixture = await render({ week: THREE });
      const page = root(fixture);

      const pills = [...page.querySelectorAll('.step-pill')];
      expect(pills.map((pill) => pill.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        "What's new done",
        '2 Categorize',
        '3 Next week',
      ]);
      expect(pills[0].querySelector('app-icon')).not.toBeNull();
      expect(pills[0].classList).toContain('is-done');
      expect(pills[0].getAttribute('aria-current')).toBe('step');
      expect(page.querySelector('.stepper-line')?.textContent).toContain(
        "Step 1 of 3 · What's new · 1 done",
      );

      buttonNamed(page, 'Next: categorize').click();
      await settle(fixture);
      expect(pills[1].classList).toContain('is-current');
      expect(pills[0].getAttribute('aria-current')).toBeNull();
      expect(page.querySelector('.stepper-line')?.textContent).toContain(
        'Step 2 of 3 · Categorize · 1 done',
      );
    });

    it('gives a week that went over its number, not a green tick', async () => {
      const over = step('NEXT_WEEK', {
        ...NEXT_WEEK,
        answered: true,
        figures: { ...NEXT_WEEK.figures!, surplus: usd('-40.0000') },
      });
      const fixture = await render({ week: { ...THREE, steps: [THREE.steps[0], over] } });
      const page = root(fixture);

      const pill = [...page.querySelectorAll('.step-pill')][1];
      expect(pill.textContent?.replace(/\s+/g, ' ').trim()).toBe('2 Next week done');
      expect(pill.querySelector('app-icon')).toBeNull();
      expect(pill.classList).not.toContain('is-done');
      const marker = page.querySelectorAll('section.step .step-number')[1];
      expect(marker.textContent?.trim()).toBe('2');
      expect(marker.classList).not.toContain('is-done');
      expect(page.querySelectorAll('section.step h2')[1].textContent).toContain('over');
      // A done step that is good news keeps its tick.
      expect(
        page.querySelectorAll('section.step .step-number')[0].querySelector('app-icon'),
      ).not.toBeNull();
    });

    it('heads each step with a message built from its parameters', async () => {
      const fixture = await render({ week: THREE });
      const headings = [...root(fixture).querySelectorAll('section.step h2')].map((h) =>
        h.textContent?.trim(),
      );
      expect(headings).toEqual([
        '2 things to look at',
        '3 charges need a category',
        'You came in $63.00 under',
      ]);
      expect(root(fixture).querySelector('#step-whats-new app-chip')?.textContent).toContain(
        'Both handled',
      );
    });

    it('says the week in two facts, the surplus as the server sent it', async () => {
      // 550 − 487 is 63, but the page shows the server's surplus and never works one out.
      const odd: Week = {
        ...THREE,
        steps: THREE.steps.map((s) =>
          s.figures ? { ...s, figures: { ...s.figures, surplus: usd('-40.0000') } } : s,
        ),
      };
      const fixture = await render({ week: odd });
      const lines = [...root(fixture).querySelectorAll('#step-categorize .week-line')];

      expect(lines.map((line) => line.textContent?.trim())).toEqual([
        'You spent $487.00 so far this week.',
        '$40.00 over your weekly figure.',
      ]);
      expect(lines[1].classList).toContain('is-negative');
    });

    it('notes what each answer moves, tied to its button, and what was said', async () => {
      const fixture = await render({ week: THREE });
      const page = root(fixture);

      const markPaid = buttonNamed(page, 'Mark paid');
      const note = page.querySelector(`#${markPaid.getAttribute('aria-describedby')}`);
      expect(note?.textContent).toContain("You'll choose the account it came from.");
      const prepaid = buttonNamed(page, 'Yes, prepaid');
      expect(
        page.querySelector(`#${prepaid.getAttribute('aria-describedby')}`)?.textContent,
      ).toContain('Marks Gym paid with this charge. No new money is recorded.');
      expect(page.querySelector('#item-odd-t2')?.textContent).toContain('You said: Prepaid');
      expect(text(fixture)).toContain('No money moves.');
    });

    it('offers the rule’s category as a chip, and the shop switch to an answering role', async () => {
      const ruled: Week = {
        ...THREE,
        steps: THREE.steps.map((s) =>
          s.step === 'CATEGORIZE'
            ? { ...s, items: [{ ...ITEM, ruleCategoryId: 'c8', ruleCategoryName: 'Eating Out' }] }
            : s,
        ),
      };
      const fixture = await render({ week: ruled });
      service.answer.mockReturnValue(of(ruled));
      const row = root(fixture).querySelector('#item-cat-t1') as HTMLElement;

      buttonNamed(row, 'Eating Out').click();
      await settle(fixture);

      expect(service.answer).toHaveBeenCalledWith('2026-W34', 'cat.t1', {
        choice: 'CATEGORY',
        categoryId: 'c8',
        remember: false,
      });
      const toggle = root(fixture).querySelector('input[role="switch"]');
      expect(toggle).not.toBeNull();
      // It says what it reaches: this check-in's shops, and only their rows to come.
      const hint = root(fixture).querySelector(`#${toggle!.getAttribute('aria-describedby')}`);
      expect(hint?.textContent).toContain('Only the shops filed in this check-in.');
    });

    it('says when there is nothing new, and still offers Finish', async () => {
      const quiet: Week = { ...DRAFT, steps: [{ ...NEXT_WEEK, questions: 0 }] };
      const fixture = await render({ week: quiet });

      expect(text(fixture)).toContain('Nothing new this week.');
      expect(buttonNamed(root(fixture), 'Finish check-in')).toBeTruthy();
    });

    it('lets a viewer read every step with no chip, switch, answer or Finish', async () => {
      const fixture = await render({ week: THREE, role: 'VIEWER' });
      const page = root(fixture);

      expect(page.querySelectorAll('section.step')).toHaveLength(3);
      expect(page.querySelector('input[role="switch"]')).toBeNull();
      expect(page.querySelector('.chip')).toBeNull();
      expect(() => buttonNamed(page, 'Mark paid')).toThrow();
      expect(() => buttonNamed(page, 'Finish check-in')).toThrow();
      expect(page.querySelector('#item-odd-t2')?.textContent).toContain('You said: Prepaid');
    });
  });
});
