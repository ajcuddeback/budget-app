import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Account } from '../../accounts/data/account.models';
import { Transaction } from '../../transactions/data/transaction.models';
import { BillFormValue, buildBillCreate, buildBillPatch, saveUpAllowed } from '../data/bill-patch';
import { BankTransferToLink, Bill, SaveUp, SetAsideRequest } from '../data/bills.models';
import { BillDialogComponent } from './bill-dialog.component';
import { MarkPaidDialogComponent } from './mark-paid-dialog.component';
import { SetAsideDialogComponent } from './set-aside-dialog.component';

const account = (id: string, name: string, type: Account['type']): Account => ({
  id,
  name,
  lastFour: null,
  type,
  currency: 'USD',
  openingBalance: '0',
  balance: '0',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-01T09:00:00Z',
  version: 1,
  empty: false,
});
const CHECKING = account('a1', 'Checking', 'CHECKING');
const SAVINGS = account('a2', 'Savings', 'SAVINGS');
const CARD = account('a3', 'Visa', 'CREDIT_CARD');

const SAVING: SaveUp = {
  accountId: 'a2',
  accountName: 'Savings',
  accountArchived: false,
  monthly: '100.0000',
  setAside: '0.0000',
  toSetAside: '100.0000',
  saved: '300.0000',
  target: '600.0000',
  dueOn: '2027-06-15',
  behind: '0.0000',
  paidThisCycle: false,
  dueThisMonth: false,
  counts: '100.0000',
  covered: '600.0000',
  open: true,
};

const INSURANCE: Bill = {
  id: 'b9',
  name: 'Car insurance',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  expectedAmount: '600.0000',
  currency: 'USD',
  schedule: {
    kind: 'EVERY_N_MONTHS',
    dayOfMonth: null,
    month: null,
    dayOfWeek: null,
    anchorDate: '2027-06-15',
    everyMonths: 6,
  },
  amountVaries: false,
  tolerance: null,
  active: true,
  occurrences: [],
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 3,
  saveUp: SAVING,
};

@Component({
  imports: [BillDialogComponent],
  template: `<app-bill-dialog
    [bill]="bill()"
    [categories]="[]"
    [accounts]="accounts"
    [debts]="[]"
    [saveUpOffered]="offered()"
    currency="USD"
    today="2026-12-05"
    (submitted)="sent = $event"
  />`,
})
class BillHost {
  readonly bill = signal<Bill | null>(null);
  readonly offered = signal(true);
  readonly accounts = [CHECKING, SAVINGS, CARD];
  sent: BillFormValue | null = null;
}

async function setup(): Promise<void> {
  TestBed.configureTestingModule({
    providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
  });
  await TestBed.inject(I18nService).use('en-US');
}

function pick(root: HTMLElement, selector: string, value: string): void {
  const select = root.querySelector<HTMLSelectElement>(selector)!;
  select.value = value;
  select.dispatchEvent(new Event('change'));
}

function type(root: HTMLElement, selector: string, value: string): void {
  const input = root.querySelector<HTMLInputElement>(selector)!;
  input.value = value;
  input.dispatchEvent(new Event('input'));
}

function tick(root: HTMLElement, selector: string): void {
  root.querySelector<HTMLInputElement>(selector)!.click();
}

function submit(root: HTMLElement): void {
  root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
}

async function newSixMonthly(offered = true) {
  await setup();
  const fixture = TestBed.createComponent(BillHost);
  fixture.componentInstance.offered.set(offered);
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  type(root, '#bill-name', 'Car insurance');
  type(root, '#bill-amount', '600');
  pick(root, '#bill-kind', 'EVERY_N_MONTHS');
  fixture.detectChanges();
  type(root, '#bill-anchor', '2027-06-15');
  type(root, '#bill-every-months', '6');
  fixture.detectChanges();
  return { fixture, root };
}

