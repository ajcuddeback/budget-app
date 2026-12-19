import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { CommittedBreakdown } from '../data/bills.models';
import { CommittedPartsComponent } from './committed-parts.component';

const BREAKDOWN: CommittedBreakdown = {
  bills: {
    amount: '900.0000',
    items: [{ id: 'bil-1', name: 'Rent', amount: '900.0000' }],
    notCounted: [{ id: 'bil-2', name: 'Insurance', reason: 'NOTHING_THIS_MONTH' }],
  },
  envelopes: { amount: '0.0000', items: [], notCounted: [] },
  debtPayments: {
    amount: '527.0000',
    items: [
      {
        id: 'deb-1',
        name: 'Car loan',
        amount: '342.0000',
        billId: 'bil-3',
        billName: 'Car payment',
      },
      { id: 'deb-2', name: 'Visa', amount: '185.0000', billId: null, billName: null },
    ],
    notCounted: [],
  },
  goals: {
    amount: '0.0000',
    items: [],
    notCounted: [
      { id: 'gol-1', name: 'Lisbon', reason: 'OTHER_CURRENCY' },
      { id: 'gol-2', name: 'Old car', reason: 'ARCHIVED' },
      { id: 'gol-3', name: 'Sofa', reason: 'SOMETHING_NEWER' },
    ],
  },
};

async function render(
  breakdown: CommittedBreakdown = BREAKDOWN,
  options: {
    canWrite?: boolean;
    period?: string;
    onEdit?: (id: string) => void;
    onRemove?: (id: string) => void;
  } = {},
): Promise<{ root: HTMLElement; detect: () => void }> {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(CommittedPartsComponent);
  fixture.componentRef.setInput('breakdown', breakdown);
  fixture.componentRef.setInput('currency', 'USD');
  fixture.componentRef.setInput('period', options.period ?? '2026-12');
  fixture.componentRef.setInput('canWrite', options.canWrite ?? false);
  if (options.onEdit) fixture.componentInstance.extraEdited.subscribe(options.onEdit);
  if (options.onRemove) fixture.componentInstance.extraRemoved.subscribe(options.onRemove);
  fixture.detectChanges();
  return { root: fixture.nativeElement as HTMLElement, detect: () => fixture.detectChanges() };
}

function toggle(root: HTMLElement, name: string): HTMLButtonElement {
  const button = Array.from(root.querySelectorAll('button')).find((one) =>
    one.textContent?.includes(name),
  );
  if (!button) throw new Error(`no part named ${name}`);
  return button;
}

describe('CommittedPartsComponent and envelopes', () => {
  it('says why envelopes are $0 and when a repeat starts, linked to the months', async () => {
    const { root } = await render({
      ...BREAKDOWN,
      envelopes: {
        amount: '0.0000',
        items: [],
        notCounted: [
          { id: 'ser-1', name: 'Groceries', reason: 'NOTHING_THIS_MONTH', repeatsFrom: '2027-01' },
        ],
      },
    });

    const why = root.querySelector('.why')!;
    expect(why.textContent?.replace(/\s+/g, ' ')).toContain('No envelopes for December 2026.');
    const links = Array.from(why.querySelectorAll('a')).map((link) => [
      link.textContent?.trim(),
      link.getAttribute('href'),
    ]);
    expect(links).toEqual([
      ['Add one', '/envelopes?period=2026-12'],
      ['Groceries repeats from January 2027', '/envelopes?period=2027-01'],
    ]);
  });

  it('opens the Envelopes part with a link to that month', async () => {
    const { root, detect } = await render({
      ...BREAKDOWN,
      envelopes: {
        amount: '2000.0000',
        items: [{ id: 'env-1', name: 'Groceries', amount: '2000.0000' }],
        notCounted: [],
      },
    });

    toggle(root, 'Envelopes').click();
    detect();

    const link = root.querySelector('#committed-envelopes a')!;
    expect(link.textContent?.trim()).toBe('Open envelopes for December 2026');
    expect(link.getAttribute('href')).toBe('/envelopes?period=2026-12');
  });
});

