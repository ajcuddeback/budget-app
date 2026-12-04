import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { type } from '../../../testing/helpers';
import { CardChoice } from '../data/import-answers';
import { CardPaymentRow } from '../data/import.models';
import { ImportCardQuestionComponent } from './import-card-question.component';

const BANK: CardPaymentRow = {
  row: 2,
  date: '2026-11-03',
  amount: '-300.0000',
  payeeName: 'AMEX EPAYMENT',
  cardPayment: {
    side: 'BANK',
    suggested: 'amex',
    why: 'LAST_FOUR',
    pairWith: null,
    cards: [
      {
        accountId: 'amex',
        name: 'Amex',
        lastFour: '1234',
        pairWith: {
          transactionId: 'p',
          date: '2026-11-04',
          accountId: 'amex',
          accountName: 'Amex',
        },
      },
      { accountId: 'visa', name: 'Visa', lastFour: null, pairWith: null },
      { accountId: 'store', name: 'Store', lastFour: null, pairWith: null },
    ],
  },
};

const CARD_SIDE: CardPaymentRow = {
  row: 5,
  date: '2026-11-04',
  amount: '300.0000',
  payeeName: 'PAYMENT THANK YOU',
  cardPayment: {
    side: 'CARD',
    suggested: null,
    why: null,
    cards: [],
    pairWith: { transactionId: 'x', date: '2026-11-03', accountId: 'chk', accountName: 'Checking' },
  },
};

async function render(row: CardPaymentRow, choice?: CardChoice) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(ImportCardQuestionComponent);
  const set = (name: string, value: unknown) => fixture.componentRef.setInput(name, value);
  set('row', row);
  set('choice', choice);
  set('currency', 'USD');
  const chosen: (CardChoice | null)[] = [];
  fixture.componentInstance.chosen.subscribe((value) => chosen.push(value));
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  const update = (next: CardChoice | undefined) => {
    set('choice', next);
    fixture.detectChanges();
  };
  return { fixture, root, chosen, update };
}

const radioLabelled = (root: HTMLElement, name: RegExp) => {
  const found = Array.from(root.querySelectorAll<HTMLInputElement>('input[type="radio"]')).find(
    (input) => name.test(input.labels?.[0]?.textContent ?? ''),
  );
  if (!found) {
    throw new Error(`no choice named ${name}`);
  }
  return found;
};

describe('ImportCardQuestionComponent', () => {
  it('asks which card, naming the amount and date, and offers every card, a split and Not a card', async () => {
    const { root } = await render(BANK, { kind: 'CARD', cardAccountId: 'amex', pair: false });
    expect(root.querySelector('legend')?.textContent).toContain(
      'Card payment, $300.00 on Nov 3, 2026: which card?',
    );
    const labels = Array.from(root.querySelectorAll('.choice')).map((l) => l.textContent?.trim());
    expect(labels[0]).toContain('Amex •1234');
    expect(labels[0]).toContain('suggested');
    expect(labels.some((l) => l?.includes('Split across cards'))).toBe(true);
    expect(labels.some((l) => l?.includes('Not a card payment'))).toBe(true);
    expect(radioLabelled(root, /Amex/).checked).toBe(true);
  });

  it('leaves nothing selected when there is no suggestion', async () => {
    const { root } = await render({
      ...BANK,
      cardPayment: { ...BANK.cardPayment, suggested: null, why: null },
    });
    const checked = root.querySelectorAll<HTMLInputElement>('input[type="radio"]:checked');
    expect(checked).toHaveLength(0);
  });

  it('offers to pair with the card’s own row, and reports a card pick', async () => {
    const { root, chosen, update } = await render(BANK, {
      kind: 'CARD',
      cardAccountId: 'amex',
      pair: true,
    });
    const box = root.querySelector<HTMLInputElement>('input[type="checkbox"]');
    expect(box?.checked).toBe(true);
    expect(box?.labels?.[0]?.textContent).toContain('Same payment as the one on Amex on Nov 4');

    radioLabelled(root, /Visa/).click();
    expect(chosen.at(-1)).toEqual({ kind: 'CARD', cardAccountId: 'visa', pair: false });
    radioLabelled(root, /Not a card/).click();
    expect(chosen.at(-1)).toEqual({ kind: 'NOT_CARD' });

    update({ kind: 'CARD', cardAccountId: 'visa', pair: false });
    expect(root.querySelector('input[type="checkbox"]')).toBeNull();
  });

  it('splits across cards, showing what is left until the parts add up', async () => {
    const { fixture, root, chosen, update } = await render(BANK);
    radioLabelled(root, /Split across/).click();
    const started = chosen.at(-1);
    expect(started).toEqual({
      kind: 'SPLIT',
      parts: [
        { cardAccountId: 'amex', amount: '' },
        { cardAccountId: 'visa', amount: '' },
      ],
    });

    update(started as CardChoice);
    expect(root.querySelector('.remaining')?.textContent).toContain('Left to assign: $300.00');

    type(root, '#part-amount-2-0', '100');
    const edited = chosen.at(-1) as Extract<CardChoice, { kind: 'SPLIT' }>;
    expect(edited.parts[0].amount).toBe('100');
    update({
      kind: 'SPLIT',
      parts: [
        { cardAccountId: 'amex', amount: '100' },
        { cardAccountId: 'visa', amount: '' },
      ],
    });
    expect(root.querySelector('.remaining')?.textContent).toContain('Left to assign: $200.00');

    update({
      kind: 'SPLIT',
      parts: [
        { cardAccountId: 'amex', amount: '100' },
        { cardAccountId: 'visa', amount: '200' },
      ],
    });
    expect(root.querySelector('.remaining')?.textContent).toContain('The parts add up');
    fixture.detectChanges();
  });

  it('adds a part up to the number of cards, and each part offers only cards not taken', async () => {
    const { root, chosen, update } = await render(BANK, {
      kind: 'SPLIT',
      parts: [
        { cardAccountId: 'amex', amount: '1' },
        { cardAccountId: 'visa', amount: '1' },
      ],
    });
    const options = Array.from(root.querySelectorAll('#part-card-2-0 option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toEqual(['Amex', 'Store']);

    const add = Array.from(root.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Add a card'),
    );
    add?.click();
    expect(chosen.at(-1)).toEqual({
      kind: 'SPLIT',
      parts: [
        { cardAccountId: 'amex', amount: '1' },
        { cardAccountId: 'visa', amount: '1' },
        { cardAccountId: 'store', amount: '' },
      ],
    });
    update(chosen.at(-1) as CardChoice);
    // Three parts, three cards: nothing more to add, and a part can now be removed.
    expect(
      Array.from(root.querySelectorAll('button')).some((b) =>
        b.textContent?.includes('Add a card'),
      ),
    ).toBe(false);
    expect(
      Array.from(root.querySelectorAll('button')).filter((b) =>
        b.textContent?.includes('Remove part'),
      ),
    ).toHaveLength(3);
  });

  it('on a card’s own statement asks only "same payment?", and No clears the answer', async () => {
    const { root, chosen } = await render(CARD_SIDE);
    expect(root.querySelector('legend')?.textContent).toContain(
      'Payment from Checking on Nov 3, 2026: same payment?',
    );
    expect(radioLabelled(root, /Not the same/).checked).toBe(true);
    radioLabelled(root, /^\s*Same payment/).click();
    expect(chosen.at(-1)).toEqual({ kind: 'PAIR' });
    radioLabelled(root, /Not the same/).click();
    expect(chosen.at(-1)).toBeNull();
  });
});
