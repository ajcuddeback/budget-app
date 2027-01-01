import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { type } from '../../../testing/helpers';
import { Account } from '../data/account.models';
import { CardPaymentsRequest } from '../data/card-payment.models';
import { PayACardComponent } from './pay-a-card.component';

function account(id: string, name: string, type: Account['type'], balance: string, extra = {}) {
  return {
    id,
    name,
    lastFour: null,
    type,
    currency: 'USD',
    openingBalance: '0',
    balance,
    archived: false,
    createdAt: '',
    updatedAt: '',
    version: 0,
    ...extra,
  } satisfies Account;
}

const CITI = account('citi', 'Citi', 'CREDIT_CARD', '-300.0000');
const VISA = account('visa', 'Visa', 'CREDIT_CARD', '-50.5000');
const STORE = account('store', 'Store Card', 'CREDIT_CARD', '0.0000');
const EURO_CARD = account('eur', 'Euro Card', 'CREDIT_CARD', '-80.0000', { currency: 'EUR' });
const CHECKING = account('checking', 'Checking', 'CHECKING', '2000.0000');
const EURO = account('euro-bank', 'Euro Bank', 'CHECKING', '2000.0000', { currency: 'EUR' });

interface Options {
  cards?: Account[];
  minimums?: Record<string, string | null>;
  initial?: string;
  defaultAccount?: string;
  error?: ApiError | null;
}

async function render(options: Options = {}) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(PayACardComponent);
  const set = (name: string, value: unknown) => fixture.componentRef.setInput(name, value);
  set('cards', options.cards ?? [CITI, VISA, STORE, EURO_CARD]);
  set('accounts', [CHECKING, EURO, CITI, VISA]);
  set('minimums', options.minimums ?? { citi: '35.0000' });
  set('initialCardId', options.initial ?? '');
  set('defaultAccountId', options.defaultAccount ?? 'checking');
  set('today', '2026-08-20');
  set('error', options.error ?? null);
  const submitted: CardPaymentsRequest[] = [];
  const needed: string[] = [];
  fixture.componentInstance.submitted.subscribe((value) => submitted.push(value));
  fixture.componentInstance.minimumNeeded.subscribe((id) => needed.push(id));
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  return { fixture, root, submitted, needed };
}

const submit = (root: HTMLElement) =>
  root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();

const radio = (root: HTMLElement, name: RegExp) => {
  const label = Array.from(root.querySelectorAll('label')).find((one) =>
    name.test(one.textContent ?? ''),
  );
  const input = label?.querySelector<HTMLInputElement>('input[type="radio"]');
  if (!input) {
    throw new Error(`no choice named ${name}`);
  }
  return input;
};

async function pick(
  fixture: { detectChanges(): void; whenStable(): Promise<unknown> },
  input: HTMLInputElement,
) {
  input.click();
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
}

