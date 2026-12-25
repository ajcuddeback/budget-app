# ADR-0075: A calendar feed is a public, read-only route behind a hashed per-member token, off by default

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (#153, "Calendar feed: subscribe to bills and paydays from any
  calendar app")

## Context

#153 asks for bills, paydays and debt payments in the calendar apps households already use.
Every calendar app subscribes to a feed the same way: it is given an `https://…/*.ics` address and
fetches it every few hours, **with no way to send a cookie, a header or a login**. Google Calendar,
Outlook.com and iCloud fetch from their own servers, not from the member's device.

That collides with non-negotiable #2: every endpoint is authenticated by default, and a public
route is an explicit, reviewed exception. `SecurityConfig` names six, each public because its
caller cannot be authenticated yet. A feed is a seventh of a different kind: its caller is never
authenticated, and what it returns is financial data — the household's obligations, by name and
date, for over a year, and with amounts if asked.

The only credential a calendar app can carry is the address itself. So the question is not
whether to accept a bearer token in a URL, but which controls make that acceptable.

## Decision

**We add one public route, `GET /cal/{token}.ics`, as a reviewed exception to #2, and these
controls are the exception's conditions.** Removing any of them reopens the decision.

1. **Off by default, at the instance.** `instance_settings.calendar_feeds_enabled` is `false` on
   every install, new and upgraded. With it off, the route answers `404` for every token and no
   link can be made. **Turning it off deletes every link**, so a leaked one cannot revive when it
   is turned back on.
2. **Opt-in, per member.** Nobody has a link until they make one in Preferences. One active link
   per member per household (`uq_calendar_feeds_member`); making a new one deletes the old.
3. **The token is a credential and is treated as one.** 32 bytes from `SecureRandom`, base64url
   (`OpaqueToken`, as for mobile tokens and invitations). Only its SHA-256 is stored, with a
   `CHECK` that makes a plaintext token unwritable; the link is shown once, at creation. Lookup is
   an index probe on the hash of what was presented, so a timing difference could reveal at most a
   prefix of a hash, which leads nowhere.
4. **One answer for every refusal.** Unknown, malformed, deleted, replaced, a removed member's, a
   disabled user's, and any token while the switch is off: all the same `404`, with the body a
   missing route gets. Nothing tells a stranger whether the feature is on or a token ever worked.
   Each costs the same too: every request runs the same two queries, the household and one lookup
   that checks the switch, the token, the membership and the active user together.
5. **The feed is its member, read-only.** The row names the member; on every fetch the feed is
   built by `BillService` and `IncomeService` **as that member**, so membership is re-checked and
   the feed can never show more than its member could read. `fk_calendar_feeds_member` cascades
   from `household_members`, so removing the member or deleting the household deletes the link
   itself. A **password change** deletes it too (`DeviceService.revokeEverythingFor`), like every
   other credential the member holds. `GET` only; it writes nothing but a coarse last-used time
   (at most hourly).
6. **Minimum content.** Names and dates of bills, debt payments (bills linked to a debt) and
   paydays. **No amounts unless the member chose them** when making the link. Never accounts,
   numbers, balances, categories, payees, notes, the household's or members' names.
7. **The token stays out of logs and referrers.** nginx's `location /cal/` has `access_log off`;
   the API never logs the token or its hash (feed id only); error bodies report the matched
   pattern, never the URI (`ApiProblem.instanceOf`); `CalendarLinkLogFilter` (since #157 `CredentialPathLogFilter`, which covers invitation links too), a Logback turbo filter,
   drops any line carrying a link from any logger, so `FilterChainProxy` and `DispatcherServlet`
   cannot print one at `DEBUG`; every response carries `Referrer-Policy:
   no-referrer` and `Cache-Control: no-store, private`. A test captures the API's log at `DEBUG` around a
   fetch and asserts the token is absent.
8. **Rate-limited per token, and misses per address.** The lookup runs first. A hit is limited
   only per token (120 an hour: three Apple devices refreshing every five minutes make 36); a miss
   is counted and limited per address (120 an hour). Behind a TLS proxy, the documented production
   setup, **every client shares one address**, at the API and at the stack's nginx alike, which is
   why a hit is never limited by address: a stranger's misses would otherwise stop every
   household's calendar. For the same reason there is no `limit_req` on `/cal/`. `429` with
   `Retry-After`, never a lock that does not lift. Address keys have a hard cap and a new one is
   refused rather than stored; token keys are made only by a live hit, so a stranger cannot grow
   them.
   **The switch and a new link cannot race:** the administrator's change locks the settings row
   `FOR UPDATE` and making a link reads it `FOR SHARE`, and a change that says off deletes every
   link whatever the switch said before.
9. **Strict input.** `{file}` must be 43 base64url characters and `.ics`; anything else is the
   same `404` before any lookup. Every `TEXT` value is escaped per RFC 5545, so a bill name cannot
   add a property or an event.
10. **The server returns a path, not a URL**, so no link is ever built from a `Host` header.

`SecurityConfig` permits `GET /cal/{file}` and nothing else under `/cal`; `AuthorizationIT` lists
it among the public routes, so an eighth cannot appear unnoticed.

## Alternatives considered

| Option | Why not |
|---|---|
| **No feed; export an `.ics` file to import once** | Imported events never update: a bill paid, moved or ended would be wrong in the calendar for ever, and duplicates pile up on every re-import. The issue asks for a subscription. |
| **HTTP Basic auth on the feed** (`https://user:pass@host/…`) | Google and Outlook do not support credentials in a subscription URL; Apple does, but stores them as a password for the host. It would also put the member's real password in a calendar provider. |
| **A token in the query string** (`/cal/feed.ics?token=…`) | No safer: proxies log query strings as readily as paths, and some calendar apps strip or mangle queries. The path is what every app accepts. |
| **Keep links when the switch goes off, so it acts as a pause** | Friendlier, but a link the member had forgotten, or that leaked, would come back when the administrator turned the switch on again. The secure choice is that off ends them. |
| **Expire links after N days** | A calendar subscription that silently stops updating is worse than none; the household would trust stale dates. Mitigated instead by last-used, delete, replace and the switch. |
| **Encrypt the feed, or sign each event** | Calendar apps cannot decrypt anything. The content is minimised instead (control 6). |
| **Serve the feed from the API under `/api/…`** | `/api/**` is authenticated by rule and by the whole of `SecurityConfig`'s reasoning; a separate prefix keeps that rule without an exception inside it, and gives nginx a location to turn its access log off. |

## Consequences

**Good:** households see their due dates where they already look, with no service we operate and
nothing sent anywhere by default. The route is small, its refusal is uniform, and its credential
is handled like the two others the product already has.

**Bad / costs:**

- A member who subscribes through Google, Apple or Microsoft gives that provider a standing copy
  of what the feed shows, fetched from the server for as long as the link lives. The screen says
  so before the link is made; it is the member's choice, at the second of two switches.
- The instance must be reachable from the provider's servers for Google and Outlook to read it; a
  LAN-only instance works only with a calendar app that fetches from the device itself.
- A bearer credential with no expiry exists in a place we do not control. Its blast radius is a
  read-only, minimised view; its lifetime is the member's to end.
- A password change ends the member's link, so their calendar stops updating until they make a new
  one. That is the point: a member changing a password they fear leaked expects nothing to keep
  working on the old credentials. Preferences says so beside the link.
- nginx's error log may include the request line when the API is unreachable; nginx cannot redact
  it.
- `SecurityConfig`'s list of public routes is now seven, and its comment says why the seventh is
  different.

**Follow-ups:** none required. A QR code on web was left out for want of a library
(`calendar-feed.md`, Out of scope).
