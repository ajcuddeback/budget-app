import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import {
  PlanCandidates,
  billChoiceKey,
  buildAttach,
  hasCandidates,
  suggestedKey,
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
  it('opens on the suggested candidate and on nothing when none is suggested', () => {
    expect(suggestedKey(CANDIDATES)).toBe(billChoiceKey(CANDIDATES.bills[1]));
    const unsuggested = {
      ...CANDIDATES,
      bills: CANDIDATES.bills.map((b) => ({ ...b, suggested: false })),
    };
    expect(suggestedKey(unsuggested)).toBe('');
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

  it('builds nothing for a key the server did not list', () => {
    expect(buildAttach(CANDIDATES, 'bill|other|2026-01-01', false)).toBeNull();
  });
});

describe('PlanLinkService', () => {
  let http: HttpTestingController;
  let service: PlanLinkService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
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

  it('detaches with a DELETE', () => {
    service.detach('t1').subscribe();
    const request = http.expectOne('/api/transactions/t1/plan-link');
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});
