import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ImportCardRulesService } from './import-card-rules.service';

describe('ImportCardRulesService', () => {
  function setup() {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    return {
      service: TestBed.inject(ImportCardRulesService),
      http: TestBed.inject(HttpTestingController),
    };
  }

  it('lists the card’s rules', () => {
    const { service, http } = setup();
    service.list('acc 1').subscribe();
    const call = http.expectOne('/api/accounts/acc%201/import-card-rules');
    expect(call.request.method).toBe('GET');
    call.flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
  });

  it('removes one rule by id, naming no household', () => {
    const { service, http } = setup();
    service.remove('acc-1', 'rule-9').subscribe();
    const call = http.expectOne('/api/accounts/acc-1/import-card-rules/rule-9');
    expect(call.request.method).toBe('DELETE');
    call.flush(null, { status: 204, statusText: 'No Content' });
    http.verify();
  });
});
