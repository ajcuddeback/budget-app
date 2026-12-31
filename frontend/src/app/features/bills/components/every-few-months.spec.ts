import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { ChangeFormValue, buildPayload } from '../../planner/data/planner-logic';
import {
  BillFormValue,
  IncomeFormValue,
  buildBillCreate,
  buildIncomeCreate,
  newScheduleForm,
} from '../data/bill-patch';
import { BillDialogComponent } from './bill-dialog.component';
import { IncomeDialogComponent } from './income-dialog.component';

@Component({
  imports: [BillDialogComponent],
  template: `<app-bill-dialog
    [categories]="[]"
    [accounts]="[]"
    [debts]="[]"
    currency="USD"
    today="2026-12-05"
    (submitted)="sent = $event"
  />`,
})
class BillHost {
  sent: BillFormValue | null = null;
}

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

async function setup(): Promise<void> {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  await TestBed.inject(I18nService).use('en-GB');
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

function submit(root: HTMLElement): void {
  root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
}

describe('Every few months on the bill form (#210)', () => {
  it('is offered after Every year, as one row and a First due date', async () => {
    await setup();
    const fixture = TestBed.createComponent(BillHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const options = [...root.querySelectorAll<HTMLOptionElement>('#bill-kind option')].map(
      (option) => option.textContent?.trim(),
    );
    expect(options.indexOf('Every few months')).toBe(options.indexOf('Every year') + 1);

    pick(root, '#bill-kind', 'EVERY_N_MONTHS');
    fixture.detectChanges();

    const months = root.querySelector<HTMLInputElement>('#bill-every-months')!;
    expect(months.value).toBe('3');
    expect(months.getAttribute('inputmode')).toBe('numeric');
    // "Every [3] months": the number between its two words, on one row.
    const row = months.closest('.every-months')!;
    expect(row.querySelector('label[for="bill-every-months"]')?.textContent?.trim()).toBe('Every');
    expect(row.lastElementChild?.textContent?.trim()).toBe('months');
    expect(root.querySelector('label[for="bill-anchor"]')?.textContent?.trim()).toBe('First due');
    expect(root.querySelector('#bill-anchor-hint')).toBeNull();
    // The first due date is its start: no Starts on, and no day, month or weekday.
    expect(root.querySelector('#bill-start')).toBeNull();
    expect(root.querySelector('#bill-day-of-month')).toBeNull();
    expect(root.querySelector('#bill-month')).toBeNull();
    expect(root.querySelector('#bill-day-of-week')).toBeNull();
  });

  it('sends every six months from the first due date, and refuses a count outside 2–11', async () => {
    await setup();
    const fixture = TestBed.createComponent(BillHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    type(root, '#bill-name', 'Car insurance');
    type(root, '#bill-amount', '480');
    pick(root, '#bill-kind', 'EVERY_N_MONTHS');
    fixture.detectChanges();
    type(root, '#bill-anchor', '2027-03-04');

    type(root, '#bill-every-months', '12');
    submit(root);
    fixture.detectChanges();
    expect(fixture.componentInstance.sent).toBeNull();
    expect(root.textContent).toContain('Enter 2 to 11 months.');

    type(root, '#bill-every-months', '6');
    submit(root);
    expect(buildBillCreate(fixture.componentInstance.sent!)).toMatchObject({
      name: 'Car insurance',
      expectedAmount: '480',
      schedule: { kind: 'EVERY_N_MONTHS', anchorDate: '2027-03-04', everyMonths: 6 },
    });
  });

  it('says in one line under Irregular that it has no set date', async () => {
    await setup();
    const fixture = TestBed.createComponent(BillHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    pick(root, '#bill-kind', 'IRREGULAR');
    fixture.detectChanges();

    expect(root.querySelector('fieldset.schedule')?.textContent).toContain(
      'No set date. Mark it paid when it comes.',
    );
  });
});

describe('Every few months on the income form (#210)', () => {
  it('counts from the First payday and sends the count', async () => {
    await setup();
    const fixture = TestBed.createComponent(IncomeHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    type(root, '#income-name', 'Dividend');
    type(root, '#income-amount', '50');
    pick(root, '#income-kind', 'EVERY_N_MONTHS');
    fixture.detectChanges();

    expect(root.querySelector('label[for="income-anchor"]')?.textContent?.trim()).toBe(
      'First payday',
    );
    // The first payday is the start: no Starts on, and none is sent.
    expect(root.querySelector('#income-start')).toBeNull();
    type(root, '#income-anchor', '2027-01-31');
    submit(root);

    expect(buildIncomeCreate(fixture.componentInstance.sent!).startDate).toBeUndefined();
    expect(buildIncomeCreate(fixture.componentInstance.sent!).schedule).toEqual({
      kind: 'EVERY_N_MONTHS',
      anchorDate: '2027-01-31',
      everyMonths: 3,
    });
  });

  it('says Mark it received under Irregular', async () => {
    await setup();
    const fixture = TestBed.createComponent(IncomeHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    pick(root, '#income-kind', 'IRREGULAR');
    fixture.detectChanges();

    expect(root.textContent).toContain('No set date. Mark it received when it comes.');
  });
});

describe('Every few months in a planner change (#210)', () => {
  it('carries the count and first due date through an Add a bill', () => {
    const form: ChangeFormValue = {
      name: 'Water',
      amount: '120',
      schedule: {
        ...newScheduleForm(),
        kind: 'EVERY_N_MONTHS',
        dayOfMonth: '',
        anchorDate: '2027-02-10',
        everyMonths: '3',
      },
      startDate: '',
      date: '',
    };
    expect(buildPayload('BILL', 'ADD', form, null, '2027-02')).toMatchObject({
      name: 'Water',
      expectedAmount: '120',
      schedule: { kind: 'EVERY_N_MONTHS', anchorDate: '2027-02-10', everyMonths: 3 },
    });
  });
});
