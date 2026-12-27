import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable } from 'rxjs';
import { AccountsService } from '../features/accounts/data/accounts.service';
import { CardsService } from '../features/accounts/data/cards.service';
import { AssetsService } from '../features/assets/data/assets.service';
import { MetalHistoryService } from '../features/assets/data/metal-history.service';
import { BillsService } from '../features/bills/data/bills.service';
import { IncomeService } from '../features/bills/data/income.service';
import { StatementNamesService } from '../features/bills/data/statement-names';
import { CheckInService } from '../features/check-in/data/check-in.service';
import { DebtsService } from '../features/debt/data/debts.service';
import { EnvelopesService } from '../features/envelopes/data/envelopes.service';
import { GoalsService } from '../features/goals/data/goals.service';
import { TransactionsService } from '../features/transactions/data/transactions.service';
import { TransfersService } from '../features/transactions/data/transfers.service';
import { IDEMPOTENCY_KEY_HEADER } from './idempotent-writes';

const body = {} as never;

/**
 * The 16 calls ADR-0063 annotates `@Idempotent`: each sends a key. If a call is added to the
 * ADR's table it is added here; and a call that is not in the table must not appear here.
 */
const covered: [string, string, string, () => Observable<unknown>][] = [
  [
    'transactions',
    'POST',
    '/api/transactions',
    () => TestBed.inject(TransactionsService).create(body),
  ],
  ['transfers', 'POST', '/api/transfers', () => TestBed.inject(TransfersService).create(body)],
  [
    'envelope entries',
    'POST',
    '/api/envelopes/e/entries',
    () => TestBed.inject(EnvelopesService).logEntry('e', body),
  ],
  [
    'goal contributions',
    'POST',
    '/api/goals/g/contributions',
    () => TestBed.inject(GoalsService).contribute('g', body),
  ],
  [
    'paychecks',
    'PUT',
    '/api/income/i/paychecks/2026-12-05',
    () => TestBed.inject(IncomeService).receive('i', '2026-12-05', body),
  ],
  [
    'bill occurrences',
    'PUT',
    '/api/bills/b/occurrences/2026-12-05',
    () => TestBed.inject(BillsService).record('b', '2026-12-05', body),
  ],
  [
    'debt payments',
    'POST',
    '/api/debts/d/payments',
    () => TestBed.inject(DebtsService).logPayment('d', body),
  ],
  [
    'card payment (Pay from)',
    'POST',
    '/api/accounts/a/card-payments',
    () => TestBed.inject(CardsService).pay('a', body),
  ],
  [
    'card payments (lump sum)',
    'POST',
    '/api/card-payments',
    () => TestBed.inject(CardsService).payCards(body),
  ],
  [
    'card charges',
    'POST',
    '/api/accounts/a/card-charges',
    () => TestBed.inject(CardsService).charge('a', body),
  ],
  ['assets', 'POST', '/api/assets', () => TestBed.inject(AssetsService).create(body)],
  [
    'metal entries',
    'POST',
    '/api/assets/a/metal-entries',
    () => TestBed.inject(MetalHistoryService).add('a', body),
  ],
  ['sale', 'POST', '/api/assets/a/sale', () => TestBed.inject(AssetsService).sell('a', body)],
  [
    'past balances',
    'POST',
    '/api/debts/d/past-balances',
    () => TestBed.inject(DebtsService).addPastBalance('d', body),
  ],
  ['accounts', 'POST', '/api/accounts', () => TestBed.inject(AccountsService).create(body)],
  ['debts', 'POST', '/api/debts', () => TestBed.inject(DebtsService).create(body)],
  [
    'card to plan',
    'POST',
    '/api/accounts/a/debt',
    () => TestBed.inject(CardsService).addToPlan('a', body),
  ],
  [
    'card payment from a row (Needs you)',
    'POST',
    '/api/card-payments/from-row/t',
    () =>
      TestBed.inject(StatementNamesService).payCardFromRow({ transactionId: 't' } as never, 'c'),
  ],
  [
    'another payment (Needs you claim No)',
    'POST',
    '/api/bill-matches/claims/o/no',
    () => TestBed.inject(StatementNamesService).claimNo({ occurrenceId: 'o' } as never),
  ],
  [
    "the bank's held payment (Needs you Record it)",
    'POST',
    '/api/bill-matches/held/o/record',
    () => TestBed.inject(StatementNamesService).recordHeld({ occurrenceId: 'o' } as never),
  ],
  [
    'check-in complete',
    'POST',
    '/api/check-ins/2026-W49/complete',
    () => TestBed.inject(CheckInService).complete('2026-W49', 1, 'x'),
  ],
];

describe('money-recording calls (ADR-0063)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it.each(covered)('%s sends an Idempotency-Key', (_name, method, url, call) => {
    call().subscribe({ error: () => undefined });

    const request = http.expectOne(url);
    expect(request.request.method).toBe(method);
    expect(request.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toMatch(/^[A-Za-z0-9_-]{8,128}$/);
    request.flush({});
  });

  it.each(covered)(
    '%s sends the same key when the same action is sent again',
    (_n, _m, url, call) => {
      call().subscribe({ error: () => undefined });
      const first = http.expectOne(url);
      const firstKey = first.request.headers.get(IDEMPOTENCY_KEY_HEADER);
      first.flush({ code: 'internal-error' }, { status: 503, statusText: 'unavailable' });

      call().subscribe({ error: () => undefined });
      const again = http.expectOne(url);

      expect(again.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBe(firstKey);
      again.flush({});
    },
  );

  it('does not put a key on a write that moves no money', () => {
    TestBed.inject(TransactionsService).update('t', { version: 1 }).subscribe();

    const request = http.expectOne('/api/transactions/t');
    expect(request.request.headers.has(IDEMPOTENCY_KEY_HEADER)).toBe(false);
    request.flush({});
  });
});
