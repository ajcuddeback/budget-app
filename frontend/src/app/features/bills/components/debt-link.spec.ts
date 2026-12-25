import { Component, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { errorMessage } from '../../../core/i18n/error-text';
import { apiError } from '../../../testing/helpers';
import { I18nService } from '../../../core/i18n/i18n.service';
import { DebtChip } from '../../transactions/data/transaction.models';
import { BillMatchesStore } from '../data/bill-matches.store';
import { BillAsk } from '../data/statement-names';
import { BillAnswer, BillQuestionListComponent } from './bill-question-list.component';
import { MatchToBillComponent } from './match-to-bill.component';

/** #170: "Match to a bill or debt" on a row, and "Count the extra" in Needs you. */

const COUNT: BillAsk = {
  id: 'q1',
  reason: 'OUT_OF_RANGE',
  transactionId: 't1',
  date: '2026-12-03',
  amount: '450.0000',
  payeeName: 'ACME AUTO',
  accountName: 'Checking',
  choices: [
    {
      billId: 'b1',
      billName: 'Car loan',
      dueDate: '2026-12-01',
      low: '300.0000',
      high: '300.0000',
      amountVaries: false,
    },
  ],
  countExtra: {
    plannedExtraId: 'pe1',
    month: '2026-12',
    amount: '150.0000',
    debtId: 'd1',
    debtName: 'Car loan',
  },
};

@Component({
  imports: [BillQuestionListComponent],
  template: `<app-bill-question-list
    [asks]="asks()"
    currency="USD"
    [canAnswer]="canAnswer()"
    (answered)="answers.push($event)"
  />`,
})
class QuestionHost {
  readonly asks = signal<BillAsk[]>([COUNT]);
  readonly canAnswer = signal(true);
  readonly answers: BillAnswer[] = [];
}

const texts = (el: Element) =>
  Array.from(el.querySelectorAll('button')).map((one) => one.textContent?.trim());

describe('Count the extra (#170)', () => {
  async function render() {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(QuestionHost);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  it('asks once, with the extra, the month and what was usual', async () => {
    const fixture = await render();
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain(
      "Count the extra $150.00 toward December 2026's planned extra?",
    );
    expect(item.textContent).toContain('Car loan: $450.00 on Dec 3, 2026. Usually $300.00.');
  });

  it('has two answers, with Not this bill one tap further in', async () => {
    const fixture = await render();
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    const answers = item.querySelector('.cluster')!;
    expect(texts(answers)).toEqual(['Yes, count it', 'No, just mark paid']);
    const more = item.querySelector('details')!;
    expect(more.querySelector('summary')!.textContent).toContain('Other answers');
    expect(texts(more)).toEqual(['Not this bill']);
  });

  it('answers with the date and whether to count the extra', async () => {
    const fixture = await render();
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;
    const host = fixture.componentInstance;

    (item.querySelectorAll('.cluster button')[0] as HTMLButtonElement).click();
    (item.querySelectorAll('.cluster button')[1] as HTMLButtonElement).click();
    (item.querySelector('details button') as HTMLButtonElement).click();

    expect(host.answers[0]).toEqual({ ask: COUNT, choice: COUNT.choices[0], countExtra: true });
    expect(host.answers[1]).toEqual({ ask: COUNT, choice: COUNT.choices[0], countExtra: false });
    expect(host.answers[2]).toEqual({ ask: COUNT, choice: null });
  });

  it('shows a range when the bill varies, and the usual question without the offer', async () => {
    const fixture = await render();
    const host = fixture.componentInstance;
    host.asks.set([
      { ...COUNT, choices: [{ ...COUNT.choices[0], low: '280.0000', high: '320.0000' }] },
      { ...COUNT, id: 'q2', countExtra: null },
    ]);
    fixture.detectChanges();
    const items = (fixture.nativeElement as HTMLElement).querySelectorAll('li');

    expect(items[0].textContent).toContain('Usually $280.00–$320.00.');
    expect(items[1].textContent).toContain('Car loan: $450.00 on Dec 3, 2026');
    expect(texts(items[1])).toEqual(['Mark paid', 'Not this bill']);
    expect(items[1].querySelector('details')).toBeNull();
  });

  it('gives a viewer the question and no answers', async () => {
    const fixture = await render();
    fixture.componentInstance.canAnswer.set(false);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelectorAll('button')).toHaveLength(0);
    expect(el.querySelector('details')).toBeNull();
    expect(el.textContent).toContain('Count the extra');
  });
});

describe('BillMatchesStore and Count the extra (#170)', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([apiErrorInterceptor])),
        provideHttpClientTesting(),
        BillMatchesStore,
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(BillMatchesStore);
  });

  afterEach(() => http.verify());

  it('sends the answer only when there is one', async () => {
    const answering = store.markPaid(COUNT, 'b1', '2026-12-01', true);
    const sent = http.expectOne('/api/bill-matches/q1/mark-paid');
    expect(sent.request.body).toEqual({ billId: 'b1', dueDate: '2026-12-01', countExtra: true });
    sent.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http
      .expectOne('/api/bill-matches')
      .flush({ marked: [], asks: [], asksTotal: 0, currency: 'USD' });
    await answering;
  });
});

