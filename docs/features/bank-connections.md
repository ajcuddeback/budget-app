# Feature: Bank connections

- **Status:** Planned (specced; nothing is built)
- **Owner:** Repository owner
- **Last updated:** 2026-12-23
- **Related:** [ADR-0020](../adr/0020-bank-connections-use-user-credentials.md) (your own credentials, read-only,
  opt-in), [ADR-0066](../adr/0066-bank-connections-simplefin-first-credentials-sealed-with-an-instance-key.md)
  (SimpleFIN, sealing, SSRF), [file-import.md](file-import.md) (duplicate rules reused here),
  [accounts.md](accounts.md) (Correct balance), [weekly-check-in.md](weekly-check-in.md), [goals.md](goals.md),
  [deployment.md](deployment.md)

## Purpose

Link your bank accounts once and posted transactions arrive by themselves, so nobody types them in.
It uses your own SimpleFIN account, can only read, and your instance talks to SimpleFIN directly.

## User stories

- As an owner, I want to link the accounts I already have in Budget Owl to my bank, without
  duplicating what I typed.
- As a member, I want new purchases to appear on their own, and to be asked when one might be
  something I already entered.
- As a household, I want to see when Budget Owl and the bank disagree, and decide what to do.

## Rules and behavior

### Turning it on

1. **Off unless the instance has a connections key** (`BUDGETOWL_CONNECTIONS_KEY`). Without one,
   the Bank connections screen says how to enable it and offers nothing else. A key that is set but
   not 32 bytes of base64 stops the server at startup; it is never treated as "off".
2. **No outbound call, ever, until an owner connects.** With a key and no connection, nothing is
   scheduled. The status endpoint never calls out.
3. **Acknowledgement first.** Each household `OWNER`, once, before their first connect: you use
   your own SimpleFIN account under its terms; you are responsible for securing your instance;
   access is read-only; Budget Owl's makers never see your data. Who, when and which text version
   are recorded.

### Roles

4. Only an `OWNER` connects, reconnects, links, changes a link, unlinks or disconnects. `OWNER` and
   `MEMBER` press **Sync now** and answer "Same one?". A `VIEWER` sees status and questions,
   read-only. Everything is household-scoped (ADR-0008, ADR-0017).

### Connecting and linking

5. The owner pastes a **SimpleFIN setup token**. The server claims it once and keeps only the
   sealed access URL. A token already claimed is refused with advice to make a new one (and to
   disable the old one at SimpleFIN if the owner did not claim it).
6. **Connecting creates and changes nothing.** It leads to **Link accounts**, which lists every
   account SimpleFIN returns: bank name, account name, last four (only if the name ends in them),
   bank balance. Each gets one of:
   - **Link to an existing account**: same currency, not archived;
   - **Create a new account**: the user picks the type from the existing account types, because
     SimpleFIN does not reliably report one. Name, last four and opening balance are prefilled and
     editable. The opening balance is the bank balance **as of SimpleFIN's balance date**, and the
     link syncs only rows posted **after** that moment, so nothing is counted twice;
   - **Don't sync** (the default).
7. **One to one.** A bank account has at most one link, and a Budget Owl account at most one.
   An account in a currency Budget Owl does not hold can only be "Don't sync".
8. **Sync-from date**, per link. Rows dated before it are ignored. Default: the day after the
   newest transaction in that account; for an existing empty account, today ("today" per
   ADR-0053). A **new** account has no sync-from date to choose: it starts after the bank
   balance it opened with (rule 6).
   It can be moved earlier, as far as SimpleFIN's history reaches.
9. **Links can be changed or removed later.** Unlinking keeps every synced transaction and drops
   that link's unanswered questions. **Disconnect** deletes the sealed credential, all links and
   all unanswered questions, and keeps every transaction. The confirmation says so, and says to
   disable the token at SimpleFIN too.
10. **Reconnect** replaces the credential with a new setup token and keeps the links that still
    match an account.
