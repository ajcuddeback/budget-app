import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, defer, tap } from 'rxjs';

/** The header ADR-0063 defines. 8 to 128 characters of `A-Za-z0-9_-`; a UUID v4 fits. */
export const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';

/** How many unanswered writes are remembered. A person has one or two in flight, never fifty. */
const REMEMBERED = 32;

/**
 * The write calls that record money (ADR-0063), made retry-safe.
 *
 * **One key per user action.** The key is made when a submission starts and kept until that action
 * succeeds, so a submission that is sent again — a second tap after a dropped connection, a double
 * click — carries the *same* key and the server answers it with the first result instead of
 * recording a second payment. "The same action" means the same method, URL and body: a person who
 * edits the form has made another action and gets another key (the server would refuse the old
 * key with a different body as `422 idempotency-key-reused`). Once a write is answered
 * successfully its key is forgotten, so the next deliberate tap — two coffees, one after the other
 * — is a new action.
 *
 * Only the calls that go through here carry the header. There is deliberately no interceptor that
 * adds one to every `POST`: a key reused for a request that was meant to be new would silently
 * swallow it.
 *
 * Keys live in memory only. A reload is a new action; the server forgets a key after 24 hours.
 */
@Injectable({ providedIn: 'root' })
export class IdempotentWrites {
  private readonly http = inject(HttpClient);
  private readonly pending = new Map<string, string>();

  post<T>(url: string, body: unknown): Observable<T> {
    return this.send('POST', url, body, (headers) => this.http.post<T>(url, body, { headers }));
  }

  put<T>(url: string, body: unknown): Observable<T> {
    return this.send('PUT', url, body, (headers) => this.http.put<T>(url, body, { headers }));
  }

  private send<T>(
    method: string,
    url: string,
    body: unknown,
    request: (headers: Record<string, string>) => Observable<T>,
  ): Observable<T> {
    // At subscription, not at call: the key is made when the submission starts.
    return defer(() => {
      const action = `${method} ${url} ${JSON.stringify(body ?? null)}`;
      const key = this.keyFor(action);
      return request({ [IDEMPOTENCY_KEY_HEADER]: key }).pipe(
        tap(() => this.pending.delete(action)),
      );
    });
  }

  private keyFor(action: string): string {
    const known = this.pending.get(action);
    if (known !== undefined) {
      return known;
    }
    const key = crypto.randomUUID();
    this.pending.set(action, key);
    if (this.pending.size > REMEMBERED) {
      // Maps iterate in insertion order: drop the oldest.
      const oldest = this.pending.keys().next();
      if (!oldest.done) {
        this.pending.delete(oldest.value);
      }
    }
    return key;
  }
}
