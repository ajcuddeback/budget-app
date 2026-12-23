import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { apiErrorInterceptor } from '../../core/http.interceptors';
import { apiError, settle } from '../../testing/helpers';
import { receiveRequest } from '../bills/components/paycheck-dialog.component';
import { buildPaidRecord } from '../bills/data/bill-patch';
import { buildLogPayment } from '../debt/data/debt-patch';
import { buildContribution } from '../goals/data/goal-patch';
import { leg, legsOf } from './data/bank-legs';
import { BankLeg, BankRowCandidate } from './data/bank.models';
import { BankRowOfferComponent } from './pages/bank-row-offer.component';

const LINKED = { id: 'a1', name: 'Checking', bank: { openQuestions: 0 } };
const PLAIN = { id: 'a2', name: 'Cash' };

const row = (id: string, amount = '-120.0000'): BankRowCandidate => ({
  token: `token-${id}`,
  transactionId: id,
  date: '2026-08-18',
  amount,
  currency: 'USD',
  payeeName: `Payee ${id}`,
  note: null,
});

describe('bank legs', () => {
  it('signs by direction, and notes which account is linked', () => {
    const out = leg(LINKED, 'out', '120', '2026-08-20');
    expect(out).toMatchObject({ amount: '-120', linked: true });
    expect(legsOf(out, leg(PLAIN, 'in', '120', '2026-08-20'))).toHaveLength(2);
    expect(legsOf(leg(PLAIN, 'out', '120', '2026-08-20'))).toMatchObject([{ linked: false }]);
  });

  it.each(['', '0', '-5', 'ten'])('has no leg for the amount %j', (amount) => {
    expect(leg(LINKED, 'out', amount, '2026-08-20')).toBeNull();
    expect(legsOf(leg(LINKED, 'out', amount, '2026-08-20'))).toEqual([]);
  });
});

describe('requests that use the bank’s row', () => {
  it('send the token and record nothing beside it', () => {
    expect(
      buildPaidRecord({
        dueDate: '2026-08-20',
        actualAmount: '120',
        paidDate: '2026-08-20',
        paidFromAccountId: 'a1',
        bankMatchToken: 't',
      }),
    ).toMatchObject({ bankMatchToken: 't', actualAmount: '120', paidFromAccountId: 'a1' });
    expect(
      receiveRequest({ receivedAmount: '2620', deposit: { kind: 'bank', token: 't' } }),
    ).toEqual({ receivedAmount: '2620', bankMatchToken: 't', requireDeposit: true });
    const debt = buildLogPayment({
      paidDate: '2026-08-20',
      amount: '45',
      paidFromAccountId: 'a1',
      transactionId: '',
      note: '',
      bankMatchToken: 't',
    });
    expect(debt.bankMatchToken).toBe('t');
    expect(debt.recordTransaction).toBeUndefined();
    expect(
      buildContribution(
        {
          amount: '50',
          date: '2026-08-20',
          note: '',
          fromAccountId: 'a1',
          bankMatchTokens: ['t', 'u'],
        },
        'in',
      ).bankMatchTokens,
    ).toEqual(['t', 'u']);
  });
});

describe('a declined bank row', () => {
  it('is said on each request, and only then', () => {
    const paid = {
      dueDate: '2026-08-20',
      actualAmount: '120',
      paidDate: '2026-08-20',
      paidFromAccountId: 'a1',
    };
    expect(buildPaidRecord({ ...paid, bankRowsDeclined: true }).bankRowsDeclined).toBe(true);
    expect('bankRowsDeclined' in buildPaidRecord(paid)).toBe(false);
    expect(
      receiveRequest({ receivedAmount: '1', deposit: { kind: 'record', bankRowsDeclined: true } }),
    ).toMatchObject({ recordDeposit: true, bankRowsDeclined: true });
    const payment = {
      paidDate: '2026-08-20',
      amount: '45',
      paidFromAccountId: 'a1',
      transactionId: '',
      note: '',
    };
    expect(buildLogPayment({ ...payment, bankRowsDeclined: true }).bankRowsDeclined).toBe(true);
    const goal = { amount: '5', date: '2026-08-20', note: '', fromAccountId: 'a1' };
    expect(buildContribution({ ...goal, bankRowsDeclined: true }, 'in').bankRowsDeclined).toBe(
      true,
    );
  });
});