@Component({
  imports: [MatchToBillComponent],
  template: `<app-match-to-bill
    transactionId="t1"
    [payee]="payee()"
    date="2026-12-03"
    amount="-450.0000"
    currency="USD"
    [debtPayment]="paid()"
    (matched)="matched = matched + 1"
  />`,
})
class MatchHost {
  readonly payee = signal<string | null>('ACME AUTO');
  readonly paid = signal<DebtChip | null>(null);
  matched = 0;
}

const DEBTS = {
  debts: [
    {
      id: 'd1',
      name: 'Car loan',
      currency: 'USD',
      archived: false,
      paidOffAt: null,
      balanceFromAccount: false,
    },
    {
      id: 'd2',
      name: 'Visa',
      currency: 'USD',
      archived: false,
      paidOffAt: null,
      balanceFromAccount: true,
    },
    { id: 'd3', name: 'Old loan', currency: 'USD', archived: true, paidOffAt: null },
    { id: 'd4', name: 'Euro loan', currency: 'EUR', archived: false, paidOffAt: null },
  ],
};

const EXTRAS = {
  content: [
    {
      id: 'pe1',
      debtId: 'd1',
      debtName: 'Car loan',
      month: '2026-12',
      currency: 'USD',
      amount: '500.0000',
      note: null,
      paid: '0.0000',
      remaining: '500.0000',
      counted: '500.0000',
      target: { debtId: 'd1', name: 'Car loan', reason: null },
      version: 0,
    },
  ],
  page: 0,
  size: 100,
  totalElements: 1,
  totalPages: 1,
};

/** Lets the answer's promise chain finish, then draws. */
async function settled(fixture: { whenStable(): Promise<unknown>; detectChanges(): void }) {
  await fixture.whenStable();
  await new Promise((done) => setTimeout(done));
  fixture.detectChanges();
}

