# ADR-0063: Retry-safe money writes with Idempotency-Key

- **Status:** Accepted
- **Date:** 2026-12-05
- **Deciders:** Repository owner
- **Builds on:** [ADR-0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md),
  [ADR-0008](0008-user-scoped-data-access.md), [ADR-0017](0017-households-own-financial-data.md),
  [ADR-0018](0018-first-party-auth-with-optional-oidc.md)

## Context

#55. The security audit of card items rated this Low: a Pay from request retried after a dropped
connection records a second transfer, and a retried card charge is recorded twice. The same holds for
every request that records money. On a phone with a flaky connection a retry is ordinary, and the
ledger is wrong until someone notices. No real money moves and a duplicate can be undone, which is why
it is Low — but `docs/guides/api-style.md` has promised since the start that "a network timeout must
never be able to create a duplicate transaction".

The constraints that shape the design:

- **The key and the write must succeed or fail together.** A key stored before the write, in a
  transaction of its own, turns "the write failed" into "the retry is told it succeeded". A key stored
  after, in another transaction, leaves a window in which two requests both write.
- **Concurrent duplicates are real.** A phone retries while the first request is still running.
- **Scope is part of the security model.** A stored response is a financial record. A key must never
  let one user read, or suppress a write for, another.
- **The API only grows** (CLAUDE.md 11). Without the header every endpoint behaves exactly as before,
  and a phone a release behind keeps working.

## Decision

An optional **`Idempotency-Key`** request header on the endpoints that record money, handled by an
`@Idempotent` annotation and one interceptor, in one database transaction with the write.

1. **The key.** 8 to 128 characters of `A-Za-z0-9_-`; anything else, or the header sent twice, is
   `400 idempotency-key-invalid`. A phone sends a UUID per user action and reuses it on a retry.
