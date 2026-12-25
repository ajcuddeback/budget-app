import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { apiErrorInterceptor } from '../../core/http.interceptors';
import { OWNER, OWNER_MEMBERSHIP, buttonNamed, fakeAuth, settle } from '../../testing/helpers';
import { HomeBankLinesComponent } from './components/home-bank-lines.component';
import { BankPairOverview, BankPairRow, NO_PAIRS } from './data/bank-pairs.models';
import { page } from './bank-testing';
import { BankQuestionsPage } from './pages/questions.page';

@Component({ template: '' })
class Blank {}

const as = (role: 'OWNER' | 'MEMBER' | 'VIEWER') => ({
  ...OWNER,
  household: { ...OWNER_MEMBERSHIP, role },
});

const row = (over: Partial<BankPairRow>): BankPairRow => ({
  transactionId: 'r',
  accountId: 'a',
  accountName: 'Checking',
  date: '2026-11-03',
  amount: '-500.0000',
  currency: 'USD',
  payeeName: null,
  note: null,
  ...over,
});

const CREDIT = row({
  transactionId: 'credit',
  accountName: 'Amex',
  amount: '500.0000',
  date: '2026-11-05',
});
const CHECKING = row({ transactionId: 'checking', accountName: 'Checking' });
const SAVINGS = row({ transactionId: 'savings', accountName: 'Savings', date: '2026-11-04' });

const OVERVIEW: BankPairOverview = {
  paired: [
    {
      id: 'p1',
      transferGroupId: 'g1',
      amount: '500.0000',
      currency: 'USD',
      cardPayment: true,
      from: CHECKING,
      to: CREDIT,
      createdAt: '2026-11-05T10:00:00Z',
    },
  ],
  questions: [{ row: CREDIT, candidates: [SAVINGS, CHECKING] }],
  waiting: [
    {
      row: row({ transactionId: 'ask', accountName: 'Amex', amount: '90.0000' }),
      state: 'ASK',
      askFrom: '2026-11-09',
    },
    {
      row: row({ transactionId: 'wait', accountName: 'Amex', amount: '40.0000' }),
      state: 'WAITING',
      askFrom: '2026-11-11',
    },
  ],
};

function setup<T>(component: Type<T>, role: 'OWNER' | 'MEMBER' | 'VIEWER' = 'MEMBER') {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([apiErrorInterceptor])),
      provideHttpClientTesting(),
      provideRouter([{ path: '**', component: Blank }]),
      { provide: AuthService, useValue: fakeAuth(as(role)) },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(component);
  return { fixture, http, root: fixture.nativeElement as HTMLElement };
}

async function needsYou(role: 'MEMBER' | 'VIEWER', overview: BankPairOverview = OVERVIEW) {
  const made = setup(BankQuestionsPage, role);
  await settle(made.fixture);
  made.http.expectOne((r) => r.url === '/api/bank-matches').flush(page([]));
  made.http.expectOne('/api/bank-pairs').flush(overview);
  await settle(made.fixture);
  return made;
}

const text = (root: HTMLElement) => root.textContent?.replace(/\s+/g, ' ') ?? '';

describe('Needs you: matched from your bank', () => {
  it('lists what was matched in one line each, with Undo', async () => {
    const { fixture, http, root } = await needsYou('MEMBER');
    expect(text(root)).toContain('Matched from your bank');
    expect(text(root)).toContain('Paired the $500.00 card payment from Checking');
    buttonNamed(root, 'Undo').click();
    const undo = http.expectOne('/api/bank-pairs/p1/undo');
    expect(undo.request.method).toBe('POST');
    expect(undo.request.headers.has('Idempotency-Key')).toBe(true);
    undo.flush(null);
    await settle(fixture);
    http.expectOne('/api/bank-pairs').flush({ ...OVERVIEW, paired: [] });
    await settle(fixture);
    expect(text(root)).toContain('Undone. Both are back as they were.');
    expect(text(root)).not.toContain('Matched from your bank');
  });

  it('shows nothing to match as the empty inbox', async () => {
    const { root } = await needsYou('MEMBER', NO_PAIRS);
    expect(text(root)).toContain('Nothing needs an answer.');
  });
});

