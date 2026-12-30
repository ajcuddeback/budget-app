import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../../core/auth.service';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import {
  PlanCandidates,
  billChoiceKey,
  buildAttach,
  nearestBillDates,
  otherBillDates,
  hasCandidates,
  incomeChoiceKey,
  suggestedCandidate,
  suggestedByKey,
  suggestedRow,
} from './plan-link.models';
import { PlanLinkService } from './plan-link.service';

const CANDIDATES: PlanCandidates = {
  transactionId: 't1',
  kind: 'BILL',
  reason: null,
  currency: 'GBP',
  bills: [
    {
      billId: 'b1',
      billName: 'Water',
      dueDate: '2026-11-10',
      expectedAmount: '40.0000',
      tolerance: null,
      overdue: false,
      amountMatches: false,
      suggested: false,
      suggestedBy: null,
      debtId: null,
      debtName: null,
      debtPrompt: false,
    },
    {
      billId: 'b2',
      billName: 'Rent',
      dueDate: '2026-12-01',
      expectedAmount: '900.0000',
      tolerance: null,
      overdue: false,
      amountMatches: true,
      suggested: true,
      suggestedBy: 'RULE_MATCH',
      debtId: null,
      debtName: null,
      debtPrompt: false,
    },
  ],
  income: [],
  truncated: false,
};

describe('plan-link models', () => {
  it('says why something was suggested, and nothing for a reason it does not know', () => {
    expect(suggestedByKey('RULE_MATCH')).toBe('planLink.suggestedRule');
    expect(suggestedByKey('NAME_MATCH')).toBe('planLink.suggestedName');
    expect(suggestedByKey(null)).toBeNull();
    expect(suggestedByKey(undefined)).toBeNull();
    expect(suggestedByKey('AMOUNT_MATCH' as never)).toBeNull();
  });

  it('asks only when there is something to choose from', () => {
    expect(hasCandidates(null)).toBe(false);
    expect(hasCandidates({ ...CANDIDATES, kind: 'NONE', reason: 'TRANSFER' })).toBe(false);
    expect(hasCandidates({ ...CANDIDATES, bills: [] })).toBe(false);
    expect(hasCandidates(CANDIDATES)).toBe(true);
  });

  it('builds the request from the listed candidate, adding the rule only when asked', () => {
    const key = billChoiceKey(CANDIDATES.bills[0]);
    expect(buildAttach(CANDIDATES, key, false)).toEqual({ billId: 'b1', dueDate: '2026-11-10' });
    expect(buildAttach(CANDIDATES, key, true)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      rememberRule: true,
    });
  });

  it('sends recordDebtPayment only for a bill that asked the debt question', () => {
    const debt = {
      ...CANDIDATES,
      bills: [{ ...CANDIDATES.bills[0], debtPrompt: true, debtId: 'd1', debtName: 'Loan' }],
    };
    const key = billChoiceKey(debt.bills[0]);
    expect(buildAttach(debt, key, false, true)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      recordDebtPayment: true,
    });
    expect(buildAttach(CANDIDATES, billChoiceKey(CANDIDATES.bills[0]), false, true)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
    });
  });

  it('says no to the debt out loud, since absent now pays the loan down when certain', () => {
    const debt = {
      ...CANDIDATES,
      bills: [{ ...CANDIDATES.bills[0], debtPrompt: true, debtId: 'd1', debtName: 'Loan' }],
    };
    expect(buildAttach(debt, billChoiceKey(debt.bills[0]), false, false)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      recordDebtPayment: false,
    });
  });

  it('says a second payment out loud when the box is ticked past "already logged"', () => {
    const logged = {
      ...CANDIDATES,
      bills: [
        {
          ...CANDIDATES.bills[0],
          debtPrompt: true,
          debtId: 'd1',
          debtName: 'Loan',
          existingPayment: { amount: '852.4000', date: '2026-12-25' },
        },
      ],
    };
    const key = billChoiceKey(logged.bills[0]);
    expect(buildAttach(logged, key, false, true)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      recordDebtPayment: true,
      secondDebtPayment: true,
    });
    expect(buildAttach(logged, key, false, false)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      recordDebtPayment: false,
    });
  });

  it('sends no second payment past a payment that only may be this one, so the server asks', () => {
    const asked = {
      ...CANDIDATES,
      bills: [
        {
          ...CANDIDATES.bills[0],
          debtPrompt: true,
          debtId: 'd1',
          debtName: 'Loan',
          existingPayment: { amount: '300.0000', date: '2026-12-24', mayBe: true },
        },
      ],
    };
    expect(buildAttach(asked, billChoiceKey(asked.bills[0]), false, true)).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      recordDebtPayment: true,
    });
  });

  it('offers each bill on its date nearest the payment, the rest behind another date', () => {
    const bill = (billId: string, dueDate: string) => ({
      ...CANDIDATES.bills[0],
      billId,
      billName: billId,
      dueDate,
    });
    // The server's order: nearest the Dec 25 payment first, the earlier of two as near.
    const listed = [
      bill('autofin', '2026-12-24'),
      bill('rent', '2027-01-01'),
      bill('autofin', '2027-01-07'),
      bill('autofin', '2027-01-21'),
    ];
    expect(nearestBillDates(listed).map((one) => `${one.billId} ${one.dueDate}`)).toEqual([
      'autofin 2026-12-24',
      'rent 2027-01-01',
    ]);
    expect(otherBillDates(listed).map((one) => one.dueDate)).toEqual(['2027-01-07', '2027-01-21']);
  });

  it('builds nothing for a key the server did not list', () => {
    expect(buildAttach(CANDIDATES, 'bill|other|2026-01-01', false)).toBeNull();
  });
});

