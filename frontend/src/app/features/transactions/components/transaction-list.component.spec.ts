import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Transaction } from '../data/transaction.models';
import { TransactionListComponent } from './transaction-list.component';

const BASE: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Savings',
  date: '2026-12-10',
  amount: '-12.0000',
  currency: 'GBP',
  payeeId: null,
  payeeName: null,
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  note: null,
  status: 'PENDING',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-12-10T09:00:00Z',
  updatedAt: '2026-12-10T09:00:00Z',
  version: 0,
};

const CORRECTION: Transaction = {
  ...BASE,
  id: 't2',
  amount: '234.5600',
  status: 'CLEARED',
  balanceCorrection: true,
};

async function render(transaction: Transaction, canWrite = true) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-GB');
  const fixture = TestBed.createComponent(TransactionListComponent);
  fixture.componentRef.setInput('transactions', [transaction]);
  fixture.componentRef.setInput('canWrite', canWrite);
  fixture.componentRef.setInput('envelopeCurrency', 'GBP');
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  const buttons = () =>
    Array.from(root.querySelectorAll('button')).map((b) => b.textContent?.trim());
  return { root, buttons, text: () => root.textContent ?? '' };
}

describe('TransactionListComponent balance corrections', () => {
  it('labels a correction where the payee would be, with no needs-category chip', async () => {
    const { root, text } = await render(CORRECTION);

    expect(root.querySelector('.row-payee .badge')?.textContent).toContain('Balance correction');
    expect(text()).not.toContain('No payee');
    expect(text()).not.toContain('Needs a category');
    expect(root.querySelector('.needs-category')).toBeNull();
    expect(text()).toContain('Not income or spending.');
  });

  it('offers only Edit and Delete on a correction', async () => {
    const { buttons } = await render({ ...CORRECTION, status: 'PENDING' });

    expect(buttons()).toEqual(['Edit', 'Delete']);
  });

  it('offers a viewer nothing on a correction', async () => {
    const { buttons } = await render(CORRECTION, false);

    expect(buttons()).toEqual([]);
  });

  it('still treats a row from an older server, with no field, as an ordinary one', async () => {
    const { root, buttons, text } = await render(BASE);

    expect(text()).toContain('No payee');
    expect(root.querySelector('.needs-category')).not.toBeNull();
    expect(buttons()).toEqual(
      expect.arrayContaining(['Add a category', 'This is a transfer…', 'Delete']),
    );
  });
});

describe('TransactionListComponent card payments waiting for the bank (ADR-0082)', () => {
  it('says the card payment is waiting instead of needing a category', async () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(TransactionListComponent);
    const waiting: Transaction = { ...BASE, id: 'wait', amount: '500.0000', status: 'CLEARED' };
    fixture.componentRef.setInput('transactions', [waiting, { ...BASE, id: 'other' }]);
    fixture.componentRef.setInput('waitingIds', new Set(['wait']));
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const rows = Array.from(root.querySelectorAll('li'));
    const said = rows.map((row) => row.textContent ?? '');
    expect(said.some((one) => one.includes('Waiting for the payment from your bank'))).toBe(true);
    expect(said.filter((one) => one.includes('Needs a category')).length).toBe(1);
  });
});