11. **Checking and savings** are separate SimpleFIN accounts, so each links on its own.
12. **Vaults and buckets** (for example SoFi Vaults), to be confirmed against real data at the
    first connection: if the bank feeds them as separate accounts, link them like any account. If
    not (likely), link the savings account once and model each vault as a
    [Goal](goals.md) funded from it (ADR-0045).

### Syncing

13. **Schedule:** each connection with at least one link syncs every 6 hours (4 a day), and once
    right after links are saved.
14. **Sync now** on web and phone: at most once per 15 minutes per connection.
15. **Request budget:** at most 12 requests per connection in any 24 hours, counting scheduled,
    manual and account-list calls. This assumes SimpleFIN allows about 24 a day per access token.
    One sync is one request, covering all accounts.
16. **One sync per connection at a time**, enforced in the database: a lease with an expiry longer
    than the timeouts, claimed atomically. A second attempt answers `409 sync-in-progress`. The
    writing transaction re-checks the lease and that the link still exists, so a sync cannot write
    after a disconnect or unlink. It also takes the account lock a file import takes.
17. **Fetch window:** from 14 days before the last successful sync, never before the sync-from
    date. A new link, or a sync-from moved earlier, fetches from the sync-from date.
18. **Posted only** (`pending=0`; anything still marked pending is dropped).

### What a synced row does

19. **It goes straight in**, like a typed entry: it moves the account balance, has no category,
    and is marked as synced. The date is the posted date in the instance's time zone; payee and
    note are filled and normalised as in file import rule 8.
20. **Exact duplicate (tier 1): skipped silently.** A new `external_id` scheme,
    `sfin1:<64 hex>`: SHA-256 over the length-prefixed tuple (Budget Owl account id, SimpleFIN
    account id, SimpleFIN transaction id). Form and index as in
    [file-import.md rule 9](file-import.md#9-duplicate-detection).
21. **A processed row is never written twice.** Every `sfin1` id that was written, adopted or
    answered is remembered for the household, and survives unlink and disconnect. So a synced row
    someone deleted **does not come back** (file import offers a deleted row again; a sync has no
    preview in which to refuse it). To get it back, type it.
22. **Likely match (tier 2): held, not written.** Matching is file import's tier 2 (same account,
    equal amount, date within 3 days, one to one, closest first; balance corrections excluded,
    rule 9a). A recorded row already claimed by tier 1 in the same fetch is not a candidate, so two
    real identical purchases synced a day apart are not questioned.
