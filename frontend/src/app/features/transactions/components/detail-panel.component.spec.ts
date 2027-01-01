import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { buttonNamed, settle } from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { Envelope } from '../../envelopes/data/envelope.models';
import { PlanCandidates } from '../data/plan-link.models';
import { Transaction } from '../data/transaction.models';
import { DetailPanelComponent, PayeeCategory } from './detail-panel.component';

/**
 * The panel holds every action a row used to carry (transactions.md, *Redesign (A)*, "The detail
 * panel"). It is presentational: these tests drive its inputs and read which output each control
 * reports. Which endpoint each output reaches is the page spec's job.
 */

const CURRENT: Account = {
  id: 'a1',
  name: 'Current',
  lastFour: '4412',
  type: 'CHECKING',
  currency: 'GBP',
  openingBalance: '100.0000',
  balance: '57.5000',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-11T09:00:00Z',
  version: 1,
  empty: false,
};

const SHOP: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Current',
  date: '2026-11-11',
  amount: '-42.5000',
  currency: 'GBP',
  payeeId: 'p1',
  payeeName: 'Tesco',
  categoryId: 'c3',
  categoryName: 'Groceries',
  categoryParentName: null,
  note: null,
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-11-11T09:00:00Z',
  updatedAt: '2026-11-11T09:00:00Z',
  version: 2,
};

const LEG: Transaction = {
  ...SHOP,
  id: 'out',
  amount: '-200.0000',
  payeeId: null,
  payeeName: null,
  categoryId: null,
  categoryName: null,
  transfer: true,
  transferGroupId: 'g1',
};

const CORRECTION: Transaction = {
  ...SHOP,
  id: 't9',
  payeeName: null,
  categoryId: null,
  categoryName: null,
  amount: '234.5600',
  balanceCorrection: true,
};

const FOOD: Envelope = {
  id: 'e1',
  name: 'Food',
  period: '2026-11',
  categoryId: 'c3',
  categoryName: 'Groceries',
  categoryParentName: null,
  amount: '200.0000',
  spent: '83.3000',
  remaining: '116.7000',
  currency: 'GBP',
  entryCount: 2,
  empty: false,
  archived: false,
  createdAt: '2026-11-01T09:00:00Z',
  updatedAt: '2026-11-01T09:00:00Z',
  version: 0,
};

const bill = (billName: string, dueDate: string, suggested: boolean) => ({
  billId: `b-${billName}`,
  billName,
  dueDate,
  expectedAmount: '42.5000',
  tolerance: null,
  overdue: false,
  amountMatches: true,
  suggested,
  suggestedBy: suggested ? ('NAME_MATCH' as const) : null,
  debtId: null,
  debtName: null,
  debtPrompt: false,
});

const CANDIDATES: PlanCandidates = {
  transactionId: 't1',
  kind: 'BILL',
  reason: null,
  currency: 'GBP',
  bills: [bill('Water', '2026-11-09', false), bill('Electricity', '2026-11-18', true)],
  income: [],
  truncated: false,
};

type Output =
  | 'back'
  | 'editRequested'
  | 'categoriseRequested'
  | 'categoryPicked'
  | 'putInEnvelopeRequested'
  | 'matchRequested'
  | 'markClearedRequested'
  | 'pairRequested'
  | 'deleteRequested'
  | 'transferEditRequested'
  | 'splitRequested'
  | 'transferDeleteRequested';

const OUTPUTS: readonly Output[] = [
  'back',
  'editRequested',
  'categoriseRequested',
  'categoryPicked',
  'putInEnvelopeRequested',
  'matchRequested',
  'markClearedRequested',
  'pairRequested',
  'deleteRequested',
  'transferEditRequested',
  'splitRequested',
  'transferDeleteRequested',
];

interface Rendered {
  fixture: ComponentFixture<DetailPanelComponent>;
  root: HTMLElement;
  /** Every output the panel reported, in order, with what it carried. */
  emitted: { output: Output; value: unknown }[];
  buttonNames: () => string[];
  press: (name: RegExp | string) => Promise<void>;
}

