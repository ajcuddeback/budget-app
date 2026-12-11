import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Transaction } from '../../transactions/data/transaction.models';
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
    (submitted)="sent = $event"
    (depositsWanted)="asked = asked + 1"
  />`,
})
class Host {
  readonly paycheck = signal<Paycheck>(PAYCHECK);
  readonly account = signal<string | null>('SoFi');
  readonly deposits = signal<Transaction[]>([]);
  sent: PaycheckSubmission | null = null;
  asked = 0;
}

async function render() {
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

  it('asks the page for the deposits when the person chooses to use one, then sends its id', async () => {
    const fixture = await render();
    radio(fixture.nativeElement, 'link')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.asked).toBe(1);

    fixture.componentInstance.deposits.set([
      {
        id: 't5',
        accountName: 'SoFi',
        date: '2026-08-19',
        amount: '1100.0000',
        currency: 'USD',
        payeeName: 'Acme',
      } as Transaction,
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
        accountName: 'SoFi',
        date: '2026-08-19',
        amount: '1',
        currency: 'USD',
      } as Transaction,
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
    expect(fixture.componentInstance.sent?.deposit).toEqual({ kind: 'keep' });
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
