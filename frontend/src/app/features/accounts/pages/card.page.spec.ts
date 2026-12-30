import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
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
  type,
} from '../../../testing/helpers';
import { TransfersService } from '../../transactions/data/transfers.service';
import { Bill, BillsPage } from '../../bills/data/bills.models';
import { BillsService } from '../../bills/data/bills.service';
import { Account } from '../data/account.models';
import { AccountsService } from '../data/accounts.service';
import { Card } from '../data/card.models';
import { CardsService } from '../data/cards.service';
import { ImportCardRulesService } from '../../import/data/import-card-rules.service';
import { CardPage } from './card.page';
import { AdviceService } from '../../advice/data/advice.service';
import { MoneyAdvice, Tip } from '../../advice/data/advice.models';

const TRAVEL: Card = {
  accountId: 'acc-0003',
  name: 'Travel Card',
  lastFour: '8820',
  archived: false,
  currency: 'USD',
  owed: '1725.0000',
  creditLimit: '5000.0000',
  utilization: '0.3450',
  statementDay: 3,
  dueDay: 28,
  apr: '22.900',
  unpaidTotal: '103.2000',
  unpaidCount: 2,
  items: [
    {
      transactionId: 'txn-transit',
      date: '2026-08-05',
      payeeName: 'City Transit',
      note: null,
      charge: null,
      amount: '-62.0000',
      owed: '62.0000',
    },
    {
      transactionId: 'txn-kitchen',
      date: '2026-08-09',
      payeeName: 'Corner Kitchen',
      note: null,
      charge: null,
      amount: '-41.2000',
      owed: '41.2000',
    },
  ],
  itemsTruncated: false,
  payments: [
    {
      transferGroupId: 'tg-1',
      transactionId: 'txn-pay',
      date: '2026-08-02',
      amount: '200.0000',
      currency: 'USD',
      fromAccountId: 'acc-0001',
      fromAccountName: 'Everyday Checking',
      itemsPaid: 3,
    },
  ],
  debtId: null,
};

const CHECKING: Account = {
  id: 'acc-0001',
  name: 'Everyday Checking',
  lastFour: null,
  type: 'CHECKING',
  currency: 'USD',
  openingBalance: '1000.0000',
  balance: '1000.0000',
  archived: false,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  version: 0,
};

function choose(root: HTMLElement, selector: string, value: string): void {
  const select = root.querySelector<HTMLSelectElement>(selector);
  if (!select) {
    throw new Error(`nothing matches ${selector}`);
  }
  select.value = value;
  select.dispatchEvent(new Event('change', { bubbles: true }));
}

/** The Travel Card's usage as the server words it: 34.5% of 5,000, past the 30% note. */
const USAGE = {
  currency: 'USD',
  owed: '1725.0000',
  creditLimit: '5000.0000',
  available: '3275.0000',
  utilization: '0.3450',
  level: 'NOTE',
  levelPercent: 30,
};

const HOUSEHOLD_USAGE = {
  thresholds: { warningsOn: true, notePercent: 30, warningPercent: 50, highPercent: 90 },
  cards: [{ accountId: 'acc-0003', archived: false, usage: USAGE }],
  totals: [{ usage: USAGE, cardCount: 1 }],
};

const NO_ADVICE: MoneyAdvice = {
  period: '2026-08',
  currency: 'USD',
  today: '2026-08-15',
  overBy: null,
  tips: [],
};

const PAY_TIP: Tip = {
  key: 'card-interest:acc-0003:2026-08-28',
  kind: 'PAY_CARD_TO_AVOID_INTEREST',
  accountId: 'acc-0003',
  accountName: 'Travel Card',
  fromAccountId: 'acc-0001',
  fromAccountName: 'Everyday Checking',
  amount: '1725.0000',
  dueDate: '2026-08-28',
  interest: '34.0000',
  apr: '22.900',
  days: 31,
  fromBalance: '1000.0000',
  billsBefore: '0.0000',
  incomeBefore: '2000.0000',
  lowestBalance: '0.0000',
  left: null,
  cards: [],
};