describe('PlanLinkService', () => {
  let http: HttpTestingController;
  let service: PlanLinkService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([apiErrorInterceptor])),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: { sessionEnded: vi.fn(), membership: () => ({ baseCurrency: 'GBP' }) },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PlanLinkService);
  });

  afterEach(() => http.verify());

  it('reads candidates, with the id encoded and no household anywhere', () => {
    service.candidates('t 1').subscribe();
    const request = http.expectOne('/api/transactions/t%201/plan-candidates');
    expect(request.request.method).toBe('GET');
    request.flush(CANDIDATES);
  });

  it('attaches with an idempotency key and sends exactly the request', () => {
    service.attach('t1', { billId: 'b1', dueDate: '2026-11-10', rememberRule: true }).subscribe();
    const request = http.expectOne('/api/transactions/t1/plan-link');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.has('Idempotency-Key')).toBe(true);
    expect(request.request.body).toEqual({
      billId: 'b1',
      dueDate: '2026-11-10',
      rememberRule: true,
    });
    request.flush({});
  });

  it('reads the bill-side candidates with the account only when chosen', () => {
    service.billTransactions('b1', '2026-11-10').subscribe();
    http.expectOne('/api/bills/b1/occurrences/2026-11-10/transaction-candidates').flush({});
    service.billTransactions('b1', '2026-11-10', 'a1').subscribe();
    const request = http.expectOne(
      '/api/bills/b1/occurrences/2026-11-10/transaction-candidates?accountId=a1',
    );
    request.flush({});
  });

  it("asks for the form's list with only the parameters that are set", () => {
    service
      .formCandidates({
        date: '2026-11-11',
        direction: 'OUT',
        amount: '42.50',
        accountId: 'a1',
        payeeName: '',
        currency: 'GBP',
      })
      .subscribe();
    const request = http.expectOne((one) => one.url === '/api/plan-candidates');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.keys().sort()).toEqual([
      'accountId',
      'amount',
      'currency',
      'date',
      'direction',
    ]);
    expect(request.request.params.get('direction')).toBe('OUT');
    request.flush({});
  });

  const PAYCHECK = { incomeSourceId: 'i 1', payDate: '2026-11-11' };

  it("lists deposits from the paycheck's own candidates, for the source's account", () => {
    let seen: string[] = [];
    service.deposits(PAYCHECK, 'a1').subscribe((rows) => (seen = rows.map((row) => row.id)));
    const request = http.expectOne(
      (one) => one.url === '/api/income/i%201/paychecks/2026-11-11/deposit-candidates',
    );
    expect(request.request.params.get('accountId')).toBe('a1');
    request.flush({
      currency: 'GBP',
      transactions: [{ id: 'd1', suggestedBy: 'RULE_MATCH' }, { id: 'd2' }],
      truncated: false,
      debtPrompt: false,
      existingPayment: null,
    });
    expect(seen).toEqual(['d1', 'd2']);
  });

  it('reads the ledger in a 14 day window only when the server is a release behind', () => {
    let seen: { id: string; daysFromDue: number; suggestedBy?: unknown }[] = [];
    service.deposits(PAYCHECK).subscribe((rows) => (seen = rows));
    http
      .expectOne((one) => one.url.endsWith('/deposit-candidates'))
      .flush({ code: 'request-rejected' }, { status: 404, statusText: 'Not Found' });
    const request = http.expectOne((one) => one.url === '/api/transactions');
    expect(request.request.params.get('from')).toBe('2026-10-28');
    expect(request.request.params.get('to')).toBe('2026-11-25');
    expect(request.request.params.has('accountId')).toBe(false);
    const row = { amount: '100.0000', currency: 'GBP', transfer: false, bill: null, income: null };
    request.flush({
      content: [
        { ...row, id: 'far', date: '2026-11-20' },
        { ...row, id: 'euros', currency: 'EUR', date: '2026-11-11' },
        { ...row, id: 'near', date: '2026-11-10' },
        { ...row, id: 'out', amount: '-5.0000', date: '2026-11-11' },
        { ...row, id: 'transfer', transfer: true, date: '2026-11-11' },
        {
          ...row,
          id: 'owned',
          date: '2026-11-11',
          income: { incomeSourceId: 'i', name: 'Pay', payDate: '2026-11-11' },
        },
        {
          ...row,
          id: 'billed',
          date: '2026-11-11',
          bill: { billId: 'b', name: 'Rent', dueDate: '2026-11-01' },
        },
      ],
    });
    expect(seen.map((one) => [one.id, one.daysFromDue, one.suggestedBy])).toEqual([
      ['near', -1, null],
      ['far', 9, null],
    ]);
  });

  it('does not fall back on a 404 that is a real error', () => {
    let failed = false;
    service.deposits(PAYCHECK).subscribe({ error: () => (failed = true) });
    http
      .expectOne((one) => one.url.endsWith('/deposit-candidates'))
      .flush({ code: 'not-found' }, { status: 404, statusText: 'Not Found' });
    expect(failed).toBe(true);
  });

  it("picks the suggestion in the form's direction, or nothing", () => {
    expect(suggestedCandidate(null, 'OUT')).toBeNull();
    expect(suggestedCandidate(CANDIDATES, 'OUT')).toEqual({
      key: billChoiceKey(CANDIDATES.bills[1]),
      by: 'RULE_MATCH',
    });
    expect(suggestedCandidate(CANDIDATES, 'IN')).toBeNull();
    expect(suggestedCandidate({ ...CANDIDATES, bills: [CANDIDATES.bills[0]] }, 'OUT')).toBeNull();
    const pay = {
      incomeSourceId: 'i1',
      incomeSourceName: 'Pay',
      payDate: '2026-11-11',
      plannedAmount: '1.0000',
      amountMatches: false,
      suggested: true,
      suggestedBy: 'NAME_MATCH' as const,
    };
    expect(suggestedCandidate({ ...CANDIDATES, income: [pay] }, 'IN')).toEqual({
      key: incomeChoiceKey(pay),
      by: 'NAME_MATCH',
    });
  });

  it('offers the flagged recorded row first, and none when an older server flags nothing', () => {
    const row = {
      id: 't1',
      accountId: 'a1',
      accountName: 'Current',
      date: '2026-11-11',
      amount: '-9.9900',
      currency: 'GBP',
      payeeName: 'Netflix',
      daysFromDue: 0,
    };
    expect(suggestedRow([row, { ...row, id: 't2', suggestedBy: 'NAME_MATCH' }])?.id).toBe('t2');
    expect(suggestedRow([row, { ...row, id: 't2', suggestedBy: null }])).toBeNull();
  });

  it('detaches with a DELETE', () => {
    service.detach('t1').subscribe();
    const request = http.expectOne('/api/transactions/t1/plan-link');
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});
