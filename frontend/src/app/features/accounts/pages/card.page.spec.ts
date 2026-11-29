import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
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
import { Account } from '../data/account.models';
import { AccountsService } from '../data/accounts.service';
import { Card } from '../data/card.models';
import { CardsService } from '../data/cards.service';
import { CardPage } from './card.page';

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

const EUROS: Account = { ...CHECKING, id: 'acc-0004', name: 'Berlin', currency: 'EUR' };

describe('CardPage', () => {
  const cards = { get: vi.fn(), pay: vi.fn(), charge: vi.fn(), addToPlan: vi.fn() };
  const accounts = { list: vi.fn() };
  const transfers = { remove: vi.fn() };

  async function render(
    options: { role?: HouseholdRole; card?: Card } = {},
  ): Promise<ComponentFixture<CardPage>> {
    for (const fn of [...Object.values(cards), accounts.list, transfers.remove]) {
      fn.mockReset();
    }
    cards.get.mockReturnValue(of(options.card ?? TRAVEL));
    accounts.list.mockReturnValue(
      of({ content: [CHECKING, EUROS], page: 0, size: 200, totalElements: 2, totalPages: 1 }),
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
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(new Map([['id', 'acc-0003']])) } as unknown as ActivatedRoute,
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

  it('shows what it owes against its limit, and each unpaid item with its age', async () => {
    const fixture = await render();
    const text = root(fixture).textContent ?? '';

    expect(text).toContain('$1,725.00');
    expect(text).toContain('35% of your $5,000.00 limit');
    expect(text).toContain('City Transit');
    expect(text).toMatch(/Unpaid \d+ days/);
    expect(text).toContain('From Everyday Checking');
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
});
