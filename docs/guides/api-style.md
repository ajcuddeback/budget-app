# API Style Guide

Read `../architecture/security-model.md` before adding an endpoint. Every rule there applies
here first.

## Two transports, one API

Every endpoint is reachable by a browser with a session cookie and by the mobile app with a
bearer token (ADR-0018). The **API surface is identical** — same paths, same payloads, same
authorization. There is no `/api/mobile/...`, and no endpoint that exists for one client only.

CSRF applies to the cookie transport only; bearer requests carry no ambient credential to forge.
That is the one difference, and it is handled in the security configuration, not per-controller.

## Shape

- Base path `/api`. Version only when we break something: `/api/v2/...`.
- Resources are **plural nouns**: `/api/accounts`, `/api/accounts/{id}/transactions`.
- Verbs live in the HTTP method, not the path. `POST /api/accounts` — never
  `/api/createAccount`.
- Nest only to express real ownership, and never more than two levels deep.
- Actions that aren't CRUD get a sub-resource: `POST /api/transactions/{id}/reconcile`.

## Methods and status codes

| Method | Use | Success |
|---|---|---|
| `GET` | Read. Never has side effects | `200`, `404` |
| `POST` | Create, or a non-idempotent action | `201` + `Location`, `200` for actions |
| `PUT` | Full replace, idempotent | `200` / `204` |
| `PATCH` | Partial update | `200` |
| `DELETE` | Remove, idempotent | `204` |

- `400` malformed or failed validation · `401` not authenticated · `403` authenticated but
  forbidden by role · `404` missing **or not yours** (ADR-0008) · `409` conflict ·
  `422` semantically invalid · `429` rate-limited.
- Never `200` with an error in the body. The status code is the contract.

## Requests

- Every request body is a DTO with Bean Validation annotations, and every handler takes `@Valid`.
- **Entities are never request or response bodies.** Not once, not "just for this simple case".
  Binding an entity to a request body is how mass-assignment vulnerabilities happen.
- The acting user is never a request field. It comes from the `SecurityContext`.
- Unknown JSON properties are rejected (`FAIL_ON_UNKNOWN_PROPERTIES`), so a typo'd field is an
  error rather than a silently ignored value.

## Responses

- Amounts are **strings** (ADR-0006) and always carry their currency:
  `{"amount": "1234.56", "currency": "USD"}`. The currency is the account's, never a converted
  one — conversion is display-only and never leaves the client's read path (ADR-0022).
- A converted figure, where the API provides one, is a separate clearly-named field alongside the
  original, with its rate and date. Never in place of it.
- **Never return a formatted amount or date.** `1.234,56 €` is a locale decision the client makes.
- Dates are ISO-8601: `2026-08-27`. Timestamps are UTC instants: `2026-08-27T14:03:00Z`.
  Periods are `2026-08`.
- Enums are `SCREAMING_SNAKE_CASE` strings, never ordinals — an ordinal breaks the moment
  someone reorders the enum.
- No entity graphs. Return exactly what the client needs; use a sub-request for the rest.

## Collections

Every collection endpoint is paginated from day one — retrofitting pagination is a breaking change.

```json
{ "content": [...], "page": 0, "size": 50, "totalElements": 137, "totalPages": 3 }
```

- Default size 50, maximum 200. A request over the maximum is clamped, not rejected.
- A page past the end, however far, is an empty page and never an error. A list paged in the query
  builds its request with `PageResponse.request(page, size)`, which also keeps the offset inside an
  `int` (#78); never hand `?page=` to `PageRequest.of` as it came.
- Sort fields come from an **allowlist enum**, never a raw string interpolated into a query.
- Filters are explicit typed query parameters. No generic query languages in the URL.

## Errors — RFC 7807

```json
{
  "type": "https://budgetapp.dev/errors/validation-failed",
  "title": "Validation failed",
  "status": 400,
  "detail": "One or more fields are invalid.",
  "instance": "/api/transactions",
  "correlationId": "0f9c...",
  "errors": [{ "field": "amount", "message": "must be greater than zero" }]
}
```

- `Content-Type: application/problem+json`.
- **Carry a stable `code` and structured `params`; the client renders the sentence** (ADR-0023).
  `title` and `detail` are English developer-facing fallbacks for logs — never the string a user
  sees. This is what lets a translation ship without a backend release.
- An error `code` is part of the API contract. Renaming one is a breaking change, so pick
  carefully and keep a registry.
- Handled centrally in a `@RestControllerAdvice`. Controllers don't build error responses.
- **Never** leak stack traces, SQL, class names, or framework internals. The `correlationId` is
  what ties the user's report to the real error in the logs.
- Error messages are generic enough not to be an oracle — see the login-enumeration rule in the
  security model.

## Idempotency

Endpoints that record money accept an optional `Idempotency-Key` header and return the original
result on retry (ADR-0063). A network timeout must never be able to create a duplicate transaction.

- **Sending it.** 8 to 128 characters of `A-Za-z0-9_-` — a UUID per user action, reused on a retry
  of that action and never for another. Anything else is `400 idempotency-key-invalid`.
- **What a repeat gets.** The same status and body as the first answer, with
  `Idempotent-Replayed: true`, and nothing is written. The same key on a different request (another
  route, path, query or body) is `422 idempotency-key-reused`. Only a success is stored: after a
  failure the key is free, and the retry runs fresh.
- **Scope and lifetime.** A key matches within the caller's household and the caller's own user,
  over either credential transport, for 24 hours. Without the header an endpoint behaves exactly as
  it did.
- **Adding one.** Annotate the controller method `@Idempotent`, add it to the ADR's table, and test
  it with `Retry.twice` and an assertion on the account balance. Annotate only a request that
  records, moves or removes money.

## Documentation

springdoc-openapi generates the spec from annotations. Keep `@Operation` and `@Schema`
descriptions accurate — they're read by humans and by agents. Never hand-maintain a spec file.