async function render(
  transaction: Transaction,
  options: {
    canWrite?: boolean;
    account?: Account | null;
    envelopes?: readonly Envelope[];
    candidates?: PlanCandidates | null;
    partner?: Transaction | null;
    payeeCategories?: readonly PayeeCategory[];
    waitingAskFrom?: string | null;
  } = {},
): Promise<Rendered> {
  TestBed.configureTestingModule({});
  await TestBed.inject(I18nService).use('en-GB');
  const fixture = TestBed.createComponent(DetailPanelComponent);
  fixture.componentRef.setInput('transaction', transaction);
  fixture.componentRef.setInput('canWrite', options.canWrite ?? true);
  fixture.componentRef.setInput('account', options.account ?? CURRENT);
  fixture.componentRef.setInput('envelopes', options.envelopes ?? []);
  fixture.componentRef.setInput('envelopeCurrency', 'GBP');
  fixture.componentRef.setInput('candidates', options.candidates ?? null);
  fixture.componentRef.setInput('partner', options.partner ?? null);
  fixture.componentRef.setInput('payeeCategories', options.payeeCategories ?? []);
  fixture.componentRef.setInput('waitingAskFrom', options.waitingAskFrom ?? null);
  const emitted: Rendered['emitted'] = [];
  const panel = fixture.componentInstance;
  for (const output of OUTPUTS) {
    panel[output].subscribe((value: unknown) => emitted.push({ output, value }));
  }
  await settle(fixture);
  const root = fixture.nativeElement as HTMLElement;
  return {
    fixture,
    root,
    emitted,
    buttonNames: () =>
      Array.from(root.querySelectorAll('button')).map(
        // A panel row's name leads with its label; its value is read by the tests about it.
        (button) =>
          button.getAttribute('aria-label') ??
          (button.querySelector('.panel-row-label') ?? button).textContent
            ?.replace(/\s+/g, ' ')
            .trim() ??
          '',
      ),
    press: async (name) => {
      buttonNamed(root, name).click();
      await settle(fixture);
    },
  };
}

