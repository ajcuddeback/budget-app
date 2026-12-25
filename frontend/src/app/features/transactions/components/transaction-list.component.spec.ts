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

describe('TransactionListComponent splits and tags (#96)', () => {
  const line = (id: string, categoryName: string | null, amount: string) => ({
    id,
    categoryId: categoryName === null ? null : `c-${id}`,
    categoryName,
    categoryParentName: null,
    amount,
  });

  const SPLIT: Transaction = {
    ...BASE,
    id: 't3',
    amount: '-60.0000',
    status: 'CLEARED',
    payeeName: 'Greenfield Market',
    splits: [
      line('s1', 'Groceries', '-30.0000'),
      line('s2', 'Household', '-20.0000'),
      line('s3', 'Gifts', '-10.0000'),
    ],
    tags: [
      { id: 'g1', name: 'vacation-2027' },
      { id: 'g2', name: '<script>' },
    ],
  };

  it('shows Split where the category would be, then the lines’ categories', async () => {
    const { root, text } = await render(SPLIT);

    expect(root.querySelector('.row-category .badge')?.textContent).toContain('Split');
    expect(text()).toContain('Groceries, Household +1');
    expect(root.querySelector('.needs-category')).toBeNull();
  });

  it('names each category once', async () => {
    const { text } = await render({
      ...SPLIT,
      splits: [line('s1', 'Groceries', '-30.0000'), { ...line('s1b', 'Groceries', '-30.0000') }],
    });

    expect(text()).toContain('Groceries');
    expect(text()).not.toContain('Groceries, Groceries');
  });

  it('says a split row with a line in no category needs one, and offers Edit, not Categorise', async () => {
    const { root, buttons } = await render({
      ...SPLIT,
      splits: [line('s1', 'Groceries', '-30.0000'), line('s2', null, '-30.0000')],
    });

    expect(root.querySelector('.needs-category')?.textContent).toContain('Needs a category');
    expect(buttons()).toContain('Edit');
    expect(buttons()).not.toContain('Add a category');
  });

  it('offers no envelope or transfer pairing on a split row: the server refuses both', async () => {
    const { buttons } = await render(SPLIT);

    expect(buttons()).not.toContain('Put in envelope');
    expect(buttons()).not.toContain('This is a transfer…');
    expect(buttons()).toEqual(expect.arrayContaining(['Edit', 'Delete']));
  });

  it('shows tags as small chips after the payee, as text and never as markup', async () => {
    const { root } = await render(SPLIT);

    const chips = Array.from(root.querySelectorAll('.row-payee .row-tag')).map((chip) =>
      chip.textContent?.trim(),
    );
    expect(chips).toEqual(['vacation-2027', '<script>']);
    expect(root.querySelector('script')).toBeNull();
  });

  it('shows no tag chips on a row without any', async () => {
    const { root } = await render(BASE);

    expect(root.querySelector('.row-tags')).toBeNull();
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
