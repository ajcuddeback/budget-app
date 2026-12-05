import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MetalHistoryService } from './metal-history.service';

describe('MetalHistoryService', () => {
  let http: HttpTestingController;
  let service: MetalHistoryService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(MetalHistoryService);
  });

  afterEach(() => http.verify());

  it.each(['1w', '1m', '3m', '1y', 'all'] as const)(
    'asks for GET /api/assets/metals/history?range=%s',
    (range) => {
      service.history(range).subscribe();

      const request = http.expectOne((r) => r.url === '/api/assets/metals/history');
      expect(request.request.method).toBe('GET');
      expect(request.request.params.get('range')).toBe(range);
      expect(request.request.params.keys()).toEqual(['range']);
      request.flush({ resolution: 'daily', livePrices: true, currency: 'USD', series: [] });
    },
  );

  it('lists, adds and deletes entries on the holding, with no household id', () => {
    service.entries('ast-1').subscribe();
    const list = http.expectOne((r) => r.url === '/api/assets/ast-1/metal-entries');
    expect(list.request.method).toBe('GET');
    list.flush({ content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 });

    service.add('ast-1', { kind: 'SOLD', date: '2026-12-01', quantity: '2.5' }).subscribe();
    const post = http.expectOne('/api/assets/ast-1/metal-entries');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ kind: 'SOLD', date: '2026-12-01', quantity: '2.5' });
    post.flush({});

    service.remove('ast-1', 'ent/1').subscribe();
    const del = http.expectOne('/api/assets/ast-1/metal-entries/ent%2F1');
    expect(del.request.method).toBe('DELETE');
    del.flush(null);
  });

  it('adds more with what was paid and the account it came from', () => {
    service
      .add('ast-1', {
        kind: 'BOUGHT',
        date: '2026-12-01',
        quantity: '2',
        amount: '150',
        fromAccountId: 'acc-1',
      })
      .subscribe();
    const post = http.expectOne('/api/assets/ast-1/metal-entries');
    expect(post.request.body).toEqual({
      kind: 'BOUGHT',
      date: '2026-12-01',
      quantity: '2',
      amount: '150',
      fromAccountId: 'acc-1',
    });
    post.flush({});
  });

  it('sets what was paid for the opening entry with a PATCH of the amount alone', () => {
    service.setOpeningPrice('ast-1', 'ent/1', '2500').subscribe();
    const patch = http.expectOne('/api/assets/ast-1/metal-entries/ent%2F1');
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ amount: '2500' });
    patch.flush({});
  });
});
