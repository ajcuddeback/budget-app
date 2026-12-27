import { Component, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { I18nService } from '../../../core/i18n/i18n.service';
import { BillMatchesStore } from '../data/bill-matches.store';
import { BillMatchInbox, CardPaymentAsk } from '../data/statement-names';
import { BillQuestionListComponent, CardPaymentAnswer } from './bill-question-list.component';

/** Needs you's "Was this a payment to {card}?" (#176, G11). */

const ONE: CardPaymentAsk = {
  transactionId: 'row-1',
  date: '2026-08-12',
  amount: '900.0000',
  currency: 'USD',
  payeeName: 'CAPITAL ONE ONLINE PMT',
  accountName: 'Checking',
  cards: [{ cardId: 'cap1', cardName: 'Capital One' }],
};

const TWO: CardPaymentAsk = {
  ...ONE,
  transactionId: 'row-2',
  cards: [
    { cardId: 'amex', cardName: 'Amex' },
    { cardId: 'cap1', cardName: 'Capital One' },
  ],
};

@Component({
  imports: [BillQuestionListComponent],
  template: `<app-bill-question-list
    [asks]="[]"
    [cardPaymentAsks]="asks()"
    currency="USD"
    [canAnswer]="canAnswer()"
    (cardPaymentAnswered)="answers.push($event)"
  />`,
})
class Host {
  readonly asks = signal<CardPaymentAsk[]>([ONE]);
  readonly canAnswer = signal(true);
  readonly answers: CardPaymentAnswer[] = [];
}

async function render(asks: CardPaymentAsk[], canAnswer = true) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(Host);
  fixture.componentInstance.asks.set(asks);
  fixture.componentInstance.canAnswer.set(canAnswer);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

const labels = (item: Element) =>
  Array.from(item.querySelectorAll('button')).map((one) => one.textContent?.trim());

describe('BillQuestionListComponent, a payment to a card kept by hand (#176)', () => {
  it('asks about the one card, with the row, and answers yes or no', async () => {
    const fixture = await render([ONE]);
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain('Was this a payment to Capital One?');
    expect(item.textContent).toContain('CAPITAL ONE ONLINE PMT: $900.00 from Checking on');
    expect(labels(item)).toEqual(['Yes, it paid Capital One', 'No']);

    (item.querySelectorAll('button')[0] as HTMLButtonElement).click();
    (item.querySelectorAll('button')[1] as HTMLButtonElement).click();
    expect(fixture.componentInstance.answers).toEqual([
      { ask: ONE, cardId: 'cap1' },
      { ask: ONE, cardId: null },
    ]);
  });

  it('with several cards, yes shows them to choose from', async () => {
    const fixture = await render([TWO]);
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;
    expect(item.textContent).toContain('Was this a card payment?');

    (item.querySelectorAll('button')[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(labels(item)).toContain('Amex');
    const amex = Array.from(item.querySelectorAll('button')).find(
      (one) => one.textContent?.trim() === 'Amex',
    ) as HTMLButtonElement;
    amex.click();

    expect(fixture.componentInstance.answers).toEqual([{ ask: TWO, cardId: 'amex' }]);
  });

  it('gives a viewer the question and no answers', async () => {
    const fixture = await render([ONE], false);
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain('Was this a payment to Capital One?');
    expect(item.querySelectorAll('button')).toHaveLength(0);
  });
});

describe('BillMatchesStore, a payment to a card kept by hand (#176)', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;

  const INBOX: BillMatchInbox = {
    marked: [],
    asks: [],
    asksTotal: 0,
    currency: 'USD',
    cardPaymentAsks: [ONE],
  };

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

  it('counts the question among what waits, and reads an older server as none', async () => {
    let loading = store.load();
    http.expectOne('/api/bill-matches').flush(INBOX);
    await loading;
    expect(store.cardPaymentAsks()).toEqual([ONE]);
    expect(store.asksTotal()).toBe(1);

    loading = store.load();
    http
      .expectOne('/api/bill-matches')
      .flush({ marked: [], asks: [], asksTotal: 0, currency: 'USD' });
    await loading;
    expect(store.cardPaymentAsks()).toEqual([]);
  });

  it('yes pays the card through the row, no stops asking, then reads again', async () => {
    const paying = store.answerCardPayment(ONE, 'cap1');
    const sent = http.expectOne('/api/card-payments/from-row/row-1');
    expect(sent.request.method).toBe('POST');
    expect(sent.request.body).toEqual({ cardId: 'cap1' });
    sent.flush({ groupId: 'g', total: '900.0000', currency: 'USD', payments: [] });
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush({ ...INBOX, cardPaymentAsks: [] });
    await paying;
    expect(store.asksTotal()).toBe(0);

    const declining = store.answerCardPayment(ONE, null);
    const no = http.expectOne('/api/card-payments/from-row/row-1/not-a-card-payment');
    expect(no.request.method).toBe('POST');
    no.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush({ ...INBOX, cardPaymentAsks: [] });
    await declining;
  });
});

describe('BillMatchesStore, what Yes to a card did (#176)', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([apiErrorInterceptor])),
        provideHttpClientTesting(),
        BillMatchesStore,
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(BillMatchesStore);
  });

  afterEach(() => http.verify());

  const empty: BillMatchInbox = { marked: [], asks: [], asksTotal: 0, currency: 'USD' };

  it('says which card it paid, and Undo deletes that card payment alone', async () => {
    const paying = store.answerCardPayment(ONE, 'cap1');
    http.expectOne('/api/card-payments/from-row/row-1').flush({
      groupId: null,
      total: '900.0000',
      currency: 'USD',
      payments: [{ accountId: 'cap1', transferGroupId: 'tg-9', amount: '900.0000' }],
    });
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(empty);
    await paying;
    expect(store.notice()?.text).toBe('Recorded as a payment to Capital One.');

    const undo = store.undoAnswer();
    const sent = http.expectOne('/api/transfers/tg-9');
    expect(sent.request.method).toBe('DELETE');
    sent.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush({ ...empty, cardPaymentAsks: [ONE] });
    await undo;
    expect(store.notice()?.text).toBe('Undone.');
  });

  it('offers no Undo when the answer names no transfer', async () => {
    const paying = store.answerCardPayment(ONE, 'cap1');
    http.expectOne('/api/card-payments/from-row/row-1').flush({});
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(empty);
    await paying;
    expect(store.notice()?.undo).toBeNull();
  });
});
