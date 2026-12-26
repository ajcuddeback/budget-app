import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { PlannedExtra } from '../../debt/data/planned-extra.models';
import { Account } from '../data/account.models';
import { CardPaymentsRequest } from '../data/card-payment.models';
import { PayACardComponent } from './pay-a-card.component';

/** Pay a card's *Counts toward {Month}'s planned extra* (#172). */

function card(id: string, name: string, balance: string): Account {
  return {
    id,
    name,
    lastFour: null,
    type: 'CREDIT_CARD',
    currency: 'USD',
    openingBalance: '0',
    balance,
    archived: false,
    createdAt: '',
    updatedAt: '',
    version: 0,
  };
}

const VISA = card('visa', 'Visa', '-2000.0000');
const CHECKING: Account = { ...card('checking', 'Checking', '5000.0000'), type: 'CHECKING' };

function planned(remaining: string, extra: Partial<PlannedExtra> = {}): PlannedExtra {
  return {
    id: 'pe-1',
    debtId: 'debt-visa',
    debtName: 'Visa',
    month: '2026-08',
    currency: 'USD',
    amount: '1400.0000',
    note: null,
    paid: '0.0000',
    remaining,
    counted: remaining,
    target: { debtId: 'debt-visa', name: 'Visa', reason: null },
    version: 0,
    ...extra,
  };
}

async function render(options: { extras?: PlannedExtra[]; countExtra?: boolean } = {}) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(PayACardComponent);
  const set = (name: string, value: unknown) => fixture.componentRef.setInput(name, value);
  set('cards', [VISA]);
  set('accounts', [CHECKING, VISA]);
  set('minimums', { visa: '50.0000' });
  set('paysDebts', { visa: 'debt-visa' });
  set('plannedExtras', { '2026-08': options.extras ?? [] });
  set('countExtra', options.countExtra ?? false);
  set('initialCardId', 'visa');
  set('defaultAccountId', 'checking');
  set('today', '2026-08-20');
  const submitted: CardPaymentsRequest[] = [];
  const months: string[] = [];
  fixture.componentInstance.submitted.subscribe((value) => submitted.push(value));
  fixture.componentInstance.extrasNeeded.subscribe((month) => months.push(month));
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  return { fixture, root: fixture.nativeElement as HTMLElement, submitted, months };
}

const toggle = (root: HTMLElement) => root.querySelector<HTMLInputElement>('#pay-a-card-extra-0');
const part = (root: HTMLElement) =>
  root.querySelector<HTMLInputElement>('#pay-a-card-extra-part-0');
const submit = (root: HTMLElement) =>
  root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();

describe('PayACardComponent, a planned extra', () => {
  it('offers nothing, and sends nothing new, without a planned extra that month', async () => {
    const { root, submitted } = await render();

    expect(toggle(root)).toBeNull();
    submit(root);

    expect(submitted[0]?.cards).toEqual([{ accountId: 'visa', amount: '2000' }]);
  });

  it('asks the host for a month it has not read', async () => {
    TestBed.resetTestingModule();
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(PayACardComponent);
    const months: string[] = [];
    fixture.componentInstance.extrasNeeded.subscribe((month) => months.push(month));
    fixture.componentRef.setInput('cards', [VISA]);
    fixture.componentRef.setInput('accounts', [CHECKING, VISA]);
    fixture.componentRef.setInput('today', '2026-08-20');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(months).toEqual(['2026-08']);
  });

  it('offers it unticked on a plain payment, and says it was left off', async () => {
    const { root, submitted } = await render({ extras: [planned('1400.0000')] });

    expect(toggle(root)?.checked).toBe(false);
    expect(root.textContent).toContain("Counts toward August 2026's planned extra");
    submit(root);

    expect(submitted[0]?.cards).toEqual([{ accountId: 'visa', amount: '2000', countExtra: false }]);
  });

  it('counts the part, what is left capped at the payment, once ticked', async () => {
    const { fixture, root, submitted } = await render({ extras: [planned('1400.0000')] });

    toggle(root)!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(part(root)?.value).toBe('1400');
    submit(root);
    expect(submitted[0]?.cards).toEqual([
      { accountId: 'visa', amount: '2000', plannedExtraId: 'pe-1', plannedExtraPart: '1400' },
    ]);
  });

  it('opens counted from Pay extra, the amount what is left of the planned extra', async () => {
    const { root, submitted } = await render({
      extras: [planned('1400.0000')],
      countExtra: true,
    });

    expect(toggle(root)?.checked).toBe(true);
    expect(root.querySelector<HTMLInputElement>('#pay-a-card-amount-0')?.value).toBe('1400');
    submit(root);

    expect(submitted[0]?.cards).toEqual([
      { accountId: 'visa', amount: '1400', plannedExtraId: 'pe-1', plannedExtraPart: '1400' },
    ]);
  });

  it('offers a Let the plan decide row that sends its money to this card', async () => {
    const { root } = await render({
      extras: [planned('300.0000', { id: 'pool', debtId: null, debtName: null })],
    });

    expect(toggle(root)).not.toBeNull();
  });

  it('offers nothing for another debt, or a planned extra already paid', async () => {
    const other = await render({
      extras: [
        planned('300.0000', {
          debtId: 'debt-car',
          target: { debtId: 'debt-car', name: 'Car', reason: null },
        }),
      ],
    });
    const paid = await render({ extras: [planned('0.0000')] });

    expect(toggle(other.root)).toBeNull();
    expect(toggle(paid.root)).toBeNull();
  });
});
