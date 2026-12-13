import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import {
  PlanCandidates,
  billChoiceKey,
  buildAttach,
  hasCandidates,
  suggestedCandidate,
  suggestedKey,
} from './plan-link.models';
import { shiftDate } from './plan-link.service';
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

  it('lists deposits near a pay date: money in that nothing owns, in a 14 day window', () => {
    let seen: string[] = [];
    service.deposits('2026-11-11', 'a1').subscribe((rows) => (seen = rows.map((row) => row.id)));
    const request = http.expectOne((one) => one.url === '/api/transactions');
    expect(request.request.params.get('from')).toBe('2026-10-28');
    expect(request.request.params.get('to')).toBe('2026-11-25');
    expect(request.request.params.get('accountId')).toBe('a1');
    const row = { amount: '100.0000', transfer: false, bill: null, income: null };
    request.flush({
      content: [
        { ...row, id: 'in' },
        { ...row, id: 'out', amount: '-5.0000' },
        { ...row, id: 'transfer', transfer: true },
        {
          ...row,
          id: 'owned',
          income: { incomeSourceId: 'i', name: 'Pay', payDate: '2026-11-11' },
        },
        { ...row, id: 'billed', bill: { billId: 'b', name: 'Rent', dueDate: '2026-11-01' } },
      ],
    });
    expect(seen).toEqual(['in']);
  });

  it('shifts dates by whole days across a month and a year', () => {
    expect(shiftDate('2026-12-30', 5)).toBe('2027-01-04');
    expect(shiftDate('2026-03-01', -1)).toBe('2026-02-28');
  });

  it('picks the suggestion for the one-line hint, or nothing', () => {
    expect(suggestedCandidate(null)).toBeNull();
    expect(suggestedCandidate(CANDIDATES)).toEqual({
      key: billChoiceKey(CANDIDATES.bills[1]),
      name: 'Rent',
      date: '2026-12-01',
    });
    expect(suggestedCandidate({ ...CANDIDATES, bills: [CANDIDATES.bills[0]] })).toBeNull();
  });

  it('detaches with a DELETE', () => {
    service.detach('t1').subscribe();
    const request = http.expectOne('/api/transactions/t1/plan-link');
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});