describe('Save up for it on the bill form (#212)', () => {
  it('is hidden while the server does not offer it, and the bill is sent as before', async () => {
    const { fixture, root } = await newSixMonthly(false);
    expect(root.querySelector('#bill-save-up')).toBeNull();
    submit(root);
    const sent = fixture.componentInstance.sent!;
    expect(sent.saveUp).toBeUndefined();
    expect(buildBillCreate(sent)).not.toHaveProperty('saveUp');
  });

  it('is offered only for every few months, yearly and a dated one-time bill', async () => {
    const { fixture, root } = await newSixMonthly();
    expect(root.querySelector('#bill-save-up')).not.toBeNull();
    for (const kind of ['MONTHLY', 'WEEKLY', 'FORTNIGHTLY', 'IRREGULAR']) {
      pick(root, '#bill-kind', kind);
      fixture.detectChanges();
      expect(root.querySelector('#bill-save-up')).toBeNull();
    }
    pick(root, '#bill-kind', 'YEARLY');
    fixture.detectChanges();
    expect(root.querySelector('#bill-save-up')).not.toBeNull();
    expect(saveUpAllowed('ONE_TIME', '')).toBe(false);
    expect(saveUpAllowed('ONE_TIME', '2027-03-01')).toBe(true);
  });

  it('names the savings account, never a card, with one short line', async () => {
    const { fixture, root } = await newSixMonthly();
    tick(root, '#bill-save-up');
    fixture.detectChanges();
    const options = [...root.querySelectorAll<HTMLOptionElement>('#bill-save-up-account option')]
      .filter((option) => option.value !== '')
      .map((option) => option.textContent?.trim());
    expect(options).toEqual(['Checking', 'Savings']);
    const hint = root.querySelector('#bill-save-up-hint')?.textContent?.trim() ?? '';
    expect(hint.length).toBeLessThanOrEqual(90);
    // Saving up and paying off a debt never go together (D4): the debt box steps aside.
    expect(root.querySelector('#bill-pays-debt')).toBeNull();
  });

  it('needs an account, then sends it with what is already saved', async () => {
    const { fixture, root } = await newSixMonthly();
    tick(root, '#bill-save-up');
    fixture.detectChanges();
    submit(root);
    fixture.detectChanges();
    expect(fixture.componentInstance.sent).toBeNull();

    pick(root, '#bill-save-up-account', 'a2');
    type(root, '#bill-save-up-saved', '150');
    submit(root);
    expect(buildBillCreate(fixture.componentInstance.sent!)).toMatchObject({
      saveUp: { accountId: 'a2', alreadySaved: '150' },
    });
  });

  it('shows the plan while saving, and switching off sends null and says the money stays', async () => {
    await setup();
    const fixture = TestBed.createComponent(BillHost);
    fixture.componentInstance.bill.set(INSURANCE);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector<HTMLInputElement>('#bill-save-up')!.checked).toBe(true);
    expect(root.querySelector('#bill-save-up-hint')?.textContent).toContain(
      '$100.00 a month until Jun 15, 2027.',
    );
    expect(root.querySelector('#bill-save-up-saved')).toBeNull();

    // Unchanged: nothing about saving up is sent.
    submit(root);
    expect(buildBillPatch(INSURANCE, fixture.componentInstance.sent!)).not.toHaveProperty('saveUp');

    tick(root, '#bill-save-up');
    fixture.detectChanges();
    expect(root.textContent).toContain('$300.00 stays in Savings.');
    submit(root);
    expect(buildBillPatch(INSURANCE, fixture.componentInstance.sent!)).toMatchObject({
      saveUp: null,
    });
  });

  it('switches it off in the same edit that moves the schedule to monthly (M6)', async () => {
    await setup();
    const fixture = TestBed.createComponent(BillHost);
    fixture.componentInstance.bill.set(INSURANCE);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    pick(root, '#bill-kind', 'MONTHLY');
    fixture.detectChanges();
    pick(root, '#bill-day-of-month', '15');
    submit(root);
    expect(buildBillPatch(INSURANCE, fixture.componentInstance.sent!)).toMatchObject({
      saveUp: null,
    });
  });
});

@Component({
  imports: [MarkPaidDialogComponent],
  template: `<app-mark-paid-dialog
    name="Car insurance"
    dueDate="2027-06-15"
    amount="600.0000"
    currency="USD"
    today="2027-06-15"
    [accounts]="accounts"
    [defaultAccountId]="from()"
    [saveUp]="saveUp()"
    [bankTransfer]="transfer()"
    billAccountId="a1"
    (paidFrom)="sent = $event"
  />`,
})
class MarkPaidHost {
  readonly accounts = [CHECKING, SAVINGS, CARD, account('a4', 'Joint', 'CHECKING')];
  readonly from = signal('a1');
  readonly saveUp = signal<SaveUp | null>(SAVING);
  readonly transfer = signal<BankTransferToLink | null>(null);
  sent: { accountId: string; moveFromSavings?: boolean } | null = null;
}

