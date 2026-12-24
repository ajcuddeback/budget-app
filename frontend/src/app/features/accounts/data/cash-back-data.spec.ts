import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { plainRate } from './cash-back.models';
import { CashBackService } from './cash-back.service';

describe('plainRate', () => {
  it('drops the trailing zeros the server sends, and never the digits', () => {
    expect(plainRate('1.500')).toBe('1.5');
    expect(plainRate('2.000')).toBe('2');
    expect(plainRate('1.125')).toBe('1.125');
    expect(plainRate('10')).toBe('10');
  });
});

describe('CashBackService', () => {
  let service: CashBackService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CashBackService);
    http = TestBed.inject(HttpTestingController);
  });

  it('reads a card’s section with the id encoded and no household anywhere', () => {
    service.summary('acc 1').subscribe();
    const request = http.expectOne('/api/accounts/acc%201/cash-back');
    expect(request.request.method).toBe('GET');
    http.verify();
  });

  it('records with an idempotency key, the body as given', () => {
    service.record('acc-1', { amount: '5.00', date: '2026-08-03' }).subscribe();
    const request = http.expectOne('/api/accounts/acc-1/cash-back');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toMatch(/^[A-Za-z0-9_-]{8,128}$/);
    expect(request.request.body).toEqual({ amount: '5.00', date: '2026-08-03' });
    http.verify();
  });

  it('undoes, sets and clears the rate, and reads the report', () => {
    service.remove('acc-1', 'cb 2').subscribe();
    expect(http.expectOne('/api/accounts/acc-1/cash-back/cb%202').request.method).toBe('DELETE');
    service.rate('acc-1', null).subscribe();
    const rate = http.expectOne('/api/accounts/acc-1/cash-back-rate');
    expect(rate.request.method).toBe('PUT');
    expect(rate.request.body).toEqual({ rate: null });
    service.report().subscribe();
    expect(http.expectOne('/api/reports/cash-back').request.method).toBe('GET');
    http.verify();
  });
});