describe('DetailPanelComponent: an ordinary row', () => {
  it('heads the panel with the payee, the signed amount, the day and the account with its last four', async () => {
    const { root } = await render(SHOP);

    expect(root.querySelector('h2')?.textContent?.trim()).toBe('Tesco');
    expect(root.textContent).toContain('-£42.50');
    expect(root.textContent).toContain('Wednesday 11 Nov · Current •4412');
  });

  it('offers Edit and Delete in plain sight, rows 3 to 6 and the transfer pairing, and nothing else', async () => {
    const { buttonNames } = await render(SHOP);

    expect(buttonNames()).toEqual([
      'Edit',
      'Delete',
      'What was it?',
      'Put in an envelope',
      'Match to a bill or debt',
      'Split, tags or a note',
      'This is a transfer…',
    ]);
  });

  it.each([
    [/What was it\?/, 'categoriseRequested'],
    [/Put in an envelope/, 'putInEnvelopeRequested'],
    [/Match to a bill or debt/, 'matchRequested'],
    [/Split, tags or a note/, 'editRequested'],
    [/This is a transfer/, 'pairRequested'],
    [/^\s*Edit\s*$/, 'editRequested'],
    [/^\s*Delete\s*$/, 'deleteRequested'],
  ] as const)('reports %s as %s, carrying the row', async (name, output) => {
    const { press, emitted } = await render(SHOP);

    await press(name);

    expect(emitted).toEqual([{ output, value: SHOP }]);
  });

  it('says a row with no category needs one', async () => {
    const { root } = await render({ ...SHOP, categoryId: null, categoryName: null });

    expect(buttonNamed(root, /What was it\?/).textContent).toContain('Needs a category');
  });

  it("says how much the row's category envelope has left that month", async () => {
    const { root } = await render(SHOP, {
      envelopes: [{ ...FOOD, id: 'e0', name: 'Fun', categoryId: 'c9' }, FOOD],
    });

    expect(buttonNamed(root, /Put in an envelope/).textContent).toContain('Food has £116.70 left');
  });

  it("asks to choose an envelope when none is for the row's category", async () => {
    const { root } = await render(SHOP, { envelopes: [{ ...FOOD, categoryId: 'c9' }] });

    expect(buttonNamed(root, /Put in an envelope/).textContent).toContain('Choose an envelope');
  });

  it('offers no envelope for money in, which never goes in one', async () => {
    const { buttonNames } = await render({ ...SHOP, amount: '42.5000' });

    expect(buttonNames().some((name) => name.includes('Put in an envelope'))).toBe(false);
  });

  it("names the server's suggested bill and its due day on the match row", async () => {
    const { root } = await render(SHOP, { candidates: CANDIDATES });

    // The suggested one, not the first one listed.
    expect(buttonNamed(root, /Match to a bill or debt/).textContent).toContain(
      'Looks like Electricity, due Wednesday 18 Nov',
    );
  });

  it('says nothing is due near this date when no candidate is suggested', async () => {
    const { root } = await render(SHOP, {
      candidates: { ...CANDIDATES, bills: [bill('Water', '2026-11-09', false)] },
    });

    expect(buttonNamed(root, /Match to a bill or debt/).textContent).toContain(
      'Nothing due near this date',
    );
  });

  describe('money in (0.10.2)', () => {
    const DEPOSIT: Transaction = { ...SHOP, amount: '2150.0000', payeeName: 'Northwind Pay' };
    const paycheck = (name: string, payDate: string, suggested: boolean) => ({
      incomeSourceId: `s-${name}`,
      incomeSourceName: name,
      payDate,
      plannedAmount: '2000.0000',
      amountMatches: false,
      suggested,
      suggestedBy: suggested ? ('NAME_MATCH' as const) : null,
      amountDifference: '150.0000',
    });
    const INCOME: PlanCandidates = { ...CANDIDATES, kind: 'INCOME', bills: [], income: [] };

    it('asks to match a paycheck, not a bill or debt', async () => {
      const { root } = await render(DEPOSIT, { candidates: INCOME });

      expect(buttonNamed(root, /Match to a paycheck/).textContent).toContain(
        'No paychecks near this date',
      );
      expect(root.textContent).not.toContain('Match to a bill or debt');
      expect(root.textContent).not.toContain('Nothing due near this date');
    });

    it('names the nearest paycheck when nothing is suggested, rather than saying nothing is near', async () => {
      const { root } = await render(DEPOSIT, {
        candidates: { ...INCOME, income: [paycheck('Paycheck', '2026-11-11', false)] },
      });

      expect(buttonNamed(root, /Match to a paycheck/).textContent).toContain(
        'Maybe Paycheck, 11 Nov',
      );
    });

    it('names the suggested paycheck as expected, never as due', async () => {
      const { root } = await render(DEPOSIT, {
        candidates: {
          ...INCOME,
          income: [
            paycheck('Bonus', '2026-11-10', false),
            paycheck('Northwind Pay', '2026-11-11', true),
          ],
        },
      });

      expect(buttonNamed(root, /Match to a paycheck/).textContent).toContain(
        'Maybe Northwind Pay, 11 Nov',
      );
    });

    it('names a paycheck already marked received that this deposit could stand in for', async () => {
      const { root } = await render(DEPOSIT, {
        candidates: {
          ...INCOME,
          received: [
            {
              incomeSourceId: 's1',
              incomeSourceName: 'Northwind Pay',
              payDate: '2026-11-11',
              receivedAmount: '2000.0000',
              depositId: 'd1',
              depositDate: '2026-11-11',
              depositAccountName: 'Current',
              replaceable: true,
              notReplaceable: null,
            },
          ],
        },
      });

      expect(buttonNamed(root, /Match to a paycheck/).textContent).toContain(
        'Maybe Northwind Pay, 11 Nov (received)',
      );
    });
  });

  it('says what is set on the row, in place of Optional', async () => {
    const { root } = await render({
      ...SHOP,
      note: 'for the hall',
      tags: [
        { id: 'g1', name: 'home' },
        { id: 'g2', name: 'gift' },
      ],
    });

    expect(buttonNamed(root, /Split, tags or a note/).textContent).toContain(
      '2 tags · for the hall',
    );
  });

  it('offers no transfer pairing on a split row: the server refuses it', async () => {
    const { buttonNames } = await render({
      ...SHOP,
      categoryId: null,
      categoryName: null,
      splits: [
        {
          id: 's1',
          categoryId: 'c3',
          categoryName: 'Groceries',
          categoryParentName: null,
          amount: '-30.0000',
        },
        {
          id: 's2',
          categoryId: 'c4',
          categoryName: 'Household',
          categoryParentName: null,
          amount: '-12.5000',
        },
      ],
    });

    expect(buttonNames()).not.toContain('This is a transfer…');
    expect(buttonNames().some((name) => name.includes('Put in an envelope'))).toBe(false);
  });
});