/** The bank's transfer from Savings into Checking of what the fund covers (N8). */
const BANK_TRANSFER: BankTransferToLink = {
  transactionId: 't5',
  date: '2027-06-14',
  amount: '600.0000',
};

describe('Also move from Savings on Mark paid (#212)', () => {
  async function render(
    from: string,
    saveUp: SaveUp | null = SAVING,
    transfer: BankTransferToLink | null = null,
  ) {
    await setup();
    const fixture = TestBed.createComponent(MarkPaidHost);
    fixture.componentInstance.from.set(from);
    fixture.componentInstance.saveUp.set(saveUp);
    fixture.componentInstance.transfer.set(transfer);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }

  const moveLine = (root: HTMLElement) =>
    root.querySelector('#mark-paid-move')?.closest('label')?.textContent?.trim();

  it('is ticked, shows exactly what the fund covers, and is sent', async () => {
    const { fixture, root } = await render('a1');
    const box = root.querySelector<HTMLInputElement>('#mark-paid-move')!;
    expect(box.checked).toBe(true);
    expect(box.closest('label')?.textContent).toContain('Also move $600.00 from Savings');
    submit(root);
    expect(fixture.componentInstance.sent).toMatchObject({
      accountId: 'a1',
      moveFromSavings: true,
    });
  });

  it('is not sent when unticked', async () => {
    const { fixture, root } = await render('a1');
    tick(root, '#mark-paid-move');
    submit(root);
    expect(fixture.componentInstance.sent).not.toHaveProperty('moveFromSavings');
  });

  it('reads Link the bank’s transfer, ticked, when the server found one, and is sent', async () => {
    const { fixture, root } = await render('a1', SAVING, BANK_TRANSFER);
    expect(root.querySelector<HTMLInputElement>('#mark-paid-move')!.checked).toBe(true);
    expect(moveLine(root)).toBe("Link the bank's transfer from Savings");
    submit(root);
    expect(fixture.componentInstance.sent).toMatchObject({
      accountId: 'a1',
      moveFromSavings: true,
    });
  });

  it('reads Also move when the sheet pays from another account than the one it was found for', async () => {
    const { fixture, root } = await render('a1', SAVING, BANK_TRANSFER);
    expect(moveLine(root)).toBe("Link the bank's transfer from Savings");
    pick(root, '#mark-paid-account', 'a4');
    fixture.detectChanges();
    expect(moveLine(root)).toBe('Also move $600.00 from Savings');
  });

  it('reads Also move when the fund covers another amount than the bank’s transfer', async () => {
    const { root } = await render('a1', { ...SAVING, covered: '550.0000' }, BANK_TRANSFER);
    expect(moveLine(root)).toBe('Also move $550.00 from Savings');
  });

  it('reads Also move when the server found no transfer, or is a release behind', async () => {
    const { root } = await render('a1', SAVING, null);
    expect(moveLine(root)).toBe('Also move $600.00 from Savings');
  });

  it('is never shown for a card, for Savings itself, or for a bill that is not saving up', async () => {
    for (const [from, saveUp] of [
      ['a3', SAVING],
      ['a2', SAVING],
      ['a1', null],
      ['a1', { ...SAVING, covered: '0.0000' }],
    ] as const) {
      const { root } = await render(from, saveUp);
      expect(root.querySelector('#mark-paid-move')).toBeNull();
      TestBed.resetTestingModule();
    }
  });
});

@Component({
  imports: [SetAsideDialogComponent],
  template: `<app-set-aside-dialog
    name="Car insurance"
    currency="USD"
    today="2027-03-10"
    [saveUp]="saveUp"
    [accounts]="accounts()"
    [linkRows]="rows()"
    (submitted)="sent = $event"
    (linkWanted)="wanted = true"
  />`,
})
class SetAsideHost {
  readonly saveUp = SAVING;
  readonly accounts = signal<readonly Account[]>([CHECKING, SAVINGS, CARD]);
  readonly rows = signal<readonly Transaction[] | null>(null);
  sent: SetAsideRequest | null = null;
  wanted = false;
}

