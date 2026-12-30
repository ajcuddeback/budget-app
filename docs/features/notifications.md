# Feature: Notifications to a self-hosted ntfy server or a webhook

- **Status:** Shipped — API, web, phone and user guide (0.7.0, #152)
- **Owner:** Repository owner
- **Last updated:** 2026-12-25 (the server keeps its own key, ADR-0077)
- **Related:** ADR-0074, ADR-0066 (the instance key), ADR-0016, ADR-0050, ADR-0070 (System health),
  [bills-and-income.md](bills-and-income.md), [bank-connections.md](bank-connections.md),
  [admin-console.md](admin-console.md)

## Purpose

A household member gets a nudge on their phone or in their home automation when something needs
them: a bill is due in a day or three, a debt payment is coming up, a bank connection has stopped
syncing, or (for the person who runs the server) a background job has failed. Nightjar Budget pushes the
nudge to **a destination the member chooses**: an ntfy topic (ntfy is a small push server people run
themselves) or any webhook URL. Nothing is sent until the administrator switches notifications on
for the instance and the member sets up their own destination. By default a message says only that
something is due, never what or how much.

## User stories

- As the person who runs the server, I want notifications off until I switch them on, and to name
  exactly which servers on my home network may receive them.
- As a member, I want a reminder the day before a bill is due, so I am never late.
- As a member, I want to choose what each message says: nothing identifying by default, or names and
  amounts if my ntfy server is my own.
- As a member, I want to send a test and see whether delivery is working.
- As the administrator, I want to hear when a System health job fails.

## Rules and behavior

### The instance switch

1. **Off by default.** `instance_settings.notifications_enabled` (V79) is false on every install,
   fresh or upgraded. With it off, nothing is sent, the job does nothing, and members' settings are
   kept but cannot be changed.
2. **Needs the instance key.** Destinations are sealed with the connections key (ADR-0066):
   `BUDGETOWL_CONNECTIONS_KEY` when set, else the key file the server makes and keeps itself
   (ADR-0077), so a key is almost always there. With none (the key folder could not be used), the
   switch cannot be turned on (`422 notifications-no-key`) and Admin says so. Turning it off is
   always allowed.
3. **Servers on the home network are an allowlist the administrator types,**
   `notifications_lan_hosts`, empty by default: at most 10 exact `host` or `host:port` entries
   (`ntfy.lan`, `192.168.1.20:8080`, `[fd00::5]:8443`). An entry without a port means the scheme's
   own port (443, or 80 for `http`). A destination is **listed** only when its host and port are an
   entry exactly. Then, and only then:
   - it may resolve to a private address (10/8, 172.16/12, 192.168/16, 100.64/10, fc00::/7), and
     every address it resolves to must be private (or public over `https`);
   - it may use `http://`, and then every address must be private;
   - it may be a single-label name (`ntfy`, `db`): one that is not listed is refused at save.

   **Refused even when listed:** loopback, unspecified, link-local, multicast, cloud metadata
   (`169.254.169.254`, `168.63.129.16`, `100.100.100.200`, `fd00:ec2::254`, `fd20:ce::254`), the
   Docker bridge gateway `172.17.0.1`, the server's real default gateways (from `/proc/net/route`
   and `/proc/net/ipv6_route`; a table that cannot be read refuses every private address of its
   family), the first host of each of the server's subnets (Compose networks' `172.18-31.x.1`), and
   every address of the server's own network interfaces. An entry that
   is an IP address must be a private one that is not on that list; `localhost` is refused.
   Anything private and unlisted is refused, as is every port below 1024 but 80 and 443.
4. Both are on the admin settings `PATCH` (`notificationsEnabled`, `notificationsLanHosts`, which
   replaces the whole list), administrator-only like every other field there. A refused entry is
   `400 validation-failed` naming `notificationsLanHosts` and the entry's index, never its text.

### A member's destination

5. **One destination per member**, of one kind:
   - **`NTFY`**: a server URL (blank by default; there is no built-in server), a topic, and an
     optional access token. The message is `POST`ed to `<server>/<topic>`, with the token as
     `Authorization: Bearer`.
   - **`WEBHOOK`**: one URL. The message is `POST`ed to it as JSON (rule 18).
