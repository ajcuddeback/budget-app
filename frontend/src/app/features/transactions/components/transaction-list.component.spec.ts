import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { NO_SIGNALS, RowSignals } from '../data/timeline';
import { Transaction } from '../data/transaction.models';
import { TransactionListComponent } from './transaction-list.component';

/**
 * The timeline is presentational: rows in, one button per row out (transactions.md, *Redesign
 * (A)*). The chip ladder itself is tested rung by rung in `timeline.spec.ts`; here is what a person
 * sees and can press.
 */

/** "Today" for every test: a fixed clock, so the day words never depend on when CI runs. */
const TODAY = new Date(2026, 10, 12, 12, 0, 0);

const SHOP: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Current',
  date: '2026-11-12',
  amount: '-42.5000',
  currency: 'GBP',
  payeeId: 'p1',
  payeeName: 'Tesco',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  note: null,
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-11-12T09:00:00Z',
  updatedAt: '2026-11-12T09:00:00Z',
  version: 0,
};

const FILED: Transaction = {
  ...SHOP,
  id: 't2',
  payeeName: 'Lidl',
  categoryId: 'c3',
  categoryName: 'Groceries',
};

/** The leg in the account the money left. */
const LEG_OUT: Transaction = {
  ...SHOP,
  id: 'out',
  amount: '-200.0000',
  payeeId: null,
  payeeName: null,
  transfer: true,
  transferGroupId: 'g1',
};

/** Its other half, in the account it arrived in. */
const LEG_IN: Transaction = {
  ...LEG_OUT,
  id: 'in',
  accountId: 'a2',
  accountName: 'Savings',
  amount: '200.0000',
};

const CORRECTION: Transaction = {
  ...SHOP,
  id: 't9',
  payeeName: null,
  amount: '234.5600',
  balanceCorrection: true,
};

const line = (id: string, categoryName: string | null, amount: string) => ({
  id,
  categoryId: categoryName === null ? null : `c-${id}`,
  categoryName,
  categoryParentName: null,
  amount,
});

const SPLIT: Transaction = {
  ...SHOP,
  id: 't3',
  amount: '-60.0000',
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

async function render(
  transactions: readonly Transaction[],
  options: { showAccount?: boolean; signals?: Partial<RowSignals> } = {},
) {
  TestBed.configureTestingModule({});
  await TestBed.inject(I18nService).use('en-GB');
  const fixture = TestBed.createComponent(TransactionListComponent);
  fixture.componentRef.setInput('transactions', transactions);
  fixture.componentRef.setInput('showAccount', options.showAccount ?? true);
  fixture.componentRef.setInput('signals', { ...NO_SIGNALS, ...options.signals });
  const opened: Transaction[] = [];
  fixture.componentInstance.opened.subscribe((row) => opened.push(row));
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  const rows = () => Array.from(root.querySelectorAll<HTMLButtonElement>('button'));
  const names = () => rows().map((button) => button.getAttribute('aria-label'));
  const headings = () =>
    Array.from(root.querySelectorAll('h2')).map((heading) => heading.textContent?.trim());
  const rowNamed = (start: string): HTMLButtonElement => {
    const found = rows().find((button) => button.getAttribute('aria-label')?.startsWith(start));
    if (!found) {
      throw new Error(`no row named ${start}…; rows are ${JSON.stringify(names())}`);
    }
    return found;
  };
  return { fixture, root, rows, names, headings, rowNamed, opened };
}

describe('TransactionListComponent: the day-grouped timeline', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(TODAY);
  });
  afterEach(() => vi.useRealTimers());

  it('heads today and yesterday with the word, then older days with the date alone', async () => {
    const { headings } = await render([
      SHOP,
      { ...FILED, date: '2026-11-11' },
      { ...FILED, id: 't4', date: '2026-11-08' },
    ]);

    expect(headings()).toEqual([
      'Today · Thursday 12 Nov',
      'Yesterday · Wednesday 11 Nov',
      'Sunday 8 Nov',
    ]);
  });

  it('puts every row of one day under one heading, in the order the server sent them', async () => {
    const { root } = await render([SHOP, FILED, { ...FILED, id: 't4', date: '2026-11-08' }]);

    const sections = Array.from(root.querySelectorAll('section'));
    expect(sections).toHaveLength(2);
    expect(sections[0].querySelectorAll('button')).toHaveLength(2);
    expect(sections[0].textContent).toMatch(/Tesco[\s\S]*Lidl/);
  });

  it('makes each row one button whose name says payee, signed amount, chip and day', async () => {
    const { names } = await render([SHOP, FILED, { ...FILED, id: 't5', amount: '12.0000' }]);

    // The only buttons there are: the eight per-row actions moved to the detail panel.
    expect(names()).toEqual([
      'Tesco, minus £42.50, Needs a category, Today',
      'Lidl, minus £42.50, Today',
      'Lidl, plus £12.00, Today',
    ]);
  });

  it('reports the row that was pressed', async () => {
    const { fixture, rowNamed, opened } = await render([SHOP, FILED]);

    rowNamed('Lidl').click();
    fixture.detectChanges();

    expect(opened).toEqual([FILED]);
  });

  it('shows one chip a row, the first rung that applies, never a second', async () => {
    // Uncategorised AND waiting for the bank: the waiting chip outranks "Needs a category".
    const { rowNamed } = await render([SHOP], { signals: { waiting: new Set(['t1']) } });

    const row = rowNamed('Tesco');
    expect(row.textContent).toContain(
      'Card payment · waiting for the payment from your bank account',
    );
    expect(row.textContent).not.toContain('Needs a category');
    expect(row.getAttribute('aria-label')).toBe(
      'Tesco, minus £42.50, Card payment · waiting for the payment from your bank account, Today',
    );
  });

  it('leads the meta line with the category when there is no chip', async () => {
    const { rowNamed } = await render([FILED]);

    expect(rowNamed('Lidl').textContent).toContain('Groceries');
    expect(rowNamed('Lidl').getAttribute('aria-label')).toBe('Lidl, minus £42.50, Today');
  });

  it('says a pending row is pending and carries its note and account', async () => {
    const { rowNamed } = await render([{ ...FILED, status: 'PENDING', note: 'weekly shop' }]);

    const said = rowNamed('Lidl').textContent ?? '';
    expect(said).toContain('Pending');
    expect(said).toContain('weekly shop');
    expect(said).toContain('Current');
  });

  it('leaves the account out of the meta line when the list is one account', async () => {
    const { rowNamed } = await render([FILED], { showAccount: false });

    expect(rowNamed('Lidl').textContent).not.toContain('Current');
  });
});

