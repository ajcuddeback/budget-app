import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { errorMessage } from '../../../core/i18n/error-text';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError } from '../../../testing/helpers';
import { ChangeFormValue, buildPayload } from '../../planner/data/planner-logic';
import {
  IncomeFormValue,
  buildIncomeCreate,
  buildScheduleRequest,
  newScheduleForm,
} from '../data/bill-patch';
import { Schedule } from '../data/schedule.models';
import { scheduleSaid } from '../data/schedule-text';
import { BillDialogComponent } from './bill-dialog.component';
import { IncomeDialogComponent } from './income-dialog.component';

@Component({
  imports: [IncomeDialogComponent],
  template: `<app-income-dialog
    [accounts]="[]"
    currency="USD"
    today="2026-12-05"
    (submitted)="sent = $event"
  />`,
})
class IncomeHost {
  sent: IncomeFormValue | null = null;
}

@Component({
  imports: [BillDialogComponent],
  template: `<app-bill-dialog
    [categories]="[]"
    [accounts]="[]"
    [debts]="[]"
    currency="USD"
    today="2026-12-05"
  />`,
})
class BillHost {}

async function setup(): Promise<I18nService> {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const i18n = TestBed.inject(I18nService);
  await i18n.use('en-GB');
  return i18n;
}

function pick(root: HTMLElement, selector: string, value: string): void {
  const select = root.querySelector<HTMLSelectElement>(selector)!;
  select.value = value;
  select.dispatchEvent(new Event('change'));
}

function type(root: HTMLElement, selector: string, value: string): void {
  const input = root.querySelector<HTMLInputElement>(selector)!;
  input.value = value;
  input.dispatchEvent(new Event('input'));
}

const ONE_TIME: Schedule = {
  kind: 'ONE_TIME',
  dayOfMonth: null,
  month: null,
  dayOfWeek: null,
  anchorDate: '2026-03-14',
};

describe('One time on the income form', () => {
  it('shows one date, hides the other schedule fields, and hides hourly pay', async () => {
    await setup();
    const fixture = TestBed.createComponent(IncomeHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('input[value="HOURLY"]')).not.toBeNull();
    expect(root.querySelector('#income-day-of-month')).not.toBeNull();

    pick(root, '#income-kind', 'ONE_TIME');
    fixture.detectChanges();

    expect(root.querySelector('#income-anchor')).not.toBeNull();
    expect(root.querySelector('#income-day-of-month')).toBeNull();
    expect(root.querySelector('#income-month')).toBeNull();
    expect(root.querySelector('#income-day-of-week')).toBeNull();
    expect(root.querySelector('input[value="HOURLY"]')).toBeNull();
    expect(root.querySelector('#income-start')).toBeNull();
    expect(root.querySelector('label[for="income-anchor"]')?.textContent).toContain('Date');
  });

  it('forces fixed pay when switching from hourly, and requires the date', async () => {
    await setup();
    const fixture = TestBed.createComponent(IncomeHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    root.querySelector<HTMLInputElement>('input[value="HOURLY"]')!.click();
    fixture.detectChanges();
    expect(root.querySelector('#income-rate')).not.toBeNull();

    pick(root, '#income-kind', 'ONE_TIME');
    fixture.detectChanges();
    expect(root.querySelector('#income-rate')).toBeNull();
    expect(root.querySelector('#income-amount')).not.toBeNull();

    type(root, '#income-name', 'Bonus');
    type(root, '#income-amount', '500');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    // No date yet: nothing is sent.
    expect(fixture.componentInstance.sent).toBeNull();

    type(root, '#income-anchor', '2026-03-14');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const sent = fixture.componentInstance.sent!;
    expect(sent.payKind).toBe('FIXED');
    expect(buildIncomeCreate(sent)).toEqual({
      name: 'Bonus',
      payKind: 'FIXED',
      amount: '500',
      schedule: { kind: 'ONE_TIME', anchorDate: '2026-03-14' },
    });
  });
});

describe('Same-named one-time income (#129)', () => {
  it('lets a one-time income reuse a name: the form sends it, nothing blocks it client-side', async () => {
    await setup();
    for (let i = 0; i < 2; i += 1) {
      const fixture = TestBed.createComponent(IncomeHost);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      pick(root, '#income-kind', 'ONE_TIME');
      fixture.detectChanges();
      type(root, '#income-name', 'Bonus');
      type(root, '#income-amount', '500');
      type(root, '#income-anchor', i === 0 ? '2027-03-03' : '2027-06-10');
      root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
      const sent = fixture.componentInstance.sent!;
      expect(buildIncomeCreate(sent).name).toBe('Bonus');
    }
  });
});

describe('One time on the bill form', () => {
  it('offers One time, with a single date and no repeating fields', async () => {
    await setup();
    const fixture = TestBed.createComponent(BillHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const options = [...root.querySelectorAll<HTMLOptionElement>('#bill-kind option')];
    expect(options.map((option) => option.textContent?.trim())).toContain('One time');

    pick(root, '#bill-kind', 'ONE_TIME');
    fixture.detectChanges();

    expect(root.querySelector('#bill-anchor')).not.toBeNull();
    expect(root.querySelector('#bill-day-of-month')).toBeNull();
    expect(root.querySelector('#bill-start')).toBeNull();
  });
});

describe('the one-time request and sentence', () => {
  it('sends the kind and its date and nothing else', () => {
    expect(
      buildScheduleRequest({
        ...newScheduleForm(),
        kind: 'ONE_TIME',
        dayOfMonth: '5',
        anchorDate: '2026-03-14',
      }),
    ).toEqual({ kind: 'ONE_TIME', anchorDate: '2026-03-14' });
  });

  it('never sends a start date for a one-time income', () => {
    const request = buildIncomeCreate({
      name: 'Refund',
      payKind: 'FIXED',
      amount: '300',
      hourlyRate: '',
      minHours: '',
      maxHours: '',
      startDate: '2026-01-01',
      changeFrom: 'next',
      effectiveFrom: '',
      accountId: '',
      schedule: { ...newScheduleForm(), kind: 'ONE_TIME', anchorDate: '2026-03-14' },
    });
    expect(request.startDate).toBeUndefined();
  });

  it('describes it as once, on its date', async () => {
    const i18n = await setup();
    const said = scheduleSaid(ONE_TIME, i18n);
    expect(said).toContain('Once, on');
    expect(said).toBe('Once, on 14 Mar 2026');
  });

  it('carries a one-time schedule through a planner add and sends no start date', () => {
    const form: ChangeFormValue = {
      name: 'Bonus',
      amount: '500',
      schedule: { ...newScheduleForm(), kind: 'ONE_TIME', anchorDate: '2027-02-10' },
      startDate: '2027-01-01',
      date: '',
    };
    expect(buildPayload('INCOME', 'ADD', form, null, '2027-02')).toEqual({
      name: 'Bonus',
      amount: '500',
      schedule: { kind: 'ONE_TIME', anchorDate: '2027-02-10' },
    });
  });
});

describe('the three refusals of #104', () => {
  it('words each one and never shows its code', async () => {
    const i18n = await setup();
    const generic = errorMessage(i18n, apiError(409, 'no-such-code'));
    for (const code of [
      'bill-payment-transaction-linked',
      'envelope-entry-transaction-linked',
      'one-time-already-settled',
    ]) {
      const text = errorMessage(i18n, apiError(409, code));
      expect(text).not.toBe(generic);
      expect(text).not.toContain(code);
    }
    expect(errorMessage(i18n, apiError(409, 'one-time-already-settled'))).toContain('Undo that');
  });
});
