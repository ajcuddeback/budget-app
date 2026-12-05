import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AssetsService } from './assets.service';

describe('AssetsService (#103)', () => {
  let http: HttpTestingController;
  let service: AssetsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(AssetsService);
  });

  afterEach(() => http.verify());

  it.each(['ACTIVE', 'SOLD'] as const)('asks for the %s list by name', (status) => {
    service.list(status).subscribe();
    const request = http.expectOne((r) => r.url === '/api/assets');
    expect(request.request.params.get('status')).toBe(status);
    request.flush({ content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 });
  });

  it('sends no status when none is asked for, so the server answers every asset', () => {
    service.list().subscribe();
    const request = http.expectOne((r) => r.url === '/api/assets');
    expect(request.request.params.has('status')).toBe(false);
    request.flush({ content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 });
  });

  it('sells with POST /sale and undoes with DELETE /sale, no household id', () => {
    service
      .sell('ast/1', { date: '2026-12-05', amount: '500', quantity: '2', intoAccountId: 'acc-1' })
      .subscribe();
    const post = http.expectOne('/api/assets/ast%2F1/sale');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({
      date: '2026-12-05',
      amount: '500',
      quantity: '2',
      intoAccountId: 'acc-1',
    });
    post.flush({});

    service.undoSale('ast/1').subscribe();
    const del = http.expectOne('/api/assets/ast%2F1/sale');
    expect(del.request.method).toBe('DELETE');
    del.flush(null);
  });
});
