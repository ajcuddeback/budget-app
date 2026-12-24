import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../../core/auth.models';
import { AuthService } from '../../../../core/auth.service';
import { I18nService } from '../../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../../testing/helpers';
import { BankService } from '../../../bank/data/bank.service';
import { Account } from '../../data/account.models';
import { AccountsService } from '../../data/accounts.service';
import { CashBackSummary } from '../../data/cash-back.models';
import { CashBackService } from '../../data/cash-back.service';
import { CashBackCard, CardCashBackComponent } from './card-cash-back.component';

const CARD: CashBackCard = {
  accountId: 'acc-0003',
  name: 'Travel Card',
  currency: 'USD',
  archived: false,
};

const SUMMARY: CashBackSummary = {
  cardAccountId: 'acc-0003',
  currency: 'USD',
  year: 2026,
  thisYear: '142.5000',
  lastYear: '96.2500',
  rate: '1.500',
  month: '2026-08',
  purchasesThisMonth: '200.3300',
  estimateThisMonth: '3.0000',
  recent: [
    {
      id: 'cb-1',
      cardAccountId: 'acc-0003',
      transactionId: 'txn-1',
      date: '2026-08-03',
      amount: '25.0000',
      currency: 'USD',
      accountId: 'acc-0003',
      accountName: 'Travel Card',
      statementCredit: true,
      recordedTransaction: true,
      fromBank: false,
    },
    {
      id: 'cb-2',
      cardAccountId: 'acc-0003',
      transactionId: 'txn-2',
      date: '2026-07-03',
      amount: '18.0000',
      currency: 'USD',
      accountId: 'acc-0001',
      accountName: 'Everyday Checking',
      statementCredit: false,
      recordedTransaction: false,
      fromBank: true,
    },
  ],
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

const EUROS: Account = { ...CHECKING, id: 'acc-0004', name: 'Berlin', currency: 'EUR' };

@Component({
  selector: 'app-host',
  imports: [CardCashBackComponent],
  template: `<app-card-cash-back [card]="card()" (changed)="changes = changes + 1" />`,
})
class HostComponent {
  readonly card = signal<CashBackCard>(CARD);
  changes = 0;
}

describe('CardCashBackComponent', () => {
  const service = { summary: vi.fn(), record: vi.fn(), remove: vi.fn(), rate: vi.fn() };
  const accounts = { list: vi.fn() };
  const bank = { hasConnection: vi.fn(), candidates: vi.fn() };

  async function render(
    options: {
      role?: HouseholdRole;
      summary?: CashBackSummary;
      card?: CashBackCard;
      status?: number;
    } = {},
  ): Promise<ComponentFixture<HostComponent>> {
    for (const fn of [...Object.values(service), accounts.list, ...Object.values(bank)]) {
      fn.mockReset();
    }
    service.summary.mockReturnValue(
      options.status ? throwError(() => apiError(options.status!)) : of(options.summary ?? SUMMARY),
    );
    accounts.list.mockReturnValue(
      of({ content: [CHECKING, EUROS], page: 0, size: 200, totalElements: 2, totalPages: 1 }),
    );
    bank.hasConnection.mockResolvedValue(false);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: fakeAuth({
            ...OWNER,
            household: { ...OWNER_MEMBERSHIP, role: options.role ?? 'OWNER' },
          }),
        },
        { provide: CashBackService, useValue: service },
        { provide: AccountsService, useValue: accounts },
        { provide: BankService, useValue: bank },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(HostComponent);
    if (options.card) {
      fixture.componentInstance.card.set(options.card);
    }
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<HostComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  async function openRecord(fixture: ComponentFixture<HostComponent>): Promise<HTMLElement> {
    buttonNamed(root(fixture), 'Record cash back').click();
    await settle(fixture);
    const dialog = root(fixture).querySelector<HTMLElement>('app-record-cash-back');
    if (!dialog) {
      throw new Error('the dialog did not open');
    }
    return dialog;
  }

  function choose(dialog: HTMLElement, value: 'CARD' | 'DEPOSIT'): void {
    const radio = dialog.querySelector<HTMLInputElement>(`input[type="radio"][value="${value}"]`);
    radio!.click();
  }

  it('shows this year and last year, the rate, the estimate and the recent cash back', async () => {
    const fixture = await render();
    const text = root(fixture).textContent ?? '';

    expect(text).toContain('Earned in 2026');
    expect(text).toContain('$142.50');
    expect(text).toContain('Earned in 2025');
    expect(text).toContain('$96.25');
    expect(text).toContain('1.5%');
    expect(text).toContain('About $3.00 this month');
    expect(text).toContain('It moves no money.');
    expect(text).toContain('Statement credit');
    expect(text).toContain('Deposit into Everyday Checking');
    expect(text).toContain('From the bank');
  });

  it('records a statement credit on the card and tells the page', async () => {
    const fixture = await render();
    service.record.mockReturnValue(of(SUMMARY.recent[0]));
    const dialog = await openRecord(fixture);

    type(dialog, '#cash-back-amount', '25.00');
    await settle(fixture);
    buttonNamed(dialog, 'Record cash back').click();
    await settle(fixture);

    expect(service.record).toHaveBeenCalledWith('acc-0003', {
      amount: '25.00',
      date: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    });
    expect(fixture.componentInstance.changes).toBe(1);
    expect(root(fixture).textContent).toContain('Cash back of $25.00 recorded.');
    expect(service.summary).toHaveBeenCalledTimes(2);
  });

  it('offers only open accounts in the card’s currency for a deposit, and sends the one chosen', async () => {
    const fixture = await render();
    service.record.mockReturnValue(of(SUMMARY.recent[1]));
    const dialog = await openRecord(fixture);

    choose(dialog, 'DEPOSIT');
    await settle(fixture);
    const options = Array.from(dialog.querySelectorAll('#cash-back-account option')).map((option) =>
      option.textContent?.trim(),
    );
    expect(options).toEqual(['Choose an account', 'Everyday Checking']);

    type(dialog, '#cash-back-amount', '18.00');
    const select = dialog.querySelector<HTMLSelectElement>('#cash-back-account')!;
    select.value = 'acc-0001';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(fixture);
    buttonNamed(dialog, 'Record cash back').click();
    await settle(fixture);

    expect(service.record).toHaveBeenCalledWith(
      'acc-0003',
      expect.objectContaining({ amount: '18.00', depositAccountId: 'acc-0001' }),
    );
  });

  it('refuses a deposit with no account, and an amount that is not above zero', async () => {
    const fixture = await render();
    const dialog = await openRecord(fixture);

    type(dialog, '#cash-back-amount', '0');
    choose(dialog, 'DEPOSIT');
    await settle(fixture);
    buttonNamed(dialog, 'Record cash back').click();
    await settle(fixture);

    expect(service.record).not.toHaveBeenCalled();
  });

  it('uses the bank’s row when it is offered, and says so when a new one is recorded', async () => {
    const fixture = await render();
    bank.hasConnection.mockResolvedValue(true);
    bank.candidates.mockReturnValue(
      of({
        legs: [
          {
            accountId: 'acc-0003',
            candidates: [
              {
                token: 'tok-1',
                transactionId: 'txn-bank',
                date: '2026-08-02',
                amount: '25.0000',
                currency: 'USD',
                payeeName: 'REWARDS CREDIT',
                note: null,
              },
            ],
          },
        ],
      }),
    );
    service.record.mockReturnValue(of(SUMMARY.recent[0]));
    const dialog = await openRecord(fixture);

    type(dialog, '#cash-back-amount', '25.00');
    await settle(fixture);
    await new Promise((resolve) => setTimeout(resolve, 350));
    await settle(fixture);
    expect(dialog.textContent).toContain('REWARDS CREDIT');
    expect(bank.candidates).toHaveBeenCalledWith([
      expect.objectContaining({ accountId: 'acc-0003', amount: '25.00' }),
    ]);

    buttonNamed(dialog, 'Record cash back').click();
    await settle(fixture);
    expect(service.record).toHaveBeenLastCalledWith(
      'acc-0003',
      expect.objectContaining({ bankMatchToken: 'tok-1' }),
    );
  });

  it('sends bankRowsDeclined when the bank’s row was shown and a new one is recorded', async () => {
    const fixture = await render();
    bank.hasConnection.mockResolvedValue(true);
    bank.candidates.mockReturnValue(
      of({
        legs: [
          {
            accountId: 'acc-0003',
            candidates: [
              {
                token: 'tok-1',
                transactionId: 'txn-bank',
                date: '2026-08-02',
                amount: '25.0000',
                currency: 'USD',
                payeeName: null,
                note: null,
              },
            ],
          },
        ],
      }),
    );
    service.record.mockReturnValue(of(SUMMARY.recent[0]));
    const dialog = await openRecord(fixture);
    type(dialog, '#cash-back-amount', '25.00');
    await settle(fixture);
    await new Promise((resolve) => setTimeout(resolve, 350));
    await settle(fixture);

    const recordNew = Array.from(dialog.querySelectorAll<HTMLLabelElement>('label')).find((label) =>
      label.textContent?.includes('Record a new one'),
    );
    recordNew!.querySelector('input')!.click();
    await settle(fixture);
    buttonNamed(dialog, 'Record cash back').click();
    await settle(fixture);

    const sent = service.record.mock.calls.at(-1)![1];
    expect(sent.bankRowsDeclined).toBe(true);
    expect(sent.bankMatchToken).toBeUndefined();
  });

  it('undoes a cash back after asking, saying a bank row stays', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(of(undefined));

    const undoBank = Array.from(root(fixture).querySelectorAll('button')).filter((button) =>
      button.textContent?.includes('Undo'),
    )[1];
    undoBank.click();
    await settle(fixture);
    expect(root(fixture).textContent).toContain('The row in Everyday Checking stays.');
    buttonNamed(root(fixture), 'Undo cash back').click();
    await settle(fixture);

    expect(service.remove).toHaveBeenCalledWith('acc-0003', 'cb-2');
    expect(fixture.componentInstance.changes).toBe(1);
  });

  it('keeps a refused undo on the page', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(throwError(() => apiError(409, 'cash-back-transaction-linked')));

    buttonNamed(root(fixture), 'Undo').click();
    await settle(fixture);
    buttonNamed(root(fixture), 'Undo cash back').click();
    await settle(fixture);

    expect(root(fixture).querySelector('app-confirm-dialog')).toBeNull();
    expect(fixture.componentInstance.changes).toBe(0);
    expect(root(fixture).textContent).toContain(
      "This cash back is matched to your bank, so it can't be undone here.",
    );
  });

  it('saves and removes the reward rate', async () => {
    const fixture = await render();
    service.rate.mockReturnValue(of({ ...SUMMARY, rate: '2.000' }));

    buttonNamed(root(fixture), 'Change reward rate').click();
    await settle(fixture);
    const input = root(fixture).querySelector<HTMLInputElement>('#cash-back-rate')!;
    expect(input.value).toBe('1.5');
    type(root(fixture), '#cash-back-rate', '2');
    await settle(fixture);
    buttonNamed(root(fixture), 'Save rate').click();
    await settle(fixture);
    expect(service.rate).toHaveBeenCalledWith('acc-0003', '2');

    buttonNamed(root(fixture), 'Change reward rate').click();
    await settle(fixture);
    buttonNamed(root(fixture), 'Remove rate').click();
    await settle(fixture);
    expect(service.rate).toHaveBeenLastCalledWith('acc-0003', null);
  });

  it('refuses a rate of zero or over 100 without asking the server', async () => {
    const fixture = await render();
    buttonNamed(root(fixture), 'Change reward rate').click();
    await settle(fixture);

    for (const typed of ['0', '100.5', '150', 'abc', '1.2345']) {
      type(root(fixture), '#cash-back-rate', typed);
      await settle(fixture);
      buttonNamed(root(fixture), 'Save rate').click();
      await settle(fixture);
    }

    expect(service.rate).not.toHaveBeenCalled();
    expect(root(fixture).textContent).toContain('Enter a rate above 0 and up to 100');
  });

  it('shows a viewer the figures and no action', async () => {
    const fixture = await render({ role: 'VIEWER' });
    const text = root(fixture).textContent ?? '';

    expect(text).toContain('$142.50');
    expect(text).not.toContain('Record cash back');
    expect(text).not.toContain('Undo');
    expect(text).not.toContain('reward rate');
  });

  it('offers no action on an archived card', async () => {
    const fixture = await render({ card: { ...CARD, archived: true } });

    expect(root(fixture).textContent).not.toContain('Record cash back');
  });

  it('draws nothing at all on a server without cash back', async () => {
    const fixture = await render({ status: 404 });

    expect(root(fixture).textContent?.trim()).toBe('');
  });

  it('says a failed read, other than a missing endpoint', async () => {
    const fixture = await render({ status: 500 });

    expect(root(fixture).querySelector('app-error-alert')).not.toBeNull();
    expect(root(fixture).textContent).not.toContain('Record cash back');
  });

  it('says it when there is none yet', async () => {
    const fixture = await render({
      summary: { ...SUMMARY, recent: [], rate: null, estimateThisMonth: null },
    });
    const text = root(fixture).textContent ?? '';

    expect(text).toContain('No cash back recorded yet.');
    expect(text).toContain('None set');
    expect(text).not.toContain('About');
    expect(text).toContain('Set reward rate');
  });
});
