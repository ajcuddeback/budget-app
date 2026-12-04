import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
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
    (submitted)="sent = $event"
  />`,
})
class Host {
  readonly paycheck = signal<Paycheck>(PAYCHECK);
  readonly account = signal<string | null>('SoFi');
  sent: PaycheckSubmission | null = null;
}

async function render() {
  const i18n = TestBed.inject(I18nService);
  await i18n.use('en-GB');
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

const box = (el: HTMLElement) => el.querySelector<HTMLInputElement>('#paycheck-record-deposit');

describe('PaycheckDialogComponent deposit option', () => {
  it('opens ticked for a paycheck not yet received', async () => {
    const fixture = await render();
    expect(box(fixture.nativeElement)?.checked).toBe(true);
  });

  it('reflects recordedTransaction on a received paycheck', async () => {
    const fixture = await render();
    fixture.componentInstance.paycheck.set({ ...PAYCHECK, received: true, receivedAmount: '1100' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(box(fixture.nativeElement)?.checked).toBe(false);

    fixture.componentInstance.paycheck.set({
      ...PAYCHECK,
      received: true,
      receivedAmount: '1100',
      transactionId: 't1',
      recordedTransaction: true,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(box(fixture.nativeElement)?.checked).toBe(true);
  });

  it('offers nothing for a deposit that is only linked, or a source with no account', async () => {
    const fixture = await render();
    fixture.componentInstance.paycheck.set({
      ...PAYCHECK,
      received: true,
      receivedAmount: '1100',
      transactionId: 't1',
    });
    fixture.detectChanges();
    expect(box(fixture.nativeElement)).toBeNull();

    fixture.componentInstance.paycheck.set(PAYCHECK);
    fixture.componentInstance.account.set(null);
    fixture.detectChanges();
    expect(box(fixture.nativeElement)).toBeNull();
  });

  it('builds the request from the choice', () => {
    expect(receiveRequest({ receivedAmount: '5', recordDeposit: false })).toEqual({
      receivedAmount: '5',
      recordDeposit: false,
    });
    expect(receiveRequest({ receivedAmount: '5', recordDeposit: null })).toEqual({
      receivedAmount: '5',
    });
  });
});