2. **One transaction.** `IdempotencyInterceptor.preHandle` opens the transaction, checks the caller may
   write, and claims the key with `INSERT ... ON CONFLICT DO NOTHING` on
   `UNIQUE (household_id, user_id, idem_key)` — first, before the handler. The handler then runs inside
   that transaction (every service's `@Transactional` joins it). `postHandle` stores the response status
   and body and commits, so the write, the key and the stored response become visible together.
   Anything else — a handler that threw, a `4xx` or `5xx`, a commit that failed — is rolled back, **key
   row included**, so a retry after a failure runs fresh. A client that goes away is not a failure: the
   handler still finishes, the write commits with its stored response, and the client's retry replays it.
   When the commit itself fails after the handler built a success response, the whole response is reset
   — body and headers, so no `Location` names a record that does not exist — and the error is the answer.
3. **A concurrent duplicate waits, for a bounded time.** The second `INSERT` blocks on the unique index
   until the first commits, then replays; or until it rolls back, then runs. No application lock is
   taken. The claim runs under `SET LOCAL lock_timeout = '5s'` (as `DebtLocks` bounds its waits,
   ADR-0043), restored to the database's own setting straight after, so the handler's waits are what
   they were without a key. A duplicate still waiting after 5 seconds, and any deadlock, is the existing
   `409 record-busy`; the client sends the same request again.
4. **A repeat.** The same fingerprint returns the stored status and body with
   `Idempotent-Replayed: true` and writes nothing. A different fingerprint is
   `422 idempotency-key-reused`.
5. **The fingerprint** is the SHA-256, in hex, of the method, the route *template*, the path
   variables, the query and the canonical body: keys sorted, whitespace gone, numbers by value, strings
   exactly as sent. Every part is length-prefixed. It decides "the same request"; it is not a secret.
6. **Scope.** A key matches only within `(household, authenticated user)`. The household is the one
   `MembershipService` resolves from the caller's verified membership — never anything in the request
   (ADR-0008, ADR-0017) — and a `VIEWER` is refused `403` before anything is stored. The caller is the
   `TransportAuthentication` Spring Security put in the context, so the session cookie and the bearer
   token reach the same code and the same checks (ADR-0018); CSRF still runs first for the cookie.
7. **Retention.** A row older than 24 hours is deleted by an hourly purge in bounded batches (500 rows
   a statement and transaction, at most 200 batches a run). A key older than 24 hours behaves as new
   whether or not the purge has reached it: `begin` deletes it first.
8. **Bounded.** A body over 256 KiB sent with the header is `413 idempotency-body-too-large` rather than
   buffered, and the request body is read only for a handler marked `@Idempotent`. The response body is
   held back only for such a handler too: the filter wraps a request that carries the header in a
   pass-through response, and the interceptor switches holding on after the claim succeeds. A route that
   is not marked pays for one wrapper object and buffers nothing; a request without the header is not
   wrapped at all.

### Which endpoints are covered

Every request that records, moves or removes money (ADR-0045 owners):

| Endpoint | Records |
|---|---|
| `POST /api/transactions` | a transaction, with or without an envelope entry |
| `POST /api/transfers` | both legs, and a goal contribution when it counts toward a goal |
| `POST /api/envelopes/{id}/entries` | an entry and, with an account, its spending |
| `POST /api/goals/{id}/contributions` | a set-aside or a withdrawal, and its transfer (#89) |
| `PUT /api/income/{id}/paychecks/{payDate}` | a paycheck received and its deposit, one-time included (#87, #104) |
| `PUT /api/bills/{id}/occurrences/{dueDate}` | a bill paid and its payment, one-time included (#104) |
| `POST /api/debts/{id}/payments` | a debt payment and its spending (#88) |
| `POST /api/accounts/{id}/card-payments` | one card payment, a transfer (#66) |
| `POST /api/card-payments` | a lump sum over several cards |
| `POST /api/bill-matches/claims/{occurrenceId}/no` | Needs you's "Was your payment on the 3rd the 19th's?" answered No: the bank's payment logged on the debt (#176) |
| `POST /api/card-payments/from-row/{transactionId}` | Needs you's "Was this a payment to {card}?" answered Yes: Pay a card with the bank's row (#176, G11) |
| `POST /api/accounts/{id}/card-charges` | interest or a fee on a card |
| `POST /api/accounts/{id}/cash-back` | cash back on a card: a statement credit or a deposit (#148) |
| `POST /api/assets` | a holding created with what was paid (#103) |
| `POST /api/assets/{id}/metal-entries` | Add more, a purchase (#103) |
| `POST /api/assets/{id}/sale` | a sale into an account (#103) |
| `POST /api/check-ins/{week}/complete` | the surplus, as a debt payment or a goal set-aside |
| `POST /api/bank-pairs/rows/{transactionId}/answer` | "Which account paid this?", which may pair two bank rows into a card payment (ADR-0082) |
| `POST /api/bank-pairs/{id}/undo` | undo of a matched pair, which unpays the card items it paid (ADR-0082) |
| `POST /api/accounts` | an account and, with an opening balance, the balance it starts at |
| `POST /api/debts` | a debt |
| `POST /api/accounts/{id}/debt` | a card added to the debt plan |
| `POST /api/debts/{id}/past-balances` | an old statement, which a repeat would add twice |
| `POST /api/accounts/{id}/balance-corrections` | a balance correction, a ledger row (#133, ADR-0065) |
| `POST /api/bank-matches/{id}/answer` | the answer to "Same one?", which may write a bank row (ADR-0066) |
| `POST /api/assets/{id}/moves` | Add money or Take money out of an investment, and the account's row (#161, ADR-0079) |
| `POST /api/bills/{id}/set-asides` | a set-aside for a bill saving up and its transfer into savings (#212, ADR-0093) |
| `POST /api/bills/{id}/occurrences/{dueDate}/move-from-savings` | the move back from savings after a bill's payment (#212, ADR-0093) |

The last four record no payment, but a repeat duplicates a row a person then has to find and remove,
and an account's opening balance is money in the ledger.

Deliberately **not** covered, because a repeat creates nothing a second time or moves no money:
creating a goal (it records no transfer), confirming a debt's balance, answering a check-in item (a
draft until `complete`), pairing or splitting transfers, value entries, planner changes, and every
`PATCH` — an edit sent twice leaves the same state. **File import** is not covered because
`ImportController.commit` already returns the existing batch when it is the retry of a commit that
succeeded, so a retry cannot import twice; the file arrives as base64 in the JSON body, and a body that
size is over the 256 KiB cap this mechanism would impose.

## Alternatives considered

| Option | Why not |
|---|---|
| Store the key in a transaction of its own, before or after the write | Before: a failed write leaves a key that makes the retry a false success. After: two concurrent requests both write. Only one transaction closes both. |
| Check `SELECT` then `INSERT` | Two requests both see "absent". The unique index is what serialises them; a select in front of it adds nothing. |
| An application lock or an advisory lock per key | A second mechanism to get wrong, with its own timeout and cleanup. The unique index already blocks exactly the requests that must wait. |
| `@Transactional` and AOP on the controller | Forbidden by the architecture test (`@Transactional` only in `service`), and it needs the body and response, which an interceptor and a filter have. |
| Make every `POST` idempotent without a header | A repeated, identical, deliberate payment is legitimate (two coffees). Only the client knows whether it is a retry. |
| Make the header required | Breaks every client that does not send it, and the API only grows. |
| Key by household alone, as the issue says | Two members of a household could read each other's stored responses by guessing a key, and one could suppress the other's write. The user is part of the key. |
| `jsonb` for the stored body | Reorders keys and normalises numbers: a replay must be the bytes the first request returned. |
| Store the whole response headers | `Location` is the only one a client reads, and it is derivable from the body's id. The columns stay narrow; a replay carries `Content-Type`, the status, the body and `Idempotent-Replayed`. |

## Consequences

**Good:** a dropped connection can no longer record a payment twice, and the phone does not have to
reason about which half of a request landed. Without the header nothing changes. Every covered endpoint
shares one mechanism, tested once (`IdempotencyIT`) and once per endpoint (`IdempotencyFamiliesIT`).

**Bad / costs:**

- A request with a key runs in an outer transaction opened before its body is parsed, and a constraint
  failure that used to surface as the service method returned now surfaces when the interceptor
  commits. It reaches `ApiExceptionHandler` either way and the answer is the same; the response the
  handler built is discarded first. A request without the key is untouched.
- A replay does not carry `Location`; the id is in the body.
- A retry that arrives while the first is still running waits for it, up to 5 seconds, and then
  answers `409 record-busy`, which the client may retry again.
- The table is a store of financial responses. It holds amounts and account names for 24 hours,
  scoped to one user, and is deleted with the household or the user.

**Follow-ups:** the phone sends a key per user action and reuses it on a retry (the other half of
#55). A new endpoint that records money is annotated `@Idempotent` and added to the table above, and
tested with `Retry.twice` and an assertion on the account balance.
