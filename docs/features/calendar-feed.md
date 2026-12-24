# Feature: Calendar feed (private calendar link)

- **Status:** Built — API, web, phone and user guide (0.7.0, #153); security-auditor review pending
- **Owner:** Repository owner
- **Last updated:** 2026-12-24
- **Related:** ADR-0075 (the unauthenticated feed route and its controls), ADR-0016 (nothing in
  the core needs a service we operate), ADR-0018 (opaque tokens, stored as a hash), ADR-0026 (one
  household per instance), ADR-0032 (occurrences are projected on read), #85 (bill end dates),
  `bills-and-income.md`, `admin-console.md`, `docs/architecture/security-model.md`

## Purpose

A household already keeps its bills and paydays in Budget Owl, and lives by the calendar on its
phone. A **private calendar link** lets a member subscribe to their household's bills, paydays and
debt payments from Google Calendar, Apple Calendar, Outlook or any calendar app that takes an
`.ics` address, so "rent is due on Friday" shows up beside everything else in their week without
opening the app.

## User stories

- As an instance administrator, I want calendar links off until I choose to allow them, so that
  my server answers no unauthenticated route I did not ask for.
- As a member (any role, `VIEWER` included), I want a private link I can paste into my calendar
  app, so that my household's due dates appear there and keep themselves up to date.
- As a member, I want the titles to leave out amounts unless I ask for them, so that a calendar I
  share with a colleague or show on a screen does not show my rent.
- As a member who has lost track of where I pasted a link, I want to turn it off, or replace it
  with a new one, and have the old one stop working at once.

## Rules and behavior

### The instance switch

1. **Off by default.** `instance_settings.calendar_feeds_enabled`, `false` on every install new
   and upgraded. The administrator turns it on in Admin → This instance.
2. **Off means the route does not exist.** With the switch off, `GET /cal/{token}.ics` answers
   `404` for every token, valid or not, exactly as for an unknown one, and a member cannot create
   a link (`409 calendar-feeds-off`).
3. **Turning it off ends every link.** Switching it off deletes every calendar link on the
   instance in the same transaction, so a leaked link cannot come back to life when the switch is
   turned on again. Members make new links once it is back on. The admin screen says so beside the
   switch. (The secure choice; recorded in ADR-0075.)

### A member's link

4. **One active link per member.** Creating a link while one exists **replaces** it: the old one
   is deleted and stops working on its next fetch, in the same transaction that creates the new
   one. `uq_calendar_feeds_member` enforces one row per `(household_id, user_id)`.
5. **The token** is 32 bytes from `SecureRandom`, base64url without padding (43 characters):
   `OpaqueToken.generate()`, the same generator as mobile tokens and invitations. Only its
   lowercase-hex SHA-256 is stored (`ck_calendar_feeds_token_hash_sha256`). The full link is
   returned **once**, in the `201` that creates it, and never again: the list shows when a link
   was created, when it was last fetched, and whether it includes amounts.
6. **The server returns a path, not a URL.** `POST` answers `path: "/cal/<token>.ics"`; the web
   joins it to `window.location.origin` and the phone to the server address it signed in to. The
   server never builds an absolute URL from a `Host` header a caller chooses.
7. **Include amounts** is chosen when the link is made and fixed for its life. Off by default. To
   change it, make a new link.
8. **A `VIEWER` may create, list and delete their own link.** It is read-only and shows a
   `VIEWER` nothing they cannot already read. Nobody can see or delete another member's link — an
   `OWNER` included; removing the member ends it (rule 10).
9. **Deleting a link** (`DELETE /api/calendar-feeds/{id}`) is immediate; an unknown id or one that
   belongs to another member is `404`, one answer for both.

### When a link dies

10. A link is dead — `404` on its next fetch — when it was deleted or replaced; when the instance
    switch is off; when its member is **removed from the household** or their user is deleted
    (`fk_calendar_feeds_member` cascades from `household_members (household_id, user_id)`, so the
    row itself is gone); when the household is deleted (the same cascade, through
    `household_members`); and when the member's user is **disabled** (checked on every fetch).
11. A member's **password change ends their link** (`DeviceService.revokeEverythingFor`), with
    their sessions and phone tokens: a member changing a password they fear leaked expects nothing
    to keep working. Their calendar stops updating until they make a new link, and Preferences
    says so beside the link (_"Changing your password or leaving the household turns your link
    off."_). Neither client has a password-change screen yet; when one is built it must say _"Your
    calendar link has stopped. Make a new one in Preferences."_

### What the feed contains

12. **Bills, paydays and debt payments**, for **last month, this month and the next twelve** (14
    calendar months), read from the same projection the Bills and Income pages use
    (`BillService.list`, `IncomeService.list`, ADR-0032), as the member who owns the link, so a
    feed can never show more than its member could read.
13. **Bills:** every occurrence of every active bill, by its due date, except a **skipped** one.
    A bill's start and **end dates (#85)** are respected: the projection stops at the end date. A
    retired bill (inactive) is left out. Title: _"Rent due"_; once paid, _"Rent paid"_.
14. **Debt payments** are the bills linked to a debt (`debts.bill_id`): a debt has no payment
    date of its own, and its bill is the date the household pays it. Title: _"Car loan payment
    due"_ / _"Car loan payment made"_, using the bill's name. A debt minimum with no linked bill
    has no date, and is not in the feed.
15. **Paydays:** every pay date of every active income source. Title: _"Payday: Acme salary"_.
16. **With amounts on**, the title ends with the figure: _"Rent due · £1,450.00"_ — what was paid
    for a paid occurrence, the plan otherwise; for income, what arrived, else the plan (the low
    end for hourly pay). Formatted in the household's base currency.
17. **Never in the feed:** account names or numbers, balances, categories, notes, payees, pay
    addresses, the household's name, members' names, or any figure when amounts are off.
18. **Every event is an all-day `VEVENT`** — `DTSTART;VALUE=DATE` and `DTEND;VALUE=DATE` the next
    day — with a **stable `UID`** per occurrence, `<kind>-<source id>-<yyyymmdd>@budget-owl`, so a
    calendar updates an event rather than adding a duplicate when a bill is renamed or paid. Kinds
    are `bill`, `debt` and `pay`. `DTSTAMP` is the time of the fetch.
19. **RFC 5545.** `CRLF` line endings; `TEXT` values escape `\`, `;`, `,` and newlines; lines are
    folded at 75 octets without splitting a UTF-8 character. The calendar is named _"Budget
    Owl"_ (`X-WR-CALNAME`) and asks to be refreshed every six hours (`REFRESH-INTERVAL`,
    `X-PUBLISHED-TTL`).
20. **Last used** is recorded at most once an hour per link, so a calendar polling every five
    minutes does not write to the database every five minutes.

## Data model

`calendar_feeds` (V80):

| Column            | Type          | Notes                                                       |
| ----------------- | ------------- | ----------------------------------------------------------- |
| `id`              | `uuid` PK     |                                                             |
| `household_id`    | `uuid`        | with `user_id`, FK to `household_members`, `ON DELETE CASCADE` |
| `user_id`         | `uuid`        |                                                             |
| `token_hash`      | `text`        | unique; lowercase-hex SHA-256 (`CHECK`)                     |
| `include_amounts` | `boolean`     | default `false`                                             |
| `created_at`      | `timestamptz` |                                                             |
| `last_used_at`    | `timestamptz` | null until first fetched                                    |

`uq_calendar_feeds_member UNIQUE (household_id, user_id)`. `instance_settings` gains
`calendar_feeds_enabled boolean NOT NULL DEFAULT false`.

Upgrade: the table is new and empty, and the switch is off, so an upgraded instance behaves
exactly as before — no route answers anything but `404` and nothing is sent anywhere.

## API

| Method   | Path                       | Purpose                                              | Auth                               |
| -------- | -------------------------- | ---------------------------------------------------- | ---------------------------------- |
| `GET`    | `/api/calendar-feeds`      | `{ available, feeds: [...] }` — the caller's own link | any member, `VIEWER` included       |
| `POST`   | `/api/calendar-feeds`      | `{ includeAmounts? }` → `201 { id, path, createdAt, includeAmounts }`, replacing any existing link | any member; `409 calendar-feeds-off` |
| `DELETE` | `/api/calendar-feeds/{id}` | `204`; `404` for an unknown id or someone else's     | any member                          |
| `GET`    | `/cal/{token}.ics`         | the feed, `text/calendar; charset=utf-8`             | **public** — ADR-0075               |
| `GET/PATCH` | `/api/admin/settings`   | gains `calendarFeedsEnabled` (optional on `PATCH`)    | instance administrator              |

A feed summary is `{ id, createdAt, lastUsedAt, includeAmounts }`. `available` is the instance
switch, so a client can explain why there is no button rather than offer one that fails.

## UI

- **Web — Preferences → Calendar link** (`/preferences`), a card under the display preferences
  (`CalendarLinkCardComponent`). Off on the instance: a note that the administrator has not turned
  calendar links on, and no button. Otherwise: who can read a link, that a provider keeps a copy,
  and what it never shows; an _Include amounts in event titles_ tick box; **Make a calendar link**,
  or, with one, its made and last-read dates and whether it shows amounts, with **Make a new link**
  and **Turn off link**, each behind a confirmation. Once made, the full link is shown once in a
  read-only field with **Copy link** and short steps for Google, Apple, Outlook and an iPhone.
- **Phone — More → Preferences → Calendar link** (`CalendarLinkSection`), the same states and
  actions. The link is held in the section's state only, is copied to the clipboard only on
  **Copy link** (as sensitive, and taken back when it is turned off or the screen closes, as the
  invitation link is), and is built from the server address the phone signed in to
  (`buildCalendarLink`, which accepts only `/cal/<43 chars>.ics` on that origin). No share sheet
  and no `webcal://` hand-off: copying is the one deliberate route out, and iPhone's own steps
  are listed.
- **Admin → This instance** (web and phone): a **Calendar links** switch, with what it does
  (_"A link lets a calendar app read the household's bills, debt payments and paydays. Anyone who
  has a link can read it, with no sign-in. … Turning this off ends every link for good."_).
- **No QR code.** No QR library is in either client, and writing an encoder is not cheap; the
  phone app can make the member's link itself and copy it into the phone's calendar, which is what
  a QR code would have been for. Recorded under Out of scope.

## Security considerations — threat model (`/threat-model`, 2026-12-24)

### Assets

- **The household's schedule of obligations**: what it pays, to whom (bill names are often
  payees: _"Barclaycard"_, _"Dr Patel"_), when it is paid, and — with amounts on — how much it
  earns and spends each month. Over 14 months that is a detailed picture of a household's
  finances and employer.
- **The feed token**: a bearer credential for that picture, read-only, with no expiry, sitting in
  a URL that is pasted into third-party calendar services.
- **The instance's attack surface**: a new route reachable with no session.

### Actors

- An unauthenticated stranger on the internet, scanning for self-hosted finance servers.
- Someone who has obtained a link: from a calendar shared by mistake, a screenshot, a proxy log,
  a browser history, or a calendar provider.
- A member of the household reading another member's link, or using a `VIEWER`'s link to write.
- A removed member keeping a link they made while they belonged.
- A hostile page in a member's browser (CSRF against the management endpoints).

### Entry points

`GET /cal/{token}.ics` (public); `GET`, `POST /api/calendar-feeds`; `DELETE
/api/calendar-feeds/{id}`; `calendarFeedsEnabled` on `PATCH /api/admin/settings`; the nginx
`location /cal/`.

### Attacks considered

| # | Attack | Verdict and control |
| - | ------ | ------------------- |
| A1 | A stranger guesses a token. | 256 bits; infeasible. Misses are limited per address (`CalendarFeedRateLimiter`: 120 an hour), which bounds the cost of trying anyway. Behind a TLS proxy every client shares that address, so the limit can only ever refuse misses, never a working link. |
| A2 | A stranger tells "switch off", "unknown", "revoked" and "member removed" apart to learn that the instance has the feature, or that a token once worked. | One code path answers all four the same `404`, with the framework's own not-found body (`CalendarFeedIT`). |
| A3 | Timing tells the refusals apart, or leaks the token. | Every request, malformed or not, runs the same two queries: the household, then one lookup (`CalendarFeedRepository.findLive`) that checks the switch, the token's hash, the membership and the active user together, so no refusal is cheaper than another. The lookup is an index probe on a SHA-256, so a timing difference could leak at most a prefix of a hash, which leads nowhere. A valid token takes longer because it builds a calendar; that tells the caller only what the `200` already does. |
| A4 | The token leaks into a log: nginx's access log, Tomcat or Spring debug logging, an error body's `instance`, our own log lines. | nginx `location /cal/` has `access_log off`; Spring Boot's Tomcat access log is off and stays off; `CalendarLinkLogFilter` drops any line, from any logger at any level, carrying `/cal/<token>`, since `FilterChainProxy` and `DispatcherServlet` print the path at `DEBUG`; our log lines carry the feed id, never the token or its hash; `ApiProblem.instanceOf` reports the matched pattern `/cal/{file}`, never the URI; `CalendarFeedIT` captures the log at `DEBUG` for a fetch and asserts the token is absent. |
| A5 | The token leaks through `Referer` or a cache. | `Referrer-Policy: no-referrer` and `Cache-Control: no-store, private` on every feed response (asserted). The feed is plain text with no links, so a calendar app has nothing to follow. |
| A6 | A leaked link is used for ever. | Members see last-used and can delete or replace; the admin's switch ends all links; removal from the household ends a member's (FK cascade); a disabled user's link answers `404`. |
| A7 | A removed member keeps reading the household's bills. | `fk_calendar_feeds_member` deletes the row with the membership, and the fetch re-reads membership through `BillService`/`IncomeService` as the feed's user, which refuses a non-member (`CalendarFeedIT.a_removed_member…`). |
| A8 | A member reads or deletes another member's link. | Every query is `(id, household from membership, user from the security context)`; the list shows only the caller's own; `DELETE` of someone else's is `404` (`CalendarFeedIT`). |
| A9 | A `VIEWER` writes through the feed. | The route is `GET` only (`POST /cal/...` is not permitted and needs a session and CSRF like any other request); the feed reads, never writes. Creating a feed is not a write to financial data. |
| A10 | CSRF on the management endpoints. | They are ordinary authenticated routes; CSRF is unchanged. A hostile page could at most make a member a new link it cannot read (the token is in the response, which same-origin keeps from the page). |
| A11 | CSRF exemption on the feed route becomes a bypass. | It is a `GET`, which CSRF never checks; nothing is exempted. A session cookie sent with it is ignored by the controller, which reads only the token. |
| A12 | The feed's amounts leak despite "Include amounts" being off. | The flag is stored per link and checked when titles are built; `CalendarFeedIT` asserts no digit-and-currency figure appears in the default feed. |
| A13 | Account names, balances or numbers reach the feed. | The feed is built from bill and income names and dates only; `CalendarFeedIT` seeds an account with a name and last four and asserts neither appears. |
| A14 | Injection into the `.ics` (a bill name with a newline adds a `VEVENT` or an `ATTACH`). | Every `TEXT` value is escaped (`\n`, `;`, `,`, `\`) and other control characters are dropped (`IcsWriterTest`). |
| A15 | Host header injection into the link. | The server returns a path; clients add their own origin. |
| A16 | Denial of service: a loop fetching the feed, which costs 28 month projections; or a stranger's misses shutting every calendar out. | The lookup runs first: a hit is limited per token only (120 an hour), a miss per address (120 an hour). Behind a TLS proxy, the documented production setup (deploy/README.md), every client shares one address at the API and at the stack's nginx, which is why a hit is never address-limited and nginx has no `limit_req` on `/cal/`: a stranger's misses never refuse a working link (`CalendarFeedIT.a_strangers_misses…`). `429` with `Retry-After`, never a lock that does not lift. Address keys have a hard cap and a new one is refused rather than stored; token keys exist only after a live hit (`CalendarFeedRateLimiterTest`). |
| A21 | A link made while the administrator switches links off outlives the switch. | The administrator's change locks `instance_settings` `FOR UPDATE`; making a link reads it `FOR SHARE`, so it waits and is refused; a `PATCH` that says off deletes every link whatever the switch was (`CalendarFeedIT.a_link_made_while_the_switch_goes_off…`). |
| A17 | A request smuggles a long or odd path into the lookup. | `{file}` must match `^[A-Za-z0-9_-]{43}\.ics$` before anything is looked up; anything else is the same `404`. |
| A18 | Session fixation or creation by an anonymous fetch. | The route creates no session (`NullRequestCache` already; the controller never touches the session). |
| A19 | Spoofing the feed's user. | The user and household come from the stored row, never from the request; the token is the only input. |
| A20 | Repudiation: who made or ended a link. | `calendar feed created/deleted userId= feedId=` and the admin's `calendarFeedsEnabled` change are logged with ids only. |

Ruled out: **SSRF** (the server makes no outbound request — calendar apps fetch from it); **token
in a query string vs path** (both are logged by default by proxies; the path is what every
calendar app accepts, and our own proxy does not log it); **XSS** (the response is
`text/calendar` with `X-Content-Type-Options: nosniff`, and the web page renders the link with
Angular interpolation).

### Accepted risks

- **A calendar provider keeps a copy.** Subscribing in Google, Apple (iCloud) or Outlook means
  that provider's servers fetch the link and store what it shows. That is the member's choice,
  and the screen says so plainly before the link is made. Off by default, at two levels.
- **The link has no expiry.** Calendar subscriptions are expected to keep working; an expiring
  link would silently freeze a calendar. Mitigated by last-used, delete, replace and the switch.
- **nginx's error log** can include the request line when the API container is down (`upstream
  connect error ... request: "GET /cal/... HTTP/1.1"`). nginx has no way to redact that line. It
  is the operator's own box, the API being down is rare, and the token is useless while it is.
- **Rate limits are in memory and per instance**, as every other limiter's are (ADR-0026).
- **The miss limit is shared behind a TLS proxy.** Every client has the proxy's address, so a stranger's misses can use up that address's misses for an hour. Only misses are refused then; a working link still answers.
- **Tomcat's access log would record links.** It is off; an operator who turns it on (`server.tomcat.accesslog.enabled`) writes every link to disk. `deploy/README.md` says so.
- **Invitation tokens at `DEBUG`.** The same two loggers print `POST /api/invitations/{token}/accept` at `DEBUG`. Pre-existing, and outside this feature; `CalendarLinkLogFilter` covers calendar links only. Worth the same treatment.

### Tests (each fails if its control is removed)

- `IcsWriterTest`: escaping of `\`, `;`, `,`, newlines and control characters; folding at 75
  octets, never inside a UTF-8 sequence; `CRLF` endings.
- `CalendarFeedIT`: a valid token answers `200 text/calendar` with the bills, paydays and debt
  payment as all-day events and stable UIDs; no amounts by default and amounts when asked; no
  account name, last four or balance; revoked, replaced, unknown, malformed, switch-off and
  removed-member tokens all answer the identical `404`; disabled user `404`; switching off deletes
  links, and so does a `PATCH` that says off when it was already off; a link made while the switch
  goes off waits and is refused; a password change ends the link; the disabled-user and
  removed-member `404`s match an unknown token's body and headers; `Cache-Control: no-store,
  private` and `Referrer-Policy: no-referrer`; the rate limit per token and per address answers
  `429`, and a stranger's misses never stop a working link; CSRF is required to make or end a
  link from a browser, and a phone does both with its bearer token; the token is absent from a `DEBUG` log of the fetch; a bill's end
  date stops its events; a `VIEWER` may create a link; another member's link is `404` to `DELETE`
  and absent from the list; creating while off is `409`.
- `AuthorizationIT`: the three management endpoints refuse an unauthenticated caller with `401`;
  the feed route is listed among the public routes.
- `CalendarFeedUpgradeIT`: the demo fixture data upgrades across V80 with the switch off, no
  links, and `/cal/...` answering `404`.

## Edge cases

- A bill or income source created after the link was made appears on the next fetch; nothing is
  cached server-side.
- A weekly bill is ~60 events a year; a household with dozens of bills produces a few thousand
  events, a few hundred KB — fine for every calendar app.
- An irregular bill projects nothing; its recorded occurrences still appear on their dates.
- A one-time bill or payday appears once.
- Time zone: dates are calendar dates in the household's zone; all-day events carry no time, so
  a calendar in another zone shows the same day.
- An occurrence recorded after its bill's end date is kept and shown, as Bills shows it.

## Out of scope

- **A QR code on web.** No QR library in either client, and the phone can make its own link.
  Revisit if a small, audited encoder ever joins the dependencies for another reason.
- **Goals, envelopes, check-in reminders** in the feed. Not asked for; each is a new disclosure.
- **Per-event alarms (`VALARM`).** Calendar apps let the member set their own default alerts for
  a subscribed calendar.
- **An owner seeing or ending other members' links.** Removal ends them; otherwise each member's
  link is their own.
- **Editing a link's options.** Make a new one.

## Open questions

None blocking. The security-auditor review is run on the whole slice by the release lead.

## Testing notes

See the threat model's Tests above. The route tests drive real HTTP through the real filter
chain, because the controls that matter (permit-all for one route, headers, no session) live
there.