describe('CommittedPartsComponent', () => {
  it('lists the four parts with the server amounts, closed', async () => {
    const { root } = await render();

    const parts = Array.from(root.querySelectorAll('.part-toggle')).map((one) =>
      one.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(parts).toEqual([
      '▸ Bills $900.00',
      '▸ Envelopes $0.00',
      '▸ Debt payments $527.00',
      '▸ Goals $0.00',
    ]);
    expect(toggle(root, 'Bills').getAttribute('aria-expanded')).toBe('false');
  });

  it('opens a part to the items it adds up, a debt paid by its bill named with it', async () => {
    const { root, detect } = await render();

    toggle(root, 'Debt payments').click();
    detect();

    const detail = root.querySelector('#committed-debtPayments');
    expect(toggle(root, 'Debt payments').getAttribute('aria-expanded')).toBe('true');
    expect(detail?.textContent).toContain('Car loan · paid by Car payment');
    expect(detail?.textContent).toContain('Visa');
  });

  it("lists the debt plan's extra as its own row of the debt payments", async () => {
    const { root, detect } = await render({
      ...BREAKDOWN,
      debtPayments: { ...BREAKDOWN.debtPayments, amount: '1527.0000', planExtra: '1000.0000' },
    });

    toggle(root, 'Debt payments').click();
    detect();

    const rows = Array.from(root.querySelectorAll('#committed-debtPayments .item')).map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows.some((row) => /Debt plan extra\s*\$1,000\.00/.test(row ?? ''))).toBe(true);
    expect(rows).toHaveLength(3);
  });

  it('says why a zero part counts nothing, each item linked to where it is changed', async () => {
    const { root } = await render();

    const why = Array.from(root.querySelectorAll('.why'));
    // Envelopes is zero with nothing behind it, so only Goals explains itself.
    expect(why).toHaveLength(1);
    const text = why[0].textContent?.replace(/\s+/g, ' ');
    expect(text).toContain('Nothing counts here this month:');
    expect(text).toContain('Lisbon in another currency');
    expect(text).toContain('Old car archived');
    const links = Array.from(why[0].querySelectorAll('a')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/goals/gol-1', '/goals/gol-2', '/goals/gol-3']);
  });

  it('lists what a non-zero part leaves out only when it is opened', async () => {
    const { root, detect } = await render();
    expect(root.textContent).not.toContain('Insurance');

    toggle(root, 'Bills').click();
    detect();

    const detail = root.querySelector('#committed-bills');
    expect(detail?.textContent).toContain('Not counted this month:');
    expect(detail?.querySelector('a')?.getAttribute('href')).toBe('/bills#bill-bil-2');
  });

  it('lists each planned extra as its own row, counted whether or not it is paid', async () => {
    const { root, detect } = await render({
      ...BREAKDOWN,
      debtPayments: {
        ...BREAKDOWN.debtPayments,
        amount: '1027.0000',
        plannedExtras: [
          {
            id: 'pe-1',
            debtId: 'deb-2',
            debtName: 'Visa',
            target: { debtId: 'deb-2', name: 'Visa', reason: null },
            amount: '500.0000',
            counted: '500.0000',
          },
          {
            id: 'pe-2',
            debtId: null,
            debtName: null,
            target: { debtId: 'deb-1', name: 'Car loan', reason: null },
            amount: '300.0000',
            counted: '300.0000',
          },
          {
            id: 'pe-3',
            debtId: null,
            debtName: null,
            target: { debtId: null, name: null, reason: 'no-rung' },
            amount: '100.0000',
            counted: '0.0000',
          },
        ],
      },
    });

    toggle(root, 'Debt payments').click();
    detect();

    const rows = Array.from(root.querySelectorAll('#committed-debtPayments .item')).map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toContain('Planned extra: Visa $500.00');
    expect(rows).toContain('Planned extra: let the plan decide (Car loan now) $300.00');
    // Said, not hidden: nothing can take it, so it counts nothing.
    const uncounted = rows.find((row) => row?.includes('No debt can take it'));
    expect(uncounted).toContain('Planned extra: let the plan decide');
    expect(uncounted).toContain('$0.00');
    // The two items the part already had are still there.
    expect(rows).toHaveLength(5);
  });

  it('names the rung with its month when the budget is for a later month (#134)', async () => {
    const { root, detect } = await render(
      {
        ...BREAKDOWN,
        debtPayments: {
          ...BREAKDOWN.debtPayments,
          plannedExtras: [
            {
              id: 'pe-2',
              debtId: null,
              debtName: null,
              target: { debtId: 'deb-1', name: 'Erica Discover', reason: null },
              amount: '300.0000',
              counted: '300.0000',
            },
          ],
        },
      },
      { period: '2099-06' },
    );

    toggle(root, 'Debt payments').click();
    detect();

    expect(root.querySelector('#committed-debtPayments')?.textContent).toContain(
      'Let the plan decide (Erica Discover in June 2099)',
    );
  });

  it('draws no planned-extra rows from a server a release behind', async () => {
    const { root, detect } = await render();

    toggle(root, 'Debt payments').click();
    detect();

    expect(root.querySelector('#committed-debtPayments')?.textContent).not.toContain(
      'Planned extra',
    );
  });
});

describe('CommittedPartsComponent planned extra controls (#124)', () => {
  const WITH_EXTRAS: CommittedBreakdown = {
    ...BREAKDOWN,
    debtPayments: {
      ...BREAKDOWN.debtPayments,
      plannedExtras: [
        {
          id: 'pe-2',
          debtId: null,
          debtName: null,
          target: { debtId: 'deb-1', name: 'Car loan', reason: null },
          amount: '300.0000',
          counted: '300.0000',
        },
      ],
    },
  };
  const buttons = (root: HTMLElement) =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('#committed-debtPayments .item button'));

  it('gives a Let the plan decide row Edit and Delete for a member, emitting its id', async () => {
    const onEdit = vi.fn();
    const onRemove = vi.fn();
    const { root, detect } = await render(WITH_EXTRAS, {
      canWrite: true,
      period: '2099-12',
      onEdit,
      onRemove,
    });
    toggle(root, 'Debt payments').click();
    detect();

    const [edit, remove] = buttons(root);
    expect(edit.getAttribute('aria-label')).toBe(
      'Edit. Let the plan decide (Car loan in December 2099)',
    );
    edit.click();
    remove.click();
    expect(onEdit).toHaveBeenCalledWith('pe-2');
    expect(onRemove).toHaveBeenCalledWith('pe-2');
  });

  it('shows a viewer no control', async () => {
    const { root, detect } = await render(WITH_EXTRAS, { canWrite: false });
    toggle(root, 'Debt payments').click();
    detect();

    expect(buttons(root)).toHaveLength(0);
  });

  it('leaves only Delete on a month that has passed', async () => {
    const { root, detect } = await render(WITH_EXTRAS, { canWrite: true, period: '2020-01' });
    toggle(root, 'Debt payments').click();
    detect();

    expect(buttons(root).map((one) => one.textContent?.trim())).toEqual(['Delete']);
  });
});

