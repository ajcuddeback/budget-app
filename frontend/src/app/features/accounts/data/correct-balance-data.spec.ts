import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { AccountsService } from './accounts.service';

describe('AccountsService balance corrections', () => {
  function setup() {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    return {
      service: TestBed.inject(AccountsService),
      http: TestBed.inject(HttpTestingController),
    };
  }

  it('previews with a POST body and no idempotency key', () => {
    const { service, http } = setup();
    service.previewCorrection('a 1', { statedBalance: '10.5', asOf: '2026-12-01' }).subscribe();

    const request = http.expectOne('/api/accounts/a%201/balance-corrections/preview');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ statedBalance: '10.5', asOf: '2026-12-01' });
    expect(request.request.headers.has('Idempotency-Key')).toBe(false);
    request.flush({});
  });

  it('records with an idempotency key, the same one for the same repeated action', () => {
    const { service, http } = setup();
    const body = { statedBalance: '-10.5', asOf: '2026-12-01' };
    service.correctBalance('a1', body).subscribe({ error: () => undefined });
    const first = http.expectOne('/api/accounts/a1/balance-corrections');
    const key = first.request.headers.get('Idempotency-Key');
    expect(key).toBeTruthy();
    first.flush(null, { status: 500, statusText: 'x' });

    service.correctBalance('a1', body).subscribe();
    const second = http.expectOne('/api/accounts/a1/balance-corrections');
    expect(second.request.headers.get('Idempotency-Key')).toBe(key);
    expect(second.request.body).toEqual(body);
    second.flush({});
  });
});
