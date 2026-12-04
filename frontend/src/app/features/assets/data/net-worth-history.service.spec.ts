import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { monthEnds } from './net-worth-history.models';
import { NetWorthHistoryService } from './net-worth-history.service';

describe('NetWorthHistoryService', () => {
  let http: HttpTestingController;
  let service: NetWorthHistoryService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(NetWorthHistoryService);
  });

  afterEach(() => http.verify());

  it.each(['3m', '1y', 'all'] as const)('asks for GET /api/net-worth/history?range=%s', (range) => {
    service.history(range).subscribe();

    const request = http.expectOne((r) => r.url === '/api/net-worth/history');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('range')).toBe(range);
    expect(request.request.params.keys()).toEqual(['range']);
    request.flush({ currency: 'USD', startsOn: null, startsWith: null, points: [], parts: [] });
  });

  it('keeps each month’s last point, as the string the server sent', () => {
    const point = (day: string, netWorth: string) => ({
      day,
      netWorth,
      assets: '0',
      accounts: '0',
      debts: '0',
    });

    expect(
      monthEnds([
        point('2026-09-29', '1.1000'),
        point('2026-09-30', '1.2000'),
        point('2026-10-01', '2.0000'),
        point('2026-10-02', '2.5000'),
      ]),
    ).toEqual([
      { month: '2026-09', netWorth: '1.2000' },
      { month: '2026-10', netWorth: '2.5000' },
    ]);
  });
});