describe('PayACardComponent', () => {
  it('opens on the card that owes most, paying its balance from the remembered account today', async () => {
    const { root, submitted } = await render();

    const cards = Array.from(root.querySelectorAll('#pay-a-card-card-0 option')).map((o) =>
      o.textContent?.trim(),
    );
    // The first row may name any card; it is the one that sets the currency.
    expect(cards).toEqual(['Citi', 'Visa', 'Store Card', 'Euro Card']);
    expect(root.querySelector<HTMLSelectElement>('#pay-a-card-from')!.value).toBe('checking');
    expect(root.querySelector<HTMLInputElement>('#pay-a-card-date')!.value).toBe('2026-08-20');
    expect(radio(root, /Balance/).checked).toBe(true);
    expect(root.textContent).toContain('$300.00');

    submit(root);

    expect(submitted).toEqual([
      {
        fromAccountId: 'checking',
        date: '2026-08-20',
        cards: [{ accountId: 'citi', amount: '300' }],
      },
    ]);
  });

  it('offers the minimum only when the card page reported one, and sends it as a string', async () => {
    const { root, fixture, submitted } = await render();
    expect(() => radio(root, /Minimum/)).not.toThrow();

    await pick(fixture, radio(root, /Minimum/));
    submit(root);
    expect(submitted[0]?.cards).toEqual([{ accountId: 'citi', amount: '35' }]);

    const without = await render({ minimums: { citi: null } });
    expect(() => radio(without.root, /Minimum/)).toThrow();
  });

  it('asks for the minimum of a card it has not heard about', async () => {
    const { needed } = await render({ minimums: {} });
    expect(needed).toEqual(['citi']);
  });

  it('takes another amount typed, refusing a malformed or zero one', async () => {
    const { root, fixture, submitted } = await render();
    await pick(fixture, radio(root, /Other amount/));

    for (const bad of ['', '0', '12,5', '-4', 'abc']) {
      type(root, '#pay-a-card-amount-0', bad);
      submit(root);
    }
    expect(submitted).toEqual([]);

    type(root, '#pay-a-card-amount-0', '120.25');
    submit(root);
    expect(submitted[0]?.cards).toEqual([{ accountId: 'citi', amount: '120.25' }]);
  });

  it('says Card once for a single card, and numbers the rows once there are more', async () => {
    const { root, fixture } = await render();

    expect(root.querySelector('.pay-row > legend')).toBeNull();
    expect(root.querySelector('label[for="pay-a-card-card-0"]')?.textContent?.trim()).toBe('Card');

    Array.from(root.querySelectorAll('button'))
      .find((b) => /Add another card/.test(b.textContent ?? ''))!
      .click();
    fixture.detectChanges();

    const legends = Array.from(root.querySelectorAll('.pay-row > legend')).map((one) =>
      one.textContent?.trim(),
    );
    expect(legends).toEqual(['Card 1', 'Card 2']);
  });

  it('pays a lump sum: up to five rows, one source, one date, and shows the total', async () => {
    const { root, fixture, submitted } = await render();

    const add = () =>
      Array.from(root.querySelectorAll('button')).find((b) =>
        /Add another card/.test(b.textContent ?? ''),
      );
    add()!.click();
    fixture.detectChanges();

    // The first row's card is no longer offered to the second, and the euro card never is.
    const second = Array.from(root.querySelectorAll('#pay-a-card-card-1 option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(second).toEqual(['Visa', 'Store Card']);
    expect(root.textContent).toContain('Total: $350.50');

    submit(root);
    expect(submitted).toEqual([
      {
        fromAccountId: 'checking',
        date: '2026-08-20',
        cards: [
          { accountId: 'citi', amount: '300' },
          { accountId: 'visa', amount: '50.5' },
        ],
      },
    ]);
  });

  it('stops adding at the cards there are, never past five', async () => {
    const many = ['a', 'b', 'c', 'd', 'e', 'f'].map((id) =>
      account(id, id.toUpperCase(), 'CREDIT_CARD', '-10.0000'),
    );
    const { root, fixture } = await render({ cards: many, minimums: {} });
    const add = () =>
      Array.from(root.querySelectorAll('button')).find((b) =>
        /Add another card/.test(b.textContent ?? ''),
      );
    for (let i = 0; i < 4; i++) {
      add()!.click();
      fixture.detectChanges();
    }
    expect(root.querySelectorAll('fieldset.pay-row').length).toBe(5);
    expect(add()).toBeUndefined();
  });

  it('follows the first card’s currency: the source changes and rows in another are dropped', async () => {
    const { root, fixture, submitted } = await render();
    Array.from(root.querySelectorAll('button'))
      .find((b) => /Add another card/.test(b.textContent ?? ''))!
      .click();
    fixture.detectChanges();
    expect(root.querySelectorAll('fieldset.pay-row').length).toBe(2);

    const select = root.querySelector<HTMLSelectElement>('#pay-a-card-card-0')!;
    select.value = 'eur';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(root.querySelectorAll('fieldset.pay-row').length).toBe(1);
    const sources = Array.from(root.querySelectorAll('#pay-a-card-from option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(sources).toEqual(['Choose an account', 'Euro Bank']);
    // The USD account that was chosen is no longer a valid source.
    submit(root);
    expect(submitted).toEqual([]);
  });

  it('offers only accounts in the card’s currency to pay from', async () => {
    const { root } = await render();
    const sources = Array.from(root.querySelectorAll('#pay-a-card-from option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(sources).toEqual(['Choose an account', 'Checking']);
  });

  it('does not offer the balance for a card that owes nothing', async () => {
    const { root } = await render({ initial: 'store', minimums: {} });
    expect(() => radio(root, /Balance/)).toThrow();
    expect(radio(root, /Other amount/).checked).toBe(true);
  });

  it('will not submit without a source account', async () => {
    const { root, submitted } = await render({ defaultAccount: '' });
    submit(root);
    expect(submitted).toEqual([]);
  });

  it('says what the server refused, beside the sheet', async () => {
    const { root } = await render({
      error: new ApiError(409, 'card-payment-has-effects'),
    });
    expect(root.querySelector('[role="alert"]')?.textContent).toContain('Undo it on the card');
  });
});
