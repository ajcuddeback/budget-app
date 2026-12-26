import { Component, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { I18nService } from '../../../core/i18n/i18n.service';
import { BillMatchesStore } from '../data/bill-matches.store';
import { BillMatchInbox, CardExtraAsk } from '../data/statement-names';
import { BillQuestionListComponent, CardExtraAnswer } from './bill-question-list.component';

/** Needs you's question about a card payment (#172): "Count the extra $X toward …?". */

const VISA: CardExtraAsk = {
  transferGroupId: 'tg-1',
  transactionId: 'leg-1',
  cardId: 'visa',
  cardName: 'Visa',
  fromAccountName: 'Checking',
  date: '2026-08-12',
  amount: '1400.0000',
  currency: 'USD',
  countExtra: {
    plannedExtraId: 'pe-1',
    month: '2026-08',
    amount: '1350.0000',
    debtId: 'debt-visa',
    debtName: 'Visa',
  },
};

@Component({
  imports: [BillQuestionListComponent],
  template: `<app-bill-question-list
    [asks]="[]"
    [cardAsks]="cardAsks()"
    currency="USD"
    [canAnswer]="canAnswer()"
    (cardAnswered)="answers.push($event)"
  />`,
})
class Host {
  readonly cardAsks = signal<CardExtraAsk[]>([VISA]);
  readonly canAnswer = signal(true);
  readonly answers: CardExtraAnswer[] = [];
}

async function render(canAnswer = true) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(Host);
  fixture.componentInstance.canAnswer.set(canAnswer);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

describe('BillQuestionListComponent, a card payment (#172)', () => {
  it('asks to count the extra in the same list, with the card and the payment', async () => {
    const fixture = await render();
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain(
      "Count the extra $1,350.00 toward August 2026's planned extra?",
    );
    expect(item.textContent).toContain('Visa: $1,400.00 from Checking on');
    expect(
      Array.from(item.querySelectorAll('button')).map((one) => one.textContent?.trim()),
    ).toEqual(['Yes, count it', 'No']);
  });

  it('answers yes or no', async () => {
    const fixture = await render();
    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll('li button');

    (buttons[0] as HTMLButtonElement).click();
    (buttons[1] as HTMLButtonElement).click();

    expect(fixture.componentInstance.answers).toEqual([
      { ask: VISA, count: true },
      { ask: VISA, count: false },
    ]);
  });

  it('gives a viewer the question and no answers', async () => {
    const fixture = await render(false);
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain('Count the extra');
    expect(item.querySelectorAll('button')).toHaveLength(0);
  });
});

describe('BillMatchesStore, card payments (#172)', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;

  const INBOX: BillMatchInbox = {
    marked: [],
    asks: [],
    asksTotal: 0,
    currency: 'USD',
    cardExtras: [VISA],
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

  it('counts the card questions among what waits', async () => {
    const loading = store.load();
    http.expectOne('/api/bill-matches').flush(INBOX);
    await loading;

    expect(store.cardAsks()).toEqual([VISA]);
    expect(store.asksTotal()).toBe(1);
  });

  it('reads a server a release behind as no card questions', async () => {
    const loading = store.load();
    http
      .expectOne('/api/bill-matches')
      .flush({ marked: [], asks: [], asksTotal: 0, currency: 'USD' });
    await loading;

    expect(store.cardAsks()).toEqual([]);
    expect(store.asksTotal()).toBe(0);
  });

  it('answers with what the question offered, then reads again', async () => {
    const answering = store.countCardExtra(VISA, true);
    const sent = http.expectOne('/api/card-payments/tg-1/count-extra');
    expect(sent.request.method).toBe('POST');
    expect(sent.request.body).toEqual({ count: true, plannedExtraId: 'pe-1', amount: '1350.0000' });
    sent.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush({ ...INBOX, cardExtras: [] });
    await answering;

    expect(store.asksTotal()).toBe(0);
  });
});
