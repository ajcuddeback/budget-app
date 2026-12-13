import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { IDEMPOTENCY_KEY_HEADER, IdempotentWrites } from './idempotent-writes';

describe('IdempotentWrites', () => {
  let writes: IdempotentWrites;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    writes = TestBed.inject(IdempotentWrites);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /** One submission, answered with [status]; returns the key it carried. */
  function submit(url: string, body: unknown, status = 200): string | null {
    writes.post(url, body).subscribe({ error: () => undefined });
    const request = http.expectOne(url);
    const key = request.request.headers.get(IDEMPOTENCY_KEY_HEADER);
    if (status === 200) {
      request.flush({ ok: true });
    } else {
      request.flush({ code: 'internal-error' }, { status, statusText: 'error' });
    }
    return key;
  }

  it('sends a UUID in the Idempotency-Key header', () => {
    const key = submit('/api/transfers', { amount: '10.00' });

    expect(key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  });

  it('reuses the key when the same submission is sent again after it failed', () => {
    const first = submit('/api/transfers', { amount: '10.00' }, 503);
    const retry = submit('/api/transfers', { amount: '10.00' });

    expect(retry).toBe(first);
  });

  it('reuses the key when the connection dropped without an answer', () => {
    writes.post('/api/transfers', { amount: '10.00' }).subscribe({ error: () => undefined });
    const dropped = http.expectOne('/api/transfers');
    const key = dropped.request.headers.get(IDEMPOTENCY_KEY_HEADER);
    dropped.error(new ProgressEvent('error'));

    expect(submit('/api/transfers', { amount: '10.00' })).toBe(key);
  });

  it('makes a new key for the next action after one succeeded', () => {
    const first = submit('/api/transfers', { amount: '10.00' });
    const second = submit('/api/transfers', { amount: '10.00' });

    expect(second).not.toBe(first);
  });

  it('makes a new key when the person edited the form after a failure', () => {
    const first = submit('/api/transfers', { amount: '10.00' }, 503);
    const edited = submit('/api/transfers', { amount: '12.00' });

    expect(edited).not.toBe(first);
  });

  it('gives a different URL its own key', () => {
    const one = submit('/api/accounts/a/card-payments', { amount: '10.00' }, 503);
    const other = submit('/api/accounts/b/card-payments', { amount: '10.00' });

    expect(other).not.toBe(one);
  });

  it('sends the same key for a double submit while the first is unanswered', () => {
    writes.post('/api/transfers', { amount: '10.00' }).subscribe();
    writes.post('/api/transfers', { amount: '10.00' }).subscribe();

    const [a, b] = http.match('/api/transfers');

    expect(a.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBe(
      b.request.headers.get(IDEMPOTENCY_KEY_HEADER),
    );
    a.flush({});
    b.flush({});
  });

  it('puts the key on a PUT too', () => {
    writes.put('/api/income/i/paychecks/2026-12-05', {}).subscribe();
    const request = http.expectOne('/api/income/i/paychecks/2026-12-05');

    expect(request.request.method).toBe('PUT');
    expect(request.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
    request.flush({});
  });
});