describe('DetailPanelComponent: where the row came from', () => {
  it('says a typed row was typed by hand, and offers Mark cleared on it while pending', async () => {
    const pending = { ...SHOP, status: 'PENDING' as const };
    const { root, press, emitted } = await render(pending);

    expect(root.textContent).toContain('Typed by hand.');
    await press(/Mark cleared/);

    expect(emitted).toEqual([{ output: 'markClearedRequested', value: pending }]);
  });

  it('offers no Mark cleared on a cleared row', async () => {
    const { buttonNames } = await render(SHOP);

    expect(buttonNames().some((name) => name.includes('Mark cleared'))).toBe(false);
  });

  it('names the bank a synced pending row came from, and when it was last checked', async () => {
    const synced: Account = {
      ...CURRENT,
      bank: { openQuestions: 0, lastSyncedAt: '2026-11-12T06:00:00Z', bankName: 'CITI' },
    };
    const { root } = await render(
      { ...SHOP, synced: true, status: 'PENDING' },
      { account: synced },
    );
    // In the viewer's own zone and locale, as the panel shows it.
    const i18n = TestBed.inject(I18nService);
    const date = i18n.formatDate('2026-11-12T06:00:00Z');
    const time = i18n.formatTime('2026-11-12T06:00:00Z');

    expect(root.querySelector('[data-testid="synced-from"]')?.textContent?.trim()).toBe(
      `Synced from CITI · checked ${date} at ${time}.`,
    );
    expect(root.textContent).toContain('Still pending. The amount may change when it clears.');
    expect(root.textContent).not.toContain('Typed by hand.');
    expect(root.textContent).not.toContain('From your bank');
  });

  it('says "your bank" when the bank gave no name, and nothing of a check before the first', async () => {
    const synced: Account = { ...CURRENT, bank: { openQuestions: 0 } };
    const { root } = await render({ ...SHOP, synced: true }, { account: synced });

    expect(root.querySelector('[data-testid="synced-from"]')?.textContent?.trim()).toBe(
      'Synced from your bank.',
    );
    expect(root.querySelector('[data-testid="waiting-how"]')).toBeNull();
  });

  it('says how a waiting card payment gets paired, and the day it asks', async () => {
    const synced: Account = {
      ...CURRENT,
      bank: { openQuestions: 0, lastSyncedAt: '2026-11-12T06:00:00Z', bankName: 'CITI' },
    };
    const { root } = await render(
      { ...SHOP, synced: true, amount: '710.07' },
      { account: synced, waitingAskFrom: '2026-11-18' },
    );
    const day = TestBed.inject(I18nService).formatDate('2026-11-18');

    expect(
      root.querySelector('[data-testid="waiting-how"]')?.textContent?.replace(/\s+/g, ' ').trim(),
    ).toBe(
      'Nightjar Budget pairs it on its own when the payment leaving your bank account syncs. ' +
        `If nothing matches within 5 days, it asks you on ${day}.`,
    );
  });

  it('never offers Mark cleared on a synced row: the bank clears it', async () => {
    const { buttonNames } = await render({ ...SHOP, synced: true, status: 'PENDING' });

    expect(buttonNames().some((name) => name.includes('Mark cleared'))).toBe(false);
  });
});

describe('DetailPanelComponent: a transfer leg and a balance correction', () => {
  it('hides rows 3 to 6 on a transfer leg, and offers Edit, Split into two rows and Delete', async () => {
    const { buttonNames, root } = await render(LEG);

    expect(root.textContent).toContain('Money moved between your own accounts.');
    expect(buttonNames()).toEqual(['Edit', 'Split into two rows', 'Delete']);
  });

  it.each([
    ['Edit', 'transferEditRequested'],
    ['Split into two rows', 'splitRequested'],
    ['Delete', 'transferDeleteRequested'],
  ] as const)('reports %s on a transfer leg as %s', async (name, output) => {
    const { press, emitted } = await render(LEG);

    await press(new RegExp(`^\\s*${name}\\s*$`));

    expect(emitted).toEqual([{ output, value: LEG }]);
  });

  it('offers nothing on a leg that arrives without its pair named, and says why', async () => {
    const { buttonNames, root } = await render({ ...LEG, transferGroupId: null });

    expect(buttonNames()).toEqual([]);
    expect(root.textContent).toContain('Both halves of a transfer change together');
  });

  it("titles a collapsed transfer by where the money went, without the leg's sign", async () => {
    const into: Transaction = { ...LEG, id: 'in', accountName: 'Savings', amount: '200.0000' };
    const { root } = await render(LEG, { partner: into });

    expect(root.querySelector('h2')?.textContent?.trim()).toBe('Moved to Savings');
    expect(root.textContent).toContain('£200.00');
    expect(root.textContent).not.toContain('-£200.00');
  });

  it('hides rows 3 to 6 on a balance correction, and offers Edit and Delete', async () => {
    const { buttonNames, root } = await render(CORRECTION);

    expect(root.textContent).toContain('Made the balance match the bank. Not income or spending.');
    expect(buttonNames()).toEqual(['Edit', 'Delete']);
  });

  it.each([
    ['Edit', 'editRequested'],
    ['Delete', 'deleteRequested'],
  ] as const)('reports %s on a correction as %s', async (name, output) => {
    const { press, emitted } = await render(CORRECTION);

    await press(new RegExp(`^\\s*${name}\\s*$`));

    expect(emitted).toEqual([{ output, value: CORRECTION }]);
  });
});

