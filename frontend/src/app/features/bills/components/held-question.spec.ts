import { Component, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { I18nService } from '../../../core/i18n/i18n.service';
import { BillMatchesStore } from '../data/bill-matches.store';
import { HeldAsk } from '../data/statement-names';
import { BillQuestionListComponent, HeldAnswer } from './bill-question-list.component';

/**
 * "Your bank paid Mortgage $1,800.00 on Dec 19. Record it on Mortgage?" (#176, the review of
 * 993b8a2f): a held date nothing claims is asked about, never left silent.
 */

const ASK: HeldAsk = {
  occurrenceId: 'occ-1',
  billId: 'bil-1',
  billName: 'Mortgage',
  dueDate: '2026-12-19',
  debtId: 'deb-1',
  debtName: 'Home loan',
  rowAmount: '1800.0000',
  rowDate: '2026-12-19',
  currency: 'USD',
};

@Component({
  imports: [BillQuestionListComponent],
  template: `<app-bill-question-list
    [asks]="[]"
    [heldAsks]="asks()"
    currency="USD"
    [canAnswer]="canAnswer()"
    (heldAnswered)="answers.push($event)"
  />`,
})
class Host {
  readonly asks = signal<HeldAsk[]>([ASK]);
  readonly canAnswer = signal(true);
  readonly answers: HeldAnswer[] = [];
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

describe('BillQuestionListComponent, a held bank payment (#176)', () => {
  it('asks whether to record the bank payment, and answers yes or no', async () => {
    const fixture = await render();
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain(
      'Your bank paid Mortgage $1,800.00 on Dec 19, 2026. Record it on Home loan?',
    );
    expect(item.textContent).toContain(
      "Recording it pays Home loan down. Your accounts don't change.",
    );
    const buttons = item.querySelectorAll('button');
    expect(Array.from(buttons).map((one) => one.textContent?.trim())).toEqual([
      'Yes, record it',
      'No, leave the debt as is',
    ]);
    (buttons[0] as HTMLButtonElement).click();
    (buttons[1] as HTMLButtonElement).click();
    expect(fixture.componentInstance.answers).toEqual([
      { ask: ASK, record: true },
      { ask: ASK, record: false },
    ]);
  });

  it('gives a viewer the question and no answers', async () => {
    const fixture = await render(false);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('li button')).toHaveLength(0);
  });
});

describe('BillMatchesStore, a held bank payment (#176)', () => {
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

  it('counts the question, and yes records, no leaves, each reading again', async () => {
    const asked = { marked: [], asks: [], asksTotal: 0, currency: 'USD', heldAsks: [ASK] };
    const empty = { ...asked, heldAsks: [] };
    const loaded = store.load();
    http.expectOne('/api/bill-matches').flush(asked);
    await loaded;
    expect(store.heldAsks()).toEqual([ASK]);
    expect(store.asksTotal()).toBe(1);

    const yes = store.answerHeld(ASK, true);
    http.expectOne('/api/bill-matches/held/occ-1/record').flush({ paymentId: 'pay-1' });
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(empty);
    await yes;
    expect(store.asksTotal()).toBe(0);

    const no = store.answerHeld(ASK, false);
    const left = http.expectOne('/api/bill-matches/held/occ-1/leave');
    expect(left.request.body).toEqual({});
    left.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(empty);
    await no;
  });

  it('reads an older server, which sends no held questions, as none', async () => {
    const loaded = store.load();
    http
      .expectOne('/api/bill-matches')
      .flush({ marked: [], asks: [], asksTotal: 0, currency: 'USD' });
    await loaded;
    expect(store.heldAsks()).toEqual([]);
  });
});

describe('BillMatchesStore, what an answer to the held question did (#176)', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;
  const empty = { marked: [], asks: [], asksTotal: 0, currency: 'USD', heldAsks: [] };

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

  async function settle(): Promise<void> {
    await Promise.resolve();
    await Promise.resolve();
  }

  it('Yes says where it recorded it, and Undo deletes that payment and says it is not asked again', async () => {
    const yes = store.answerHeld(ASK, true);
    http.expectOne('/api/bill-matches/held/occ-1/record').flush({ paymentId: 'pay-1' });
    await settle();
    http.expectOne('/api/bill-matches').flush(empty);
    await yes;
    expect(store.notice()?.text).toBe(`Recorded on ${ASK.debtName}.`);

    const undo = store.undoAnswer();
    const sent = http.expectOne(`/api/debts/${ASK.debtId}/payments/pay-1`);
    expect(sent.request.method).toBe('DELETE');
    sent.flush(null);
    await settle();
    http.expectOne('/api/bill-matches').flush(empty);
    await undo;
    expect(store.notice()).toEqual({
      text: "Undone. Nightjar Budget won't ask about this payment again.",
      undo: null,
    });
  });

  it('No says it was left, with no Undo', async () => {
    const no = store.answerHeld(ASK, false);
    http.expectOne('/api/bill-matches/held/occ-1/leave').flush(null);
    await settle();
    http.expectOne('/api/bill-matches').flush(empty);
    await no;
    expect(store.notice()).toEqual({ text: 'Left as it is.', undo: null });
  });
});