6. **What is accepted.** `https://` (or `http://` to a listed host, rule 3), a host name or an IP address, an
   optional port, a path; no user name or password in the URL, no fragment. An ntfy server URL has no
   query; a webhook URL may (some webhooks carry their key there). At most 2,048 printable ASCII
   characters. An ntfy topic is 1 to 64 of `A-Za-z0-9_-`; a token is 1 to 256 printable ASCII
   characters with no spaces.
7. **Every part of it is a secret.** The URL (and so the topic) and the token are sealed with
   AES-256-GCM under the instance key, each bound to the member and the household (ADR-0074), and
   never returned. The API returns the kind, **the host** (and port, when not the default), and
   whether a token is saved. The Settings screen shows "ntfy at ntfy.example.org · token saved".
8. **Changing it replaces it whole.** A new server URL and topic are typed every time. The saved
   token may be kept (`keepToken`) **only when the scheme, host and port are unchanged** (the saved
   URL is opened and compared), so `https` to `http` never keeps it, and a token is never
   sent to a server other than the one it was saved for (`422 notification-token-host-changed`).
9. **Removing it** deletes the sealed values. The alert choices stay.
10. **Who.** Every member may set up, change, test and remove **their own** destination and alerts,
    a `VIEWER` included: it is their own setting, and an alert only reads what they may already read.
    Nobody can see or change another member's.

### Alerts

11. Each alert has its own switch. Defaults when a destination is first saved: bills due and debt
    payments due on, bank sync on, System health on for the administrator. All are off until then.
    - **A bill is due soon** — an unpaid, unskipped occurrence of an active bill not linked to a
      debt, falling **between today and `leadDays` days ahead** (1 or 3; the member's choice,
      default 1). Today is the instance's (ADR-0053).
    - **A debt payment is due** — the same, for a bill linked to a debt (a debt's payment date is its
      bill's; debts have none of their own).
    - **Bank sync needs attention** — a connection that is `NEEDS_RECONNECT`, `SUSPENDED` or
      `KEY_UNAVAILABLE`, or one that has been `PROVIDER_DOWN`, `PARTIAL` or `RATE_LIMITED` with no
      successful sync for 24 hours.
    - **A System health job failed** — administrator only: a registered background job whose last
      run ended `FAILED` or `PARTLY_FAILED` (ADR-0070), **at most once per job per day** (UTC), since
      a job failing every ten minutes is one problem and the run records start again at a restart.
      The switch is refused (`403 not-instance-admin`) to anybody else, and the alert stops if the
      person stops being the administrator.
12. **Only what the member may read.** Alerts are worked out through the same household-scoped,
    membership-checked services the member's own screens read (`BillService.list`,
    `BankConnectionService.list`), as that member. A member who has left the household gets nothing.

### Delivery

13. **A scheduled sender** looks every 15 minutes (`NOTIFICATIONS`, on System health). It does
    nothing while the instance switch is off or there is no key. It is off in the test suite
    (`budgetowl.notifications.scheduler-enabled=false`).
14. **Once, ever, per thing per member.** Each alert has a key: the bill and the occurrence's due
    date; the connection, its state and its last success; the job and the day. The key is
    **claimed in `notification_deliveries` (V79) and committed before anything is sent**, under a
    unique `(user_id, alert_key)`, so a second run, a second server process or a restart cannot send
    it again. A claim whose send never finished (the server stopped mid-send) is never retried:
    a missed reminder is better than a repeated one. **Only a send that failed before its
    connection was made is retried** (an address refused, no route, a refused connection, a failed
    TLS handshake): it cannot have arrived. Once connected, the request may have been written, so a
    late answer, no answer or an error status is final (`GAVE_UP`), never sent again.