describe('TransactionListComponent: a transfer is one row', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(TODAY);
  });
  afterEach(() => vi.useRealTimers());

  it('draws both legs on the page as one unsigned "Moved to" row', async () => {
    const { names, rowNamed } = await render([LEG_OUT, LEG_IN, FILED]);

    expect(names()).toEqual([
      'Moved to Savings, £200.00, Current → Savings',
      'Lidl, minus £42.50, Today',
    ]);
    const row = rowNamed('Moved to Savings');
    expect(row.textContent).toContain('Between your accounts');
    expect(row.textContent).toContain('moved');
    // Neither leg's own sign: money moved, it was not spent.
    expect(row.textContent).not.toContain('-£200.00');
  });

  it('reports the leg the money left, whichever leg the server listed first', async () => {
    const { fixture, rowNamed, opened } = await render([LEG_IN, LEG_OUT]);

    rowNamed('Moved to Savings').click();
    fixture.detectChanges();

    expect(opened).toEqual([LEG_OUT]);
  });

  it('keeps the legs apart, each with its sign, when the list is one account', async () => {
    const { names } = await render([LEG_OUT, LEG_IN], { showAccount: false });

    expect(names()).toEqual(['Transfer out, £200.00, Today', 'Transfer in, £200.00, Today']);
  });

  it('shows a leg whose other half is off the page as a row of its own', async () => {
    const { names, rowNamed } = await render([LEG_OUT, FILED]);

    expect(names()).toHaveLength(2);
    expect(rowNamed('Transfer out').textContent).toContain('Between your accounts');
    // "Needs a category" would be an unanswerable task: a transfer never has one.
    expect(rowNamed('Transfer out').textContent).not.toContain('Needs a category');
  });
});

describe('TransactionListComponent: balance corrections, splits and tags', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(TODAY);
  });
  afterEach(() => vi.useRealTimers());

  it('names a correction where the payee would be, with no needs-category chip', async () => {
    const { rowNamed } = await render([CORRECTION]);

    const row = rowNamed('Balance correction');
    expect(row.textContent).toContain('Not income or spending.');
    expect(row.textContent).not.toContain('No payee');
    expect(row.textContent).not.toContain('Needs a category');
  });

  it('still treats a row from an older server, with no correction field, as an ordinary one', async () => {
    const { rowNamed } = await render([{ ...SHOP, payeeName: null }]);

    expect(rowNamed('No payee').textContent).toContain('Needs a category');
  });

  it('says a split row is split, naming two categories and how many more', async () => {
    const { rowNamed } = await render([SPLIT]);

    const row = rowNamed('Greenfield Market');
    expect(row.textContent).toContain('Split: Groceries, Household +1');
    expect(row.textContent).not.toContain('Needs a category');
  });

  it('names each split category once', async () => {
    const { rowNamed } = await render([
      {
        ...SPLIT,
        splits: [line('s1', 'Groceries', '-30.0000'), line('s1b', 'Groceries', '-30.0000')],
      },
    ]);

    expect(rowNamed('Greenfield Market').textContent).toContain('Split: Groceries');
    expect(rowNamed('Greenfield Market').textContent).not.toContain('Groceries, Groceries');
  });

  it('shows tags as text, never as markup', async () => {
    const { root, rowNamed } = await render([SPLIT]);

    expect(rowNamed('Greenfield Market').textContent).toContain('vacation-2027');
    expect(rowNamed('Greenfield Market').textContent).toContain('<script>');
    expect(root.querySelector('script')).toBeNull();
  });
});