describe('CommittedPartsComponent and spending past the plan (#108)', () => {
  const OVER = {
    amount: '230.0000',
    items: [
      {
        id: 'env-1',
        name: 'Groceries',
        allocated: '400.0000',
        spent: '600.0000',
        amount: '200.0000',
        archived: false,
      },
      {
        id: 'env-2',
        name: 'Old fund',
        allocated: '0.0000',
        spent: '30.0000',
        amount: '30.0000',
        archived: true,
      },
    ],
  };
  const OUTSIDE = {
    amount: '170.0000',
    items: [
      {
        transactionId: 'txn-1',
        date: '2026-12-03',
        payeeName: 'Hardware Hut',
        accountName: 'Checking',
        amount: '200.0000',
      },
    ],
    itemCount: 3,
    truncated: true,
    refunds: '10.0000',
    goalWithdrawals: '20.0000',
    notCounted: [{ id: 'cat-1', name: 'Dining', reason: 'COVERED_BY_PLAN' }], // legacy fields still arrive; never shown
  };
  const text = (el: Element | null) => el?.textContent?.replace(/\s+/g, '') ?? '';
  const squash = (words: string) => words.replace(/\s+/g, '');

  it('lists each envelope as spent of allocated and the amount over, archived marked', async () => {
    const { root, detect } = await render({ ...BREAKDOWN, overPlan: OVER });

    toggle(root, 'Spent past envelopes').click();
    detect();

    const detail = text(root.querySelector('#committed-overPlan'));
    expect(detail).toContain(squash('Groceries spent $600.00 of $400.00 $200.00'));
    expect(detail).toContain(squash('Old fund (archived) spent $30.00 of $0.00 $30.00'));
    expect(text(toggle(root, 'Spent past envelopes'))).toContain(squash('$230.00'));
  });

  it('lists outside spending linked to its transaction, with the goal-withdrawal line and the rest', async () => {
    const { root, detect } = await render({ ...BREAKDOWN, notInPlan: OUTSIDE });

    toggle(root, 'Spent outside your plan').click();
    detect();

    const detail = root.querySelector('#committed-notInPlan')!;
    expect(detail.querySelector('a')?.getAttribute('href')).toBe('/transactions?transaction=txn-1');
    const words = text(detail);
    expect(words).toContain(squash('Hardware Hut'));
    expect(words).toContain(squash('Checking'));
    expect(words).toContain(squash('$200.00'));
    expect(words).toContain(squash('and 2 more'));
    expect(words).toContain(squash('Less money taken from goals $20.00'));
    expect(words).not.toContain(squash('Less refunds'));
    expect(words).not.toContain(squash('Already covered'));
    expect(words).not.toContain(squash('Dining'));
  });

  it('leaves out zero netting lines and the "more" line when nothing was cut', async () => {
    const { root, detect } = await render({
      ...BREAKDOWN,
      notInPlan: {
        ...OUTSIDE,
        itemCount: 1,
        truncated: false,
        refunds: '0.0000',
        goalWithdrawals: '0.0000',
        notCounted: [],
      },
    });

    toggle(root, 'Spent outside your plan').click();
    detect();

    const words = text(root.querySelector('#committed-notInPlan'));
    expect(words).not.toContain(squash('more'));
    expect(words).not.toContain(squash('Less refunds'));
    expect(words).not.toContain(squash('goals'));
  });

  it('shows neither line at zero, and neither from a server without the fields', async () => {
    const zero = await render({
      ...BREAKDOWN,
      overPlan: { amount: '0.0000', items: [] },
      notInPlan: { ...OUTSIDE, amount: '0.0000', items: [], itemCount: 0, truncated: false },
    });
    expect(zero.root.textContent).not.toContain('Spent past envelopes');
    expect(zero.root.textContent).not.toContain('Spent outside your plan');

    const old = await render();
    expect(old.root.textContent).not.toContain('Spent past envelopes');
    expect(old.root.textContent).not.toContain('Spent outside your plan');
    expect(old.root.querySelectorAll('li.part')).toHaveLength(4);
  });
});
