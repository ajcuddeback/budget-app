import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TransactionCandidate } from '../../transactions/data/plan-link.models';
import { Paycheck } from '../data/bills.models';
import {
  PaycheckDialogComponent,
  PaycheckSubmission,
  receiveRequest,
} from './paycheck-dialog.component';

const PAYCHECK: Paycheck = {
  incomeSourceId: 'i1',
  payDate: '2026-08-19',
  plannedAmount: '1100.0000',
  receivedAmount: null,
  currency: 'USD',
  transactionId: null,
  received: false,
  recordedTransaction: false,
};

@Component({
  imports: [PaycheckDialogComponent],
  template: `<app-paycheck-dialog
    name="Salary"
    [paycheck]="paycheck()"
    [accountName]="account()"
    [deposits]="deposits()"
    [depositsLoading]="loading()"
    (submitted)="sent = $event"
    (depositsWanted)="asked = asked + 1"
  />`,
})
class Host {
  readonly paycheck = signal<Paycheck>(PAYCHECK);
  readonly account = signal<string | null>('Riverbank');
  readonly deposits = signal<TransactionCandidate[]>([]);
  readonly loading = signal(false);
  sent: PaycheckSubmission | null = null;
  asked = 0;
}

async function render() {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const i18n = TestBed.inject(I18nService);
  await i18n.use('en-GB');
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

const radio = (el: HTMLElement, value: string) =>
  el.querySelector<HTMLInputElement>(`input[type=radio][value=${value}]`);

describe('PaycheckDialogComponent deposit choice (#115)', () => {
  it('opens on recording the deposit, with the other choice beside it', async () => {
    const fixture = await render();
    expect(radio(fixture.nativeElement, 'record')?.checked).toBe(true);
    expect(radio(fixture.nativeElement, 'link')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('#paycheck-amount')).not.toBeNull();
  });

  it('records the deposit and always sends requireDeposit', async () => {
    const fixture = await render();
    const button = [...fixture.nativeElement.querySelectorAll('button')].find(
      (one: HTMLButtonElement) => one.type === 'submit',
    ) as HTMLButtonElement;
    button.click();
    await fixture.whenStable();
    expect(fixture.componentInstance.sent).toEqual({
      receivedAmount: '1100',
      deposit: { kind: 'record' },
    });
  });

  it('offers only the deposit already recorded for a source with no account', async () => {
    const fixture = await render();
    fixture.componentInstance.account.set(null);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(radio(fixture.nativeElement, 'record')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('This income has no account');
    // No bare tick: the amount box gives way to the list of deposits.
    expect(fixture.nativeElement.querySelector('#paycheck-amount')).toBeNull();
  });

  it('disables Mark received and says what to do when there is no account and no deposit to link', async () => {
    const fixture = await render();
    fixture.componentInstance.account.set(null);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    const submit = el.querySelector<HTMLButtonElement>('button[type=submit]')!;
    expect(submit.disabled).toBe(true);
    expect(el.textContent).toContain('Record the deposit in Transactions first');
    expect(el.querySelector('a[href="/transactions"]')?.textContent).toContain('Open Transactions');

    // A deposit to link brings the button back.
    fixture.componentInstance.deposits.set([
      {
        id: 't1',
        date: '2026-08-19',
        amount: '1100.0000',
        currency: 'USD',
      } as TransactionCandidate,
    ]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(submit.disabled).toBe(false);
    expect(el.textContent).not.toContain('Record the deposit in Transactions first');
  });

  it('asks the page for the deposits as it opens, once, then sends the chosen id', async () => {
    const fixture = await render();
    expect(fixture.componentInstance.asked).toBe(1);
    radio(fixture.nativeElement, 'link')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.asked).toBe(1);

    fixture.componentInstance.deposits.set([
      {
        id: 't5',
        accountName: 'Riverbank',
        date: '2026-08-19',
        amount: '1100.0000',
        currency: 'USD',
        payeeName: 'Acme',
      } as TransactionCandidate,
    ]);
    fixture.detectChanges();
    await fixture.whenStable();
    const select = fixture.nativeElement.querySelector('#paycheck-deposit') as HTMLSelectElement;
    select.value = 't5';
    select.dispatchEvent(new Event('change'));
    fixture.nativeElement.querySelector('button[type=submit]').click();
    await fixture.whenStable();

    expect(fixture.componentInstance.sent).toEqual({
      receivedAmount: '',
      deposit: { kind: 'link', transactionId: 't5' },
    });
  });

  it('does not submit a link with no deposit chosen', async () => {
    const fixture = await render();
    radio(fixture.nativeElement, 'link')!.click();
    fixture.detectChanges();
    fixture.componentInstance.deposits.set([
      {
        id: 't5',
        accountName: 'Riverbank',
        date: '2026-08-19',
        amount: '1',
        currency: 'USD',
      } as TransactionCandidate,
    ]);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.nativeElement.querySelector('button[type=submit]').click();
    expect(fixture.componentInstance.sent).toBeNull();
  });

  it('keeps a linked deposit and only corrects the amount', async () => {
    const fixture = await render();
    fixture.componentInstance.paycheck.set({
      ...PAYCHECK,
      received: true,
      receivedAmount: '1100',
      transactionId: 't1',
    });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(radio(fixture.nativeElement, 'record')).toBeNull();
    expect(radio(fixture.nativeElement, 'link')).toBeNull();
    fixture.nativeElement.querySelector('button[type=submit]').click();
    // The linked deposit goes back by id, or the server reads no deposit and refuses (422).
    expect(fixture.componentInstance.sent?.deposit).toEqual({ kind: 'keep', transactionId: 't1' });
    expect(fixture.nativeElement.textContent).toContain("The linked transaction isn't changed.");
  });

  it('keeps a deposit it recorded by sending the amount alone, never recording it again', async () => {
    const fixture = await render();
    fixture.componentInstance.paycheck.set({
      ...PAYCHECK,
      received: true,
      receivedAmount: '1100',
      transactionId: 't1',
      recordedTransaction: true,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(radio(fixture.nativeElement, 'link')).toBeNull();
    fixture.nativeElement.querySelector('button[type=submit]').click();
    expect(fixture.componentInstance.sent?.deposit).toEqual({ kind: 'keep' });
    expect(receiveRequest(fixture.componentInstance.sent!)).toEqual({
      receivedAmount: '1100',
      requireDeposit: true,
    });
  });

  const DEPOSIT: TransactionCandidate = {
    id: 't5',
    accountId: 'a1',
    accountName: 'Riverbank',
    date: '2026-08-19',
    amount: '1100.0000',
    currency: 'USD',
    payeeName: 'Acme',
    daysFromDue: 0,
    suggestedBy: null,
  };
  const submitIn = (el: HTMLElement) => el.querySelector<HTMLButtonElement>('button[type=submit]')!;

  it('opens on the deposit the server suggests, says why, and links it with one confirm', async () => {
    const fixture = await render();
    fixture.componentInstance.deposits.set([
      { ...DEPOSIT, id: 't4', date: '2026-08-18', daysFromDue: -1 },
      { ...DEPOSIT, suggestedBy: 'NAME_MATCH' },
    ]);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    expect(radio(el, 'link')?.checked).toBe(true);
    expect(el.querySelector<HTMLSelectElement>('#paycheck-deposit')!.value).toBe('t5');
    expect(el.querySelector('#paycheck-deposit-hint')?.textContent).toContain(
      'Suggested: the name matches',
    );

    submitIn(el).click();
    await fixture.whenStable();
    expect(fixture.componentInstance.sent).toEqual({
      receivedAmount: '',
      deposit: { kind: 'link', transactionId: 't5' },
    });
  });

  it('can still switch from the suggested deposit back to recording one', async () => {
    const fixture = await render();
    fixture.componentInstance.deposits.set([{ ...DEPOSIT, suggestedBy: 'RULE_MATCH' }]);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    radio(el, 'record')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    submitIn(el).click();
    await fixture.whenStable();
    expect(fixture.componentInstance.sent?.deposit).toEqual({ kind: 'record' });
  });

  it('stays on recording the deposit when nothing is suggested, or the person already chose', async () => {
    const fixture = await render();
    fixture.componentInstance.deposits.set([DEPOSIT]);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    expect(radio(el, 'record')?.checked).toBe(true);

    radio(el, 'record')!.dispatchEvent(new Event('change'));
    fixture.componentInstance.deposits.set([{ ...DEPOSIT, suggestedBy: 'RULE_MATCH' }]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(radio(el, 'record')?.checked).toBe(true);
  });

  it('holds Mark received while the deposits are still being read', async () => {
    const fixture = await render();
    fixture.componentInstance.loading.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    expect(submitIn(el).disabled).toBe(true);
    submitIn(el).click();
    expect(fixture.componentInstance.sent).toBeNull();

    fixture.componentInstance.loading.set(false);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(submitIn(el).disabled).toBe(false);
  });

  it('treats typing the amount as the choice, so a late suggestion does not switch it', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    const amount = el.querySelector<HTMLInputElement>('#paycheck-amount')!;
    amount.value = '1050';
    amount.dispatchEvent(new Event('input'));
    fixture.componentInstance.deposits.set([{ ...DEPOSIT, suggestedBy: 'RULE_MATCH' }]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(radio(el, 'record')?.checked).toBe(true);
    submitIn(el).click();
    await fixture.whenStable();
    expect(fixture.componentInstance.sent).toEqual({
      receivedAmount: '1050',
      deposit: { kind: 'record' },
    });
  });

  it('pre-selects the suggested deposit for a source with no account', async () => {
    const fixture = await render();
    fixture.componentInstance.account.set(null);
    fixture.componentInstance.deposits.set([{ ...DEPOSIT, suggestedBy: 'RULE_MATCH' }]);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector<HTMLSelectElement>('#paycheck-deposit')!.value).toBe('t5');
  });

  it('builds the request from the choice, always requiring a deposit', () => {
    expect(receiveRequest({ receivedAmount: '5', deposit: { kind: 'record' } })).toEqual({
      receivedAmount: '5',
      recordDeposit: true,
      requireDeposit: true,
    });
    expect(
      receiveRequest({ receivedAmount: '', deposit: { kind: 'link', transactionId: 't5' } }),
    ).toEqual({
      transactionId: 't5',
      requireDeposit: true,
    });
    expect(receiveRequest({ receivedAmount: '5', deposit: { kind: 'keep' } })).toEqual({
      receivedAmount: '5',
      requireDeposit: true,
    });
  });
});
