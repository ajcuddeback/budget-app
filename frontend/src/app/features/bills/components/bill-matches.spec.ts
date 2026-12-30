import { Component, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { BillMatchesStore } from '../data/bill-matches.store';
import { BillAsk, BillMatchInbox, StatementNameDraft, sameNames } from '../data/statement-names';
import { BillAnswer, BillQuestionListComponent } from './bill-question-list.component';
import { StatementNamesFieldComponent } from './statement-names-field.component';

const RANGE: BillAsk = {
  id: 'q1',
  reason: 'OUT_OF_RANGE',
  transactionId: 't1',
  date: '2026-11-03',
  amount: '142.1000',
  payeeName: 'VOLTA PIONEER',
  accountName: 'Checking',
  choices: [
    {
      billId: 'b1',
      billName: 'VOLTA',
      dueDate: '2026-11-01',
      low: '60.0000',
      high: '80.0000',
      amountVaries: true,
    },
  ],
};

const SHARED: BillAsk = {
  ...RANGE,
  id: 'q2',
  reason: 'SEVERAL_BILLS',
  amount: '65.0000',
  choices: [
    { ...RANGE.choices[0], low: '65.0000', high: '65.0000' },
    { ...RANGE.choices[0], billId: 'b2', billName: 'VOLTA Gas', low: '65.0000', high: '65.0000' },
  ],
};

const NO_DATE: BillAsk = {
  ...RANGE,
  id: 'q3',
  reason: 'NO_DATE',
  amount: '65.0000',
  choices: [{ ...RANGE.choices[0], dueDate: null }],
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
class Host {
  readonly asks = signal<BillAsk[]>([RANGE, SHARED, NO_DATE]);
  readonly canAnswer = signal(true);
  readonly answers: BillAnswer[] = [];
}

async function render() {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

const buttons = (el: HTMLElement, item: number) =>
  Array.from(el.querySelectorAll('li')[item].querySelectorAll('button')).map((one) =>
    one.textContent?.trim(),
  );

describe('BillQuestionListComponent (#163)', () => {
  it('says the bill, the amount and the range in a line each', async () => {
    const fixture = await render();
    const first = (fixture.nativeElement as HTMLElement).querySelectorAll('li')[0];

    expect(first.textContent).toContain('VOLTA: $142.10 on Nov 3, 2026');
    expect(first.textContent).toContain('Usually $60.00–$80.00. Is it this bill?');
  });

  it('offers Mark paid and Not this bill; for a shared name, Mark paid opens one per bill', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    expect(buttons(el, 0)).toEqual(['Mark paid', 'Not this bill']);
    // Two answers at most, as every Needs you item (the shared inbox item).
    expect(buttons(el, 1)).toEqual(['Mark paid', 'Not this bill']);
    expect(el.querySelectorAll('li')[1].textContent).toContain('It matches VOLTA and VOLTA Gas.');

    (el.querySelectorAll('li')[1].querySelectorAll('button')[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(buttons(el, 1)).toEqual([
      'Mark paid',
      'Not this bill',
      'Mark VOLTA paid',
      'Mark VOLTA Gas paid',
    ]);
  });

  it('offers only Not this bill when there is no date to mark', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    expect(buttons(el, 2)).toEqual(['Not this bill']);
    expect(el.querySelectorAll('li')[2].textContent).toContain('No unpaid VOLTA bill near then.');
  });

  it('answers with the choice tapped, or none for Not this bill', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const host = fixture.componentInstance;

    // One bill: Mark paid answers at once. Several: Mark paid opens them, and one is tapped.
    (el.querySelectorAll('li')[0].querySelectorAll('button')[0] as HTMLButtonElement).click();
    (el.querySelectorAll('li')[1].querySelectorAll('button')[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    (el.querySelectorAll('li')[1].querySelectorAll('button')[3] as HTMLButtonElement).click();
    (el.querySelectorAll('li')[0].querySelectorAll('button')[1] as HTMLButtonElement).click();

    expect(host.answers[0].ask).toBe(RANGE);
    expect(host.answers[0].choice).not.toBeNull();
    expect(host.answers[1].choice?.billId).toBe('b2');
    expect(host.answers[2]).toEqual({ ask: RANGE, choice: null });
  });

  it('gives a viewer the questions and no answers', async () => {
    const fixture = await render();
    fixture.componentInstance.canAnswer.set(false);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelectorAll('button')).toHaveLength(0);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('VOLTA');
  });
});

describe('sameNames', () => {
  const volta: StatementNameDraft = { matchText: 'VOLTA', matchKind: 'CONTAINS', accountId: null };

  it('ignores case, spaces and order', () => {
    expect(sameNames([volta], [{ ...volta, matchText: ' volta ' }])).toBe(true);
    expect(
      sameNames([volta, { ...volta, matchText: 'b' }], [{ ...volta, matchText: 'B' }, volta]),
    ).toBe(true);
  });

  it('sees a kind, an account or a count that changed', () => {
    expect(sameNames([volta], [{ ...volta, matchKind: 'EXACT' }])).toBe(false);
    expect(sameNames([volta], [{ ...volta, accountId: 'a1' }])).toBe(false);
    expect(sameNames([volta], [])).toBe(false);
  });
});

describe('BillMatchesStore', () => {
  let http: HttpTestingController;
  let store: BillMatchesStore;

  const INBOX: BillMatchInbox = {
    marked: [
      {
        id: 'm1',
        transactionId: 't9',
        billId: 'b1',
        billName: 'VOLTA',
        dueDate: '2026-11-01',
        date: '2026-11-03',
        amount: '65.0000',
        accountName: 'Checking',
      },
    ],
    asks: [RANGE],
    asksTotal: 1,
    currency: 'USD',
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

  it('reads the inbox', async () => {
    const loading = store.load();
    http.expectOne('/api/bill-matches').flush(INBOX);
    await loading;

    expect(store.asksTotal()).toBe(1);
    expect(store.marked()).toHaveLength(1);
    expect(store.currency()).toBe('USD');
    expect(store.hasAnything()).toBe(true);
  });

  it('treats a server without the route as nothing to say', async () => {
    const loading = store.load();
    http
      .expectOne('/api/bill-matches')
      .flush({ code: 'request-rejected', message: 'x' }, { status: 404, statusText: 'Not Found' });
    await loading;

    expect(store.asksTotal()).toBe(0);
    expect(store.loadError()).toBeNull();
  });

  it('marks paid with the choice, then reads again', async () => {
    const answering = store.markPaid(RANGE, 'b1', '2026-11-01');
    const sent = http.expectOne('/api/bill-matches/q1/mark-paid');
    expect(sent.request.body).toEqual({ billId: 'b1', dueDate: '2026-11-01' });
    sent.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush({ ...INBOX, asks: [], asksTotal: 0 });
    await answering;

    expect(store.asksTotal()).toBe(0);
  });

  it('undoes a mark and clears the reviewed ones', async () => {
    const undoing = store.undo(INBOX.marked[0]);
    http.expectOne('/api/bill-matches/m1/undo').flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush(INBOX);
    await undoing;

    const reviewing = store.reviewed();
    const sent = http.expectOne('/api/bill-matches/reviewed');
    expect(sent.request.body).toEqual({ ids: ['m1'] });
    sent.flush(null);
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/bill-matches').flush({ ...INBOX, marked: [] });
    await reviewing;

    expect(store.marked()).toHaveLength(0);
  });
});

@Component({
  imports: [StatementNamesFieldComponent],
  template: `<app-statement-names-field [(names)]="names" billName="VOLTA" currency="USD" />`,
})
class FieldHost {
  names: StatementNameDraft[] = [];
}

describe('StatementNamesFieldComponent', () => {
  it('shows one text box first, the rest behind More options, and edits the list', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(FieldHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    const box = el.querySelector<HTMLInputElement>('input[type=text]')!;
    expect(el.querySelector('label')?.textContent).toContain('How it shows on your statement');
    expect(box.placeholder).toBe('For example, VOLTA');
    expect(el.querySelector('summary')?.textContent).toContain('More options');

    box.value = 'VOLTA PIONEER';
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(fixture.componentInstance.names).toEqual([
      { matchText: 'VOLTA PIONEER', matchKind: 'CONTAINS', accountId: null },
    ]);
    TestBed.inject(HttpTestingController).match(() => true);
  });
});
