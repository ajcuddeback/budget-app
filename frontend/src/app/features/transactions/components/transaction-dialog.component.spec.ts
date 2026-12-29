import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError, buttonNamed, settle } from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { Category } from '../../categories/data/category.models';
import { Envelope } from '../../envelopes/data/envelope.models';
import { PlanCandidates } from '../data/plan-link.models';
import { TransactionFormValue } from '../data/transaction-patch';
import { Transaction } from '../data/transaction.models';
import { TransactionDialogComponent } from './transaction-dialog.component';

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

const category = (id: string, name: string): Category => ({
  id,
  name,
  kind: 'EXPENSE',
  parentId: null,
  parentName: null,
  archived: false,
  createdAt: '2026-11-01T09:00:00Z',
  updatedAt: '2026-11-01T09:00:00Z',
  version: 0,
});

const GROCERIES = category('c3', 'Groceries');
const HOUSEHOLD = category('c4', 'Household');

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
  splits: [],
  tags: [],
};

const SPLIT_SHOP: Transaction = {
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
  tags: [{ id: 'g1', name: 'Vacation' }],
};

const ENVELOPE: Envelope = {
  id: 'e1',
  name: 'Food',
  period: '2026-11',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  amount: '200.0000',
  spent: '0.0000',
  remaining: '200.0000',
  currency: 'GBP',
  entryCount: 0,
  empty: true,
  archived: false,
  createdAt: '2026-11-01T09:00:00Z',
  updatedAt: '2026-11-01T09:00:00Z',
  version: 0,
};

interface Rendered {
  fixture: ComponentFixture<TransactionDialogComponent>;
  root: HTMLElement;
  sent: TransactionFormValue[];
}

async function render(
  options: {
    transaction?: Transaction | null;
    envelopes?: readonly Envelope[];
    tagSuggestions?: readonly string[];
  } = {},
): Promise<Rendered> {
  TestBed.configureTestingModule({});
  await TestBed.inject(I18nService).use('en-GB');
  const fixture = TestBed.createComponent(TransactionDialogComponent);
  fixture.componentRef.setInput('accounts', [CURRENT]);
  fixture.componentRef.setInput('categories', [GROCERIES, HOUSEHOLD]);
  fixture.componentRef.setInput('today', '2026-11-11');
  fixture.componentRef.setInput('transaction', options.transaction ?? null);
  fixture.componentRef.setInput('envelopes', options.envelopes ?? []);
  fixture.componentRef.setInput('tagSuggestions', options.tagSuggestions ?? []);
  const sent: TransactionFormValue[] = [];
  fixture.componentInstance.submitted.subscribe((value) => sent.push(value));
  await settle(fixture);
  return { fixture, root: fixture.nativeElement as HTMLElement, sent };
}

async function typeInto(rendered: Rendered, selector: string, value: string): Promise<void> {
  const input = rendered.root.querySelector<HTMLInputElement>(selector);
  if (!input) {
    throw new Error(`nothing matches ${selector}`);
  }
  input.value = value;
  input.dispatchEvent(new Event('input'));
  input.dispatchEvent(new Event('blur'));
  await settle(rendered.fixture);
}

async function choose(rendered: Rendered, selector: string, value: string): Promise<void> {
  const select = rendered.root.querySelector<HTMLSelectElement>(selector)!;
  select.value = value;
  select.dispatchEvent(new Event('change'));
  await settle(rendered.fixture);
}

async function press(rendered: Rendered, name: RegExp | string): Promise<void> {
  buttonNamed(rendered.root, name).click();
  await settle(rendered.fixture);
}

/** "Which envelope?" is a row of radio chips, each a label around its radio; "None" is none. */
function envelopeChips(root: HTMLElement): HTMLLabelElement[] {
  const fieldset = Array.from(root.querySelectorAll('fieldset')).find((one) =>
    one.querySelector('legend')?.textContent?.includes('Which envelope?'),
  );
  return Array.from(fieldset?.querySelectorAll<HTMLLabelElement>('label') ?? []);
}

async function pickEnvelope(fixture: ComponentFixture<unknown>, name: string): Promise<void> {
  const chip = envelopeChips(fixture.nativeElement).find((label) =>
    label.textContent?.trim().startsWith(name),
  );
  if (!chip) {
    throw new Error(`no envelope chip ${name}`);
  }
  chip.querySelector<HTMLInputElement>('input[type=radio]')!.click();
  await settle(fixture);
}

