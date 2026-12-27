import { Component, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { I18nService } from '../../../core/i18n/i18n.service';
import { BillMatchesStore } from '../data/bill-matches.store';
import { ClaimAsk } from '../data/statement-names';
import { BillQuestionListComponent, ClaimAnswer } from './bill-question-list.component';

/** "Was your payment on the 3rd the 19th's?" (#176): an early payment is asked, never paid twice. */

const ASK: ClaimAsk = {
  occurrenceId: 'occ-1',
  billId: 'bil-1',
  billName: 'Mortgage',
  dueDate: '2026-12-19',
  debtId: 'deb-1',
  debtName: 'Mortgage',
  paymentId: 'pay-1',
  paymentAmount: '1800.0000',
  paymentDate: '2026-12-03',
  rowAmount: '1800.0000',
  rowDate: '2026-12-19',
  currency: 'USD',
};

@Component({
  imports: [BillQuestionListComponent],
  template: `<app-bill-question-list
    [asks]="[]"
    [claimAsks]="asks()"
    currency="USD"
    [canAnswer]="canAnswer()"
    (claimAnswered)="answers.push($event)"
  />`,
})
class Host {
  readonly asks = signal<ClaimAsk[]>([ASK]);
  readonly canAnswer = signal(true);
  readonly answers: ClaimAnswer[] = [];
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

describe('BillQuestionListComponent, an early payment (#176)', () => {
  it("asks whether the early payment was the date's, and answers yes or no", async () => {
    const fixture = await render();
    const item = (fixture.nativeElement as HTMLElement).querySelector('li')!;

    expect(item.textContent).toContain(
      'Was your $1,800.00 payment on Dec 3, 2026 the Dec 19, 2026 payment for Mortgage?',
    );
    expect(item.textContent).toContain('Mortgage: $1,800.00 from your bank on Dec 19, 2026.');
    const buttons = item.querySelectorAll('button');
    expect(Array.from(buttons).map((one) => one.textContent?.trim())).toEqual([
      'Yes, that was it',
      'No, this is another one',
    ]);
    (buttons[0] as HTMLButtonElement).click();
    (buttons[1] as HTMLButtonElement).click();
    expect(fixture.componentInstance.answers).toEqual([
      { ask: ASK, same: true },
      { ask: ASK, same: false },
    ]);
  });

  it('gives a viewer the question and no answers', async () => {
    const fixture = await render(false);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('li button')).toHaveLength(0);
  });
});

describe('BillMatchesStore, an early payment (#176)', () => {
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

  it('yes names the payment, no sends nothing, and each reads again', async () => {
    const empty = { marked: [], asks: [], asksTotal: 0, currency: 'USD', claimAsks: [] };
    const yes = store.answerClaim(ASK, true);
    const sent = http.expectOne('/api/bill-matches/claims/occ-1/yes');
    expect(sent.request.body).toEqual({ paymentId: 'pay-1' });
    sent.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(empty);
    await yes;

    const no = store.answerClaim(ASK, false);
    http.expectOne('/api/bill-matches/claims/occ-1/no').flush({ paymentId: 'pay-2' });
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(empty);
    await no;
    expect(store.asksTotal()).toBe(0);
  });
});

describe('BillMatchesStore, what Yes did (#176)', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;
  const empty = { marked: [], asks: [], asksTotal: 0, currency: 'USD', claimAsks: [] };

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

  it('says which date Yes counted it as, and Undo takes back the claim alone', async () => {
    const yes = store.answerClaim(ASK, true);
    http.expectOne('/api/bill-matches/claims/occ-1/yes').flush(null);
    await settle();
    http.expectOne('/api/bill-matches').flush(empty);
    await yes;
    expect(store.notice()?.text).toBe('Counted as the Dec 19, 2026 payment.');
    expect(store.notice()?.undo).not.toBeNull();

    const undo = store.undoAnswer();
    const sent = http.expectOne('/api/debts/deb-1/payments/pay-1/claim');
    expect(sent.request.method).toBe('DELETE');
    sent.flush(null);
    await settle();
    http.expectOne('/api/bill-matches').flush({ ...empty, claimAsks: [ASK] });
    await undo;
    expect(store.notice()).toEqual({ text: 'Undone.', undo: null });
    expect(store.claimAsks()).toEqual([ASK]);
  });

  it('No says nothing more: the bank payment it logs is on the debt', async () => {
    const no = store.answerClaim(ASK, false);
    http.expectOne('/api/bill-matches/claims/occ-1/no').flush({ paymentId: 'pay-2' });
    await settle();
    http.expectOne('/api/bill-matches').flush(empty);
    await no;
    expect(store.notice()).toBeNull();
  });
});