describe('DetailPanelComponent: a viewer', () => {
  it('sees the facts of every row as text, and no button', async () => {
    const { buttonNames, root } = await render(
      { ...SHOP, status: 'PENDING' },
      { canWrite: false, envelopes: [FOOD], candidates: CANDIDATES },
    );

    expect(buttonNames()).toEqual([]);
    expect(root.textContent).toContain('What was it?');
    expect(root.textContent).toContain('Groceries');
    expect(root.textContent).toContain('Food has £116.70 left');
    expect(root.textContent).toContain('Looks like Electricity');
    expect(root.textContent).toContain('Split, tags or a note');
  });

  it('gets no button on a transfer leg or a correction either', async () => {
    const leg = await render(LEG, { canWrite: false });
    expect(leg.buttonNames()).toEqual([]);

    TestBed.resetTestingModule();
    const correction = await render(CORRECTION, { canWrite: false });
    expect(correction.buttonNames()).toEqual([]);
  });
});

@Component({
  imports: [DetailPanelComponent],
  template: `<app-detail-panel
    [transaction]="row"
    [canWrite]="true"
    [matching]="matching()"
    (back)="backs = backs + 1"
  >
    <p id="projected">What did this pay?</p>
  </app-detail-panel>`,
})
class MatchingHost {
  readonly row = SHOP;
  readonly matching = signal(false);
  backs = 0;
}

describe('DetailPanelComponent: Match inside the panel', () => {
  it('replaces the rows with the projected question and a Back button while matching', async () => {
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(MatchingHost);
    await settle(fixture);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('#projected')).toBeNull();

    fixture.componentInstance.matching.set(true);
    await settle(fixture);
    expect(root.querySelector('#projected')?.textContent).toBe('What did this pay?');
    expect(root.textContent).not.toContain('What was it?');
    buttonNamed(root, /Back/).click();
    await settle(fixture);

    expect(fixture.componentInstance.backs).toBe(1);
  });
});

describe("DetailPanelComponent: What was it? with the payee's earlier categories", () => {
  const EARLIER: readonly PayeeCategory[] = [
    { id: 'c4', label: 'Household' },
    { id: 'c5', label: 'Bills → Utilities' },
  ];

  it('offers each as a button, then Other…, and reports the one picked with the row', async () => {
    const { buttonNames, press, emitted } = await render(SHOP, { payeeCategories: EARLIER });

    // After the box's Edit and Delete.
    expect(buttonNames().slice(2, 5)).toEqual(['Household', 'Bills → Utilities', 'Other…']);
    await press('Household');
    expect(emitted).toEqual([
      { output: 'categoryPicked', value: { transaction: SHOP, categoryId: 'c4' } },
    ]);
    await press('Other…');
    expect(emitted.at(-1)).toEqual({ output: 'categoriseRequested', value: SHOP });
  });

  it('draws none on a row with no payee, or for a viewer', async () => {
    const unnamed = await render({ ...SHOP, payeeId: null }, { payeeCategories: EARLIER });
    expect(unnamed.root.querySelector('.pick-chip')).toBeNull();
    TestBed.resetTestingModule();

    const viewer = await render(SHOP, { canWrite: false, payeeCategories: EARLIER });
    expect(viewer.root.querySelector('.pick-chip')).toBeNull();
    expect(viewer.root.textContent).toContain('Groceries');
  });
});