/** The chip whose radio is checked, by the words on it. */
const envelopeChosen = (root: HTMLElement): string | undefined =>
  envelopeChips(root)
    .find((label) => label.querySelector<HTMLInputElement>('input')?.checked)
    ?.textContent?.replace(/\s+/g, ' ')
    .trim();

const remainder = (rendered: Rendered): string =>
  (rendered.root.querySelector('#split-remainder')?.textContent ?? '').replace(/\s+/g, ' ').trim();
const save = (rendered: Rendered): HTMLButtonElement => buttonNamed(rendered.root, /^\s*Save\s*$/);
const lineCount = (rendered: Rendered): number =>
  rendered.root.querySelectorAll('.split-line').length;

/** A new £42.50 shop under Groceries, split open. */
async function splitShop(): Promise<Rendered> {
  const rendered = await render();
  await typeInto(rendered, '#transaction-amount', '42.50');
  await choose(rendered, '#transaction-category', 'c3');
  await press(rendered, /^\s*Split\s*$/);
  return rendered;
}

describe('TransactionDialogComponent: splitting one transaction (#96)', () => {
  it('opens two lines from Split, the first keeping the category chosen', async () => {
    const rendered = await splitShop();

    expect(lineCount(rendered)).toBe(2);
    expect(rendered.root.querySelector<HTMLSelectElement>('#split-category-0')!.value).toBe('c3');
    expect(rendered.root.querySelector<HTMLSelectElement>('#split-category-1')!.value).toBe('');
    expect(rendered.root.querySelector('#transaction-category')).toBeNull();
    expect(remainder(rendered)).toBe('Left to split £42.50');
  });

  it('moves the remainder live, says Adds up at zero, and only then lets Save go', async () => {
    const rendered = await splitShop();

    await typeInto(rendered, '#split-amount-0', '30');
    expect(remainder(rendered)).toBe('Left to split £12.50');
    expect(save(rendered).disabled).toBe(true);

    await typeInto(rendered, '#split-amount-1', '12.50');
    expect(remainder(rendered)).toContain('Adds up');
    expect(save(rendered).disabled).toBe(false);
  });

  it('shows lines that add up to more as a negative remainder, and keeps Save waiting', async () => {
    const rendered = await splitShop();
    await typeInto(rendered, '#split-amount-0', '30');
    await typeInto(rendered, '#split-amount-1', '20');

    expect(remainder(rendered)).toBe('Left to split -£7.50');
    expect(save(rendered).disabled).toBe(true);
  });

  it('adds exactly, without floating point: a hundredth of a penny is never shown as zero', async () => {
    const rendered = await render();
    await typeInto(rendered, '#transaction-amount', '100');
    await press(rendered, /^\s*Split\s*$/);
    await press(rendered, /Add a line/);
    await typeInto(rendered, '#split-amount-0', '33.3333');
    await typeInto(rendered, '#split-amount-1', '33.3333');
    await typeInto(rendered, '#split-amount-2', '33.3333');

    expect(remainder(rendered)).toBe('Left to split £0.0001');
    expect(save(rendered).disabled).toBe(true);

    // 0.1 + 0.2 is 0.30000000000000004 in a double; here it is 0.3, exactly.
    await typeInto(rendered, '#transaction-amount', '0.3');
    await typeInto(rendered, '#split-amount-0', '0.1');
    await typeInto(rendered, '#split-amount-1', '0.2');
    rendered.root.querySelector<HTMLButtonElement>('[aria-label="Remove line 3"]')!.click();
    await settle(rendered.fixture);
    expect(remainder(rendered)).toContain('Adds up');
  });

  it('takes four decimal places, and refuses a fifth rather than rounding it', async () => {
    const rendered = await render();
    await typeInto(rendered, '#transaction-amount', '20.005');
    await press(rendered, /^\s*Split\s*$/);
    await typeInto(rendered, '#split-amount-0', '10.005');
    await typeInto(rendered, '#split-amount-1', '10');
    expect(remainder(rendered)).toContain('Adds up');

    await typeInto(rendered, '#split-amount-1', '10.00005');
    expect(remainder(rendered)).toBe('Left to split: check the amounts.');
    expect(rendered.root.querySelector('#split-amount-error-1')?.textContent).toContain(
      'No minus sign',
    );
    expect(save(rendered).disabled).toBe(true);
  });

  it('refuses a zero line and a signed one', async () => {
    const rendered = await splitShop();
    await typeInto(rendered, '#split-amount-0', '0');
    await typeInto(rendered, '#split-amount-1', '-42.50');

    expect(rendered.root.querySelector('#split-amount-0')!.getAttribute('aria-invalid')).toBe(
      'true',
    );
    expect(rendered.root.querySelector('#split-amount-1')!.getAttribute('aria-invalid')).toBe(
      'true',
    );
    expect(rendered.sent).toEqual([]);
  });

  it('adds lines up to twenty, then says so; removes them down to two and no further', async () => {
    const rendered = await splitShop();
    // Two lines: nothing to remove.
    expect(() => buttonNamed(rendered.root, /^\s*Remove\s*$/)).toThrow();

    for (let added = 2; added < 20; added++) {
      await press(rendered, /Add a line/);
    }
    expect(lineCount(rendered)).toBe(20);
    expect(() => buttonNamed(rendered.root, /Add a line/)).toThrow();
    expect(rendered.root.textContent).toContain('20 lines is the most.');

    const removes = Array.from(rendered.root.querySelectorAll<HTMLButtonElement>('.split-remove'));
    expect(removes).toHaveLength(20);
    expect(removes[4].getAttribute('aria-label')).toBe('Remove line 5');
    for (let left = 20; left > 2; left--) {
      rendered.root.querySelector<HTMLButtonElement>('.split-remove')!.click();
      await settle(rendered.fixture);
    }
    expect(lineCount(rendered)).toBe(2);
    expect(rendered.root.querySelectorAll('.split-remove')).toHaveLength(0);
  });

  it('keeps the lines when the main amount changes, and the remainder moves', async () => {
    const rendered = await splitShop();
    await typeInto(rendered, '#split-amount-0', '30');
    await typeInto(rendered, '#split-amount-1', '12.50');
    await typeInto(rendered, '#transaction-amount', '50');

    expect(rendered.root.querySelector<HTMLInputElement>('#split-amount-0')!.value).toBe('30');
    expect(remainder(rendered)).toBe('Left to split £7.50');
  });

  it('sends the lines unsigned, as typed, for the page to sign by the direction', async () => {
    const rendered = await splitShop();
    await typeInto(rendered, '#split-amount-0', '30');
    await typeInto(rendered, '#split-amount-1', '12.50');
    await choose(rendered, '#split-category-1', 'c4');
    await press(rendered, /^\s*Save\s*$/);

    expect(rendered.sent).toHaveLength(1);
    expect(rendered.sent[0].splits).toEqual([
      { amount: '30', categoryId: 'c3' },
      { amount: '12.50', categoryId: 'c4' },
    ]);
  });

  it("returns to one category with Don't split, keeping the first line's", async () => {
    const rendered = await splitShop();
    await choose(rendered, '#split-category-0', 'c4');
    await press(rendered, /Don't split/);

    expect(lineCount(rendered)).toBe(0);
    expect(rendered.root.querySelector<HTMLSelectElement>('#transaction-category')!.value).toBe(
      'c4',
    );
    await press(rendered, /^\s*Save\s*$/);
    expect(rendered.sent[0].splits).toBeNull();
    expect(rendered.sent[0].categoryId).toBe('c4');
  });

  it('opens an edit of a split row with its lines, adding up', async () => {
    const rendered = await render({ transaction: SPLIT_SHOP });

    expect(lineCount(rendered)).toBe(2);
    expect(rendered.root.querySelector<HTMLInputElement>('#split-amount-1')!.value).toBe('12.5');
    expect(rendered.root.querySelector<HTMLSelectElement>('#split-category-1')!.value).toBe('c4');
    expect(remainder(rendered)).toContain('Adds up');
    expect(save(rendered).disabled).toBe(false);
  });

  it('marks the line the server named', async () => {
    const rendered = await render({ transaction: SPLIT_SHOP });
    rendered.fixture.componentRef.setInput(
      'error',
      apiError(400, 'validation-failed', {}, ['splits[1].amount']),
    );
    await settle(rendered.fixture);

    expect(rendered.root.querySelector('#split-amount-1')!.getAttribute('aria-invalid')).toBe(
      'true',
    );
    expect(rendered.root.querySelector('#split-amount-0')!.getAttribute('aria-invalid')).toBeNull();
  });

  it('says why a split was refused, in words and not a code', async () => {
    const rendered = await render({ transaction: SPLIT_SHOP });
    rendered.fixture.componentRef.setInput(
      'error',
      apiError(422, 'split-sum-mismatch', { remainder: '-0.0100' }),
    );
    await settle(rendered.fixture);
    expect(rendered.root.querySelector('[role="alert"]')?.textContent).toContain(
      "The lines don't add up to the amount.",
    );

    rendered.fixture.componentRef.setInput(
      'error',
      apiError(409, 'transaction-split', { reason: 'cash-back' }),
    );
    await settle(rendered.fixture);
    expect(rendered.root.querySelector('[role="alert"]')?.textContent).toContain(
      "Cash back can't be split.",
    );

    rendered.fixture.componentRef.setInput(
      'error',
      apiError(409, 'transaction-split', { reason: 'envelope' }),
    );
    await settle(rendered.fixture);
    expect(rendered.root.querySelector('[role="alert"]')?.textContent).toContain(
      "A transaction in an envelope can't be split.",
    );
  });

  it('does not offer Split on a row in an envelope, or a balance correction', async () => {
    const inEnvelope = await render({
      transaction: {
        ...SHOP,
        envelope: { envelopeId: 'e1', entryId: 'n1', name: 'Food', period: '2026-11' },
      },
    });
    expect(() => buttonNamed(inEnvelope.root, /^\s*Split\s*$/)).toThrow();

    TestBed.resetTestingModule();
    const correction = await render({ transaction: { ...SHOP, balanceCorrection: true } });
    expect(() => buttonNamed(correction.root, /^\s*Split\s*$/)).toThrow();
    expect(correction.root.querySelector('#transaction-tags')).toBeNull();
  });

  it('offers either an envelope or a split on a new row, never both', async () => {
    const rendered = await render({ envelopes: [ENVELOPE] });
    await pickEnvelope(rendered.fixture, 'Food');
    expect(() => buttonNamed(rendered.root, /^\s*Split\s*$/)).toThrow();

    await pickEnvelope(rendered.fixture, 'None');
    await press(rendered, /^\s*Split\s*$/);
    expect(rendered.root.textContent).not.toContain('Which envelope?');
  });
});

describe('TransactionDialogComponent: tags (#96)', () => {
  async function key(rendered: Rendered, name: string): Promise<KeyboardEvent> {
    const input = rendered.root.querySelector<HTMLInputElement>('#transaction-tags')!;
    const event = new KeyboardEvent('keydown', { key: name, cancelable: true });
    input.dispatchEvent(event);
    await settle(rendered.fixture);
    return event;
  }
  const chips = (rendered: Rendered): string[] =>
    Array.from(rendered.root.querySelectorAll('.tag-chip bdi')).map(
      (chip) => chip.textContent ?? '',
    );

  it('makes a chip on Enter without submitting the form, and on a comma', async () => {
    const rendered = await render();
    await typeInto(rendered, '#transaction-tags', 'vacation-2027');
    const enter = await key(rendered, 'Enter');
    expect(enter.defaultPrevented).toBe(true);
    expect(rendered.sent).toEqual([]);

    await typeInto(rendered, '#transaction-tags', 'reimbursable');
    await key(rendered, ',');
    expect(chips(rendered)).toEqual(['vacation-2027', 'reimbursable']);
    expect(rendered.root.querySelector<HTMLInputElement>('#transaction-tags')!.value).toBe('');
  });

  it('splits a pasted list on its commas, and ignores a name already there in any case', async () => {
    const rendered = await render();
    await typeInto(rendered, '#transaction-tags', 'Medical, medical,dentist');

    expect(chips(rendered)).toEqual(['Medical']);
    expect(rendered.root.querySelector<HTMLInputElement>('#transaction-tags')!.value).toBe(
      'dentist',
    );
  });

  it('removes a chip from its own labelled button', async () => {
    const rendered = await render({ transaction: SPLIT_SHOP });
    expect(chips(rendered)).toEqual(['Vacation']);

    rendered.root.querySelector<HTMLButtonElement>('[aria-label="Remove tag Vacation"]')!.click();
    await settle(rendered.fixture);
    expect(chips(rendered)).toEqual([]);

    await press(rendered, /^\s*Save\s*$/);
    expect(rendered.sent[0].tags).toEqual([]);
  });

  it('refuses a name over forty characters and an eleventh tag, and says why', async () => {
    const rendered = await render();
    await typeInto(rendered, '#transaction-tags', 'x'.repeat(41));
    await key(rendered, 'Enter');
    expect(chips(rendered)).toEqual([]);
    expect(rendered.root.querySelector('#transaction-tags-error')?.textContent).toContain(
      'A tag is 1 to 40 characters.',
    );

    for (let n = 1; n <= 10; n++) {
      await typeInto(rendered, '#transaction-tags', `tag-${n}`);
      await key(rendered, 'Enter');
    }
    await typeInto(rendered, '#transaction-tags', 'one-too-many');
    await key(rendered, 'Enter');
    expect(chips(rendered)).toHaveLength(10);
    expect(rendered.root.querySelector('#transaction-tags-error')?.textContent).toContain(
      'Up to 10 tags on a transaction.',
    );
  });

  it('suggests the household’s tags that are not on it yet', async () => {
    const rendered = await render({
      transaction: SPLIT_SHOP,
      tagSuggestions: ['Vacation', 'reimbursable'],
    });
    const options = Array.from(
      rendered.root.querySelectorAll<HTMLOptionElement>('#transaction-tag-suggestions option'),
    ).map((option) => option.value);

    expect(options).toEqual(['reimbursable']);
  });

  it('keeps a name left typed in the box when Save is pressed', async () => {
    const rendered = await render();
    await typeInto(rendered, '#transaction-amount', '5');
    await typeInto(rendered, '#transaction-tags', 'gift');
    await press(rendered, /^\s*Save\s*$/);

    expect(rendered.sent[0].tags).toEqual(['gift']);
  });
});

const FOOD: Envelope = {
  id: 'e1',
  name: 'Food',
  period: '2026-11',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  amount: '200.0000',
  spent: '0.0000',
  remaining: '200.0000',
  currency: 'GBP',
  entryCount: 0,
  empty: true,
  archived: false,
  createdAt: '2026-11-01T09:00:00Z',
  updatedAt: '2026-11-01T09:00:00Z',
  version: 0,
};

const SUGGESTED: PlanCandidates = {
  transactionId: null,
  kind: 'BILL',
  reason: null,
  currency: 'GBP',
  bills: [
    {
      billId: 'b1',
      billName: 'Water',
      dueDate: '2026-11-10',
      expectedAmount: '40.0000',
      tolerance: null,
      overdue: false,
      amountMatches: true,
      suggested: true,
      suggestedBy: 'RULE_MATCH',
      debtId: null,
      debtName: null,
      debtPrompt: false,
    },
  ],
  income: [],
  truncated: false,
};

@Component({
  imports: [TransactionDialogComponent],
  template: `<app-transaction-dialog
    [accounts]="accounts"
    [categories]="[]"
    today="2026-11-11"
    [envelopes]="envelopes"
    [planCandidates]="candidates()"
  />`,
})
class Host {
  readonly accounts = [CURRENT];
  readonly envelopes = [FOOD];
  readonly candidates = signal<PlanCandidates | null>(null);
}

async function renderHost() {
  await TestBed.inject(I18nService).use('en-GB');
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

describe('TransactionDialogComponent pre-filled bill (#115)', () => {
  it('pre-fills nothing once an envelope is chosen', async () => {
    const fixture = await renderHost();
    const root: HTMLElement = fixture.nativeElement;
    await pickEnvelope(fixture, 'Food');

    fixture.componentInstance.candidates.set(SUGGESTED);
    await settle(fixture);

    // An envelope and a bill rule each other out: the field is not offered at all.
    expect(root.querySelector('#transaction-plan')).toBeNull();
    expect(root.textContent).not.toContain('Pays the Water bill');
    expect(envelopeChosen(root)).toContain('Food');
  });

  it('pre-fills nothing once Envelope was used, even back to No envelope', async () => {
    const fixture = await renderHost();
    const root: HTMLElement = fixture.nativeElement;
    await pickEnvelope(fixture, 'Food');
    await pickEnvelope(fixture, 'None');

    fixture.componentInstance.candidates.set(SUGGESTED);
    await settle(fixture);

    expect(root.textContent).not.toContain('Pays the Water bill');
    expect(root.querySelector<HTMLSelectElement>('#transaction-plan')!.value).toBe('');
    expect(root.querySelector('#transaction-plan-hint')?.textContent).not.toContain('Suggested');
  });

  it('pre-fills the suggestion when no envelope is chosen', async () => {
    const fixture = await renderHost();
    fixture.componentInstance.candidates.set(SUGGESTED);
    fixture.detectChanges();
    await fixture.whenStable();

    const root: HTMLElement = fixture.nativeElement;
    // Chosen for the person, and said as one line while they leave it be.
    expect(root.querySelector('.suggested-line')?.textContent).toContain(
      'Pays the Water bill · Suggested',
    );
    expect(root.querySelector('#transaction-plan')).toBeNull();
    expect(root.textContent).not.toContain('Which envelope?');
  });

  it('opens the field inside the disclosure on Change, with the suggestion still chosen', async () => {
    const fixture = await renderHost();
    fixture.componentInstance.candidates.set(SUGGESTED);
    await settle(fixture);
    const root: HTMLElement = fixture.nativeElement;

    buttonNamed(root, /^\s*Change\s*$/).click();
    await settle(fixture);

    const select = root.querySelector<HTMLSelectElement>('#transaction-plan')!;
    expect(select.closest('details')?.open).toBe(true);
    expect(select.value).toBe('bill|b1|2026-11-10');
    expect(root.querySelector('#transaction-plan-hint')?.textContent).toContain(
      'Suggested: you linked this payee before',
    );
    expect(root.querySelector('.suggested-line')).toBeNull();
  });

  it('sends the suggested bill on Save without the field ever being opened', async () => {
    const fixture = await renderHost();
    const sent: TransactionFormValue[] = [];
    fixture.debugElement
      .query((element) => element.name === 'app-transaction-dialog')
      .componentInstance.submitted.subscribe((value: TransactionFormValue) => sent.push(value));
    fixture.componentInstance.candidates.set(SUGGESTED);
    await settle(fixture);
    const root: HTMLElement = fixture.nativeElement;
    const amount = root.querySelector<HTMLInputElement>('#transaction-amount')!;
    amount.value = '40';
    amount.dispatchEvent(new Event('input'));
    await settle(fixture);

    buttonNamed(root, /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(sent).toHaveLength(1);
    expect(sent[0].planLink).toEqual({ billId: 'b1', dueDate: '2026-11-10' });
  });
});

describe('TransactionDialogComponent: a bank-synced row on Edit', () => {
  const SYNCED: Transaction = { ...SHOP, synced: true };

  it("shows the bank's amount, date and account as text, with no field for them", async () => {
    const rendered = await render({ transaction: SYNCED });

    expect(rendered.root.textContent).toContain(
      'The amount, date and account come from your bank.',
    );
    expect(rendered.root.querySelector('.locked-facts')?.textContent).toContain('-£42.50');
    expect(rendered.root.querySelector('#transaction-amount')).toBeNull();
    expect(rendered.root.querySelector('#transaction-date')).toBeNull();
    expect(rendered.root.querySelector('#transaction-account')).toBeNull();
    expect(rendered.root.querySelector('input[value=out]')).toBeNull();
    // What is the person's own stays editable.
    expect(rendered.root.querySelector('#transaction-note')).not.toBeNull();
    expect(rendered.root.querySelector('#transaction-category')).not.toBeNull();
  });

  it('opens the three fields on Change it anyway, filled with what the bank sent', async () => {
    const rendered = await render({ transaction: SYNCED });

    await press(rendered, /Change it anyway/);

    expect(rendered.root.querySelector<HTMLInputElement>('#transaction-amount')!.value).toBe(
      '42.5',
    );
    expect(rendered.root.querySelector<HTMLInputElement>('#transaction-date')!.value).toBe(
      '2026-11-11',
    );
    expect(rendered.root.querySelector('#transaction-account')).not.toBeNull();
    expect(rendered.root.textContent).not.toContain('come from your bank');
  });

  it('sends a changed amount once unlocked: the lock is the client’s, not the server’s', async () => {
    const rendered = await render({ transaction: SYNCED });
    await press(rendered, /Change it anyway/);

    await typeInto(rendered, '#transaction-amount', '50');
    await press(rendered, /^\s*Save\s*$/);

    expect(rendered.sent).toHaveLength(1);
    expect(rendered.sent[0]).toEqual(expect.objectContaining({ amount: '50', direction: 'out' }));
  });

  it('keeps the bank’s figures when saved without unlocking', async () => {
    const rendered = await render({ transaction: SYNCED });

    await typeInto(rendered, '#transaction-note', 'for the hall');
    await press(rendered, /^\s*Save\s*$/);

    expect(rendered.sent[0]).toEqual(
      expect.objectContaining({ amount: '42.5', date: '2026-11-11', accountId: 'a1' }),
    );
  });

  it('never locks a row that was typed by hand', async () => {
    const rendered = await render({ transaction: SHOP });

    expect(rendered.root.querySelector('#transaction-amount')).not.toBeNull();
    expect(rendered.root.textContent).not.toContain('Change it anyway');
  });
});

describe('TransactionDialogComponent: Delete from the Edit footer', () => {
  async function deletes(
    transaction: Transaction | null,
  ): Promise<{ rendered: Rendered; asked: Transaction[] }> {
    const rendered = await render({ transaction });
    const asked: Transaction[] = [];
    rendered.fixture.componentInstance.deleteRequested.subscribe((row) => asked.push(row));
    return { rendered, asked };
  }

  it('asks the page to delete the row being edited, and sends no save', async () => {
    const { rendered, asked } = await deletes(SHOP);

    await press(rendered, /^\s*Delete\s*$/);

    expect(asked).toEqual([SHOP]);
    expect(rendered.sent).toEqual([]);
  });

  it('offers no Delete on a new row, which has nothing to delete', async () => {
    const { rendered } = await deletes(null);

    expect(() => buttonNamed(rendered.root, /^\s*Delete\s*$/)).toThrow();
  });

  it('offers no Delete in the dialog for a balance correction: the panel holds it', async () => {
    const { rendered } = await deletes({ ...SHOP, balanceCorrection: true });

    expect(() => buttonNamed(rendered.root, /^\s*Delete\s*$/)).toThrow();
  });
});

describe('TransactionDialogComponent: Add spending', () => {
  const label = (root: HTMLElement, id: string): string =>
    root.querySelector(`label[for=${id}]`)?.textContent?.trim() ?? '';

  it('is titled Add spending and asks How much, Where, Paid with and When for money out', async () => {
    const rendered = await render();

    expect(rendered.root.querySelector('h2')?.textContent?.trim()).toBe('Add spending');
    expect(label(rendered.root, 'transaction-amount')).toBe('How much?');
    expect(label(rendered.root, 'transaction-payee')).toBe('Where?');
    expect(label(rendered.root, 'transaction-account')).toBe('Paid with');
    expect(label(rendered.root, 'transaction-date')).toBe('When');
  });

  it('asks From and Into for money in', async () => {
    const rendered = await render();

    rendered.root.querySelector<HTMLInputElement>('input[value=in]')!.click();
    await settle(rendered.fixture);

    expect(label(rendered.root, 'transaction-payee')).toBe('From?');
    expect(label(rendered.root, 'transaction-account')).toBe('Into');
  });

  it('keeps category, tags, split and note inside a closed disclosure', async () => {
    const rendered = await render();

    const disclosure = rendered.root.querySelector('details')!;
    expect(disclosure.open).toBe(false);
    expect(disclosure.querySelector('summary')?.textContent).toContain(
      '+ Category, note, tags or split',
    );
    for (const id of ['transaction-category', 'transaction-tags', 'transaction-note']) {
      expect(disclosure.querySelector(`#${id}`)).not.toBeNull();
    }
  });

  it('offers each envelope as a chip with what it has left, then None', async () => {
    const rendered = await render({ envelopes: [ENVELOPE] });

    const fieldset = Array.from(rendered.root.querySelectorAll('fieldset')).find((one) =>
      one.textContent?.includes('Which envelope?'),
    )!;
    expect(fieldset.textContent?.replace(/\s+/g, ' ')).toContain('Food · £200.00 left');
    expect(fieldset.textContent).toContain('None');
    expect(envelopeChosen(rendered.root)).toBe('None');
  });

  it('sends the envelope chosen from its chip', async () => {
    const rendered = await render({ envelopes: [ENVELOPE] });
    await typeInto(rendered, '#transaction-amount', '12');

    await pickEnvelope(rendered.fixture, 'Food');
    await press(rendered, /^\s*Save\s*$/);

    expect(rendered.sent[0].envelopeId).toBe('e1');
  });

  it('keeps Edit’s own labels and no disclosure', async () => {
    const rendered = await render({ transaction: SHOP });

    expect(rendered.root.querySelector('h2')?.textContent?.trim()).toBe('Edit transaction');
    expect(label(rendered.root, 'transaction-amount')).toBe('Amount');
    expect(rendered.root.querySelector('details')).toBeNull();
  });
});