describe('Set aside (#212)', () => {
  it('opens on this month’s share from another account, dated today, and sends it', async () => {
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector<HTMLInputElement>('#set-aside-amount')!.value).toBe('100');
    expect(root.querySelector<HTMLSelectElement>('#set-aside-from')!.value).toBe('a1');
    const date = root.querySelector<HTMLInputElement>('#set-aside-date')!;
    expect(date.value).toBe('2027-03-10');
    expect(date.min).toBe('2027-03-01');
    expect(date.max).toBe('2027-03-10');
    submit(root);
    expect(fixture.componentInstance.sent).toEqual({
      date: '2027-03-10',
      amount: '100',
      fromAccountId: 'a1',
      today: '2027-03-10',
    });
  });

  it('links the bank’s row into Savings instead, from what the page offers', async () => {
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    [...root.querySelectorAll('button')].find((b) => /Link it/.test(b.textContent ?? ''))!.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.wanted).toBe(true);
    fixture.componentInstance.rows.set([]);
    fixture.detectChanges();
    expect(root.textContent).toContain('Nothing new in Savings to link.');

    fixture.componentInstance.rows.set([
      {
        id: 't7',
        accountId: 'a2',
        accountName: 'Savings',
        date: '2027-03-02',
        amount: '100.0000',
        currency: 'USD',
        payeeId: null,
        payeeName: 'Transfer from Checking',
        categoryId: null,
        categoryName: null,
        categoryParentName: null,
        note: null,
        status: 'CLEARED',
        transfer: true,
        transferGroupId: 'g1',
        createdAt: '2027-03-02T09:00:00Z',
        updatedAt: '2027-03-02T09:00:00Z',
        version: 0,
      },
    ]);
    fixture.detectChanges();
    root.querySelector<HTMLInputElement>('input[name="set-aside-row"]')!.click();
    fixture.detectChanges();
    submit(root);
    expect(fixture.componentInstance.sent).toEqual({
      date: '2027-03-10',
      transactionId: 't7',
      today: '2027-03-10',
    });
  });

  it('refuses an amount of zero, with the words for an amount above zero', async () => {
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    for (const zero of ['0', '0.00']) {
      type(root, '#set-aside-amount', zero);
      submit(root);
      fixture.detectChanges();
      expect(fixture.componentInstance.sent).toBeNull();
      expect(root.querySelector('#set-aside-amount-error')?.textContent).toContain(
        'Enter an amount using digits',
      );
    }
    type(root, '#set-aside-amount', '0.01');
    submit(root);
    expect(fixture.componentInstance.sent).toEqual(expect.objectContaining({ amount: '0.01' }));
  });

  it('keeps what is shown, and sends it, when the accounts are read again while open', async () => {
    const JOINT = account('a4', 'Joint', 'CHECKING');
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    type(root, '#set-aside-amount', '75');
    pick(root, '#set-aside-from', 'a2');
    fixture.detectChanges();

    // The page's list re-emits: reordered, with a new account first.
    fixture.componentInstance.accounts.set([JOINT, SAVINGS, CHECKING, CARD]);
    fixture.detectChanges();
    expect(root.querySelector<HTMLInputElement>('#set-aside-amount')!.value).toBe('75');
    expect(root.querySelector<HTMLSelectElement>('#set-aside-from')!.value).toBe('a2');
    submit(root);
    expect(fixture.componentInstance.sent).toEqual(
      expect.objectContaining({ amount: '75', fromAccountId: 'a2' }),
    );
  });

  it('keeps the account it opened on when the list re-emits untouched', async () => {
    const JOINT = account('a4', 'Joint', 'CHECKING');
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector<HTMLSelectElement>('#set-aside-from')!.value).toBe('a1');

    fixture.componentInstance.accounts.set([JOINT, CHECKING, SAVINGS]);
    fixture.detectChanges();
    expect(root.querySelector<HTMLSelectElement>('#set-aside-from')!.value).toBe('a1');
    submit(root);
    expect(fixture.componentInstance.sent).toEqual(
      expect.objectContaining({ amount: '100', fromAccountId: 'a1' }),
    );
  });

  it('names an account once the list arrives, if it opened before', async () => {
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.componentInstance.accounts.set([]);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    fixture.componentInstance.accounts.set([CHECKING, SAVINGS]);
    fixture.detectChanges();
    expect(root.querySelector<HTMLSelectElement>('#set-aside-from')!.value).toBe('a1');
  });

  it('asks again, sending nothing, when the account it named has left the list', async () => {
    await setup();
    const fixture = TestBed.createComponent(SetAsideHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    // Checking archived while the dialog is open.
    fixture.componentInstance.accounts.set([SAVINGS, CARD]);
    fixture.detectChanges();
    submit(root);
    fixture.detectChanges();
    expect(fixture.componentInstance.sent).toBeNull();
    expect(root.querySelector('#set-aside-from-error')?.textContent).toContain(
      'This field is required.',
    );
  });
});