const EUROS: Account = { ...CHECKING, id: 'acc-0004', name: 'Berlin', currency: 'EUR' };

describe('CardPage', () => {
  const cards = {
    get: vi.fn(),
    pay: vi.fn(),
    charge: vi.fn(),
    addToPlan: vi.fn(),
    usage: vi.fn(),
    setThresholds: vi.fn(),
    stopCountingExtra: vi.fn(),
  };
  const accounts = { list: vi.fn() };
  const transfers = { remove: vi.fn() };
  const bills = { list: vi.fn() };
  const rules = { list: vi.fn(), remove: vi.fn() };
  const advice = { get: vi.fn(), dismiss: vi.fn() };
  const RULE = {
    id: 'r1',
    cardAccountId: 'acc-0003',
    pattern: 'CITI EPAYMENT',
    createdAt: '2026-11-03T10:00:00Z',
  };

  async function render(
    options: {
      role?: HouseholdRole;
      card?: Card;
      bills?: BillsPage;
      usageFails?: boolean;
      advice?: MoneyAdvice;
      query?: Record<string, string>;
      accounts?: readonly Account[];
    } = {},
  ): Promise<ComponentFixture<CardPage>> {
    for (const fn of [
      ...Object.values(cards),
      accounts.list,
      transfers.remove,
      bills.list,
      rules.list,
      rules.remove,
    ]) {
      fn.mockReset();
    }
    rules.list.mockReturnValue(
      of({ content: [RULE], page: 0, size: 50, totalElements: 1, totalPages: 1 }),
    );
    bills.list.mockReturnValue(
      of(
        options.bills ?? {
          content: [],
          total: '0',
          outstanding: '0',
          overdue: '0',
          currency: 'USD',
        },
      ),
    );
    cards.get.mockReturnValue(of(options.card ?? TRAVEL));
    cards.usage.mockReturnValue(
      options.usageFails ? throwError(() => apiError(404, 'not-found')) : of(HOUSEHOLD_USAGE),
    );
    advice.get.mockReset();
    advice.dismiss.mockReset();
    advice.get.mockReturnValue(of(options.advice ?? NO_ADVICE));
    accounts.list.mockReturnValue(
      of({
        content: [...(options.accounts ?? [CHECKING, EUROS])],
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
            household: { ...OWNER_MEMBERSHIP, role: options.role ?? 'OWNER' },
          }),
        },
        { provide: CardsService, useValue: cards },
        { provide: AccountsService, useValue: accounts },
        { provide: TransfersService, useValue: transfers },
        { provide: BillsService, useValue: bills },
        { provide: ImportCardRulesService, useValue: rules },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: of(new Map([['id', 'acc-0003']])),
            snapshot: { queryParamMap: convertToParamMap(options.query ?? {}) },
          } as unknown as ActivatedRoute,
        },
        {
          provide: AdviceService,
          useValue: advice,
        },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(CardPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<CardPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  it('says what the bank holds as pending under a linked card, to a viewer too (#184)', async () => {
    const linked: Account = {
      ...CHECKING,
      id: 'acc-0003',
      name: 'Travel Card',
      type: 'CREDIT_CARD',
      bank: { openQuestions: 0, pendingCount: 2, balance: '-1725.0000', asOfDate: '2026-11-20' },
    };
    const fixture = await render({ role: 'VIEWER', accounts: [CHECKING, linked] });
    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne((r) => r.url === '/api/bank-pending' && r.params.get('accountId') === 'acc-0003')
      .flush({
        count: 2,
        total: '-30.0000',
        currency: 'USD',
        entries: [
          {
            id: 'p1',
            accountId: 'acc-0003',
            accountName: 'Travel Card',
            date: '2026-11-20',
            amount: '-20.0000',
            currency: 'USD',
            payeeName: 'Fuel',
            description: null,
          },
          {
            id: 'p2',
            accountId: 'acc-0003',
            accountName: 'Travel Card',
            date: '2026-11-19',
            amount: '-10.0000',
            currency: 'USD',
            payeeName: 'Cafe',
            description: null,
          },
        ],
      });
    await settle(fixture);
    const text = root(fixture).textContent ?? '';
    expect(text).toContain("2 charges pending at the bank. They'll show up here once they post.");
    expect(root(fixture).querySelectorAll('section.pending li')).toHaveLength(2);
    expect(text).toContain('Not in your balance until they post.');
    expect(text).not.toContain("Use the bank's balance");
  });

  it('draws no bank lines for a card that is not linked', async () => {
    const fixture = await render();
    expect(root(fixture).querySelector('app-bank-balance-note')).toBeNull();
  });

  it('shows what it owes against its limit, and each unpaid item with its age', async () => {
    const fixture = await render();
    const text = root(fixture).textContent ?? '';

    expect(text).toContain('$1,725.00');
    expect(text).toContain('35% of your $5,000.00 limit');
    expect(text).toContain('City Transit');
    expect(text).toMatch(/Unpaid \d+ days/);
    expect(text).toContain('From Everyday Checking');
  });

  it('lists the bills paid with this card and what they come to this month', async () => {
    const netflix: Bill = {
      id: 'bil-1',
      name: 'Netflix',
      categoryId: null,
      categoryName: null,
      categoryParentName: null,
      expectedAmount: '15.0000',
      currency: 'USD',
      schedule: { kind: 'MONTHLY', dayOfMonth: 3, month: null, dayOfWeek: null, anchorDate: null },
      amountVaries: false,
      tolerance: null,
      active: true,
      paidFromAccountId: 'acc-0003',
      paidFromAccountName: 'Travel Card',
      occurrences: [],
      createdAt: '2026-08-01T09:00:00Z',
      updatedAt: '2026-08-01T09:00:00Z',
      version: 0,
    };
    const rent: Bill = { ...netflix, id: 'bil-2', name: 'Rent', paidFromAccountId: null };
    const fixture = await render({
      bills: {
        content: [netflix, rent],
        total: '1215',
        outstanding: '0',
        overdue: '0',
        currency: 'USD',
        byAccount: [
          {
            accountId: 'acc-0003',
            accountName: 'Travel Card',
            archived: false,
            billIds: ['bil-1'],
            total: '15.0000',
          },
        ],
      },
    });
    const text = root(fixture).textContent ?? '';

    expect(text).toContain('Bills paid with this card');
    expect(text).toContain('Netflix');
    expect(text).not.toContain('Rent');
    expect(text).toContain('$15.00 this month');
  });

  it('shows what was paid this and last month, the minimum and the next due date', async () => {
    const fixture = await render({
      card: {
        ...TRAVEL,
        paidThisMonth: '200.0000',
        paidLastMonth: '350.5000',
        minimumPayment: '35.0000',
        nextDueDate: '2026-08-28',
      },
    });
    const text = root(fixture).textContent ?? '';
    expect(text).toContain('Paid this month');
    expect(text).toContain('$200.00');
    expect(text).toContain('Paid last month');
    expect(text).toContain('$350.50');
    expect(text).toContain('Minimum payment');
    expect(text).toContain('$35.00');
    expect(text).toContain('Next due');
  });

  it('draws none of those for a server that does not send them', async () => {
    const fixture = await render();
    const text = root(fixture).textContent ?? '';
    expect(text).not.toContain('Paid this month');
    expect(text).not.toContain('Minimum payment');
    expect(text).not.toContain('Next due');
  });

  it('marks a payment that was part of a lump sum', async () => {
    const payment = TRAVEL.payments[0]!;
    const fixture = await render({
      card: {
        ...TRAVEL,
        payments: [
          { ...payment, groupId: 'grp-1' },
          { ...payment, transferGroupId: 'tg-2' },
        ],
      },
    });
    expect(root(fixture).querySelectorAll('.tag').length).toBe(1);
    expect(root(fixture).textContent).toContain('Part of a lump sum');
  });

  it('says what Pay from did besides: the plan, and the bill', async () => {
    const fixture = await render();
    cards.pay.mockReturnValue(
      of({
        ...TRAVEL.payments[0],
        debtPaymentId: 'dp-1',
        debtNotUpdated: null,
        billPaid: { billId: 'b1', name: 'Travel Card payment' },
      }),
    );
    buttonNamed(root(fixture), 'Pay from…').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;
    choose(dialog, '#pay-card-from', 'acc-0001');
    type(dialog, '#pay-card-amount', '70');
    buttonNamed(dialog, 'Record payment').click();
    await settle(fixture);

    const status = root(fixture).querySelector('[role="status"].alert-success');
    expect(status?.textContent).toContain('Payment of $200.00 recorded.');
    expect(status?.textContent).toContain('Counted in your debt plan.');
    expect(status?.textContent).toContain('Travel Card payment bill marked paid.');
  });

  it('says why the plan was not updated, in words', async () => {
    const fixture = await render();
    cards.pay.mockReturnValue(
      of({ ...TRAVEL.payments[0], debtPaymentId: null, debtNotUpdated: 'invalid-date' }),
    );
    buttonNamed(root(fixture), 'Pay from…').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;
    choose(dialog, '#pay-card-from', 'acc-0001');
    type(dialog, '#pay-card-amount', '70');
    buttonNamed(dialog, 'Record payment').click();
    await settle(fixture);

    expect(root(fixture).querySelector('.alert-success')?.textContent).toContain(
      "Your debt plan wasn't updated",
    );
  });

  it('offers a viewer every figure and no action', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(root(fixture).textContent).toContain('$1,725.00');
    expect(root(fixture).querySelectorAll('button').length).toBe(0);
  });

  it('pays the ticked items from an account in the card’s currency, and only those', async () => {
    const fixture = await render();
    cards.pay.mockReturnValue(of(TRAVEL.payments[0]));
    buttonNamed(root(fixture), 'Pay from…').click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;
    const choices = Array.from(dialog.querySelectorAll('#pay-card-from option')).map((option) =>
      option.textContent?.trim(),
    );
    expect(choices).toContain('Everyday Checking');
    expect(choices).not.toContain('Berlin');

    choose(dialog, '#pay-card-from', 'acc-0001');
    type(dialog, '#pay-card-amount', '70');
    await settle(fixture);
    const boxes = dialog.querySelectorAll<HTMLInputElement>('input[type=checkbox]');
    expect([...boxes].map((box) => box.checked)).toEqual([true, false]);

    buttonNamed(dialog, 'Record payment').click();
    await settle(fixture);

    expect(cards.pay).toHaveBeenCalledWith('acc-0003', {
      fromAccountId: 'acc-0001',
      amount: '70',
      date: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      itemIds: ['txn-transit'],
    });
  });

  it('pays the whole balance with every item ticked', async () => {
    const fixture = await render();
    cards.pay.mockReturnValue(of(TRAVEL.payments[0]));
    buttonNamed(root(fixture), 'Pay from…').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;

    choose(dialog, '#pay-card-from', 'acc-0001');
    buttonNamed(dialog, 'Pay the whole balance').click();
    await settle(fixture);
    buttonNamed(dialog, 'Record payment').click();
    await settle(fixture);

    expect(cards.pay).toHaveBeenCalledWith(
      'acc-0003',
      expect.objectContaining({ amount: '1725', itemIds: ['txn-transit', 'txn-kitchen'] }),
    );
  });

  it('will not send ticks that need more than the amount', async () => {
    const fixture = await render();
    buttonNamed(root(fixture), 'Pay from…').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;

    choose(dialog, '#pay-card-from', 'acc-0001');
    type(dialog, '#pay-card-amount', '10');
    dialog.querySelectorAll<HTMLInputElement>('input[type=checkbox]')[0].click();
    await settle(fixture);

    expect(dialog.textContent).toContain('come to more than the amount');
    expect(buttonNamed(dialog, 'Record payment').disabled).toBe(true);
  });

  it('says what a payment counts toward a planned extra, and stops counting it (#172)', async () => {
    const payment = TRAVEL.payments[0]!;
    const counted = {
      ...TRAVEL,
      payments: [
        {
          ...payment,
          plannedExtra: { plannedExtraId: 'pe-1', month: '2026-08', part: '150.0000' },
        },
      ],
    };
    const fixture = await render({ card: counted });
    cards.stopCountingExtra.mockReturnValue(of(undefined));

    expect(root(fixture).textContent).toContain(
      "$150.00 counts toward August 2026's planned extra",
    );
    expect(root(fixture).textContent).toContain('A planning figure: no money moves.');
    buttonNamed(root(fixture), /Stop counting/).click();
    await settle(fixture);

    expect(cards.stopCountingExtra).toHaveBeenCalledWith('tg-1');
    expect(transfers.remove).not.toHaveBeenCalled();
    expect(root(fixture).textContent).toContain('It no longer counts toward the planned extra.');
  });

  it('offers no Stop counting for a payment that counts toward nothing, or to a viewer', async () => {
    const payment = TRAVEL.payments[0]!;
    const counted = {
      ...TRAVEL,
      payments: [
        {
          ...payment,
          plannedExtra: { plannedExtraId: 'pe-1', month: '2026-08', part: '150.0000' },
        },
      ],
    };
    const plain = await render();
    const viewer = await render({ card: counted, role: 'VIEWER' });

    expect(root(plain).textContent).not.toContain('Stop counting');
    expect(root(viewer).textContent).toContain('counts toward');
    expect(root(viewer).textContent).not.toContain('Stop counting');
  });

  it('undoes a payment by deleting its transfer, and says so when that is refused', async () => {
    const fixture = await render();
    transfers.remove.mockReturnValue(throwError(() => apiError(409, 'card-payment-allocated')));
    buttonNamed(root(fixture), /Undo/).click();
    await settle(fixture);
    buttonNamed(root(fixture), 'Undo payment').click();
    await settle(fixture);

    expect(transfers.remove).toHaveBeenCalledWith('tg-1');
    expect(root(fixture).textContent).toContain('Undo it on the card');
  });

  it('logs interest on the card', async () => {
    const fixture = await render();
    cards.charge.mockReturnValue(of({}));
    buttonNamed(root(fixture), 'Log interest').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-card-charge') as HTMLElement;

    type(dialog, '#card-charge-amount', '18.27');
    buttonNamed(dialog, 'Log it').click();
    await settle(fixture);

    expect(cards.charge).toHaveBeenCalledWith(
      'acc-0003',
      expect.objectContaining({ kind: 'INTEREST', amount: '18.27' }),
    );
  });

  it('adds the card to the plan with the card’s own APR, and then links to it instead', async () => {
    const fixture = await render();
    cards.addToPlan.mockReturnValue(of({}));
    buttonNamed(root(fixture), 'Add to debt plan').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-add-card-to-plan') as HTMLElement;

    expect((dialog.querySelector('#add-to-plan-apr') as HTMLInputElement).value).toBe('22.9');
    type(dialog, '#add-to-plan-minimum', '35');
    buttonNamed(dialog, 'Add to debt plan').click();
    await settle(fixture);
    expect(cards.addToPlan).toHaveBeenCalledWith('acc-0003', { minimumPayment: '35', apr: '22.9' });

    const inPlan = await render({ card: { ...TRAVEL, debtId: 'deb-9' } });
    expect(root(inPlan).textContent).toContain('In your debt plan');
    expect(() => buttonNamed(root(inPlan), 'Add to debt plan')).toThrow();
  });

  it('lists the import rules, and removes one then reads the list again', async () => {
    const fixture = await render();
    expect(root(fixture).textContent).toContain('Import rules');
    expect(root(fixture).textContent).toContain('CITI EPAYMENT');

    rules.remove.mockReturnValue(of(undefined));
    rules.list.mockReturnValue(
      of({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }),
    );
    buttonNamed(root(fixture), /Remove/).click();
    await settle(fixture);

    expect(rules.remove).toHaveBeenCalledWith('acc-0003', 'r1');
    expect(root(fixture).textContent).toContain('No import rules yet');
  });

  it('offers a viewer the rules and no Remove', async () => {
    const fixture = await render({ role: 'VIEWER' });
    expect(root(fixture).textContent).toContain('CITI EPAYMENT');
    expect(() => buttonNamed(root(fixture), /Remove/)).toThrow();
  });

  it('still shows the card when the rules cannot be read', async () => {
    const fixture = await render();
    rules.list.mockReturnValue(throwError(() => apiError(404)));
    await fixture.componentInstance['load']('acc-0003');
    await settle(fixture);
    expect(root(fixture).textContent).toContain('Travel Card');
    expect(root(fixture).textContent).not.toContain('Import rules');
  });
  it('shows the available credit, a meter and the gentle note above 30%', async () => {
    const fixture = await render({ card: { ...TRAVEL, usage: USAGE } });
    const page = root(fixture);
    const meter = page.querySelector('[role="meter"]');

    expect(page.textContent).toContain('$3,275.00 available');
    expect(page.textContent).toContain('35% used');
    expect(page.textContent).toContain(
      'Over 30% used. Keeping it lower can help your credit score.',
    );
    expect(page.textContent).toContain('Notes above 30%, 50% and 90% of a limit.');
    expect(meter?.getAttribute('aria-valuenow')).toBe('35');
    expect(meter?.getAttribute('aria-valuetext')).toBe('35% of the limit used');
  });

  it('says when a card is over its limit, and by how much', async () => {
    const over = {
      ...USAGE,
      owed: '5100.0000',
      available: '-100.0000',
      utilization: '1.0200',
      level: 'HIGH',
      levelPercent: 90,
    };
    const fixture = await render({ card: { ...TRAVEL, usage: over } });
    const page = root(fixture);

    expect(page.textContent).toContain('Over the limit by $100.00');
    expect(page.textContent).toContain('Over the limit. New spending may be declined.');
    expect(page.querySelector('[role="meter"]')?.getAttribute('aria-valuenow')).toBe('100');
  });

  it('draws no usage for a card without a limit, and does not ask for the thresholds', async () => {
    const fixture = await render({
      card: { ...TRAVEL, creditLimit: null, utilization: null, usage: null },
    });

    expect(root(fixture).querySelector('app-credit-usage')).toBeNull();
    expect(cards.usage).not.toHaveBeenCalled();
  });

  it('moves the usage notes for the household, and a viewer is not offered it', async () => {
    const fixture = await render({ card: { ...TRAVEL, usage: USAGE } });
    cards.setThresholds.mockReturnValue(
      of({ warningsOn: true, notePercent: 20, warningPercent: 50, highPercent: 80 }),
    );
    buttonNamed(root(fixture), 'Usage notes').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector('app-usage-thresholds') as HTMLElement;

    type(dialog, '#usage-notePercent', '20');
    type(dialog, '#usage-highPercent', '80');
    buttonNamed(dialog, 'Save').click();
    await settle(fixture);

    expect(cards.setThresholds).toHaveBeenCalledWith({
      warningsOn: true,
      notePercent: 20,
      warningPercent: 50,
      highPercent: 80,
    });
    expect(root(fixture).textContent).toContain('Usage notes saved.');

    const viewer = await render({ role: 'VIEWER', card: { ...TRAVEL, usage: USAGE } });
    expect(root(viewer).textContent).toContain('Notes above 30%, 50% and 90% of a limit.');
    expect(() => buttonNamed(root(viewer), 'Usage notes')).toThrow();
  });

  it('still shows the usage when the thresholds cannot be read', async () => {
    const fixture = await render({ card: { ...TRAVEL, usage: USAGE }, usageFails: true });

    expect(root(fixture).textContent).toContain('$3,275.00 available');
    expect(() => buttonNamed(root(fixture), 'Usage notes')).toThrow();
  });

  describe('tips and Over by (#30, #31)', () => {
    const WITH_TIP: MoneyAdvice = {
      ...NO_ADVICE,
      overBy: {
        amount: '90.0000',
        fromSpending: '90.0000',
        planned: '0.0000',
        notFromAnAccount: '0.0000',
        accounts: [
          {
            accountId: 'acc-0003',
            accountName: 'Travel Card',
            accountType: 'CREDIT_CARD',
            amount: '90.0000',
            coverFrom: null,
            dueDate: '2026-08-28',
            owed: '1725.0000',
            incomeCovers: false,
          },
        ],
      },
      tips: [PAY_TIP],
    };

    it("shows the card's share of Over by and its tip with the arithmetic", async () => {
      const fixture = await render({ advice: WITH_TIP });
      const text = root(fixture).textContent ?? '';

      expect(text).toContain('$90.00 more than planned is on Travel Card');
      expect(text).toContain('so interest may start');
      expect(text).toContain('Pay Travel Card $1,725.00 from Everyday Checking');
      expect(text).toContain('A tip never moves money.');
    });

    it('opens Pay from on the tip’s account with the whole balance ticked, and pays nothing itself', async () => {
      const fixture = await render({ advice: WITH_TIP });
      buttonNamed(root(fixture), 'Pay Travel Card').click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;

      expect(dialog.querySelector<HTMLSelectElement>('#pay-card-from')?.value).toBe('acc-0001');
      expect(dialog.querySelector<HTMLInputElement>('#pay-card-amount')?.value).toBe('1725');
      expect(cards.pay).not.toHaveBeenCalled();
    });

    it('opens Pay from when a tip elsewhere sent the person here, and takes ?pay= away', async () => {
      const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
      const fixture = await render({ query: { pay: 'acc-0001' } });
      const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;

      expect(dialog).not.toBeNull();
      expect(dialog.querySelector<HTMLSelectElement>('#pay-card-from')?.value).toBe('acc-0001');
      expect(navigate).toHaveBeenCalledWith(
        [],
        expect.objectContaining({ queryParams: { pay: null }, replaceUrl: true }),
      );
      navigate.mockRestore();
    });

    it('opens Pay from with no source chosen when Accounts asks with the card itself', async () => {
      const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
      const fixture = await render({ query: { pay: TRAVEL.accountId } });

      expect(root(fixture).querySelector('app-pay-card')).not.toBeNull();
      expect(cards.pay).not.toHaveBeenCalled();
      navigate.mockRestore();
    });

    it('never reopens Pay from after the payment it opened for: one ?pay= pays once', async () => {
      const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
      const fixture = await render({ query: { pay: 'acc-0001' } });
      cards.pay.mockReturnValue(of(TRAVEL.payments[0]));
      const dialog = root(fixture).querySelector('app-pay-card') as HTMLElement;
      buttonNamed(dialog, 'Record payment').click();
      await settle(fixture);

      expect(cards.pay).toHaveBeenCalledTimes(1);
      expect(root(fixture).querySelector('app-pay-card')).toBeNull();

      // The page loads again (Try again, or the card changing under it): the sheet stays shut.
      await (fixture.componentInstance as unknown as { load(): Promise<void> }).load();
      await settle(fixture);

      expect(root(fixture).querySelector('app-pay-card')).toBeNull();
      expect(cards.pay).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledTimes(1);
      navigate.mockRestore();
    });

    it('does not open Pay from for a viewer, and offers no Pay or Dismiss', async () => {
      const navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
      const fixture = await render({
        role: 'VIEWER',
        advice: WITH_TIP,
        query: { pay: 'acc-0001' },
      });

      expect(root(fixture).querySelector('app-pay-card')).toBeNull();
      expect(root(fixture).textContent).toContain('Pay Travel Card $1,725.00');
      expect(
        Array.from(root(fixture).querySelectorAll('button')).some((one) =>
          /Dismiss|Pay Travel Card/.test(one.textContent ?? ''),
        ),
      ).toBe(false);
      // A viewer's ?pay= is still taken out of the address: nothing is left to act on later.
      expect(navigate).toHaveBeenCalledTimes(1);
      navigate.mockRestore();
    });

    it('dismisses a tip and reads the tips again', async () => {
      const fixture = await render({ advice: WITH_TIP });
      advice.dismiss.mockReturnValue(of(undefined));
      advice.get.mockReturnValue(of(NO_ADVICE));
      buttonNamed(root(fixture), 'Dismiss').click();
      await settle(fixture);

      expect(advice.dismiss).toHaveBeenCalledWith(PAY_TIP.key);
      expect(root(fixture).textContent).toContain('Tip dismissed.');
      expect(root(fixture).textContent).not.toContain('Pay Travel Card $1,725.00');
    });
  });
});