describe('Match to a bill or debt (#170)', () => {
  let http: HttpTestingController;

  async function render() {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([apiErrorInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(MatchHost);
    fixture.detectChanges();
    return fixture;
  }

  async function open(
    fixture: Awaited<ReturnType<typeof render>>,
    bills: unknown[] = [{ id: 'b1', name: 'Car loan', active: true }],
  ) {
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('button') as HTMLButtonElement).click();
    if (fixture.componentInstance.payee()) {
      http.expectOne((req) => req.url === '/api/bills').flush({ content: bills });
    }
    http.expectOne((req) => req.url === '/api/debts').flush(DEBTS);
    http.expectOne((req) => req.url === '/api/debt-plan/planned-extras').flush(EXTRAS);
    await settled(fixture);
    return el;
  }

  function tap(fixture: Awaited<ReturnType<typeof render>>, group: string, name: string) {
    const el = fixture.nativeElement as HTMLElement;
    const box = el.querySelector(`[role="group"][aria-label="${group}"]`)!;
    Array.from(box.querySelectorAll('button'))
      .find((b) => b.textContent?.trim() === name)!
      .click();
    fixture.detectChanges();
  }

  const PAYMENT = { id: 'p1', version: 0 };

  afterEach(() => http.verify());

  it('is one button that lists the bills and the open debts, and says a card is paid elsewhere', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    expect(texts(el)).toEqual(['Match to a bill or debt']);

    await open(fixture);

    const group = (label: string) =>
      texts(el.querySelector(`[role="group"][aria-label="${label}"]`)!);
    expect(group('Bills')).toEqual(['Car loan']);
    expect(group('Debts')).toEqual(['Car loan']);
    // A tap applies: no Save or Cancel of its own, so the form keeps one pair.
    expect(texts(el)).not.toContain('Save');
    expect(texts(el)).not.toContain('Cancel');
    expect(el.textContent).toContain('Paying a card? Use Pay a card on Transactions.');
  });

  it('a tap on a debt records its payment from the row, writing no second row', async () => {
    const fixture = await render();
    await open(fixture);
    const el = fixture.nativeElement as HTMLElement;

    tap(fixture, 'Debts', 'Car loan');
    const sent = http.expectOne('/api/debts/d1/payments');
    expect(sent.request.method).toBe('POST');
    expect(sent.request.body).toEqual({
      paidDate: '2026-12-03',
      amount: '450.0000',
      transactionId: 't1',
      recordTransaction: false,
    });
    sent.flush(PAYMENT);
    await settled(fixture);

    expect(el.textContent).toContain('Saved. This row is a payment on Car loan.');
    expect(el.textContent).toContain("Counts toward December 2026's planned extra");
    expect(fixture.componentInstance.matched).toBe(1);
  });

  it('the planned extra box under it counts the payment at once, capped at what is left', async () => {
    const fixture = await render();
    await open(fixture);
    tap(fixture, 'Debts', 'Car loan');
    http.expectOne('/api/debts/d1/payments').flush(PAYMENT);
    await settled(fixture);
    const el = fixture.nativeElement as HTMLElement;

    const box = el.querySelector('input[type="checkbox"]') as HTMLInputElement;
    box.checked = true;
    box.dispatchEvent(new Event('change'));
    const counted = http.expectOne('/api/debts/d1/payments/p1');
    expect(counted.request.method).toBe('PATCH');
    expect(counted.request.body).toEqual({
      version: 0,
      plannedExtraId: 'pe1',
      plannedExtraPart: '450',
    });
    counted.flush({ ...PAYMENT, version: 1 });
    await settled(fixture);

    box.checked = false;
    box.dispatchEvent(new Event('change'));
    const cleared = http.expectOne('/api/debts/d1/payments/p1');
    expect(cleared.request.body).toEqual({
      version: 1,
      plannedExtraId: null,
      plannedExtraPart: null,
    });
    cleared.flush({ ...PAYMENT, version: 2 });
    await fixture.whenStable();
  });

  it('a tap on a bill saves its name and decides the row', async () => {
    const fixture = await render();
    await open(fixture);
    tap(fixture, 'Bills', 'Car loan');
    const sent = http.expectOne('/api/bills/b1/statement-names');
    expect(sent.request.body).toEqual({
      matchText: 'ACME AUTO',
      matchKind: 'EXACT',
      transactionId: 't1',
    });
    sent.flush({ name: {}, decided: 'MARKED' });
    await settled(fixture);

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Saved. Car loan is marked paid with this row.',
    );
  });

  it('offers only debts on a row with no payee', async () => {
    const fixture = await render();
    fixture.componentInstance.payee.set(null);
    fixture.detectChanges();
    const el = await open(fixture);

    expect(el.textContent).toContain('Match this row to');
    expect(el.querySelector('[aria-label="Bills"]')).toBeNull();
    expect(el.querySelector('[aria-label="Debts"]')).not.toBeNull();
  });

  it('shows a linked row as paid toward the debt, and Remove keeps the row', async () => {
    const fixture = await render();
    fixture.componentInstance.paid.set({
      debtId: 'd1',
      name: 'Car loan',
      paymentId: 'p1',
      recordedTransaction: false,
    });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Paid toward Car loan');
    expect(texts(el)).toEqual(['Remove']);

    (el.querySelector('button') as HTMLButtonElement).click();
    const sent = http.expectOne('/api/debts/d1/payments/p1');
    expect(sent.request.method).toBe('DELETE');
    sent.flush(null);
    await settled(fixture);

    expect(el.textContent).toContain('Removed. The row stays in your account.');
    expect(fixture.componentInstance.matched).toBe(1);
  });
});

describe('Editing a row a debt payment names (#170)', () => {
  it('says in one plain line to remove the payment first', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const i18n = TestBed.inject(I18nService);
    await i18n.use('en-US');

    expect(errorMessage(i18n, apiError(409, 'transaction-pays-a-debt'))).toBe(
      'This paid toward a debt. Remove that payment first to change the amount or month.',
    );
  });
});
