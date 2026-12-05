import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ValueHistoryService } from './value-history.service';

describe('ValueHistoryService', () => {
  let http: HttpTestingController;
  let service: ValueHistoryService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ValueHistoryService);
  });

  afterEach(() => http.verify());

  it('lists the entries of one asset, newest first from the server', () => {
    service.entries('ast-1').subscribe();

    const request = http.expectOne((r) => r.url === '/api/assets/ast-1/value-entries');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('size')).toBe('200');
    request.flush({ content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 });
  });

  it('posts a date and a value string, and nothing else', () => {
    service.add('ast-1', { date: '2026-12-01', value: '420000.50' }).subscribe();

    const request = http.expectOne('/api/assets/ast-1/value-entries');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ date: '2026-12-01', value: '420000.50' });
    request.flush({});
  });

  it('deletes one entry by id, encoded', () => {
    service.remove('ast-1', 'a/b').subscribe();

    const request = http.expectOne('/api/assets/ast-1/value-entries/a%2Fb');
    expect(request.request.method).toBe('DELETE');
    request.flush(null);
  });

  it.each(['1w', '1m', '3m', '1y', 'all'] as const)(
    'asks one asset’s line for range %s',
    (range) => {
      service.assetHistory('ast-1', range).subscribe();

      const request = http.expectOne((r) => r.url === '/api/assets/ast-1/value-history');
      expect(request.request.params.get('range')).toBe(range);
      expect(request.request.params.keys()).toEqual(['range']);
      request.flush({});
    },
  );

  it('asks a kind’s lines for its kind and range', () => {
    service.kindHistory('VEHICLE', '1y').subscribe();

    const request = http.expectOne((r) => r.url === '/api/assets/values/history');
    expect(request.request.params.get('kind')).toBe('VEHICLE');
    expect(request.request.params.get('range')).toBe('1y');
    request.flush({});
  });
});