23. **"Same one?"** has the answers and adopt rules of
    [#57](file-import.md#57-same-one-for-a-likely-match): **Same one** (the recorded row adopts the
    bank's line), **New one** (written as a new row), **Skip** (never written, never asked again).
    As in file import, a recorded row that already has an `external_id` or came from an import is
    never adopted, so only **New one** and **Skip** are offered for it. There is no batch, so
    nothing here has an "undo"; delete the row instead.
24. **An unanswered question stays held and never writes itself**, even if the row it resembled is
    later edited or deleted (the question then offers New one and Skip). Each sync does not ask it
    again. The match is re-derived when answered; if it changed, `409 bank-match-stale`.
25. **Questions are counted as "needs you"** on the Connections screen and appear in the weekly
    check-in's step 1 under *Needs you*. All unanswered ones show, whatever their date. Answers
    there write at once, outside the draft, and the step is not skipped while any is open.
26. **Uncategorised synced rows** appear in the check-in's existing Categorize step and the
    ledger's "Needs a category" queue, with no new behavior.
27. **Never attaches** to a bill, envelope or debt payment
    ([file-import.md rule 10](file-import.md#10-what-import-never-does)).
28. **Never creates a transfer.** Money moved between two linked accounts arrives as two rows, and
    the existing pairing action joins them ([rule 12](file-import.md#12-pairing-two-rows-into-a-transfer)).
    The same applies to card payments; sync asks no card-payment question.
29. A file import after a sync sees synced rows as tier-2 matches, not tier-1 (different scheme).
30. **Use the bank's row (the reverse order of rule 22).** When a synced row arrived first, every
    action that records money (*Mark received*, *Mark paid* with an amount, *Pay a card*, a goal
    set-aside or withdrawal, a debt payment) first looks for a **synced, unattached** row in the
    same account with an equal amount and a date within 3 days (closest first, balance corrections
    excluded). If one exists it is offered and preselected: *"Use the $120.00 from the bank on
    Nov 3"* or *Record a new one*. Using it **attaches** that row to the item instead of recording
    one: the row keeps its bank identity and the item links to it. Undo of the item **detaches**
    and never deletes, because the item did not record it (ADR-0045: the item owns only what it
    recorded). The server re-derives the candidate on commit; the client sends only its choice.
    Built as Phase B2, one feature at a time.

### Balances

30. Each sync stores, per link, the bank's `balance` (not the available balance) and its as-of time.
31. The account page compares it with Budget Owl's balance at the end of the as-of day, the figure
    [Correct balance](accounts.md#correct-balance-133-069) itself uses. When they differ, it shows
    both, the difference and the as-of time, and offers **Correct balance** prefilled with the
    bank's figure and date. **Nothing is ever corrected automatically.** While the account has
    unanswered questions, it says to answer those first.

### When it fails

32. A connection shows one state and its last successful sync:

| State | Means | Scheduled sync |
|---|---|---|
| `OK` | last sync succeeded | runs |
| `PARTIAL` | some accounts or rows failed; the rest were written | runs |
| `NEEDS_RECONNECT` | access refused, subscription lapsed, or the credential cannot be decrypted | stops |
| `PROVIDER_DOWN` | unreachable, timed out, or an unreadable answer | runs |
| `RATE_LIMITED` | SimpleFIN refused for volume | waits 24 hours |

SimpleFIN's `errors` messages are shown as plain text (they often say to sign in again at the
bank). A linked account missing from the answer makes the state `PARTIAL`.

## Data model

Additive only. All tables carry the household and every query filters by it.

| Table | Holds |
|---|---|
| `bank_connections` | household, provider, encrypted secret, nonce, key id, status, last sync at, last success at, last error, sync lease, created by, created at |
| `bank_account_links` | connection, SimpleFIN account id (hashed), Budget Owl account (unique), sync-from date, bank balance `NUMERIC(19,4)`, balance as-of, last synced at |
| `bank_sync_runs` | connection, trigger, start, end, outcome, counts (written, skipped, held, rejected) |
| `bank_pending_matches` | link, `sfin1` id (unique per household), the held row (date, amount, payee, note) |
| `bank_seen_transactions` | household, `sfin1` id (rule 21); not tied to a connection |
| `bank_connection_events` | household, actor, event, time, counts; survives disconnect |
| `connection_acknowledgements` | user, household, text version, time |

`transactions` gains a nullable `source` (`SYNC` for rows a sync wrote; null for everything
existing) and the `sfin1` scheme. Nothing is backfilled.

**Upgrading an existing install:** new empty tables and one null column. No balance, row or screen
changes until an owner connects; a phone a release behind sees synced rows as ordinary
transactions. The upgrade is tested against the demo fixtures.

Migration: the next free `V<n>__bank_connections.sql`.

## API

All amounts are strings (ADR-0006). Nothing returns the setup token or access URL. Another
household's id is `404`; a disallowed role is `403`.

| Method | Path | Purpose | Who |
|---|---|---|---|
| `GET` | `/api/bank-connections/status` | key configured, caller has acknowledged, needs-you count | any member |
| `POST` | `/api/bank-connections/acknowledgement` | record it | `OWNER` |
| `POST` | `/api/bank-connections` | `{ "setupToken" }`; claim and seal. `201` | `OWNER` |
| `PUT` | `/api/bank-connections/{id}/credential` | reconnect with a new setup token | `OWNER` |
| `GET` | `/api/bank-connections` | state, last success, messages, links with balances | any member |
| `GET` | `/api/bank-connections/{id}/provider-accounts` | accounts at SimpleFIN, current links, suggested link and sync-from. Calls out | `OWNER` |
| `PUT` | `/api/bank-connections/{id}/links` | save the Link accounts choices; all or nothing | `OWNER` |
| `PATCH` | `/api/bank-account-links/{id}` | change sync-from | `OWNER` |
| `DELETE` | `/api/bank-account-links/{id}` | unlink | `OWNER` |
| `POST` | `/api/bank-connections/{id}/sync` | Sync now | `OWNER`, `MEMBER` |
| `GET` | `/api/bank-matches` | open questions | any member |
| `POST` | `/api/bank-matches/{id}/answer` | `SAME`, `NEW` or `SKIP`, with the match token from the list. `@Idempotent` | `OWNER`, `MEMBER` |
| `DELETE` | `/api/bank-connections/{id}` | disconnect | `OWNER` |
| `GET` | `/api/admin/bank-connections/events` | connection events, counts only | instance administrator |

Account responses gain an optional `bank` object (balance, as-of, difference, open questions).
A suggested link is same currency and last four or name; it is never applied without a save.

Errors: `409 connections-not-configured`, `409 acknowledgement-required`, `409 sync-in-progress`,
`409 bank-match-stale`, `409 account-already-linked`, `422 link-currency-mismatch`,
`422 setup-token-rejected`, `429` (rules 14, 15), `502 provider-unavailable`. Nothing changes for
existing endpoints except added response fields.

## UI

Web and phone ship every screen, with existing components and tokens.

- **Settings → Bank connections:** how to enable it (no key), or the acknowledgement, the setup
  token field, and each connection with state, last success, needs-you count, **Sync now**,
  Reconnect, Link accounts, Disconnect.
- **Link accounts:** one card per bank account with the three choices and the sync-from date.
- **"Same one?":** each held row beside the entry it resembles, with the answers. Also in the
  check-in.
- **Account page:** "Synced" note with last sync time, and the balance-difference prompt (rule 31).

## Security considerations

To be threat-modelled (`/threat-model`) before Phase A.

- **Authorization:** rule 4, checked in the service before any lookup. The scheduler acts per
  connection and takes the household from the connection row only.
- **The credential.** The setup token is a base64 claim URL; one `POST` to it returns an access URL
  with Basic-auth credentials, the long-lived secret.
  - The setup token is never stored or logged.
  - The access URL is sealed with AES-256-GCM: random 96-bit nonce per encryption, AAD binding
    connection id and household id, key id stored beside it.
  - Rotation: set the new key, and the old one as `BUDGETOWL_CONNECTIONS_KEY_PREVIOUS`; rows are
    decrypted with it and re-encrypted at startup.
  - Never returned by an API, logged, or put in an exception or error body. A test captures logs
    at `DEBUG`, including validation failures and HTTP client loggers.
  - A lost or wrong key means reconnecting. No financial data is lost.
- **Where the key lives:** `.env`. The Proxmox bootstrap generates it for a new install and
  `deploy/upgrade.sh` appends one if missing, never changing an existing value. A hand install
  follows `.env.example`. **`backup.sh` archives do not contain it** (deployment rule 2): keep it
  with the copy of `.env` in a password manager. A whole-VM backup (vzdump) does contain it,
  beside the database. A restore with the same `.env` keeps the connections; with a new key they
  show `NEEDS_RECONNECT`.
- **SSRF.** The claim URL and access URL are untrusted:
  - `https` only; host on an allowlist, by default the SimpleFIN Bridge hosts, replaced by
    `BUDGETOWL_SIMPLEFIN_HOSTS` for another bridge;
  - no redirects;
  - private, loopback and link-local addresses refused after DNS resolution, and the connection is
    made to the address that was checked;
  - credentials sent as a header, not left in the URL handed to the client;
  - connect timeout 10 s, read timeout 60 s, response cap 10 MB.
- **Provider data is untrusted:** amounts parsed from strings to `BigDecimal`, scale at most 4,
  within `NUMERIC(19,4)`; dates and currency validated; strings length-capped and stripped of
  control characters; descriptions and error messages rendered as text, never markup. A bad row is
  rejected and counted, not repaired. At most 10,000 rows a sync.
- **Audit:** connect, reconnect, link, unlink, disconnect and every sync outcome are recorded with
  actor (or "schedule") and counts. Never amounts, payees, account names or numbers.
- Held rows are financial data: household-scoped like transactions.

## Edge cases

- **The row synced before the household recorded it elsewhere.** Covered by rule 30: the action
  offers the bank's row instead of recording a second one. Where someone records new anyway, the
  balance difference exposes the double.
- **Balance correction, then an older row syncs:** the difference reappears; delete the correction.
- **Sync-from moved earlier** over typed history: matches are held, the rest is written. The screen
  says the opening balance may then need changing.
- **Bank reissues transaction ids:** old rows are no longer claimed by tier 1, so the new ids are
  held as questions (New one or Skip), not doubled.
- **A linked account is archived:** its link stops syncing until unarchived or unlinked.
- **Claim succeeds but the response is lost:** the token is spent; make a new one.
- **Restoring an old backup** can bring back a since-disconnected connection. Disabling the token
  at SimpleFIN is what ends access.

## Out of scope

- Other providers (Plaid, GoCardless Bank Account Data): future, behind `BankDataProvider`.
- Pending transactions (ADR-0066).
- Payments or any write scope (ADR-0020).
- Automatic categorising, bill attaching, transfer pairing or balance correction.
- A sync schedule the user can configure.
- A SimpleFIN bridge on a private address (the SSRF rule refuses it).

## Phasing

One PR each. No CI test touches the network.

- **A. Secrets and client:** key config, Compose and deploy scripts, sealing and rotation, `BankDataProvider`, the
  SimpleFIN client with SSRF controls, a fake provider with WireMock-style fixtures.
- **B. Engine:** migration, acknowledgement, connect, link, sync, scheduler, questions, API.
- **B2. Use the bank's row (rule 30):** server and both clients for Mark received, Mark paid, Pay
  a card, goals and debt payments. Ships with or right after C and D, so a synced household
  never meets the double-recording trap.
- **C. Web:** all screens, the check-in step, the account prompt. Update weekly-check-in.md and
  accounts.md.
- **D. Phone:** the same screens.
- **E. User guide:** getting a SimpleFIN token, linking, and the vaults guidance (rule 12).

The server releases before a phone build that needs it. Until D ships, web and phone differ, so A
to D go into one release.

## Open questions

Each is answered by the owner's first real connection or SimpleFIN's current documentation.

- Do SoFi Vaults arrive as separate accounts?
- SimpleFIN's exact rate limit (assumed about 24 requests a day per access token; rule 15).
- SimpleFIN's history window (assumed about 90 days, possibly less per bank).
- Does `posted` carry a usable time of day, or a UTC date that the instance time zone would shift
  by one (rule 19)?
- Do card balances arrive negative when owed, as Budget Owl stores them (rule 31)?

## Testing notes

- Every write test asserts the **account balance**, not only rows.
- Same fetch twice writes nothing; a deleted synced row stays deleted; identical purchases on
  consecutive days both arrive.
- A held row changes no balance until answered; each answer's balance effect.
- Scheduled and manual sync racing; disconnect during a sync.
- Role and cross-household tests for every endpoint.
- SSRF: redirect, private address, DNS rebinding, off-list host, oversized body, slow body.
- Sealing: tampered ciphertext and swapped connection or household fail; rotation; missing key.
- No key, or no connection: no outbound call.