15. **Several at once are one message.** New alerts of one kind in one pass go in one message ("3 bills
    are due in the next 3 days"), at most one message per kind per member per pass.
16. **Failure backs off, and shows.** Every failure puts the destination in backoff: 15 minutes,
    doubling to 12 hours, reset by a success or a successful test. A send that failed before
    connecting marks its claim `FAILED` with when to try again, and is retried while its alert still
    stands (the bill still unpaid and not yet past), up to 5 attempts, then `GAVE_UP`. The Settings screen shows the last success, the last
    failure and its reason, and when the next try is.
17. **Kept 90 days.** Claims older than that are deleted by the job.
18. **What is sent, exactly.**
    - ntfy: the message as the plain-text body, `Title: Nightjar Budget`, the token if saved. Nothing else.
    - Webhook: `{"source":"budget-owl","event":"BILL_DUE","title":"Nightjar Budget","message":"…","count":1,"sentAt":"2026-12-24T09:00:00Z"}`.
      `event` is one of `BILL_DUE`, `DEBT_PAYMENT_DUE`, `BANK_SYNC`, `SYSTEM_HEALTH`, `TEST`.
    - No ids, no account numbers, no balances, ever.
19. **Content privacy.** By default a message carries **no names and no amounts**: "A bill is due
    tomorrow. Open Nightjar to see it." With **Include names and amounts** on (off by default), it
    names the bill and its expected amount ("Rent is due tomorrow: 1200.00 GBP."), the Nightjar Budget
    accounts of a bank connection, or the job. Never a balance, an account number, a payee, or a bank's
    own account name. At most five items are named; the rest are counted.
20. **Send a test** sends one `TEST` message now and answers whether it was delivered. At most one
    every 10 seconds per member (`429 rate-limited`). It records its outcome like any send.

## Data model

Migration `V79__notifications.sql`:

- `instance_settings.notifications_enabled` (`boolean NOT NULL DEFAULT false`) and
  `instance_settings.notifications_lan_hosts` (`text[] NOT NULL DEFAULT '{}'`, at most 10, no
  nulls). Existing installs read "off" and an empty list, as they behave today.
- `notification_settings` — one row per member who has opened the screen and saved: `user_id`
  (PK), `household_id`, the alert switches, `lead_days` (1 or 3), `include_details`, the destination
  (`destination_kind`, `destination_host`, sealed URL and its nonce and key id, sealed token and its
  nonce and key id — all null together), delivery state (`last_success_at`, `last_failure_at`,
  `last_failure`, `last_failure_status`, `consecutive_failures`, `retry_after`), `created_at`,
  `updated_at`, `version`.
- `notification_deliveries` — one row per alert claimed: `id`, `user_id`, `household_id`, `kind`,
  `alert_key`, `status` (`SENDING`, `SENT`, `FAILED`, `GAVE_UP`), `attempts`, `next_attempt_at`,
  `created_at`, `updated_at`. `UNIQUE (user_id, alert_key)`.

No existing row changes meaning; both new tables start empty.

## API

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/notification-settings` | The caller's settings, the instance state, delivery state | any member |
| `PATCH` | `/api/notification-settings` | Alert switches, `leadDays`, `includeDetails` (with `version`) | any member, own |
| `PUT` | `/api/notification-settings/destination` | Set or replace the destination | any member, own |
| `DELETE` | `/api/notification-settings/destination` | Remove it | any member, own |
| `POST` | `/api/notification-settings/test` | Send one test message now | any member, own |

The admin settings `GET`/`PATCH` gain `notificationsEnabled`, `notificationsLanHosts` (a list) and
`notificationsConfigured` (whether the instance key is set).

`GET /api/notification-settings`:

```json
{
  "available": true, "instanceEnabled": true, "keyConfigured": true, "lanHosts": [],
  "destination": { "kind": "NTFY", "host": "ntfy.example.org", "tokenSaved": true },
  "billsDue": true, "debtPaymentsDue": true, "bankSync": true, "systemHealth": false,
  "systemHealthOffered": false, "leadDays": 1, "includeDetails": false,
  "lastSuccessAt": "2026-12-24T09:00:00Z", "lastFailureAt": null, "lastFailure": null,
  "lastFailureStatus": null, "retryAfter": null, "version": 3
}
```

`lanHosts` is the administrator's home-network list, sent to the administrator only; it is empty
for everybody else.

`PUT …/destination`: `{"kind":"NTFY","serverUrl":"https://ntfy.example.org","topic":"budget","token":"tk_…","keepToken":false}`
or `{"kind":"WEBHOOK","webhookUrl":"https://hooks.example.org/abc"}`.

`POST …/test` answers `200 {"delivered":true}` or `200 {"delivered":false,"failure":"REJECTED","status":401}`.

`lastFailure` / `failure` codes: `ADDRESS_REFUSED` (the host resolves to an address that is not
allowed), `UNREACHABLE` (no answer, a timeout, or TLS failed), `REJECTED` (the server answered with
an error or a redirect; `status` says which), `KEY_UNAVAILABLE` (the instance key that sealed it is
gone; set it up again).

Errors: `notifications-off` (422, the instance switch is off), `notifications-no-key` (422),
`notification-destination-invalid` (400, with `field`), `notification-destination-missing` (409, no
destination to test), `notification-token-host-changed` (422), `stale-version` (409),
`not-instance-admin` (403, `systemHealth` for a non-administrator), `rate-limited` (429).

## UI

- **System health** lists the sender as **Notifications** (`NOTIFICATIONS`, every 15 minutes), Off
  while the switch is off or there is no key.
- **Admin → This instance → Notifications**: what the switch does, exactly what is sent and to
  whom, a Turn on/Turn off button (or, without the key, how to add one), and under it **Servers on
  your own network**: "Only these addresses on your own network can receive notifications.", the
  listed hosts each with Remove, a box and Add (each change saves the whole list), and the line that
  this server itself and metadata addresses are always refused.
- **Settings (web: Preferences, a Notifications card; phone: More → Preferences, the
  Notifications card's **Bills, debts and bank sync** row, its own screen at
  `/more/preferences/notifications`)**. On the phone the same card also holds **Card reminders**,
  the phone's own local notification for an unpaid card charge (money-flow.md, "Card reminders";
  ADR-0080): a different thing, needing no server and no setup, so the two rows name what each
  covers and neither switches the other. No server alert covers card charges, so nothing is
  reminded of twice. A card reminder names its card when **Include names and amounts** is on **or**
  the phone's own **Name the card in reminders** is (0.9.2, #199); turning the server setting off
  does not turn the phone's off.
  - Instance off: one line, "Your administrator has not turned notifications on."
  - No destination: choose ntfy or webhook, fill the fields, Save. The help under the server says a
    self-hosted ntfy is recommended and that the public ntfy.sh can read what is sent.
  - With one: "Sending to ntfy at ntfy.example.org · token saved", **Send a test**, Change, Remove;
    the alert switches, "How far ahead" (1 or 3 days), **Include names and amounts** with what that
    means; and the delivery line (last delivered, or the last failure and when the next try is).

## Security considerations

### Assets

- **The destination URL, ntfy topic and token.** Whoever holds a topic on a public ntfy server can
  read every message; a webhook URL is usually its own credential; a token grants publishing (and
  on ntfy often reading). Sealed at rest, never returned.
- **What a message says about the household**: that a bill is due, a bank connection is broken; with
  details on, bill names and amounts. It leaves the server for a host the member picked.
- **The server's network position.** The server will make HTTP requests to a member-supplied URL:
  the classic server-side request forgery surface (the admin interface of the router, a cloud
  metadata service, the database, the Nightjar Budget API on loopback).
- **The instance key**, unchanged: notifications reuse it.

### Actors and entry points

Entry points: the five `/api/notification-settings` routes, two admin settings fields, the
`NOTIFICATIONS` job. Actors: a stranger (no session); a member (any role) attacking another
member's settings or using the server to reach places it should not; a hostile page (CSRF); a
destination server that is hostile (redirects, slow answers, huge bodies, DNS rebinding); someone
holding a database backup.

### Attacks considered

| # | Attack | Verdict and control |
|---|---|---|
| A1 | A member `PUT`s a webhook of `http://127.0.0.1:8080/api/...` or `https://169.254.169.254/...` and reads the result with *Send a test* | **Real.** `NotificationUrlPolicy` (scheme, shape) and `NotificationAddresses` (every resolved address) refuse loopback, link-local, `0/8`, multicast, reserved, documentation, 6to4 and metadata addresses (`169.254.169.254`, `168.63.129.16`, `100.100.100.200`, `fd00:ec2::254`) always, the Docker gateway and the server's own addresses too, and private ranges unless the host and port are listed. The answer is never returned: only delivered or a coarse code and an HTTP status |
| A2 | DNS rebinding: a host resolves public at save, private at send | **Real.** Nothing is checked at save but the shape; the check runs at every send, on the exact addresses the socket connects to (one lookup, `NotificationDnsResolver`, the client connects only to what it returned) |
| A3 | A redirect from a public destination to an internal one | **Real.** Redirects are never followed; a `3xx` is `REJECTED` |
| A4 | A hostile destination that never answers, or streams a gigabyte | **Real.** One 5-second deadline over the whole exchange, cancelled on expiry; at most 4 KB of a response read, the stream never closed normally (a close could drain it), the request cancelled and the connection dropped unread; no decompression |
| A5 | `http://` to the internet, so messages and the token travel in clear | **Real.** `http` only to a listed host, and only when every address it resolves to is private (checked at connection, not only at save) |
| A5b | With home-network delivery allowed, a member aims at `http://db:5432`, the Docker gateway `172.17.0.1:2375`, the router's admin page or the server's own address | **Real.** No blanket switch: only exact host:port entries the administrator typed; single-label names need an entry; the gateway, the server's own interface addresses, loopback, link-local and metadata are refused even when listed, and refused as entries |
| A6 | Member B reads or changes member A's destination | **Real.** No id in any path: every route acts on the caller's own row (`user_id` from the security context). The response never carries the URL or token, even to its owner |
| A7 | A `VIEWER` uses this to write household data | Ruled out: nothing here writes household data; the alerts read through the services a `VIEWER` already reads. A `VIEWER` may write their own notification settings by design (rule 10) |
| A8 | A non-administrator subscribes to System health | **Real** (job names and failure timing are instance information). `403 not-instance-admin`; checked again at every send |
| A9 | A database backup or dump yields the topic, token, webhook | **Real.** AES-256-GCM under the instance key from the environment or the server's key file (never in a backup, ADR-0077), AAD binding purpose, member and household (ADR-0074), so a ciphertext copied to another member's row does not open |
| A10 | A secret leaks into a log or an error | **Real.** `Secret`'s `toString` is redacted; exception messages from the HTTP client are never logged (the type only); Apache HttpClient's own logging is silenced below `WARN` (as ADR-0066); a validation error names the field, never the value |
| A11 | The token is sent to a different host, or downgraded to `http`, after the member edits the server | **Real.** `keepToken` only with the same scheme, host and port, compared on the opened saved URL (rule 8) |
| A12 | Spam a destination through *Send a test*, or map the network by its answers or timing | **Real, bounded.** One test per 10 seconds per member; an unreachable or refused test always takes the full deadline, so its timing says nothing; codes are coarse (no "connection refused" versus "timeout"); a name that resolves to an unlisted private address reads as unreachable, the same as a name that does not resolve, so internal names cannot be mapped; private addresses need an entry on the administrator's list, which members are not shown |
| A13 | A restart, two processes, or a retry after a late answer send the same reminder twice | **Real.** Claim committed before send, unique `(user_id, alert_key)`, a `SENDING` claim never retried, and only a send that failed before connecting is retried |
| A14 | A message leaks names or amounts to a public ntfy server the member did not realise was public | **Real.** Off by default; the switch explains it; the server help text warns about ntfy.sh |
| A15 | A huge message or header injection through a bill name | Ruled out for headers: the only header carrying text is the fixed `Title`. The body is plain text or JSON written by a JSON writer; names are cut to 60 characters and control characters removed |
| A16 | CSRF from a hostile page changes the destination to the attacker's | **Real.** Standard CSRF on the session transport; tested |
| A17 | The server proxy settings send the request elsewhere, defeating the address check | **Real.** Direct sockets, no proxy (as ADR-0066) |
| A18 | A lot of members times a lot of bills floods a destination | Bounded: one message per kind per member per pass, 200 bills per household (BillService cap) |

### Controls and where they are enforced

- `NotificationUrlPolicy` (service): scheme, host shape, port, no user info, no fragment, query only
  for webhooks, length, printable ASCII; ntfy topic and token patterns. Bean Validation lengths on the
  request first.
- `NotificationAddresses` + `NotificationDnsResolver` (service, at connection): the address rules,
  every address of the answer, no second lookup.
- `NotificationHttpClient` (service): direct socket, no redirects, retries, cookies, compression;
  one deadline; at most 32 response headers of 1 KB and a 4 KB body read; a fresh connection per send.
- `SecretSealer` purpose-bound sealing (ADR-0074): the URL and the token.
- `NotificationSettingsService`: own row only; instance switch; administrator check for
  `systemHealth`; `keepToken` host check; test rate limit.
- `NotificationJob` + `notification_deliveries` unique index: once only, claim before send.
- `NotificationContent`: names and amounts only with `include_details`; never balances or numbers.

### Tests

- `LanHostsTest`: entries normalised, the always-refused ones refused, at most 10, exact host and
  port matching.
- `NotificationAddressesTest`: every refused range (the Docker gateway and this server's own
  interface addresses included), private ranges listed and unlisted,
  `http` only to private addresses.
- `NotificationUrlPolicyTest`: schemes, user info, fragments, queries, ports, lengths, topics, tokens.
- `NotificationHttpClientTest` (local HTTPS stub): delivers; refuses loopback, metadata and private
  addresses with the production rules and never connects; refuses a redirect; times out; caps the read;
  sends the token only as `Authorization`.
- `NotificationContentTest`: no names or amounts by default; names and amounts when on; never a
  balance or account number.
- `NotificationIT` (local stub): `401`, CSRF `403`, a `VIEWER` may set their own, the response never
  contains the URL, topic or token, the instance switch, `notifications-no-key`, `keepToken` across
  hosts, `systemHealth` for a non-administrator, test rate limit, both transports.
- `NotificationJobIT`: a bill due tomorrow is sent once; a second run and a "restart" (a new job
  object over the same database) send nothing more; a claim left `SENDING` is never resent; a
  failure backs off and shows on `GET`; content carries no names or amounts unless turned on;
  nothing is sent with the switch off; System health alerts reach the administrator once and never
  a member; the sender reads Off on System health while switched off.
- `NotificationsUpgradeIT`: V79 over a V76 install shaped like the demo household: both switches
  off, both tables empty, balances unchanged, the sender does nothing.
- `SecretBindingSealTest`: a bound secret opens only for its member, household and purpose, never
  as a bank credential, and re-seals under a rotated key.

### Accepted risks

- **A member can make the server send a `POST` to any public HTTPS address**, with a fixed body
  shape. That is the feature. The body is Nightjar's own text, the answer is never shown, and it
  is at most one test per 10 seconds.
- **A listed host can receive a `POST` from any member**, to any path on it. The administrator
  lists it knowing that; nothing unlisted on the network can be reached.
- **A name entry trusts that name's DNS.** `ntfy.lan` lets through whatever private address the
  DNS answers for `ntfy.lan`, on that port. Where the administrator does not control the DNS, an
  IP-literal entry (`192.168.1.20:8080`) is the one to use; the admin screen says so.
- **A crash between claiming and sending loses that one reminder** (rule 14). Chosen over a repeat.
- **Messages are in English** whatever the member's language: the server has no translations.

## Edge cases

- A bill paid or skipped before the reminder goes is not reminded about. A bill paid after is not
  "un-reminded".
- A member who changes `leadDays` from 1 to 3 gets reminders for the newly included days; anything
  already reminded is not repeated.
- Turning the instance switch off and on again resends nothing already sent.
- A destination sealed under a key that is no longer configured reads `KEY_UNAVAILABLE` and is not
  tried until it is set up again.
- A month boundary: a lead of 3 days on the 30th reads the next month's bills too.
- **Key rotation.** `NotificationKeyRotation` re-seals every destination under the current key at
  start-up, as the bank credentials are (ADR-0066 rule 3c).
- **Ports.** A URL may name the scheme's own port or any port from 1024 up; 1 to 1023 (mail and
  other system services) are refused.
- **Upgrading.** An existing install sees Notifications in Admin, off, and nothing else changes.

## Out of scope

- Email, SMS, or push through Apple or Google: they need a service we or the member do not run.
- A built-in default ntfy server: blank on purpose, so nothing is sent anywhere until the member
  chooses a server.
- Translated messages; per-bill reminder choices; quiet hours.
- Card payment due dates and other alerts (low balance, over budget): later, each with its own switch.

## Open questions

- None blocking. Whether to add quiet hours is for the owner once it is in use.

## Testing notes

See the threat model's Tests above. The idempotency test must use a fresh job object over the
same database to stand in for a restart, and assert the stub received exactly one request.
