import { HttpRequest } from '@angular/common/http';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { ComponentFixture } from '@angular/core/testing';
import { settle } from './helpers';

/**
 * A refusal for {@link serve} to answer a read with: the status, and the problem's `code`. A server
 * a release behind answers `refuse(404, 'request-rejected')`; any other 404 is a real one.
 */
export class Refusal {
  constructor(
    readonly status: number,
    readonly body: unknown = {},
  ) {}
}

export function refuse(status: number, code: string | null = null): Refusal {
  return new Refusal(status, code ? { code } : {});
}

/** What a read answers: a body, a {@link Refusal}, or either worked out from the request. */
export type Reply = unknown;

/** Reads by URL, without its query: `'/api/bills'`. */
export type Routes = Record<string, Reply | ((request: HttpRequest<unknown>) => Reply)>;

/**
 * Answers every `GET` the fixture makes from `routes`, round after round, until none is left. A
 * read no route names fails the test, so a read nobody expected is seen. Writes are left for the
 * test to expect one at a time, so each one's method, URL and body is asserted on its own.
 *
 * @returns every read it answered, as `urlWithParams`, in order
 */
export async function serve(
  fixture: ComponentFixture<unknown> | null,
  http: HttpTestingController,
  routes: Routes,
  rounds = 8,
): Promise<string[]> {
  const answered: string[] = [];
  // Not `whenStable` while reads wait: a resource's read is a pending task until it is answered.
  const done = async () => {
    if (fixture) {
      await settle(fixture);
    }
    return answered;
  };
  for (let round = 0; round < rounds; round++) {
    await tick();
    const pending = http.match((request) => request.method === 'GET');
    if (pending.length === 0) {
      return done();
    }
    for (const request of pending) {
      // One read of a `forkJoin` failing cancels the others: those need no answer.
      if (request.cancelled) {
        continue;
      }
      answer(request, routes);
      answered.push(request.request.urlWithParams);
    }
  }
  return done();
}

/** Lets promise chains finish when there is no component to wait on. */
export async function tick(): Promise<void> {
  for (let turn = 0; turn < 3; turn++) {
    await new Promise((resolve) => setTimeout(resolve));
  }
}

/** The writes still waiting for an answer: none, after a VIEWER's visit. */
export function writes(http: HttpTestingController): TestRequest[] {
  return http.match((request) => request.method !== 'GET');
}

/** Answers one request: a body as `200`, a {@link Refusal} as its status. */
export function reply(request: TestRequest, body: Reply): void {
  if (body instanceof Refusal) {
    request.flush(body.body as never, { status: body.status, statusText: 'Refused' });
  } else {
    request.flush(body as never);
  }
}

function answer(request: TestRequest, routes: Routes): void {
  const url = request.request.url;
  if (!(url in routes)) {
    throw new Error(`unexpected read: GET ${request.request.urlWithParams}`);
  }
  const route = routes[url];
  reply(request, typeof route === 'function' ? route(request.request) : route);
}
