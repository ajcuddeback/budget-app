import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { describe, expect, it } from 'vitest';
import { PlannedExtraLimitsLoader } from './planned-extra-limits.loader';
import { PlannedExtrasService } from './planned-extras.service';

function setup() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const http = TestBed.inject(HttpTestingController);
  const loader = new PlannedExtraLimitsLoader(TestBed.inject(PlannedExtrasService));
  return { http, loader };
}

const body = (month: string) => ({
  month,
  limits: [{ debtId: null, currency: 'USD', maximum: '10.0000' }],
});

describe('PlannedExtraLimitsLoader', () => {
  it('asks for the month, leaving the edited row out', async () => {
    const { http, loader } = setup();
    const done = loader.load('2026-12', 'row-1');
    const req = http.expectOne(
      (r) =>
        r.url === '/api/debt-plan/planned-extras/limits' &&
        r.params.get('month') === '2026-12' &&
        r.params.get('excludeId') === 'row-1',
    );
    req.flush(body('2026-12'));
    await done;
    expect(loader.value()?.month).toBe('2026-12');
  });

  it('falls back to no limits on an older server (404)', async () => {
    const { http, loader } = setup();
    const done = loader.load('2026-12');
    http
      .expectOne((r) => r.url.endsWith('/limits'))
      .flush({ code: 'request-rejected' }, { status: 404, statusText: 'Not Found' });
    await done;
    expect(loader.value()).toBeNull();
  });

  it('drops a slow answer for a month already left', async () => {
    const { http, loader } = setup();
    const first = loader.load('2026-12');
    const second = loader.load('2027-01');
    const [a, b] = http.match((r) => r.url.endsWith('/limits'));
    b.flush(body('2027-01'));
    await second;
    a.flush(body('2026-12'));
    await first;
    expect(loader.value()?.month).toBe('2027-01');
  });
});