describe('Needs you: which account paid this?', () => {
  it('asks with two answers and opens the accounts only when asked', async () => {
    const { fixture, http, root } = await needsYou('MEMBER');
    expect(text(root)).toContain('Which account paid this?');
    expect(text(root)).toContain('$500.00 into Amex');
    expect(root.textContent).not.toContain('Savings ·');

    buttonNamed(root, 'Choose the account').click();
    await settle(fixture);
    buttonNamed(root, 'Savings ·').click();
    const request = http.expectOne('/api/bank-pairs/rows/credit/answer');
    expect(request.request.body).toEqual({ answer: 'PAIR', withTransactionId: 'savings' });
    request.flush({ answer: 'PAIR', transferGroupId: 'g2' });
    await settle(fixture);
    http.expectOne('/api/bank-pairs').flush({ ...OVERVIEW, questions: [] });
    await settle(fixture);
    expect(text(root)).toContain('Paired.');
    expect(text(root)).not.toContain('Which account paid this?');
  });

  it('remembers None of these', async () => {
    const { fixture, http, root } = await needsYou('MEMBER');
    buttonNamed(root, 'None of these').click();
    const request = http.expectOne('/api/bank-pairs/rows/credit/answer');
    expect(request.request.body).toEqual({ answer: 'NONE', withTransactionId: null });
    request.flush({ answer: 'NONE', transferGroupId: null });
    await settle(fixture);
    http.expectOne('/api/bank-pairs').flush(OVERVIEW);
    await settle(fixture);
    expect(text(root)).toContain("We won't ask about that one again.");
  });

  it('says a stale question in words and reads the list again', async () => {
    const { fixture, http, root } = await needsYou('MEMBER');
    buttonNamed(root, 'None of these').click();
    http
      .expectOne('/api/bank-pairs/rows/credit/answer')
      .flush({ code: 'bank-pair-stale' }, { status: 409, statusText: 'Conflict' });
    await settle(fixture);
    http.expectOne('/api/bank-pairs').flush(OVERVIEW);
    await settle(fixture);
    expect(text(root)).toContain('That changed since you looked.');
  });

  it('asks about a card payment nobody matched, and marks it from outside', async () => {
    const { fixture, http, root } = await needsYou('MEMBER');
    expect(text(root)).toContain("Paid from an account Budget Owl doesn't track?");
    expect(text(root)).not.toContain('$40.00');
    buttonNamed(root, 'Yes, mark it').click();
    const request = http.expectOne('/api/bank-pairs/rows/ask/answer');
    expect(request.request.body).toEqual({ answer: 'OUTSIDE', withTransactionId: null });
    request.flush({ answer: 'OUTSIDE', transferGroupId: null });
    await settle(fixture);
    http.expectOne('/api/bank-pairs').flush(OVERVIEW);
    await settle(fixture);
    expect(text(root)).toContain('Marked as paid from outside. Card charges stay unpaid.');
  });

  it('gives a viewer the questions and no buttons', async () => {
    const { root } = await needsYou('VIEWER');
    expect(text(root)).toContain('Which account paid this?');
    expect(root.querySelectorAll('button').length).toBe(0);
  });
});

describe('Home bank lines', () => {
  async function home(role: 'MEMBER' | 'VIEWER', overview: BankPairOverview = OVERVIEW) {
    const made = setup(HomeBankLinesComponent, role);
    await settle(made.fixture);
    made.http.expectNone((r) => r.url === '/api/bank-matches');
    made.http.expectOne('/api/bank-pairs').flush(overview);
    await settle(made.fixture);
    return made;
  }

  it('says once what was matched, and leaves the count of questions to the check-in card', async () => {
    const { root } = await home('MEMBER', OVERVIEW);
    expect(text(root)).toContain('Budget Owl matched 1 thing from your bank');
    expect(text(root)).not.toContain('need');
    expect(root.querySelectorAll('a').length).toBe(1);
    expect(root.querySelector('a')?.getAttribute('href')).toBe('/bank-connections/questions');
  });

  it('hides the matched line for every pair it counted', async () => {
    const { fixture, http, root } = await home('MEMBER');
    buttonNamed(root, 'Hide').click();
    const request = http.expectOne('/api/bank-pairs/dismiss');
    expect(request.request.body).toEqual({ ids: ['p1'] });
    request.flush(null);
    await settle(fixture);
    http.expectOne('/api/bank-pairs').flush({ ...OVERVIEW, paired: [] });
    await settle(fixture);
    expect(text(root)).not.toContain('matched');
  });

  it('gives a viewer nothing to hide, and draws nothing with nothing to say', async () => {
    const viewer = await home('VIEWER');
    expect(viewer.root.querySelectorAll('button').length).toBe(0);
    TestBed.resetTestingModule();
    const quiet = await home('MEMBER', NO_PAIRS);
    expect(text(quiet.root).trim()).toBe('');
  });

  it('stays quiet on a server without bank connections', async () => {
    const made = setup(HomeBankLinesComponent, 'MEMBER');
    await settle(made.fixture);
    made.http
      .expectOne('/api/bank-pairs')
      .flush({ code: 'not-found' }, { status: 404, statusText: 'Not Found' });
    await settle(made.fixture);
    expect(text(made.root).trim()).toBe('');
  });
});