describe('Use the bank’s row', () => {
  function render(legs: BankLeg[]) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([apiErrorInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    const fixture = TestBed.createComponent(BankRowOfferComponent);
    let tokens: readonly string[] = [];
    let looking = false;
    let declined = false;
    fixture.componentInstance.declined.subscribe((value) => (declined = value));
    fixture.componentInstance.tokens.subscribe((value) => (tokens = value));
    fixture.componentInstance.looking.subscribe((value) => (looking = value));
    fixture.componentRef.setInput('legs', legs);
    return {
      fixture,
      http: TestBed.inject(HttpTestingController),
      root: fixture.nativeElement as HTMLElement,
      tokens: () => tokens,
      looking: () => looking,
      declined: () => declined,
    };
  }
  const two = legsOf(
    leg(LINKED, 'out', '120', '2026-08-20'),
    leg(PLAIN, 'in', '120', '2026-08-20'),
  );
  const answer = (first: BankRowCandidate[], second: BankRowCandidate[]) => ({
    legs: [
      { accountId: 'a1', candidates: first },
      { accountId: 'a2', candidates: second },
    ],
  });

  it('preselects the closest row, holds Save while asking, and can record a new one', async () => {
    const made = render(two);
    await settle(made.fixture);
    expect(made.looking()).toBe(true);
    const request = made.http.expectOne('/api/bank-candidates');
    expect(request.request.body).toEqual({
      legs: [
        { accountId: 'a1', amount: '-120', date: '2026-08-20' },
        { accountId: 'a2', amount: '120', date: '2026-08-20' },
      ],
    });
    request.flush(answer([row('t1'), row('t2')], []));
    await settle(made.fixture);
    expect(made.looking()).toBe(false);
    expect(made.tokens()).toEqual(['token-t1']);
    expect(made.root.textContent).toContain('Record a new one');

    expect(made.declined()).toBe(false);
    const radios = made.root.querySelectorAll<HTMLInputElement>('input[type="radio"]');
    radios[radios.length - 1].click();
    await settle(made.fixture);
    expect(made.tokens()).toEqual([]);
    expect(made.declined()).toBe(true);
  });

  const unlinked = legsOf(leg(PLAIN, 'out', '120', '2026-08-20'));
  const connections = (total: number) => ({ content: [], totalElements: total });

  it('asks for an unlinked account too while the household has a connection', async () => {
    const made = render(unlinked);
    await settle(made.fixture);
    // Nothing is held until there is known to be something to ask.
    expect(made.looking()).toBe(false);
    made.http.expectOne((r) => r.url === '/api/bank-connections').flush(connections(1));
    await settle(made.fixture);
    made.http.expectOne('/api/bank-candidates').flush({
      legs: [{ accountId: 'a2', candidates: [row('t9')] }],
    });
    await settle(made.fixture);
    expect(made.tokens()).toEqual(['token-t9']);
  });

  it.each([
    ['no connection', 200],
    ['an older server', 404],
  ])('asks for no rows with %s', async (_, status) => {
    const made = render(unlinked);
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(connections(0), { status, statusText: 'x' });
    await settle(made.fixture);
    made.http.expectNone('/api/bank-candidates');
    expect(made.looking()).toBe(false);
    expect(made.root.querySelector('fieldset')).toBeNull();
  });

  it('never offers one row to two legs', async () => {
    const made = render(two);
    await settle(made.fixture);
    made.http.expectOne('/api/bank-candidates').flush(answer([row('t1')], [row('t1')]));
    await settle(made.fixture);
    expect(made.tokens()).toEqual(['token-t1']);
    expect(made.root.querySelectorAll('fieldset')).toHaveLength(1);
  });

  it('shows nothing on an older server, and asks again when an offer has gone stale', async () => {
    const made = render(two);
    await settle(made.fixture);
    made.http
      .expectOne('/api/bank-candidates')
      .flush({ code: 'request-rejected' }, { status: 404, statusText: 'Not Found' });
    await settle(made.fixture);
    expect(made.root.querySelector('fieldset')).toBeNull();
    expect(made.looking()).toBe(false);
    // Nothing was shown, so nothing was declined.
    expect(made.declined()).toBe(false);

    made.fixture.componentRef.setInput('error', apiError(409, 'bank-match-stale'));
    made.fixture.detectChanges();
    await new Promise((resolve) => setTimeout(resolve, 350));
    made.http.expectOne('/api/bank-candidates').flush(answer([row('t3')], []));
    await settle(made.fixture);
    expect(made.tokens()).toEqual(['token-t3']);
  });
});
