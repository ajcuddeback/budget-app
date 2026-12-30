# Feature: Bank connections

- **Status:** In progress. Phases A (keys, sealing, the SimpleFIN client), B (the engine and
  API), B2 (use the bank's row) and C (the web screens) are built
- **Owner:** Repository owner
- **Last updated:** 2026-12-27 (what a sync logs, ADR-0090; before that the Admin switch and the server's own key, #158, ADR-0077; why a call
  to SimpleFIN failed, version 2 answers, #159; transfers and card payments matched after a sync,
  #162, ADR-0082)
- **Related:** [ADR-0020](../adr/0020-bank-connections-use-user-credentials.md) (your own credentials, read-only,
  opt-in), [ADR-0077](../adr/0077-the-server-keeps-the-connections-key-in-its-own-key-file.md) (the key file and the switch),
  [ADR-0066](../adr/0066-bank-connections-simplefin-first-credentials-sealed-with-an-instance-key.md)
  (SimpleFIN, sealing, SSRF), [file-import.md](file-import.md) (duplicate rules reused here),
  [accounts.md](accounts.md) (Correct balance), [weekly-check-in.md](weekly-check-in.md), [goals.md](goals.md),
  [ADR-0082](../adr/0082-synced-transfers-and-card-payments-pair-themselves-when-unambiguous.md) (matching),
  [deployment.md](deployment.md)

## Purpose

Link your bank accounts once and posted transactions arrive by themselves, so nobody types them in.
It uses your own SimpleFIN account, can only read, and your instance talks to SimpleFIN directly.

## User stories

- As an owner, I want to link the accounts I already have in Nightjar Budget to my bank, without
  duplicating what I typed.
- As a member, I want new purchases to appear on their own, and to be asked when one might be
  something I already entered.
- As a household, I want to see when Nightjar Budget and the bank disagree, and decide what to do.

## Rules and behavior

### Turning it on

1. **Off until the administrator turns it on, and only with a usable key** (ADR-0077). The switch
   is **Bank connections** in Admin → This instance (`bankConnectionsEnabled`, V84), on the web and
   the phone, like the other integrations: off on a new install, and turned on by V84 where any
   household already had a connection. Turning it on needs a usable key (`422
   bank-connections-no-key`). **Off**, nothing talks to the bank: the notice, connect, reconnect,
   listing the bank's accounts, saving links, Resume and Sync now answer `409 bank-connections-off`,
   and the schedule skips (System health shows Bank sync as Off). Everything stored stays and stays
   usable: the list, the questions, Use the bank's row, changing Sync from, unlinking and
   Disconnect. The Banks screen says so in one sentence: to the administrator, that it is off until
   they turn it on in Admin; to everyone else, that it is off until whoever runs the server turns
   it on.
   **The key** is `BUDGETOWL_CONNECTIONS_KEY` when it is set, else the server's own (rule 3a).
   Without a usable one (rare: the key folder could not be used), the screen says so, the switch
   cannot be turned on, and only listing and **Disconnect** work. A variable that is set but not 32
   bytes of base64 stops the server at startup; it is never treated as "off". An empty value means
   not set; a value of only spaces is malformed; spaces around a key are ignored. A previous key
   with no current key does nothing.
2. **No outbound call, ever, until an owner connects.** With a key and no connection, nothing is
   scheduled. The status endpoint never calls out. Provider calls go **directly** from the server:
   no HTTP proxy is used, so the server needs direct egress to the bridge on port 443.
3. **Acknowledgement first.** Each household `OWNER`, once, before their first connect or
   reconnect: you use your own SimpleFIN account under its terms; you are responsible for securing
   your instance; access is read-only; Nightjar's makers never see your data; **every household
   member sees everything synced**. Who, when and which text version are recorded.
3a. **The server keeps its own key** (ADR-0077). With no `BUDGETOWL_CONNECTIONS_KEY`, it reads
   `connections.key` in its key folder (`BUDGETOWL_KEY_DIR`, default `/var/lib/budgetowl/keys`, also when empty; in
   Docker the `budgetowl-keys` volume, mounted only into the api), and makes one there the first
   time: 32 random bytes as base64, mode `0600`, in a folder of mode `0700`, written to a temporary
   file and linked into place only if there is still none. The folder must be the server's or
   root's and writable by nobody else, as must every folder above it unless root's and sticky; the
   file must be a regular file, the server's, with no group or other bits. Otherwise the feature is
   unavailable, the server still starts, and one log line says why. An existing file is never
   replaced. **Fails closed:** a key is made only when no bank credential or notification address
   is stored, and a key (from either source) that opens none of the stored rows leaves the feature
   unavailable; each says so in the log, and System health and Admin say in one line that stored
   connections need a key this server lacks. **The variable still wins**, so a 0.7.0 install whose `.env` has one keeps using it;
   with both, the log says the file is not used. `deploy/upgrade.sh` no longer adds a key to `.env`
   (a key added after the server made its own would replace it) and never removes one; the Proxmox
   bootstrap writes none. Only where the key comes from is shown, on System health
   (`ENVIRONMENT`, `MANAGED`, `UNAVAILABLE`): never the key, its id or the path. **No backup
   contains it**: `backup.sh` dumps the database only, and the volume is not in it (deployment rule
   2). `docker compose down -v` deletes it. To move to a new machine, copy it into the new
   machine's `.env` as `BUDGETOWL_CONNECTIONS_KEY`, or reconnect each bank there. A whole-VM backup
   (vzdump) does contain it, beside the database.
3b. **A wrong or missing key destroys nothing.** A connection sealed under a key the server does not
   have shows `KEY_UNAVAILABLE` and is not synced. Its ciphertext is never deleted or overwritten
   for that reason, Disconnect still works, and when the right key returns, syncing resumes without
   reconnecting.
3c. **Rotating:** set the new key as `BUDGETOWL_CONNECTIONS_KEY`, and the old one (the variable's,
   or the content of the server's key file) as `BUDGETOWL_CONNECTIONS_KEY_PREVIOUS`. Rotation is
   environment-only (ADR-0077). Rows are re-encrypted at startup, one at a time, each atomically;
   running it twice changes nothing.
3d. **If the key or the access URL may be exposed:** disable the token at SimpleFIN, reconnect with
   a new one, then rotate the key. Rotation does nothing for backups already taken.

### Roles

4. Only an `OWNER` connects, reconnects, links, changes a link, unlinks or disconnects. `OWNER` and
   `MEMBER` press **Sync now** and answer "Same one?". A `VIEWER` sees status and questions,
   read-only. Everything is household-scoped (ADR-0008, ADR-0017).
4a. **A connection belongs to the owner who connected it.** When that person is removed from the
   household, is no longer an `OWNER`, or is deactivated, it is **`SUSPENDED`**: no sync, no
   outbound call. Any remaining `OWNER` can delete it, or reconnect it with their own token, which
   makes it theirs. Restoring the old owner's role does not lift it.
4b. **After a restore every connection is `SUSPENDED`** until an `OWNER` confirms it (*Resume*). The
   confirmation says that rows deleted or skipped after the backup was taken **can come back**, and
   that a connection disconnected since then is back.

### Connecting and linking

5. The owner pastes a **SimpleFIN setup token**. The server claims it once and keeps only the
   sealed access URL. Claim attempts are limited to 5 an hour per household. The phone obscures the
   field and never queues, stores, retries offline or crash-logs the token. A token already claimed is refused with advice to make a new one (and to
   disable the old one at SimpleFIN if the owner did not claim it).
6. **Connecting creates and changes nothing.** It leads to **Link accounts**, which lists every
   account SimpleFIN returns: bank name, account name, last four (only if the name ends in them),
   bank balance. Each gets one of, chosen in one **Use it as** dropdown per account (0.8.0; its
   follow-up fields appear under it, and an account in a currency Nightjar Budget does not hold shows
   only that sentence, with no dropdown): **Don't sync** (the default), **An existing account**
   (`LINK`), **A new account** (`CREATE`), **An investment** (`INVEST`) or **A loan** (`LOAN`).
   - **Link to an existing account**: same currency, not archived;
   - **Create a new account**: the user picks the type from the existing account types, because
     SimpleFIN does not reliably report one. Name, last four and opening balance are prefilled and
     editable. The opening balance is the bank balance **as of SimpleFIN's balance date**, entered
     as a figure and a side like every balance (*Entering a balance* in `accounts.md`, #147): the
     bank's signed figure is read as the app's own, so a card below zero opens on **Owed**, and
     the side follows the type picked on that card until somebody chooses one. The request still
     carries the signed string. The link
     stores that instant as its **cutoff**, taken server-side, and syncs only rows posted after it,
     so nothing is counted twice;
   - **Track as an investment** (`INVEST`, #99): for a brokerage or retirement account. It links to
     an investment asset in the same currency, existing or new, instead of an account, and syncs no
     transactions at all: each sync records the bank's balance as the investment's value, and its
     holdings when the bank sends them (rule 32a, [assets.md](assets.md#investments-99-070));
   - **Don't sync** (the default).
7. **One to one.** A bank account has at most one link, and a Nightjar Budget account at most one.
   An account whose currency is not an ISO 4217 code Nightjar Budget holds can only be "Don't sync";
   SimpleFIN's custom currencies are URLs, and are never fetched.
7a. **Saving uses the server's own list.** *Link accounts* asks SimpleFIN for the accounts and the
   server keeps that answer. A save is checked against it: an account id that is not in it, or a
   list older than 30 minutes, is refused.
8. **Sync-from date**, per link. Rows dated before it are ignored, and counted (rule 33e). Default: the day after the
   newest transaction in that account; for an existing empty account, today ("today" per
   ADR-0053). A **new** account has no sync-from date to choose: it starts after the bank
   balance it opened with (rule 6).
   It can be moved earlier, as far as SimpleFIN's history reaches.
9. **Links can be changed or removed later.** Unlinking keeps every synced transaction and drops
   that link's unanswered questions. **Disconnect** deletes the sealed credential, all links and
   all unanswered questions, and keeps every transaction. The confirmation says so, and says to
   disable the token at SimpleFIN too.
10. **Reconnect** replaces the credential with a new setup token and keeps the links that still
    match an account. A link whose account the new token does not return is flagged, not moved.
11. **Checking and savings** are separate SimpleFIN accounts, so each links on its own.
12. **Vaults and buckets** (for example Riverbank Vaults), to be confirmed against real data at the
    first connection: if the bank feeds them as separate accounts, link them like any account. If
    not (likely), link the savings account once and model each vault as a
    [Goal](goals.md) funded from it (ADR-0045).

### Syncing

13. **Schedule:** each connection with at least one link syncs every 6 hours (4 a day), and once
    right after links are saved. A `SUSPENDED` or `KEY_UNAVAILABLE` connection does not.
14. **Sync now** (the button reads **Check now** since redesign A) on web and phone: at most once
    per 15 minutes and 4 times in any 24 hours per connection.
15. **Request budget:** at most 12 requests per connection in any 24 hours, failures and
    account-list calls included. 4 are reserved for the schedule, so everything else together gets
    at most 8. The count is stored in the database and taken atomically before the call. This
    assumes SimpleFIN allows about 24 a day per access token. One sync is one request.
15a. **Setting up gets room** (#159): for 24 hours after a connection is made, 8 more unscheduled
    requests (16, so 20 in all). Still under the 24 a day SimpleFIN's guide expects, which it says
    has leeway for setting up; a few retries while linking no longer lock a person out for a day.
15b. **Only a request that may have reached SimpleFIN counts.** One refused by our own checks, or
    that failed at DNS, TCP or the TLS handshake before anything was sent, is given back. A
    deadline, a TLS failure after the handshake, or any answer counts, because SimpleFIN may have
    counted it.
15c. **Link accounts does not ask twice.** Opening it within 15 minutes of the last list shows that
    list again (with SimpleFIN's messages and *"From SimpleFIN at …"*) and spends nothing.
    **Refresh** asks again and spends one (`POST …/provider-accounts?refresh=true`). The list is the
    one already kept for rule 7a; nothing new is stored.
15d. **A refusal says whose limit it is.** Ours is `429 bank-calls-limited`: *"Nightjar Budget asks
    SimpleFIN only so often, to keep your access safe. Try again at …"*. SimpleFIN's own 429 is
    `429 provider-rate-limited`: *"SimpleFIN asked Nightjar Budget to slow down. Try again at …"*. Both
    carry `retryAfterSeconds` and `retryAt`. `syncNowBlockedReason` keeps `rate-limited` for both,
    as before.
16. **One sync per connection at a time.** A sync claims a lease (owner token and expiry, longer
    than the total request deadline) atomically; a second attempt answers `409 sync-in-progress`.
    The write then locks the connection row (`SELECT ... FOR UPDATE`), the same lock disconnect,
    unlink, relink, reconnect, sync-from change and question answers take, and inside it rechecks
    the lease token, the connection's state, and each link's target account and sync-from. Then it
    takes the account lock a file import takes. A status is written only by the holder of the
    current token, so a stale failure cannot mark a reconnected connection.
17. **Watermark per link.** A link fetches from 14 days before its watermark, never before its
    sync-from date or cutoff; with no watermark (new link, or sync-from moved earlier), from there.
    The request starts at the earliest of its links. A watermark advances only when that link
    **fully succeeds**: returned without error, currency matching, under the row cap. A row
    rejected for bad data does **not** hold it (a row the bank always sends malformed would
    otherwise freeze the link): the rejection is kept as the transaction id hash and a reason code
    only, no amount or text, and the link says *"1 bank row couldn't be read. Type it by hand"*
    until dismissed.
18. **Only posted rows are written** (#184, ADR-0087 amends ADR-0066 decision 4). A sync asks for
    pending rows too (`pending=1`), and keeps them apart (rule 18d); nothing still marked pending is
    ever written to the ledger. A `pending` value that is not true or false rejects the row
    (`BAD_PENDING`, listed like any unreadable row; V97 lets it be stored, where before it rolled the
    sync back).
18a. **Provider rows are checked before use** (controls below). A bad row is rejected and counted,
    never repaired. A zero amount is rejected
    and listed like any unreadable row (rule 17). An account whose transactions are not a list is
    unreadable as a whole, so no watermark moves past it. A date more than **7 days** ahead counts as
    future (listed as unreadable, never a failure of the link or the list): banks date weekend and
    holiday rows ahead, and SimpleFIN's own demo dates its rows 31 to 39 hours ahead. A week covers
    a long holiday weekend with room to spare; the date is kept as the bank gave it, never moved.
    Display text is the exception: it is cleaned and cut to length. A row dated before the sync-from is ignored. The same transaction id twice in
    one answer is written once; the repeat counts as rejected but does not hold the watermark.
17a. **SimpleFIN's request rules** (its developer guide): at most 24 `/accounts` requests a day
    (we make at most 12, rule 15); a window of at most **90 days** per request, so a sync asks for
    no more than the last 90 days and rows before that come from a file import; windows overlap by
    about 5 days (we overlap 14, rule 17); and scheduled fetches off the top of the hour. Ours
    are: the schedule looks every 10 minutes from the server's start and syncs a connection 6
    hours after its last try, so the minute follows when it was first synced, not the clock.
    Requests ask for `version=2`.
18b. **Currency is rechecked every sync.** A mismatch rejects that link's rows and flags the link.
18c. **More than 10,000 rows for one link** fails that link's run: nothing of it is written.
18d. **Pending at the bank, shown and never counted** (#184, ADR-0087). A bank's balance counts the
    charges it still holds as pending; Nightjar's never does. So each link keeps the bank's
    **current** pending rows in `bank_pending_rows`, outside the ledger: the transaction id's hash,
    the date (`posted` when the bank gives one, else `transacted_at`), the amount, and the payee and
    description, cleaned and cut as a synced row's are (rule 19). A pending row gets rule 18a's
    checks; one that fails them is **dropped**, not listed as unreadable, because nobody should type
    a pending charge by hand. At most 200 per account. Every **successful** sync of a link replaces
    its set wholesale: a row that has posted is gone (and arrives as a posted row, written once, as
    usual); a row the bank dropped is gone. A row the same answer also sends as posted, or that was
    already processed (rule 21), is never pending. Another currency clears the set (rule 18b), and
    so do an account the answer leaves out (`MISSING`) and one over the row cap (rule 18c): nothing
    then says what is pending now, so nothing old is shown as if it were. A sync that fails as a
    whole leaves it as it was. Unlink and disconnect delete it (the table cascades from the
    link). **Pending rows never move a balance, a budget, What's left, a bill, a debt, a goal or a
    report**: nothing that adds up money reads the table. Rule 13 of `CLAUDE.md` and ADR-0045 are
    untouched, because no money has moved yet as far as Nightjar Budget records it. The account and card
    page show them (rule 33g), and *Why they differ* counts them (rule 32b).

    **Which rows are pending.** SimpleFIN's `pending` flag is optional and false when left out, so:
    `pending: true` is pending; a row with no flag, or `null`, or `false`, is **posted** and gets the
    posted rows' checks (rule 18a), exactly as the protocol says. The one exception is the
    protocol's other sign of a pending row: **no `posted` date** (missing, `null` or `0`) **but a
    usable `transacted_at`**. That row is pending, dated by `transacted_at`, never listed as
    `BAD_DATE` for somebody to type by hand. A row with neither date usable is still `BAD_DATE`,
    and a flag that is not a boolean is still `BAD_PENDING` (rule 18).

#### What a sync logs

`BankSyncWriter` logs counts, ids and fixed reason codes only — never an amount, payee, description
or account name, at any level. These lines are what Admin → Logs shows under Bank sync
([logs.md](logs.md) rule 8); `DEBUG` is reached by raising Bank sync there, and expires.

| Level | Line | When |
| --- | --- | --- |
| `INFO` | `bank sync link done runId= connectionId= linkId= fetched= written= skipped= held= rejected= watermark=` | Once per linked account the sync wrote. `fetched` is the rows the bank sent |
| `INFO` | `bank sync link not written runId= linkId= reason=MISSING\|CURRENCY_MISMATCH\|TOO_MANY_ROWS` | A link whose account the bank did not return, whose currency no longer matches (18b), or with too many rows (18c) |
| `DEBUG` | `bank sync row rejected runId= linkId= position= reason=` | One per rejected row, by its position in the bank's list and a `RejectedRow.Reason` (`BAD_ID`, `DUPLICATE_ID`, `BAD_AMOUNT`, `ZERO_AMOUNT`, `BAD_DATE`, `FUTURE_DATE`, `NOT_A_ROW`, `BAD_PENDING`) |
| `DEBUG` | `bank sync link rows linkId= inWindow= alreadySynced= alreadyImported= stillWaitingForAnswer= new=` | Once per link: how the rows in the window split before writing |
| `INFO` | `bank sync done runId= householdId= connectionId= written= skipped= held= rejected=` | Once per connection, the totals (`runId` added with Logs) |

A sync's lines share one correlation id (the job run's, or the request's for Sync now) and carry the
household id in MDC.

### What a synced row does

19. **It goes straight in**, like a typed entry: it moves the account balance, has no category
    unless one of the household's rules files it (#97, [transaction-rules.md](transaction-rules.md):
    category and payee only, first match wins), and is marked as synced. The date is the posted date in the instance's time zone; payee and
    note are filled and normalised as in file import rule 8. A sync **never publishes
    `TransactionsCreated`**, so no plan link attaches itself.
20. **Exact duplicate (tier 1): skipped silently.** A new `external_id` scheme,
    `sfin1:<64 hex>`: SHA-256 over the length-prefixed tuple (Nightjar Budget account id, SimpleFIN
    account id, SimpleFIN transaction id). Form and index as in
    [file-import.md rule 9](file-import.md#9-duplicate-detection).
21. **A processed row is never written twice.** Every provider transaction that was written,
    adopted or answered is remembered as (household, provider account id hash, provider transaction
    id), **independent of the Nightjar Budget account**, and survives unlink and disconnect. So relinking
    never rewrites history, and a synced row someone deleted **does not come back** (file import
    offers a deleted row again; a sync has no preview in which to refuse it). To get it back, type
    it.
22. **Likely match (tier 2): held, not written.** Matching is file import's tier 2 (same account,
    equal amount, date within 3 days, one to one, closest first; balance corrections excluded,
    rule 9a). A recorded row already claimed by tier 1 in the same fetch is not a candidate, so two
    real identical purchases synced a day apart are not questioned.
22a. **A changed amount (#166): also held, also only a question.** A dinner typed as $40 often posts
    as $48 with the tip, and a fuel or hotel hold settles at another figure. After tier 2 has had
    first pick, a bank row it left is also held when an **unmatched recorded row** (no
    `external_id`, not from an import, not a balance correction) in the same account is:
    - in the **same direction** and at most **5 days** away. SimpleFIN's guidance is that a pending
      charge usually posts within about 5 days, and a tip or a hold only changes when it posts;
    - within **25%** of the recorded amount (`|bank − yours| ≤ 0.25 × |yours|`, both ends
      included). A generous tip is 20 to 25%; past that it is more likely another purchase;
    - **the same payee**, never the amount alone: the recorded row's payee and the bank's text (or
      the name a household rule renames it to), folded as file import's card rules fold text
      (upper case, punctuation and runs of 5+ digits removed), are equal or one is found whole
      inside the other (*Olive Garden* in *OLIVE GARDEN #1234 MAPLETON FL*). A row with no payee is
      never asked.

    One to one, closest first: fewest days apart, then the smallest change, then the earlier row.
    An exact amount within 3 days always wins (rule 22 runs first). *Same one* makes the recorded
    row take the bank's **amount** as well as its line (rule 23); the question shows
    *"Your $40.00 → bank's $48.00"*. An envelope entry the row is in follows the amount, as an
    edit does. A row whose amount something else owns keeps it, and only **New one** and **Skip**
    are offered, with one line saying why: a bill payment, a debt payment, a goal contribution, a
    paycheck, a card item a payment paid, a card payment, a cash back, a transfer leg, a reconciled
    row, a split row (#96: its lines must add up to it), money moved to an investment (#161: it set
    the investment's value), a card charge, a metal entry or an asset sale (`amountHeldBy`). Fixing the amount there
    makes the two equal, and the question then offers *Same one* as an ordinary tier 2 match. The
    question is re-derived when read and answered, like every other (rule 24). File import's
    tier 2 does not do this yet (file-import.md, #57, follow-up).
23. **"Same one?"** has the answers and adopt rules of
    [#57](file-import.md#57-same-one-for-a-likely-match): **Same one** (the recorded row adopts the
    bank's line), **New one** (written as a new row), **Skip** (never written, never asked again).
    As in file import, a recorded row that already has an `external_id` or came from an import is
    never adopted, so only **New one** and **Skip** are offered for it. There is no batch, so
    nothing here has an "undo"; delete the row instead. On screen (0.8.0) a question is two compact
    boxes and no title above them: *From the bank, in {account}* with payee · date · amount on one
    line, and *Already entered* (or *You recorded*) with the same line, then the amount change and
    the reason lines, then the answers.
24. **An unanswered question stays held and never writes itself**, even if the row it resembled is
    later edited or deleted (the question then offers New one and Skip). Each sync does not ask it
    again. The match is re-derived when answered; if it changed, `409 bank-match-stale`.
25. **Questions are counted as "needs you"** on the Connections screen and appear in the weekly
    check-in's step 1 under *Needs you*. All unanswered ones show, whatever their date. Answers
    there write at once, outside the draft, and the step is not skipped while any is open.
26. **Uncategorised synced rows** (no rule matched) appear in the check-in's existing Categorize
    step and the ledger's "Needs a category" queue, with no new behavior.
27. **Never attaches** to a bill, envelope or debt payment
    ([file-import.md rule 10](file-import.md#10-what-import-never-does)). **Amended (0.8.0, #163,
    ADR-0083):** a synced row a bill's statement name points at is linked to that bill when the
    amount and the date leave no doubt, and asked about in *Needs you* otherwise
    ([bills-and-income.md](bills-and-income.md#how-it-shows-on-your-statement-163-080)). Envelopes,
    debt payments and goals are still never attached.
28. **Never writes a transfer itself.** Money moved between two linked accounts arrives as two
    rows. Since 0.8.0 the matcher pairs them after the sync when the match is unambiguous, and asks
    otherwise (rule 28c, ADR-0082); the hand pairing ([rule 12](file-import.md#12-pairing-two-rows-into-a-transfer))
    still joins anything it leaves.
28a. **The other way round.** When the bank's row arrived first and the same money is then recorded
    by a path that offered no bank row (typed by hand, the check-in at finish, *Mark paid*, a card
    charge, an import's card leg), the same *"Same one?"* question is raised at the end of that save,
    about the two rows now in the ledger (same account, equal amount, within 3 days, one to one;
    then, for what that leaves, rule 22a's changed amount with the synced row's payee).
    Only synced rows of a currently linked account that nothing uses and nobody has been asked about
    qualify. **Nothing is removed or changed until it is answered, so until then both count.**
    *Same one*: the recorded row adopts the bank's line and the synced row is removed (with any
    category given to it). *Skip*: the synced row is removed. *New one*: both stay, and it is not
    asked again. If either row is deleted the question goes. *Same one*
    and *Skip* remove the synced row, so they are accepted only while it is still in that account
    with the amount, date and bank identity it was asked about, nothing uses it, and the recorded
    row still matches; otherwise only *New one* is. The removal is logged by id. Not raised: rows used
    through `bankMatchToken(s)` (nothing new is recorded), lines an import review already asked
    about, balance corrections, or without a key.
    Nor for a request sent with `bankRowsDeclined: true`: the person was offered the bank's row and
    chose to record a new one. It is accepted by *Mark paid*, *Mark received*, a debt payment, *Pay a
    card* (one or several) and a goal contribution, only stops this question for the rows that
    request writes, and changes nothing else. Absent or false is as before.
28b. **The plan follows the date.** When *Same one* moves a recorded row to the bank's date (either
    kind of question), a bill occurrence's paid date, a debt payment's date and a goal
    contribution's date that row stands for move with it. A paycheck keeps its pay date. A row a
    metal entry or an asset sale records keeps its own date. A bank date that has not come yet is
    adopted by neither: the row and what it paid keep their dates.
28c. **Transfers and card payments are matched after every sync (#162, ADR-0082).** The owner pays
    a card from the bank, and the card's side usually arrives a day or two before the bank's. After
    each sync's rows are in, every synced row of a linked, unarchived account dated in the last 30
    days that nothing uses (not a transfer leg, not a balance correction, not reconciled, linked by
    no plan item, not a card item anything has paid, not in an open *Same one?*, not answered about)
    is matched:
    - **Partners:** two such rows in different accounts, one currency, equal and opposite amounts,
      dates at most **5 days** apart either way.
    - **Exactly one partner each way** (mutual and unique), **and clearly one movement** (into a
      card: the card's line reads as a card payment, and the bank's row is uncategorised or reads
      as one too; between two bank accounts: neither row has a category): paired automatically through the hand
      pairing's code, so rule 12's guards and `V15` apply, each row keeps its own date, and a bank
      row's payee and category are kept aside (`V69`). A pair into a card from a non-card account
      then settles the card through the one settlement path (`CardPaymentSettlement`, money-flow.md
      "Card items"). A mutual pair that is not clearly one movement is asked, with its one
      candidate. A card credit naming a refund, reward, cash back or interest is never matched.
    - **Amended 2026-12-30 (ADR-0082's amendment).** Between two bank accounts, a mutual, unique pair
      is also clearly one movement, **whatever category a rule, a person or the bank gave either
      row**, when the leaving line carries a transfer word (`TRANSFER`, `XFER`, `XFR`, `OVERDRAFT`,
      or `TO`/`FROM` before an account word or a masked number), either line names the other
      account by its **last four digits** as a token of its own (`4412`, `x4412`, `•4412`, `acct
      ending 4412`; never inside `IB0A4412CD`, `4412.00`, a date, a phone number, a ZIP+4 or a
      store number `#4412`), no other account of the household (archived, unlinked and
      hand-kept included) shares those four, and neither line names a refund, a reward or interest
      (ADR-0082's amendment has the exact rule); the category and payee are kept aside (`V69`) and
      Undo restores them. A pair of two synced rows split by hand is remembered the same way and
      never paired automatically again.
      Otherwise the pair is asked about the **leaving** row: *"Transfer to {account}?"*,
      **Yes** or **No** (`questions[].kind: IS_TRANSFER`). A row leaving a bank account
      reads as a card payment also with `CREDIT CARD`, `CREDIT CRD`, `CRCARDPMT`, `CARDPMT` or `CC
      PYMT` (`looksLikeCardPaymentLeaving`). Unpaired rows in the 30-day look-back are re-decided
      by the next sync; nothing is migrated.
    - **The bank's side of a card payment, before the card's (2026-12-30).** Uncategorised, leaving
      a bank account, no partner, and the line plainly pays an open linked card in its currency: a
      card phrase (`CREDIT CARD`, `CREDIT CRD`, `CARDPMT`, …), or a payment word and the line naming
      the card (its name or the bank's name for it when not generic like "Card", or its last four;
      never the card's bank's name). A payment word alone never waits, and a loan, mortgage, auto,
      student, lease or rent line never does. The ledger row says *Waiting for the card's side*
      for 5 days (`waiting[].side: BANK`, only `WAITING`), then is an ordinary row again. Never
      asked about, never *paid from outside* or *None of these* (`409 bank-pair-stale`). **While it
      waits it is held out of *Not in plan* and *Left*** (the owner's decision), but not out of the
      weekly check-in's spending; past the window it counts again, and once paired it is a
      transfer.
    - **Two or more:** never guessed. *"Which account paid this?"* (or *"Which account did this go
      to?"* when only the leaving side is in doubt) joins *Needs you* with two answers: **Choose
      the account** opens the candidates (account · date), and one tap pairs them as above; **None
      of these** is remembered, and the row is never asked about or paired automatically again.
    - **None, on a card, reading as a payment** (*PAYMENT*, *PMT*, *AUTOPAY*, *THANK YOU*; not a
      refund, return, reward or cash back): the ledger row says *Card payment · waiting for your
      bank account* (0.9.1; *Waiting for the payment from your bank* before) instead of *Needs a
      category* for 5 days (`PairMatcher.WINDOW_DAYS`), and its detail panel says *"Nightjar Budget pairs
      it on its own when the payment leaving your bank account syncs. If nothing matches within 5
      days, it asks you on {askFrom}."*, then *Needs you* asks *"Paid from an account
      Nightjar Budget doesn't track?"* **Yes, mark it** keeps it out of *Needs a category* (ledger and
      check-in) and out of matching. It settles nothing (the owner's decision): the card's charges
      stay unpaid, no debt payment, no balance moves (*"Marked as paid from outside. Card charges
      stay unpaid."*). **No** stops asking.
    - **None, leaving a bank account, reading as a card payment, with a card kept by hand** (#176,
      G11): the other way round. *Needs you* asks *"Was this a payment to {card}?"*; **Yes** records
      it as Pay a card, with this row as the money that left, so the card is paid and the row is no
      longer spending; **No** stops asking. Never decided alone. money-flow.md has the rules.
    - **Quiet:** automatic pairs are counted on Home in one line, *"Nightjar Budget matched 3 things from
      your bank · Review"*, with **Hide** for a member. Review is *Needs you*, which lists them
      under *Matched from your bank*, each *"Paired the $500.00 card payment from Checking (Nov 3 to
      Nov 5)"* with **Undo**. A pair the person chose is not listed. The matcher's questions are
      counted with *Same one?* in the check-in's step 1 and Home's check-in card.
    - **Undo** takes back the card items the pair paid (only those; if anything else was paid with
      it since, `409 bank-pair-changed`), splits the pair so both rows are exactly as they were,
      payee and category included, and the two rows are never paired automatically or offered again.
      A pair split or deleted by hand is remembered the same way.
    - **Who acts:** a sync someone started pairs as them; a scheduled sync as the member who connected
      the bank, while they are still a member who may write. Otherwise nothing is paired.
    - Typed and file-imported rows are never candidates (ADR-0082 decision 7); rule 12 is unchanged
      for them. A row in a split (#96) is never a candidate: `BankPairRowRepository.NOT_IN_A_SPLIT`
      is the one predicate to wire to `transaction_splits` when splits merge.
29. A file import after a sync sees synced rows as tier-2 matches, not tier-1 (different scheme).
30. **Use the bank's row (the reverse order of rule 22).** When a synced row arrived first, every
    action that records money (*Mark received*, *Mark paid* with an amount, *Pay a card*, a goal
    set-aside or withdrawal, a debt payment, *Record cash back*) first looks for a **synced,
    unattached** row in the
    same account with the **same signed amount** and a date within 3 days (closest first, balance
    corrections excluded). *Unattached* means not a transfer leg and not linked to any plan item
    (bill, debt, goal, envelope, income, card payment group, a card's cash back, money moved to or
    from an investment, #161). If one exists it
    is offered and
    preselected: *"Use the $120.00 from the bank on Nov 3"* or *Record a new one*.
    - The server sends a **match token** with the offer; the client sends back its choice and the
      token. The server re-derives the candidate and locks it `FOR UPDATE`; a changed one is
      `409 bank-match-stale`. A client that sends nothing records a new row, as today.
    - Using it **attaches** the row instead of recording one. The attachment is stored as **linked,
      not recorded**: undo of the item **detaches** and never deletes (ADR-0045), and no amend path
      rewrites the bank row's amount or date.
    - **Two-leg actions** (Pay a card, goal transfer): each leg in a linked account is offered its
      own bank row. Matched legs attach, only unmatched legs are recorded, and a leg is never both.

    Built as Phase B2, one feature at a time. For bills and paychecks it builds on #115's existing
    *Use a transaction already recorded* / *Use a deposit already recorded* pickers: the synced
    match is offered first and preselected. Pay a card, goals and debt payments gain the same
    choice.

#### Rule 30 as built (server)

**Offer.** `POST /api/bank-candidates` (`OWNER`, `MEMBER`; writes nothing). The client lists the
legs of the action it is about to save, signed (negative leaves the account):

```json
{"legs": [{"accountId": "…", "amount": "-120.00", "date": "2026-11-03"}]}
```

```json
{"legs": [{"accountId": "…", "candidates": [
  {"token": "…", "transactionId": "…", "date": "2026-11-02", "amount": "-120.0000",
   "currency": "USD", "payeeName": "…", "note": null}]}]}
```

1 to 10 legs, answered in order; up to 10 candidates a leg, closest date first. `transactionId` is
only for hiding the same row in another list. It is never sent back.

**Use.** The action's usual request, plus the token. The server re-derives the row from the
request's account, amount and date.

| Action | Request | New field | Sent with |
|---|---|---|---|
| Mark paid | `PUT /api/bills/{id}/occurrences/{dueDate}` | `bankMatchToken` | `status: PAID`, `paidFromAccountId`, `actualAmount`; `paidDate` optional (today). No `transactionId` |
| Mark received | `PUT /api/income/{id}/paychecks/{payDate}` | `bankMatchToken` | `receivedAmount`; the account is the source's and the date `payDate`. No `transactionId`, no `recordDeposit: true` |
| Debt payment | `POST /api/debts/{id}/payments` | `bankMatchToken` | `paidFromAccountId`, `amount`, `paidDate`. No `transactionId`, no `recordTransaction: true` |
| Pay a card | `POST /api/accounts/{id}/card-payments` | `bankMatchTokens` (up to 2) | as before |
| Pay cards | `POST /api/card-payments` | `bankMatchTokens` (up to 10) | as before |
| Set aside, take out | `POST /api/goals/{id}/contributions` | `bankMatchTokens` (up to 2) | as before. No `transactionId` |
| Add money / Take money out | `POST /api/assets/{id}/moves` | `bankMatchToken` | `kind`, `accountId`, `amount`, `date`. The leg is that account, money out for Add money (#161, ADR-0079) |
| Record cash back | `POST /api/accounts/{id}/cash-back` | `bankMatchToken` | `amount`, `date`, `depositAccountId` (none: the card). The leg is that account, money in (money-flow.md, "Cash back", #148) |

**Declined.** The same six requests, and *Record cash back*, take an optional `bankRowsDeclined: true` when the person was
offered a bank row and records a new one instead (rule 28a). Send it only to a server that has it:
an older one refuses the unknown field.

For cards and goals each token fills the leg with its account and amount; the other leg is recorded.
A token that fits no leg is `409 bank-match-stale`.

**Dates.** A matched row keeps its own. The bill's paid date, the debt payment's date and the goal
contribution's date follow it (a goal: the arriving leg for a set-aside, the leaving leg for a
withdrawal). A paycheck stays on its `payDate`. A recorded second leg takes the request's date.

**Undo.** A bill, paycheck or debt payment stores the row as linked, not recorded
(`recordedTransaction: false`), so undo leaves it. Deleting a transfer deletes only the legs that
did not come from the bank; a bank leg becomes an ordinary row again, and card items it had paid are
unpaid. A row is from the bank when its `external_id` starts `sfin1:`, so no new column is needed.

**What changes on the bank's row.** Never its date, amount, `external_id` or note. A transfer leg
may have no payee or category, so a bank row that becomes one (used by an action, or paired by hand)
keeps them aside (`transactions.unpaired_payee_id`, `unpaired_category_id`, `V69`) and has them back
when it is unpaired: a split, deleting the transfer, or removing the goal contribution that made it.
A payee or category deleted in between is simply not restored.

An edit that would change a bank row's amount or date (the transfer, or a payment that recorded a
row the bank later claimed) is `409 bank-row-fixed`.

**A repeated request.** Sending a successful request again (a lost response) answers as the first
did and writes nothing, only when every field that changes what it does is as before: the item holds
the token's row, and the amount, account and note match; for a bill, `recordDebtPayment`; for a debt
payment, the planned extra, its part and the bill occurrence; for a card, the ticked items paid as
those ticks would pay them; every leg no token names must be one the action recorded, with the
request's date and note, never another bank row. Anything else is `409 bank-match-stale`. A card
payment answers without `debtNotUpdated`, which is not stored. A pair someone made by hand from the
same two bank rows, both named, also answers as that payment.

**Token.** Signed with a key held in memory, valid 30 minutes. It carries the household, the row and
its version. Nothing is stored or configured. A restart, an expiry or any change to the row is
`409 bank-match-stale`: ask again. Another household's token is `404`.

**Amend guard.** A bill payment or envelope entry that recorded a row the bank has since claimed can
no longer change its amount or date. Editing the ledger row itself (`PATCH /api/transactions/{id}`)
is unchanged.

**Debt payment left behind.** Marking a bill due again after *Mark paid* with a bank row and
`recordDebtPayment` detaches the row but leaves the debt payment, as for any linked transaction
(removing the plan link does remove it). This is the existing issue #113: un-paying a debt bill
leaves its debt payment behind.

Move money doesn't offer bank rows, nor does the check-in's draft (see *As built on the web*); two linked accounts' sides of a transfer arrive
as two rows and are matched after the sync (rule 28c) or joined with the pairing action (rule 28). This includes *Counts toward a goal*
on `POST /api/transfers`.

### Balances

31. Each sync stores, per link, the bank's `balance` (not the available balance) and its as-of time.
32. The account page compares it with Nightjar's balance at the end of the as-of day, the figure
    [Correct balance](accounts.md#correct-balance-133-069) itself uses. When they differ, it shows
    both, the difference and the as-of time, and offers **Correct balance** prefilled with the
    bank's figure and date. **Nothing is ever corrected automatically.** While the account has
    unanswered questions, it says to answer those first.
32b. **Why they differ (#166).** When the bank's balance and Nightjar's differ, the account shows
    one line, *"Bank says $1,240.10 · Nightjar Budget says $1,198.62"* (the same figures as rule 32),
    in place of the bank-balance line. Opening it lists the likely reasons, read-only: rows somebody
    recorded that no bank line matches yet (no `external_id`, not from an import, not reconciled,
    not a balance correction), dated from the link's sync-from date on, or from 10 days before the
    bank's balance date when that is earlier: a charge still pending when the account was linked is
    dated before the sync-from (rule 8's default is the day after the newest entry), and is exactly
    what the bank has not posted yet. Those on or before the bank's
    balance date are *"Not at the bank yet, often still pending"*: in Nightjar's figure, not yet in
    the bank's. The line says whether they are the whole difference or how much they leave
    unexplained. Those after the bank's date are listed under *"Entered after {date}"*: they are in
    neither figure, and are why today's balance is not the bank's. Each row opens in Transactions,
    where its usual actions are. At most 25 a group are listed, newest first, with a count of the
    rest. The line is hidden when the figures match or the bank has sent no balance in the
    account's currency (rule 18b). A `VIEWER` sees it all. No setting, and nothing is corrected.
    **Pending at the bank (#184):** the other direction. Charges pending at the bank are in its
    figure and not in ours, so they are listed too, under *"Pending at the bank"*, muted and not
    links (there is no row to open), with *"Pending charges explain {total}."* One closing line then
    says what is left once both groups are counted: *"Together, these are the whole difference."*
    or *"{amount} is still unexplained."* (`unexplainedAfterPending`). `unexplained` keeps its
    meaning (the recorded rows only), so a client a release behind says what it said before.
32c. **"Use the bank's balance" warns when pending explains the gap** (#184). With pending rows at
    the bank, tapping it first says, a line each: *"{n} charges are still pending at the bank."*,
    *"They'll arrive on their own once they post."*, *"Correcting now would count them twice."*,
    with **Correct anyway** (opens Correct balance as before) and **Cancel**. It never blocks: a
    bank whose balance leaves pending out is the household's call. With none pending, it opens
    Correct balance at once, as before.
32a. **An investment link is valued, never corrected** (#99, ADR-0071). Rule 32 is about the ledger
    and does not change. A bank account tracked as an investment writes **no ledger row**: each sync
    records the bank's balance as the investment's value for the balance's day (a `BANK` value entry,
    one per day), because a brokerage's balance is its market value and a price moving moves no money.
    It is shown as *Your bank's latest figure is from {date}*, with when the bank was last reached on
    a line of its own (rule 33b); the Banks page keeps the note that recording it moves no money. If the account
    carries a `holdings` list (SimpleFIN Bridge; unverified), positions are filled from it as
    [assets.md](assets.md#the-bank-simplefin) says; anything in it that cannot be read is ignored, and
    it never fails a sync. Only this applies automatically, and only to investment links.
32b. **A loan link keeps a debt's balance, never a row** (#165, ADR-0078). A loan at the bank (a
    personal loan, car loan, mortgage) is linked with **Track as a loan** to a debt: an open
    installment one (Personal loan, Car loan, Student loan, Mortgage, Medical, Other loan) in the
    same currency, or a new one named after the bank's account, with its type (Personal loan unless
    changed), rate and monthly payment, because the bank sends neither. A line of credit is revolving
    and spent from, so it is linked as a card account instead. Each sync records what the bank says
    is owed as the debt's balance for the bank's day: the sign is dropped (SimpleFIN gives a
    liability as negative; some banks send what is owed as positive), the figure becomes the debt's
    anchor with the source `LINKED_STATEMENT` through the step Confirm balance takes (a figure that
    disagrees with the arithmetic writes a correction row, one a day at most, which a second
    differing figure that day amends and which never counts toward the debt's payments cap; every
    anchor is kept for the history), a
    figure older than the debt's anchor is not recorded, one dated ahead is recorded for today, and
    the same figure for the same day writes nothing. It writes **no ledger row**: the loan's rows
    are the other side of payments already recorded from checking. Another currency, no balance, or
    a debt that can no longer be kept (archived, held at a card) flags the link and never fails the
    sync; the link's figure and flag are written in the debt's own transaction, so a debt deleted
    mid-sync fails nothing else. One debt is kept by one bank loan at most. Unlinking (**Don't sync**, or `DELETE
    /api/bank-loan-links/{id}`) keeps the debt and every balance recorded. The debt page says
    *"Updated from your bank on {date}"*; the payoff plan, net worth and history read the anchors as
    they already do. A household's own Confirm balance is replaced by the next sync's figure.

### When it fails

33b. **Every figure from the bank says when it is from, and when Nightjar Budget last checked** (#174).
    Two facts, a line each, on both clients, in the viewer's own time: *"Your bank's latest figure
    is from Dec 24"* (the bank's own date for the balance or value) and *"Checked with your bank
    today at 3:12 PM"* (the connection's last successful sync). The first is left out when it is the
    day of the check. A check that is failing says so in place of the second: *"Couldn't reach your
    bank since Dec 23. See Bank connections."* Failing means the connection is stopped
    (`SUSPENDED`, `KEY_UNAVAILABLE`, `NEEDS_RECONNECT`), its last try came after its last success,
    or its last success is over 13 hours old (two scheduled checks missed); `BankCheck` in
    `common` is the one place that decides. "Stopped" is the connection's **live** state, the one
    the Banks page shows (`ConnectionState`: its owner lost the role, a restore, a key that is
    missing or cannot open the secret), never only the stored status, which can lag until the next
    sync. It is worked out once per connection per request (it unseals the secret), however many
    accounts or investments the connection keeps; investments read it through
    `InvestmentBankFeed`, as accounts do through `AccountBankFeed`, and a loan's debt through
    `DebtBankFeed` (0.8.1). It applies to an account's bank line (and so a card's page), to a
    bank-valued investment and to a linked loan's debt, under *Balance now*, where the bank's date is
    the debt's `balanceAsOf`. From an older server a loan's debt says *Updated from your bank on
    {date}* as before. The Banks page shows the last check the same way and, on its own line,
    *"Next check about 9:15 PM"* (`nextCheckAt`): six hours after the connection's last try, or when
    SimpleFIN's own wait ends, never before now; the schedule looks every 10 minutes, hence
    *about*. No line when the schedule will not try: no links, a stopped connection, no key, or the
    switch off. An older server sends none of the new fields and the clients show the bank's date
    alone.
33c. **By-hand accounts say so** (#174). Once any account is linked, each active account that is
    not says *"Not connected to your bank. Add its transactions yourself."* on its row, on both
    clients. A household with no link sees no such line.
33d. **New rows from the bank are marked** (#184). A row is filed under the date the bank gave it,
    so a charge the bank sends late lands below rows a person has already seen, and *What's left*
    moves with nothing new in sight. So: a row a sync **wrote** (rule 21's record, `written`) after a
    member last looked shows a small **New** marker in Transactions, to that member only; each ledger
    row says so itself (`newFromBank: true`). The mark is per member
    and household (`household_members.bank_rows_seen_at`; a member who never looked has seen what
    was there when they joined). Transactions moves it forward once it has shown New rows
    (`PUT /api/bank-rows/seen` with the newest one's `createdAt`); it never moves back, nor past the
    server's now. A row adopted by *Same one* was typed by a person, so it is never New. The
    ledger takes `?newFromBank=true` for "only these"; each New row carries `newFromBank: true`.
    The mark moves to the newest New row a page showed, so New rows on pages not opened are
    cleared with it: the status line is a nudge, not a to-do list.
33e. **Rows left out by sync-from are counted** (#184). Rows the bank sent dated before a link's
    sync-from, that are not already in the ledger, are counted on the link (`left_out_rows`), counts
    only, like rejected rows, replaced by every full sync of the link. Not for an account opened with
    the bank's balance, which already counts them (rule 6). Moving sync-from earlier sets it to 0
    until the next sync.
33f. **A bank that has gone quiet says so** (#184). When a link's bank figure (its balance date, or
    the watermark when it sends none) is more than **36 hours** older than the connection's last
    successful check, and that check is not failing (rule 33b), the bank is quiet: Nightjar Budget reaches
    SimpleFIN, but SimpleFIN has nothing newer from the bank, most often because its own connection
    to the bank needs signing in again. `BankCheck.quietSince` decides. It is **not a failure**: the
    state, the schedule and the link are untouched, and nothing is suspended. Shown on the account
    and on Bank connections: *"Northbank hasn't sent anything new since Dec 25. You may need to sign in
    again at SimpleFIN Bridge."* (the bank's own name, or *Your bank*).
33g. **One calm status line per linked account** (#184). Rules 33d to 33f and pending rows are said
    in **one** line on the account and card page, under the bank's figures, never as banners. The
    first that applies, the same on both clients:
    1. quiet (33f): *"{bank} hasn't sent anything new since {date}. You may need to sign in again at
       SimpleFIN Bridge."*
    2. new rows (33d): *"2 new transactions from your bank"*, a link to Transactions filtered to
       them (`?accountId=…&newFromBank=true`); when any is filed under a date before rows already
       there, a muted line under it says where: *"Filed under Dec 24, the date the bank gave it."*
       (or *"Filed under Dec 20 to Dec 24, the dates the bank gave them."*).
    3. left out (33e): *"4 bank rows from before Dec 21 were left out because you'd recorded up to
       then."* and the link *Change Sync from* (to Bank connections).
    4. pending, nothing new: *"3 charges pending at the bank. They'll show up here once they
       post."*
    5. otherwise nothing.

    Below it, when the bank holds pending rows, **Pending at the bank**: a muted list (date, payee,
    amount, newest first, at most 10 with *"And {n} more."*) and *"Not in your balance until they
    post."* A `VIEWER` sees all of it. A server a release behind sends none of the new fields, and
    the clients show none of it.

33. A connection shows one state and its last successful sync:

| State | Means | Scheduled sync |
|---|---|---|
| `OK` | last sync succeeded | runs |
| `PARTIAL` | some accounts or rows failed; the rest were written | runs |
| `SUSPENDED` | its owner lost the role (4a), or the database was restored (4b) | stops |
| `KEY_UNAVAILABLE` | the server lacks the key it was sealed with (3b) | waits for the key |
| `NEEDS_RECONNECT` | access refused, the stored URL no longer passes the allowlist, or the secret fails authentication under the right key | stops |
| `PROVIDER_DOWN` | unreachable, timed out, or an unreadable answer | runs |
| `RATE_LIMITED` | SimpleFIN refused for volume | waits 24 hours |

SimpleFIN's own messages (at most 10, 300 characters each) are shown as plain text to every
member, `VIEWER` included, on the Banks page and on *Link accounts*; they often say to sign in again
at the bank. SimpleFIN's guide says to always show them. They come from version 2's structured
`errlist` (`{code, msg, conn_id, account_id}`: the `msg`, named by its connection when it gives one)
and from version 1's `errors` strings, are cleaned and cut like any display text, and are never
logged or audited. A linked account missing from the answer makes the state `PARTIAL`.

33a. **Every failure says why** (#159). Claiming a token, asking for the account list and a sync
each map SimpleFIN's answer to one outcome, with its own error code and one sentence on the web and
the phone:

| SimpleFIN answered | Outcome | Code (all `502` but the first two rows) | Connection state after |
|---|---|---|---|
| a claim refused (any other 4xx), or a malformed or disallowed token | setup token rejected | `422 setup-token-rejected` | (no connection) |
| 429 | rate limited | `429 rate-limited` | `RATE_LIMITED` |
| 401 or 403 (or the stored address no longer passes the allowlist) | refused | `provider-refused` | `NEEDS_RECONNECT` |
| 402 (SimpleFIN's subscription: the access URL still works once it is paid) | payment required | `provider-payment-required` | unchanged |
| 3xx (never followed: it would drop the path and send the credential to another host) | redirected | `provider-redirected` | unchanged by a list; `PROVIDER_DOWN` by a sync |
| any other status | an error status | `provider-error` | unchanged by a list; `PROVIDER_DOWN` by a sync |
| 200, but not readable: not JSON, compressed, over the cap, or malformed HTTP | unreadable | `provider-unreadable` | unchanged by a list; `PROVIDER_DOWN` by a sync |
| nothing: the deadline, DNS, TCP or TLS | unreachable | `provider-unavailable` | unchanged by a list; `PROVIDER_DOWN` by a sync |

- **Sync now** answers `200` with the connection for a refusal or a rate limit (its state says
  so), and the outcome's `502` otherwise, a payment included. A claim's 402 and 3xx get their own outcome;
  its other 4xx are the token's.
- **No accounts is not a failure.** A SimpleFIN account with no bank connected answers an empty
  list (or no list, with messages): *Link accounts* says *"SimpleFIN didn't send any accounts."* and
  how to connect one at SimpleFIN, with SimpleFIN's messages. An unreadable answer adds the same
  hint, because that is its most likely cause.
- **The reason is kept** in `last_error` as `KIND (failure)` or `KIND (failure STATUS)` (for
  example `PROVIDER_DOWN (status 402)`), for every outcome, an unreachable bank included; a list
  that found the bank unreachable keeps the state as it was. A success clears it; a later
  successful list clears one that set no state. `GET /api/bank-connections` returns it read back
  as `lastFailure: {reason, httpStatus}` (`null` otherwise), and the Banks page says *"Last attempt
  failed: …"* in words. A reason a client does not know reads *"Last attempt failed."*
- **One WARN line per failed call**, and nothing else from it:
  `bank provider call failed provider=SIMPLEFIN call=ACCOUNT_LIST connectionId=… kind=PROVIDER_DOWN
  failure=status status=402 contentType=text/html bytes=42 redirectHost=none outcome=PAYMENT_REQUIRED`.
  `call` is `CLAIM` (`connectionId=new` for a first connection), `ACCOUNT_LIST` or `SYNC`. Every
  field is an id, a fixed word, an exception's simple class name held to `[A-Za-z0-9-]`, a status,
  a media type held to `type/subtype` (`other` otherwise), a length, or the host a redirect names
  held to a host name's letters. Never the access URL, a credential, the body, an account name or
  an amount (C10); `BankDisclosureIT` captures the log at `DEBUG` to prove it.
- An older client shows its generic error sentence for the new codes. The server upgrades first.

## Data model

Additive only. All tables carry the household and every query filters by it.

| Table | Holds |
|---|---|
| `bank_connections` | household, provider, encrypted secret, nonce, key id, status, suspend reason, confirmed restore marker, lease token and expiry, last sync at, last success at, rate-limited until, last error, provider messages, account-list time, created by, created at |
| `bank_account_links` | connection, provider account id hash, the bank's names, Nightjar Budget account (unique), sync-from date, cutoff instant, watermark, whether this link created the account, flag, bank balance `NUMERIC(19,4)`, balance as-of, rows left out by sync-from (V97, rule 33e) |
| `bank_provider_accounts` | connection, the last account-list answer (rule 7a), one row per bank account |
| `bank_provider_calls` | household, connection (null for a claim), time, kind (rules 5 and 15) |
| `bank_sync_runs` | connection, trigger, start, end, outcome, counts (written, skipped, held, rejected) |
| `bank_pending_matches` | link, provider transaction id hash, `external_id`, the held row (date, amount, payee, note), the recorded row it resembles; for rule 28a, the synced row already written |
| `bank_seen_transactions` | household, provider account id hash, provider transaction id hash (rule 21), the ledger row it became, whether the sync wrote it |
| `bank_opened_accounts` | accounts a link created with the bank's balance, and that balance's instant; outlives the link |
| `bank_rejected_rows` | link, provider transaction id hash, reason code, dismissed (rule 17) |
| `bank_pending_rows` | household, link, provider transaction id hash, date, amount `NUMERIC(19,4)`, payee, description: the bank's current pending rows (V97, rule 18d); never read by a figure |
| `bank_investment_links` | connection, provider account id hash, the bank's names, investment asset (unique), bank value `NUMERIC(19,4)`, value as-of, holdings read and skipped, flag, whether this link created the asset (V75, rule 32a) |
| `bank_connection_events` | household, connection, actor (null for the schedule), event, time, counts; survives disconnect |
| `bank_auto_pairs` | the two rows the matcher paired (or the person chose), the transfer, chosen, dismissed at, undone at; the refusal memory (V90, rule 28c) |
| `bank_auto_pair_allocations` | the card item allocations such a pair made, for its undo (V90) |
| `bank_row_answers` | a row answered `NONE` or `OUTSIDE` (V90) |
| `connection_acknowledgements` | user, household, text version, time |
| `instance_restore_marker` | one random id; **its data is left out of backups**, so a restore loses it |

Links to accounts and connections are **composite foreign keys** `(household_id, account_id)` and
`(household_id, connection_id)`, so a row cannot point into another household.

A synced row is the one whose `external_id` starts `sfin1:` (written by a sync, or adopted by
*Same one*); there is no `source` column. Rule 30 adds no "linked, not recorded" column of its own
either: it reuses `recordedTransaction: false`. The only change to `transactions` is `V69`'s two
nullable columns (`unpaired_payee_id`, `unpaired_category_id`), described under *Rule 30 as built*.

**Upgrading an existing install:** new empty tables and two null columns. No balance, row or screen changes until
an owner connects; a phone a release behind sees synced rows as ordinary transactions. The upgrade
is tested by `BankConnectionsUpgradeIT` against demo-shaped data.

**Upgrading across V90** (rule 28c): three empty tables; nothing is paired by the upgrade. The
first sync afterwards pairs the unambiguous synced transfers and card payments dated in the last 30
days, lists them on Home's one line for Review and Undo, and asks about the rest. Typed and imported
rows are untouched. `BankAutoPairsUpgradeIT` upgrades demo-shaped data across it. A phone a release
behind shows the pairs as ordinary transfers and never sees the questions; the web and phone of
this release draw nothing of it against a server a release behind.

Migrations: `V68__bank_connections.sql`, `V69__bank_row_unpaired_payee_and_category.sql`,
`V90__bank_auto_pairs.sql` (rule 28c: three new tables, nothing backfilled) and
`V97__bank_pending_rows_and_new_rows.sql` (#184).

**Upgrading across V97** (#184): `bank_pending_rows` starts empty and the next sync of each link
fills it, so a linked card shows its pending charges and *Why they differ* counts them from then.
Every link counts no left-out rows until its next sync. Every existing member's mark is set to the
upgrade, so **nothing already in the ledger is marked New**; rows the next sync writes are. A member
who joins later sees as New what a sync writes after they joined. No balance, row or figure changes.
`BankPendingUpgradeIT` upgrades demo-shaped data across it. A phone a release behind sees none of
it and keeps working; this release's clients show none of it against a server a release behind.

## API

All amounts are strings (ADR-0006). Nothing returns the setup token or access URL. Another
household's id is `404`; a disallowed role is `403`.

| Method | Path | Purpose | Who |
|---|---|---|---|
| `GET` | `/api/bank-connections/status` | key configured, switched on (`enabled`, 0.8.0; absent reads as on), caller has acknowledged, needs-you count | any member |
| `POST` | `/api/bank-connections/acknowledgement` | record it | `OWNER` |
| `POST` | `/api/bank-connections` | `{ "setupToken" }`; claim and seal. `201` | `OWNER` |
| `PUT` | `/api/bank-connections/{id}/credential` | reconnect with a new setup token | `OWNER` |
| `GET` | `/api/bank-connections` | state, last success, messages, links with balances | any member |
| `POST` | `/api/bank-connections/{id}/provider-accounts` | accounts at SimpleFIN, current links, suggested link and sync-from. Calls out | `OWNER` |
| `POST` | `/api/bank-connections/{id}/resume` | confirm after a restore (4b) | `OWNER` |
| `POST` | `/api/bank-candidates` | the bank row to offer for an action, with its match token (rule 30, B2). Writes nothing; `POST` so no amount sits in a URL | `OWNER`, `MEMBER` |
| `PUT` | `/api/bank-connections/{id}/links` | save the Link accounts choices; all or nothing | `OWNER` |
| `PATCH` | `/api/bank-account-links/{id}` | change sync-from | `OWNER` |
| `DELETE` | `/api/bank-account-links/{id}` | unlink | `OWNER` |
| `DELETE` | `/api/bank-investment-links/{id}` | stop tracking a brokerage as an investment; its values and positions stay (rule 32a) | `OWNER` |
| `DELETE` | `/api/bank-loan-links/{id}` | stop tracking a loan as a debt; the debt and its balances stay (rule 32b) | `OWNER` |
| `POST` | `/api/bank-connections/{id}/sync` | Sync now | `OWNER`, `MEMBER` |
| `DELETE` | `/api/bank-account-links/{id}/unreadable-rows` | put away "bank rows couldn't be read" (rule 17) | `OWNER`, `MEMBER` |
| `GET` | `/api/bank-matches` | open questions | any member |
| `GET` | `/api/accounts/{id}/bank-gap` | why a linked account differs from the bank (rule 32b). Reads only; `404` when not linked or no bank balance in its currency | any member |
| `GET` | `/api/bank-pending?accountId=` | pending rows at the bank, newest first, at most 50 (rule 18d). Reads only; another household's account `404` | any member |
| `PUT` | `/api/bank-rows/seen` | `{through}`: the caller's own New mark moves forward (rule 33d). `204`; a `through` before 1970-01-01 or after 9999-12-31 is `400` | any member, a `VIEWER` included: it is their own place, not household data |
| `POST` | `/api/bank-matches/{id}/answer` | `SAME`, `NEW` or `SKIP`, with the match token from the list. `@Idempotent` | `OWNER`, `MEMBER` |
| `GET` | `/api/bank-pairs` | what the matcher paired (notices), its questions, card payments waiting (rule 28c) | any member |
| `GET` | `/api/bank-pairs/rows/{transactionId}/suggestions` | a synced row's likely other half for *This is a transfer…*: equal and opposite synced rows in another open account, same currency, within 31 days, nearest first, never an undone pair, at most 10; empty for a typed or imported row (rule 28c, 2026-12-30) | any member; another household's row `404` |
| `POST` | `/api/bank-pairs/rows/{transactionId}/answer` | `{answer: PAIR \| NONE \| OUTSIDE, withTransactionId?}`. `@Idempotent` | `OWNER`, `MEMBER` |
| `DELETE` | `/api/bank-pairs/rows/{transactionId}/answer` | take back `NONE` / `OUTSIDE`. `204` | `OWNER`, `MEMBER` |
| `POST` | `/api/bank-pairs/{id}/undo` | undo a matched pair. `204`, `@Idempotent` | `OWNER`, `MEMBER` |
| `POST` | `/api/bank-pairs/dismiss` | `{ids: [1–50]}`: hide Home's matched line; the pairs stand. `204` | `OWNER`, `MEMBER` |
| `GET` | `/api/needs-you/summary` | *Needs you*'s counts by kind and the badge's `total` (0.9.0, below). Reads only; optional `today` | any member |
| `DELETE` | `/api/bank-connections/{id}` | disconnect | `OWNER` |
| `GET` | `/api/admin/bank-connections/events` | connection events, counts only | instance administrator |

Account responses gain an optional `bank` object (balance, as-of, difference, open questions).
A suggested link is same currency and last four or name; it is never applied without a save.

Errors: `409 connections-not-configured`, `409 acknowledgement-required`, `409 sync-in-progress`,
`409 bank-match-stale`, `409 bank-row-fixed`, `409 bank-pair-stale`, `409 bank-pair-changed`, `409 account-already-linked`, `409 connection-suspended`,
`409 provider-list-stale`, `422 link-currency-mismatch`,
`422 setup-token-rejected`, `429` (rules 14, 15), `502 provider-unavailable`, `502 provider-refused`,
`502 provider-payment-required`, `502 provider-redirected`, `502 provider-error`,
`502 provider-unreadable` (rule 33a). Nothing changes for existing endpoints except added response
fields.

### Shapes, as built

Amounts and balances are decimal strings; dates `YYYY-MM-DD`; instants ISO-8601 UTC; a field with
no value is `null` (the account's `bank` object omits it). Unknown request fields are `400`.
Collections are `{content, page, size, totalElements, totalPages}` with `?page=&size=`.

```
GET  /status            -> {configured, acknowledged, acknowledgementVersion, needsYou}
POST /acknowledgement   {textVersion: 1} -> the status shape
POST /api/bank-connections             {setupToken}   -> 201 Connection
PUT  /api/bank-connections/{id}/credential {setupToken} -> Connection
GET  /api/bank-connections             -> page of Connection
POST /{id}/resume, /{id}/sync          (no body)      -> Connection
DELETE /api/bank-connections/{id}                     -> 204

Connection = {id, status, suspendReason: OWNER_LOST_ROLE|RESTORED|null, mine, lastSyncAt,
              lastSuccessAt, messages: [string], openQuestions, links: [Link],
              syncNowAllowedAt, syncNowBlockedReason,
              nextCheckAt,                                  // #174, rule 33b; null: none scheduled
              investments: [InvestmentLink]}               // #99, rule 32a
InvestmentLink = {id, assetId, assetName, bankName, bankAccountName, createdAsset,
              flag: MISSING|CURRENCY_MISMATCH|NEGATIVE_BALANCE|null, bankValue, currency, valueAsOf,
              holdingsRead, holdingsSkipped}
// syncNowBlockedReason: null (allowed), rate-limited (with syncNowAllowedAt), sync-in-progress,
// connection-suspended or connections-not-configured (these three have no time)
Link       = {id, accountId, accountName, bankName, bankAccountName, syncFrom, createdAccount,
              flag: MISSING|CURRENCY_MISMATCH|TOO_MANY_ROWS|null, bankBalance, currency,
              balanceAsOf, unreadableRows, openQuestions}

POST /{id}/provider-accounts (no body) ->
  {accounts: [{accountKey, bankName, name, lastFour, currency (null: only "Don't sync"), balance,
               balanceAsOf, linkId, linkedAccountId, syncFrom, suggestedAccountId,
               syncedElsewhere, createdAccount,
               investmentLinkId, linkedAssetId}],          // #99: tracked as an investment
   linkableAccounts: [{accountId, name, currency, defaultSyncFrom, openedFromBank,
                      openedFromBankOn}],   // the date picker's minimum; null otherwise   // every unarchived account
   linkableInvestments: [{assetId, name, currency}],   // #99: investments not sold and not linked
   messages: [string]}

PUT /{id}/links
  {links: [{accountKey, action: LINK|CREATE|INVEST|SKIP,
            assetId?, name?,                                       // INVEST: an investment, or a new one's name
            accountId, syncFrom?,                                  // LINK
            name, type, lastFour?, openingBalance?,                // CREATE
            moveSyncedRows?}]}        // LINK only; with CREATE: 400 move-needs-existing-account; into an
                                         // openedFromBank account: 400 move-into-bank-opened-account
  -> {connection: Connection, moved: n, notMoved: [transactionId],
      notMovedRows: [{id, date, payee, amount, currency,
                      reason: CURRENCY|TRANSFER|RECONCILED|ATTACHED}]}

PATCH /api/bank-account-links/{id} {syncFrom} -> Connection
DELETE /api/bank-account-links/{id}, /{id}/unreadable-rows -> 204

GET /api/bank-matches -> page of
  {id, connectionId, linkId, accountId, accountName, date, amount, currency, payeeName, note,
   match: {transactionId, date, amount, payeeName, adoptsDate, adoptsPayee, sameOffered,
           adoptsAmount,                    // #166: Same one takes the bank's amount (rule 22a)
           amountHeldBy: BILL|DEBT|GOAL|PAYCHECK|CARD|TRANSFER|RECONCILED|SPLIT|INVESTMENT|OTHER|null} | null,
   bankRowId (null: a held row; else the synced row already in the ledger, which SAME and SKIP
   remove), matchToken, createdAt}
POST /api/bank-matches/{id}/answer {answer: SAME|NEW|SKIP, matchToken}
  -> {answer, transactionId}                       // null for SKIP; accepts Idempotency-Key

GET /api/admin/bank-connections/events -> page of
  {id, householdId, connectionId, actorUserId, event, occurredAt, written, skipped, held, rejected}

AccountResponse.bank (only when linked) = {balance, asOf, asOfDate, ledgerBalance,
  difference (bank minus ours), openQuestions, lastSyncedAt,
  checkFailing}                                             // #174, rule 33b
AssetResponse.bankCheck (a bank-valued investment; null otherwise) = {checkedAt, failing}  // #174
DebtResponse.bankCheck (a loan a bank keeps; null otherwise) = {checkedAt, failing}  // #174, 0.8.1
GET /api/accounts/{id}/bank-gap -> {currency, bankBalance, asOf, asOfDate, ledgerBalance,
  difference, openQuestions,
  notAtBank: Group,             // on or before asOfDate: ours only
  later: Group,                 // after asOfDate: in neither figure
  unexplained}                  // difference + notAtBank.total; 0 when they explain it all
  Group = {count, total, entries: [{transactionId, date, amount, payeeName}]}   // ≤ 25, newest first
  pendingAtBank: {count, total, entries: [{date, amount, payeeName}]},   // #184, ≤ 25, newest first
  unexplainedAfterPending}      // unexplained minus pendingAtBank.total
AccountResponse.bank gains (#184): pendingCount, pendingTotal, newRows ({count, earliest, latest,
  buried} or absent), leftOutRows, syncFrom, bankName, quietSince (absent unless quiet)
Link gains (#184): leftOutRows, pendingRows, quietSince (null unless quiet)
GET /api/bank-pending?accountId= -> {count, total, currency (both null without accountId),
  entries: [{id, accountId, accountName, date, amount, currency, payeeName, description}]}
PUT /api/bank-rows/seen {through} -> 204
GET /api/transactions?newFromBank=true -> only the rows New to the caller
TransactionResponse.newFromBank = true on a row New to the caller (absent otherwise)
TransactionResponse.synced = true (the field is absent otherwise)
Check-in step WHATS_NEW: bankQuestions = n (absent when none); counted in questions
```

- `accountKey` is an opaque hash; SimpleFIN's own ids never leave the server.
- A `PUT /links` changes only the accounts it names. `SKIP` on a linked one unlinks it. `LINK` to
  the same account keeps the link and applies `syncFrom` if given.
- `Sync now` answers `200` with the connection, whose `status` says what happened, except a bank
  that gave nothing usable (`502` with rule 33a's code). A connection carries `lastFailure`
  (`{reason, httpStatus}` or `null`).

### Needs you summary (0.9.0)

`GET /api/needs-you/summary[?today=YYYY-MM-DD]`, for the sidebar, app bar and More badges (the
redesign's API gap 2). Counts only: no amount, name or id. Any member, either transport.

```
{billAsks, cardExtraAsks, cardPaymentAsks, claimAsks, heldAsks,
 sameOne, pairQuestions, paidFromOutside, billSuggestions, uncategorised, total}
```

Each count is the one a client already gets from the read *Needs you* lists that kind from, by the
same service and query, so the badge and the page cannot disagree:

| Field | Equals |
|---|---|
| `billAsks` | `GET /api/bill-matches` `asksTotal` |
| `cardExtraAsks` | its `cardExtras` (#170). Not in the plan's list; added because *Needs you* shows them |
| `cardPaymentAsks`, `claimAsks`, `heldAsks` | its lists of the same names (#176) |
| `sameOne` | `GET /api/bank-matches` `totalElements` |
| `pairQuestions` | `GET /api/bank-pairs` `questions` |
| `paidFromOutside` | its `waiting` rows in the `ASK` state |
| `billSuggestions` | `GET /api/bill-suggestions` `totalElements`, with the same `today` (ADR-0043) |
| `uncategorised` | `GET /api/transactions?uncategorised=true` `totalElements` |

`total` is every question above counted once, plus **one** when `uncategorised` is above zero (the
*Sort them* card stands for all of them). The redesign's kind 5, *Kept by hand*, is not in it: the
clients work it out from the bills and accounts reads with the device's own date, and **Not yet**
hides it on one device only, so no server count could match what that device shows; a client adds
it itself. A server without bank connections in use answers zeros for the bank kinds. An older
server has no such route (`404`), and the clients add up the reads as before.

The next scheduled check the plan asked for as `nextSyncAt` (gap 1) already ships as each
connection's `nextCheckAt` (#174, rule 33b): the scheduler's own rule, null when it will not run.

### Choices made while building Phase B

- The **watermark** advances to the earlier of the sync's start and the bank's balance date for
  that account, so a bank that has gone stale does not move it past rows it has not sent yet.
- The lease lasts 5 minutes. The first sync after a save runs inside the request.
- The row a question is about is fixed when it is held. It is rechecked when read or answered; if
  it no longer qualifies only New one and Skip are offered.
- Answering and `PATCH`, unlink and dismiss need the key (rule 1) and, except unlink and dismiss, a
  connection that is not suspended. Answering on a suspended connection is refused.
- `Resume` lifts only a restore suspension. An owner who lost the role is never resumed.
- An account with a bank link cannot be deleted (`409 account-bank-linked`); unlink it first.
- Linking an account that was opened from a bank again keeps that balance's cutoff: the sync-from
  defaults to its date, and an earlier one is `400 sync-from-before-opening` (on save and `PATCH`).
- Rows are never moved into an account a link opened with the bank's balance, even after it is
  unlinked: its opening balance already counts them.
- A relink never moves a reconciled row, or one a metal entry or an asset sale records.
- A disconnect also deletes that connection's quota counts and sync runs; the claim limit and the
  events remain.

## UI

Web and phone ship every screen, with existing components and tokens.

- **Settings → Banks** (titled *Bank connections* until the Settings tabs land): how to enable it
  (no key), or the acknowledgement, the setup token field (**Link another bank** once one exists),
  each connection as a *SimpleFIN Bridge* card with its chip, facts, **Check now**, Resume (after a
  restore), Reconnect, Disconnect, its *Accounts from this bank* and **Link more accounts**, then
  the accounts *Kept by hand*. See *Banks (Settings → Banks)* below.
- **Link accounts:** one card per bank account with the three choices and the sync-from date.
- **"Same one?":** each held row beside the entry it resembles, with the answers. Also in the
  check-in.
- **Account page:** the bank's date and the last check (rule 33b), and the balance-difference prompt (rule 32):
  one line, *Bank says … · Nightjar Budget says …*, that opens the reasons (rule 32b).

### As built on the web

`frontend/src/app/features/bank/`. The pages are `/bank-connections` (the nav item **Banks**),
`/bank-connections/{id}/accounts` (Link accounts) and `/bank-connections/questions`.

- Switched off (`enabled: false`), the page shows one sentence and no control: to the instance
  administrator *Bank connections are off until you turn them on in Admin.*; to everyone else
  *Bank connections are off until whoever runs your server turns them on.* Existing connections
  are listed with **Disconnect** only. With no usable key, the administrator reads *Bank
  connections can't be used until this server can make its key; its log says why.* Nobody is
  shown a command or a variable.
- The setup token field is obscured, is cleared as it is sent, and is posted without the retry
  store that would keep its body in memory.
- Reconnecting a connection another owner made is confirmed first: it replaces theirs.
- **Check now** is disabled, with the reason, from the connection's `syncNowBlockedReason` (with
  the time when rate limited), and for a reconnect-needed or unlinked connection. The list is read
  again when that time comes. The page also reads `GET /api/accounts` for *Kept by hand*, and never
  `provider-accounts` on its own: that runs only from **Link more accounts**.
- *Link accounts* shows a list from the last 15 minutes again, or asks SimpleFIN (rule 15c), with
  *"From SimpleFIN at …"* and **Refresh** above the boxes. SimpleFIN's messages are one line, or
  folded under *"SimpleFIN says (n)"* when there are several. It sends only the accounts whose
  choice changed. *Move this link's synced rows* is offered with **Link** only; rows that could not
  move are listed on the same screen, each with why.
- **Use the bank's row** (rule 30) is one component, `pages/bank-row-offer.component.ts`, on:
  Mark paid (both sheets), Mark received (Bills and the check-in), Log a payment and Pay extra,
  Set aside and Take out, Pay from on a card, and Pay a card. The closest row is preselected and
  shown unsigned. It asks whenever the household has a bank connection, linked account or not (rows
  synced before an unlink stay eligible; the server decides), and Save waits while rows are asked for. A one-tap *Mark paid* asks first and opens the sheet when the bank has the row. The
  check-in's *Mark paid* is part of the draft and offers nothing; its *Mark received* and *Pay a
  card* act at once, as on their own pages, so they offer the bank's row too. With a linked
  account, the confirmations for deleting a transfer, undoing a card payment and removing a goal
  record say that rows from the bank stay.
- On *Link accounts*, an account opened with the bank's balance offers no move, its date is the
  earliest and default *Sync from*, and `sync-from-before-opening` shows under that field.
- A rule 28a question says *"You recorded this after the bank brought it in."* and its answers are
  *Keep yours, with the bank's details*, *Keep both* and *Remove the bank's copy*. Once the two no
  longer match, only *Keep both* is offered.
- A sheet that showed bank rows and was told to record a new one sends `bankRowsDeclined: true`.
- **A changed amount** (rule 22a, #166) adds one line under the two rows, *"Your $40.00 → bank's
  $48.00"* (unsigned), and, when `amountHeldBy` is set, one line saying why the amount stays
  (`bank.question.amountHeld.*`) in place of the "already came from a bank" line. The same
  component is the check-in's, so both show it.
- **The balance gap** (rule 32b) is `components/balance-note.component.ts`, under each linked row
  on Accounts. The line is a disclosure button (`aria-expanded`); opening it reads
  `GET /api/accounts/{id}/bank-gap` each time, and each row links to `/transactions?transaction=`.
- A server older than this feature answers `404 request-rejected`; the page says to update it, and
  accounts and the check-in show nothing.

- **Matched and asked (rule 28c, #162).** `GET /api/bank-pairs` is read by the *Needs you*
  page (`/bank-connections/questions`, titled *Needs you* since 0.8.0), the check-in's step 1 and
  Home. *Needs you* lists *Matched from your bank* (each with **Undo**) above the questions; the
  matcher's questions use the generic `app-inbox-item` (title, one detail line, at most two
  answers; `shared/components/inbox-item.component.ts`), and Home's one line is the *matched line*
  (`dashboard.md`, *Redesign (A)*). Bills
  marked paid by statement name (#163) are counted in the same line and listed under *Matched
  from your bank* with Undo; the bill questions sit in *Needs you* on the same inbox item. The
  ledger row of a waiting card payment reads *Card payment · waiting for your bank account*. A failure,
  an older server's included, draws none of it.

- **Status, pending and New (#184, rules 32c, 33d–33g).** `bank/data/bank-status.ts` picks the one
  status line (quiet, new, left out, pending, none); `balance-note.component.ts` draws it under the
  check lines on Accounts and on a card's page, with the muted *Pending at the bank* list (at most
  10, then *And n more.*, read through `GET /api/bank-pending`), hidden while the gap's reasons are
  open because the gap lists the same charges. The card page shows the note read-only: Correct
  balance lives on Accounts on the web. *Use the bank's balance* is replaced in place by the
  three-line warning with **Cancel** and **Correct anyway** when anything is pending. Transactions
  shows a *New* chip from the row's `newFromBank`, a *New from your bank* toggle beside *Needs a
  category* once an account is linked (as on the phone; `?newFromBank=1` turns it on), and sends the seen mark once per newer row after the page renders. Bank
  connections shows the quiet lines on a quiet link. Counts use One/Many key pairs.

### On the phone, as built

- **More → Bank connections**, listed only where bank connections are in use (0.8.0, the web's
  rule for **Banks** too): the status call says the Admin switch is on (absent on an older server,
  read as on), the notice was accepted, or a question is waiting. No status (a server without
  bank connections) lists nothing. Link accounts and the setup token open as full-screen sheets.
- The last sync, the difference and, under the opened reasons, **Use the bank's balance** (opens
  Correct balance filled with the bank's figure and date) sit under the account's row in Accounts,
  and on a card's page. When the two agree only the lines of rule 33b show. Synced ledger rows say
  *Synced*.
- "Same one?" is on Bank connections and in the check-in: under *Needs you* in step 1, or its own
  card when the server sends no step 1. **Skip** asks first.
- The words are the web's `bank.` keys; the phone adds a few of its own.
- **A changed amount** (rule 22a) shows *Your … → bank's …* and the reason line, as on the web.
  An older server sends neither field, and nothing changes.
- **The balance gap** (rule 32b): the line under the account's row on Accounts and on a card's
  page is tappable (48 dp) and opens the reasons in place, read through `bankGapProvider` when
  opened. A row opens the ledger on it (`ledgerFocusProvider`), as *Paid from* does.
- **Move this link's synced rows** is offered with Link only, never with Create. Rows left behind
  are listed with why before the screen closes.
- **Check now** is held, with the reason, from `syncNowBlockedReason`. The card, *Accounts from
  this bank* and *Kept by hand* (from `accountsProvider`; **Import** opens Import, **Update the
  balance** opens Correct balance) match the web's. The *Needs you* sections stay on this screen
  until the questions screen takes them (redesign phase 2).
- Home's check-in card adds the bank's open questions to what is waiting.
- **Use the bank's row** (rule 30) is one widget, `bank_row_offer.dart`, on: Mark paid (both
  sheets), Mark received (Budget and the check-in), Log a payment and Pay extra, Set aside and Take
  out, Pay from on a card, and Pay a card. The closest row is preselected. It asks at once when
  an account in the action is linked, and else after one read of the connections, when the
  household has one; Save waits while it asks. A one-tap *Mark paid* opens the
  sheet instead when the bank has the row. With a linked account, the confirmations for deleting a
  transfer, undoing a card payment and removing a goal record say that bank rows stay.
- A question with a `bankRowId` (rule 28a) reads *You recorded this after the bank brought it in*;
  removing the bank's copy asks first. **Record a new one** sends `bankRowsDeclined`.
- An account opened with the bank's balance offers no move, and its Sync from starts no earlier
  than `openedFromBankOn`.
- Switched off, or with no usable key, the same one sentence as the web's, in a notice. A server
  older than 0.8.0 sends no `enabled`, which reads as on.
- Calls that ask the bank wait 60 s, saving links 90 s, and none is retried. The setup token lives
  only in its field, which is emptied when sent.
- Deleting a linked account that the server refuses (`409 account-bank-linked`) offers the way to
  Bank connections.

- **Matched and asked (rule 28c, #162).** `bankPairsProvider` reads `GET /api/bank-pairs`.
  `BankPairInboxSection` sits above the *Same one?* list on the bank screen (with *Matched from
  your bank* and **Undo**) and in the check-in's step 1; its items are the generic `InboxItem`
  (`lib/shared/widgets/inbox.dart`), and Home's line is the generic `InboxLine` in `HomeBankLines`.
  The ledger row of a waiting card payment says so. A `404` (a server a release behind) draws
  nothing.

- **Status, pending and New (#184).** `bank/domain/bank_status.dart` picks the same status line in
  the same order, and `bank_balance_note.dart` draws it, the *Pending at the bank* list (hidden
  while the gap is open) and the inline warning, with the web's keys. Transactions has the *New*
  chip (`ledger_row.dart`) and a *New from your bank* filter chip, offered once an account is
  linked; the status link opens it through `ledgerFocusProvider`. Only a fresh server answer marks
  rows or sends the seen mark — a cached copy's flags never do.

### Investments, as built (#99, rule 32a)

- *Link accounts* offers a fourth choice on both clients, **Track as an investment**, with an
  **Investment** picker (the household's investments not already tracked, in the bank account's
  currency) or **A new investment** and its name. It sends `action: INVEST` with `assetId` or `name`.
- The connection lists **Tracked as investments**: the investment, the bank's names, *Value from the
  bank. No transactions sync.*, the bank value and its date, a flag in words, how many holdings the
  bank sent that could not be read, and **Stop tracking** (`DELETE /api/bank-investment-links/{id}`,
  no confirmation: the values and positions stay). A note says recording it moves no money.
- A sync records investments **first**, before it locks any account, each in its own transaction with
  lock waits bounded at 2 s. One that fails (a member's write held its row too long, say) keeps nothing
  for that sync, flags the link `NOT_RECORDED` (*This sync couldn't record the value. The next one tries
  again.*) and counts its holdings as skipped; every account still syncs. The next sync that records
  anything, a value or holdings alone, clears the flag.
- Tests: `BankInvestmentIT` (a sale and an undo into the linked account during a sync both finish; link
  new and existing, a sync records a `BANK` value and fills
  positions, a repeat sync changes nothing, a dropped holding is sold, a bad list fails nothing,
  unlinking keeps values, no ledger row is written), `SimpleFinHoldingsTest`, `link-form.spec.ts`,
  `tools/ui/specs/app/investments.spec.ts`, phone `link_accounts_test.dart` and
  `bank_screen_test.dart`.

## Security considerations

Threat model of this spec, 2026-12-23. Class names are the planned ones; a build that moves a
control updates this table.

### Assets

The access URL (standing read access to the bank accounts); the setup token; the connections key;
balances, payees and history, including held rows; the ledger's correctness; the server's network
position; the SimpleFIN request quota.

### Attacks considered

| # | Attack | Controls |
|---|---|---|
| A1 | A `MEMBER`, `VIEWER` or another household calls an owner endpoint, or puts a foreign id in a body | C1, C2 |
| A2 | A removed or demoted owner's token keeps feeding their bank into the household, or keeps being used | C3 |
| A3 | A restored database silently resumes an old or disconnected credential | C4 |
| A4 | A sync races disconnect, unlink or reconnect and writes into the wrong account, or a stale failure marks the new credential broken | C5 |
| A5 | A crafted setup token or access URL points the server at internal services, directly, by redirect, DNS rebinding or an odd address form | C6, C7, C8 |
| A6 | A hostile or broken answer exhausts memory or threads | C9 |
| A7 | The access URL or token reaches a log, error body, API response or crash report | C10, C11 |
| A8 | A database dump or edited row yields the credential, or one connection's ciphertext is moved to another | C12 |
| A9 | A key change or mistake destroys credentials | C13 |
| A10 | Provider numbers or text corrupt the ledger, cost unbounded CPU, or spoof what is on screen | C14, C15 |
| A11 | Replayed, repeated or relinked data doubles money, or a failed run skips rows for good | C16 |
| A12 | Sync or "use the bank's row" attaches, moves or deletes a row it does not own | C17, C18 |
| A13 | Button mashing, scripts or restarts exhaust the quota and get the token blocked | C19 |
| A14 | A hostile page in a signed-in browser triggers connect, resume or disconnect | C20 |
| A15 | An owner denies having connected or disconnected | C21 |

**Ruled out:**

| Attack | Why not |
|---|---|
| Moving money at the bank | SimpleFIN is read-only; there is no write call (ADR-0020) |
| Inbound webhook forgery | No inbound endpoint for the provider; the server only pulls |
| SQL injection through payees | Parameterised JPA queries only |
| Script injection through payees or errors | Angular interpolation and Flutter `Text` do not render markup; bidi spoofing is C15 |
| XML attacks | The provider speaks JSON |
| Nonce reuse under one key | Random 96-bit nonce; a household seals a handful of secrets, far below the birthday bound |
| Replaying a claimed setup token | Single use at SimpleFIN; a refused claim tells the owner to disable it |

### Controls

| # | Control | Enforced where |
|---|---|---|
| C1 | Role before lookup: owner actions `OWNER`, sync and answers `OWNER`/`MEMBER`; events instance administrator only | service layer (`memberships.requireOwnership`); admin route security |
| C2 | Every body id resolved within the household; provider account ids checked against the server-side fetch (7a); the scheduler takes the household from the connection row | `BankLinkService`; composite FKs in the migration |
| C3 | Suspend on role change or removal, and recheck "creator is an active `OWNER`" at lease claim and inside the write lock (catches deactivation by any path) | `MembershipChanged` to `ConnectionGuard`; `BankSyncLease`, `BankSyncWriter` |
| C4 | Sync only if the connection's confirmed marker equals the current `instance_restore_marker`; its data excluded from dumps | `backup.sh`; `ConnectionGuard` |
| C5 | Lease with owner token; connection row `FOR UPDATE`; recheck token, account, sync-from; token-guarded status writes | `BankSyncWriter`; rule 16 |
| C6 | URL policy: `https`, port 443, exact host match (no suffix, trailing dot or IP literal), no userinfo on the claim URL, no query or fragment. Allowlist: SimpleFIN Bridge hosts, replaced by `BUDGETOWL_SIMPLEFIN_HOSTS` (empty or only commas means the defaults, never any host; before 0.8.0 the variable was ignored, because its line in application.yml sat under `logging:`). The access URL is checked before sealing **and after every decrypt** | `ProviderUrlPolicy` |
| C7 | Every A/AAAA answer must be public, else refuse: loopback, private, link-local, ULA `fc00::/7`, NAT64, 6to4, Teredo, CGNAT `100.64/10`, `0/8`, multicast, reserved, and Azure's platform address `168.63.129.16`. IPv4-mapped answers are judged as the IPv4 address they carry (Java converts them), so a mapped private address is refused. | `ProviderDnsResolver` |
| C8 | The connection goes to the checked address through a pluggable resolver that keeps SNI and hostname verification (e.g. Apache HttpClient 5 `DnsResolver`; Phase A picks). TLS verification is never disabled. No redirects, no proxy (including system properties) | `SimpleFinHttpClient` |
| C9 | A total deadline (30 s) for the whole exchange, name lookup included (not per read, as ADR-0050); no `Accept-Encoding`, or a cap on decompressed bytes; 10 MB answers, 4 KB for the claim; JSON depth, string and number limits; at most 100 accounts, ids of at most 255 characters, names cut to 100 and row text to 500, 10,000 rows per link | `SimpleFinHttpClient`, `SimpleFinParser` |
| C10 | Access URL held in a type with a redacted `toString`; userinfo split into an `Authorization` header before the HTTP client sees the URL; provider failures recorded as class and status only, with no message, cause chain or body; setup token never stored | `Secret` type; `SimpleFinHttpClient`, `HttpClientLogSilencer` (the HTTP library logs tokens and bodies at `DEBUG`, so its logging below `WARN` is dropped whatever is configured) |
| C11 | No DTO carries token or URL; provider error text capped, never logged; phone obscures the field and never persists, queues or crash-logs it | response DTOs; `BankConnectionService`; Flutter connect screen |
| C12 | AES-256-GCM, random nonce, AAD = purpose, version, provider, connection id and household id; key only in the environment or the server's own key file (ADR-0077), never the database or a backup | `SecretSealer`, `ConnectionsKeyFile` |
| C13 | Key id = first 8 bytes of SHA-256 over a purpose label and the key; per-row, atomic, idempotent re-encryption (`WHERE key_id = old`); a missing key never deletes or overwrites; disconnect needs no key | `SecretSealer`, `BankKeyRotation` |
| C14 | Text must match `^[+-]?\d{1,15}(\.\d{1,4})?$` (the typed-entry limit) **before** `new BigDecimal`, for amounts and balances; reject future dates and `posted=0`; ISO currency only, never fetched | `SimpleFinParser`; `NUMERIC(19,4)` |
| C15 | Strip control and bidirectional/format characters; cap length | `SimpleFinParser` |
| C16 | Seen key (21) and `sfin1` unique index; in-memory dedupe; per-link watermark advancing only on full success; cutoff instant; currency recheck | `BankSyncWriter`; unique constraints |
| C17 | No `TransactionsCreated` from sync; no transfer or plan link written | `BankSyncWriter` |
| C18 | Rule 30: match token, `FOR UPDATE`, signed amount, unattached definition, persisted "linked, not recorded" | each money action's service |
| C19 | Rule 28c: candidates only synced, unattached rows of linked open accounts; pair only when mutual and unique; every write locks the household's linked accounts in UUID order, then rows, re-deciding under the lock; pairing through `TransferService.pair`; the acting member re-checked as a writer of this household; refusal memory; undo releases only its own allocations | `BankPairService`, `PairMatcher` |
| C19 | Persistent atomic budget, reserved schedule calls, Sync now caps, claim limit per household; setup room for a day, a request that never left given back, a list shown again for 15 minutes (15a to 15c) | `ProviderCallBudget`, `BankLinkService` |
| C20 | CSRF on every cookie-transport write, including provider-accounts (`POST`); bearer identical otherwise (ADR-0018) | security filter chain |
| C21 | Connect, reconnect, resume, suspend, link, unlink, disconnect and each sync outcome recorded with actor (or "schedule") and counts, never amounts, payees, names or numbers | `bank_connection_events` |

### Tests

Each fails if its control is removed.

| Control | Test |
|---|---|
| C1 | `MEMBER` and `VIEWER` get `403` on every `OWNER` endpoint; `VIEWER` on sync and answer; a household `OWNER` who is not the instance administrator gets `403` on events; a `MEMBER` or `OWNER` deleting a linked account gets `409 account-bank-linked` and the link stays |
| C2 | A foreign account, connection, link or question id is `404`; an account id absent from the fetch is refused; a direct cross-household insert violates the FK |
| C3 | Remove, demote and (by database) disable the creator: no provider call, `SUSPENDED`; another owner can delete or reconnect; a demotion after a restore suspension becomes `OWNER_LOST_ROLE` and cannot be resumed |
| C4 | Back up, restore: no provider call until resume; the script check asserts the exclusion |
| C5 | Latch a sync mid-fetch, then disconnect, unlink, relink, reconnect and move sync-from: nothing wrong is written; a stale failure leaves the new status; a removal or sync-from change that waited on the row lock writes back nothing stale |
| C6 | Table of bad URLs (`http`, port, suffix host, trailing dot, IP literal, userinfo, query, fragment); a claim returning an off-list URL is not sealed; narrowing the allowlist stops a stored one |
| C7 | One case per refused range, and a mixed public and private answer |
| C8 | Rebinding resolver; wrong-certificate server fails; redirect not followed; proxy system properties and environment ignored |
| C9 | Trickled body, compressed bomb, oversized answer and claim, deep JSON, too many accounts |
| C10, C11 | At root `DEBUG`, drive claim failure, sync failure, validation failure and rotation: no token, URL, password or provider text in logs, responses, events or `last error`. Phone test: nothing stored after a failed connect |
| C12 | Tampered ciphertext, swapped connection, swapped household: decrypt fails |
| C13 | Rotate twice, and interrupt half way; start with a wrong key: rows unchanged, disconnect works; restore the key: sync resumes |
| C14, C15 | `1e600000000`, 16 digits, 5 decimals, future date, `posted=0`, currency URL (no request made), bidi and control characters |
| C16 | Same fetch twice; delete then sync; relink to another account; duplicate id; failing link keeps its watermark while others advance; over-cap writes nothing; currency change; a malformed row is listed and the watermark still advances; relink-move moves only unattached non-transfer rows, and a re-sync writes none of them again; reconciled rows and rows a metal entry or asset sale points at are not moved, by the update itself; a currency mismatch drops the stored bank balance; a row recorded after the bank's raises the question (rule 28a), and one recorded with a bank match token does not; no move into an account opened from the bank, linked or not; relinking it defaults to the opening date, refuses an earlier one and skips rows up to that instant |
| C17 | A synced row matching a bill and an envelope attaches to neither; no event published |
| C18 | Per action: stale token `409`; each excluded link type not offered; opposite sign not offered; two concurrent actions claim one row once; undo keeps the row and balance; amend leaves amount and date; one-leg-matched transfer records only the other; a repeat with any effect-changing field altered is `409`; another household's token is `404` on every action |
| C19 | `PairMatcherTest` (window edges, amounts, sign, account, currency, ambiguity either side, mutual uniqueness, refusals, card-payment words); `BankPairIT` (card side first then bank 2 days later, balances, reports; savings transfer; typed rows never; window, reconciled, archived; question then choice; None of these; outside; undo restores payee and category and never re-pairs; card items paid and unpaid; dismiss; four concurrent matchers pair once; a scheduled sync acting for a viewer pairs nothing; `VIEWER` `403`; CSRF; bearer; unknown ids `404`) |
| C19 | Fifth Sync now refused with the schedule's four still available; failures and list calls count; count survives restart; sixth claim in an hour refused; no account-list call while rate limited; the connection says when Sync now is next allowed; a list reopened within 15 minutes asks nothing and Refresh spends one; a request that never resolved is not counted, one SimpleFIN failed is; 16 requests on the first day and 8 after it; each refusal names whose limit it is (`BankBudgetIT`) |
| C20 | Each write without a CSRF token is `403`; the same calls work with a phone bearer token |
| C21 | Every listed action leaves an event, containing no amount or text |

### Accepted risks

| Risk | Why accepted |
|---|---|
| Whoever holds the host or a vzdump has the key beside the database | The server must decrypt unattended; the operator already reads everything (ADR-0026) |
| A heap dump holds the key and, during a call, the access URL | Same trust level as the host |
| A stolen `OWNER` session can connect an attacker's token and inject rows | Low: audited and visible in admin events. No password re-entry for now |
| A SimpleFIN bridge on a LAN or private address is not supported | C7 wins over convenience |
| A VM snapshot rollback or hand-made `pg_dump` restore is not detected by C4 | Only `backup.sh` archives carry the exclusion; disabling the token at SimpleFIN is the sure stop |
| SimpleFIN, or whoever runs an allowlisted bridge, sees the data and can send false rows | It is the chosen data source (ADR-0020) |
| A row up to 7 days ahead sits in the ledger on its future date until that day (rule 18a) | It is the bank's date; refusing it hid real purchases, and moving it would break matching |
| The WARN line names the host a redirect points at (rule 33a) | SimpleFIN chooses it, it carries no household data, and it is held to a host name's letters; it says where a token should come from |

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
- **Restoring an old backup** can bring back a since-disconnected connection (suspended, rule 4b)
  and rows deleted since the backup. Disabling the token at SimpleFIN is what ends access.
- **Linked to the wrong account:** relinking does not fetch those rows again (rule 21), so the
  relink offers **Move this link's synced rows** to the new account. It moves only rows the link
  wrote that are not transfer legs and have no plan link (rule 30's "unattached"), in the same
  currency, under the connection lock; their bank identity and seen keys stay, so nothing is
  fetched or written twice. Rows it cannot move are listed to fix by hand.
- **The bank's two legs already paired** by hand are transfer legs, so rule 30 does not offer them;
  recording the same payment again would double it.
- **A row that stays unreadable** is rejected and listed on the link (rule 17); the watermark moves
  on and the person types it by hand.

## Out of scope

- Other providers (Plaid, GoCardless Bank Account Data): future, behind `BankDataProvider`.
- Pending transactions (ADR-0066).
- Payments or any write scope (ADR-0020).
- Automatic bill attaching, transfer pairing or balance correction. (Categorising is the
  household's own rules since #97, never a guess.)
- A sync schedule the user can configure.
- A SimpleFIN bridge on a private address (the SSRF rule refuses it).

## Phasing

One PR each. No CI test touches the network.

- **A. Secrets and client:** key config, Compose and deploy scripts, sealing and rotation, `BankDataProvider`, the
  SimpleFIN client with SSRF controls, a fake provider with WireMock-style fixtures.
- **B. Engine:** migration, acknowledgement, connect, link, sync, scheduler, suspension, the restore
  marker (with the `backup.sh` exclusion, and deployment.md updated), questions, API.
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

- Do Riverbank Vaults arrive as separate accounts?
- SimpleFIN's rate limit: answered by its developer guide, 24 `/accounts` requests a day, with
  warnings in `errors` before a token is disabled (rule 17a).
- SimpleFIN's history window: a request covers at most 90 days; history per bank varies (17a).
- What exactly SimpleFIN answers for an account with no bank connected (the owner's first
  connection, #159): the WARN line's status, media type and length will say.
- Does `posted` carry a usable time of day, or a UTC date that the instance time zone would shift
  by one (rule 19)?
- Do card balances arrive negative when owed, as Nightjar Budget stores them (rule 32)?

## Testing notes

The security tests are in the table under *Security considerations*. Also:

- Every write test asserts the **account balance**, not only rows.
- Identical purchases on consecutive days both arrive.
- A changed amount (rule 22a) and the balance gap (rule 32b): `ChangedAmountTest` (window and
  percentage edges both sides, payee words, direction, one to one, closest first) and
  `BankChangedAmountIT` (a tip asked and adopted with the balance asserted, 30% and another payee
  not asked, exact first, a bill payment keeps its amount, an envelope entry follows, the other way
  round, the gap's figures and lists, `404`s); web `bank.spec.ts`; phone `bank_questions_test.dart`
  and `bank_account_test.dart`.
- *Needs you*'s summary: `NeedsYouSummaryIT` (zeros, the badge's arithmetic, uncategorised and
  bill suggestions, a viewer on both transports, a malformed `today`, counts only, another
  household never counted), and `NeedsYouCounts` holds every field to its read inside the tests
  that raise each kind through the real flow (`BankPairIT`, `BankSyncIT`, `BankBillMatchIT`,
  `CardExtraBankIT`, `CardPaymentQuestionIT`, `PaidDownOnceIT`) and on the demo household
  (`DemoFixtureIT`).
- A held row changes no balance until answered; each answer's balance effect.
- Pending, New, left out and quiet (#184): `SimpleFinParserTest` (pending kept apart, dated,
  checked, dropped not rejected, bounded, cleaned; posted rows unchanged; a bad pending value
  rejected; no flag is posted; no posted date with a `transacted_at` is pending, with neither a bad
  date), `BankCheckTest` (quiet on a fixed clock, its 36-hour edge, never while failing) and
  `BankPendingIT` (replaced each sync, posted once with an empty set, never in a balance, another
  currency, a missing account and the row cap clear it, unlink and disconnect, `BAD_PENDING` stored, the gap with pending, the late row behind
  the watermark written and New, the seen mark per member and capped at now, Same one never New,
  left-out counts, a quiet bank that is not failing, another household, a viewer; the seen mark's
  range, its CSRF refusal, and both reads and the mark over a bearer token);
  `BankPendingUpgradeIT` upgrades demo-shaped data across V97.
- No key, no connection, or the switch off: no outbound call (`BankSwitchIT`).
- Migrations are tested on the demo fixtures; V84's backfill with and without a connection
  (`BankConnectionsSwitchUpgradeIT`). The key file's rules are `ConnectionsKeyFileTest`; the
  volume, its modes and a restart keeping the key are `tools/deploy-check.sh`.

## Redesign (A), 0.9.0: Needs you and Banks

Issue #180, ADR-0085. *Needs you* ships with Home in phase 2 of `../plans/redesign-a.md`; Banks in
phase 6 (0.9.x). Mockups: `../plans/redesign-a/needs-you-*.png`, `banks-*.png`. Tokens from
`design/tokens/warm.css`. **No rule above changes**: every question keeps its answers, its endpoint,
its stale-match refusal and its Undo. What is new is one page that lists every kind of question,
the same cards on Home (ADR-0085), and a note on each answer saying what it moves.

### Needs you

**Route** `/needs-you` (new), with `/bank-connections/questions` kept as an alias. Desktop: one
column of cards up to 48 rem wide. Phone: the app bar's inbox icon opens it; it is also in More.
It is listed **whether or not bank connections are in use**, because bill suggestions and
uncategorised rows need no bank.

`h1` *"Needs you"*, then *"Only what Nightjar Budget couldn't be sure about. One tap each."* Then
*"4 questions"* (`h2`) and the cards, in this order (the same order Home cuts to three):

| # | Kind | Reads | Title · detail | Answers (primary first) | What the tap moves (the note) |
| --- | --- | --- | --- | --- | --- |
| 1 | A bill named by the statement (#163) | `GET /api/bill-matches` `asks` | *Is this your Phone bill?* · *$184.60 on Aug 19 · usually $98–$142* (`amount`, `date`, the choice's `low`–`high`) | **Yes, mark it paid** (`POST …/{id}/mark-paid`; two or more choices: **Choose the bill**) · **Not this bill** (`…/not-this-bill`) | *Marks Phone paid with this charge. No new money is recorded.* |
| 2 | *Same one?* (rules 23, 28a) | `GET /api/bank-matches` | *Same one, or a new one?* · two compact boxes, *From your bank* and *You typed*, each payee · date · amount; the changed-amount line (rule 22a) when present | **Same one** · **New one** · *Skip for good* as a text button, which asks first (`POST /api/bank-matches/{id}/answer`) | *'Same one' keeps your row and adds the bank's details. Nothing is counted twice.* |
| 3 | *Which account paid this?* (rule 28c) | `GET /api/bank-pairs` `questions` | the question · *$500.00 on Nov 5 in Visa* | **Choose the account** (opens the candidates) · **None of these** (`POST …/rows/{id}/answer`) | *Pairing makes it one transfer. No money is added.* |
| 4 | *Paid from an account Nightjar Budget doesn't track?* (rule 28c) | `GET /api/bank-pairs` `waiting` past `askFrom` | the question · *$1,400.00 payment to Visa on Aug 2* | **Yes, mark it** · **No** | *Card charges stay unpaid.* (the existing words) |
| 5 | **Kept by hand** (recommendation 1, owner can veto) | `GET /api/bills?period={M}` and `GET /api/accounts` | chip *Kept by hand · Student loan*; *Record this month's $118.00 payment?* · *Your bank can't see this loan. Due Aug 25.* | **It's paid** (`PUT /api/bills/{id}/occurrences/{dueDate}`, paid from the bill's account) · **Not yet** | *'It's paid' takes $118.00 from Everyday Checking.* |
| 6 | *Looks like a bill* (#98) | `GET /api/bill-suggestions` | *Streambox looks like a monthly bill* · *$15.99 · next about Sep 15 · seen 3 times* (`payeeName`, `cadence`, `amount`, `nextDate`, `occurrences`) | **Add as a bill** (the bill form, filled in) · **It's a bill I have** (`POST …/links`) · *Not a bill* as a text button (`POST …/dismissals`, with Undo) | *Adding it plans $15.99 a month. No money moves.* |
| 7 | Needs a category | `GET /api/transactions?uncategorised=true&size=3` | *3 charges need a category* · the three payees | **Sort them** (opens Transactions on that filter) | — |

- **Kind 5, kept by hand**, is a bill occurrence that is due (overdue, or due in the next 7 days),
  not paid, whose `paidFromAccountId` names an account with no `bank` link (or names none). The bank
  will never bring its row, so statement matching cannot settle it. A bill that pays a debt says
  *"Your bank can't see this loan."*; any other, *"Your bank can't see {account}."* **It's paid**
  records the payment and its transaction as *Mark paid* does (ADR-0045); with no paid-from account
  it opens the *Mark paid* sheet instead, and the note reads *"You'll choose the account it came
  from."* **Not yet** hides it on this device until the next day. No endpoint is added: the bills and
  accounts reads already exist.
- **The note** is one line under the answers (`--text-small`, `--ink-3`), tied to the primary button
  with `aria-describedby`. It names the account and the amount the server sent; it never estimates.
  A note longer than 90 characters is a bug.
- **Count the extra?** (#170) keeps its own line and answers inside card 1, unchanged.
- A failed read hides only that kind. A `404 request-rejected` (an older server) hides it silently.

**Done for you.** `h2` *"Done for you"*, *"Matched from your bank. Undo if anything's wrong."* Then
each unreviewed mark (`bill-matches` `marked`) and automatic pair (`bank-pairs` `paired`): *"Rent
marked paid"* · *"$1,450.00 · Aug 3 · Everyday Checking"*, or *"Paired the $500.00 card payment"* ·
*"Checking → Visa · Nov 3 to Nov 5"*, each with **Undo**. **Hide all** for a member (the existing
dismiss and reviewed calls). Rows use `--positive-soft` check icons.

**Everything else is handled** (recommendation 3). The page ends, and an empty page consists of, a
`--surface-sunk` box: a check icon, *"Everything else is handled."*, *"Banks checked today at 6:00
AM."* (the newest `lastSyncAt` of `GET /api/bank-connections`) and, once the server sends it,
*"Next check around 12:00 PM."* (`nextCheckAt`, #174). Without bank connections the bank lines
are left out.

**The count.** The sidebar, the app bar's inbox and More show the number of open questions: kinds 1
to 6 counted one per card, plus one for kind 7 when it has rows. The clients read
`GET /api/needs-you/summary` (*Needs you summary*, above) at sign-in and on moving to another place,
and add kind 5 themselves from their own date and *Not yet*. When the page or Home reads or answers,
its kinds replace the summary's, so the badge follows an answer without a read of its own. A server
without the summary (404) gets the reads above added up, as before. A count of questions, not money.

**States.** Loading: three card shapes. **VIEWER**: every card and figure, no answers (kind 7's
*Sort them* stays, as it only opens a page), no Undo, no Hide all.

### Banks (Settings → Banks)

Settings becomes a place with tabs, *Preferences · Household · Banks · Admin* (phase 1). Banks is
shown where bank connections are in use, as today's More entry is.

- `h1` *"Settings"*, the tabs, then *"Bank links are optional. Everything works by hand too."* and
  **Link another bank** (the existing setup-token flow).
- **A connection card** per `GET /api/bank-connections` row: *"SimpleFIN Bridge"* (`h2`), *"Your own
  SimpleFIN account · read-only"*, and a status chip from `status`: *Working* (`--positive-soft`),
  *Paused* (`--warning-soft`, with `suspendReason`'s existing words), *Can't reach the bank*
  (`--negative-soft`, with `lastFailure`). Then a fact grid, one fact a cell:
  *Last checked* · *"Today, 6:00 AM"* (`lastSyncAt`); *Next check* · *"Around 12:00 PM"* once
  `nextCheckAt` is set, else *"About every 6 hours"* (rule 13); *Your bank's own data* · *"As of Aug 20"*
  (the newest link `balanceAsOf`) and *"Banks often lag a day."* Buttons: **Check now** (`POST
  /{id}/sync`; disabled with `syncNowBlockedReason`'s words and `syncNowAllowedAt`) and
  **Disconnect** (outlined `--negative`, confirms first).
- **Accounts from this bank** (`links`, `investments`, `loans`): the account's icon, its name, and
  *"Linked · new transactions come in"* (a link), *"Linked · value only"* (an investment) or *"Linked
  · balance only"* (a loan), each with a *Linked* chip (`--bank-soft`). A `flag` shows its existing
  words as a `--warning-soft` chip. **Link more accounts** runs the existing link flow; the page does
  not call `provider-accounts` on its own, because that call spends the request budget (rule 15).
- **Kept by hand**: `h2`, *"Not every bank can link. Add spending or import a statement for these."*
  Each `GET /api/accounts` row with no `bank`: its name, *"Last updated Aug 9"* once accounts send
  `lastActivityOn` (API gap), and **Import** (checking and cards) or **Update the balance** (savings,
  cash: *Correct balance*).
- **Off, not accepted, older server:** the existing messages, restyled as an `--info-soft` note.
- **VIEWER:** reads the page; no Link, Check now, Disconnect, Import or Update.
- The mockup's *"connected June 2"*, *"3 new transactions"* and an unlinked *"REWARDS CARD ••0912"*
  row are cut: no field carries the first two, and the third needs the budgeted provider call.

**Built** (web and phone, phase 6), as above, with these differences: the `h1` stays *Bank
connections*, under the Settings place's tabs from phase 1 (`../plans/redesign-a.md`, decision 11);
each account's sub line and the space under the accounts are left for 0.8.2's status line and
*Pending at the bank* group (decision 12); *Next check* reads
`nextSyncAt` when the server sends it and otherwise the `nextCheckAt` it already sends (#174), so
*"About every 6 hours"* shows only for a server that sends neither, and a `null` says nothing;
*Last updated* is not shown, because no server sends `lastActivityOn` yet; the per-account bank
balances and *Sync from* lines, the per-card needs-you link and the investment note are gone (the
page-level needs-you link stays on the web). The chips are the shared `app-chip` / `StatusChip`
(positive, warning, negative; `bank` for *Linked*), the marks the shared avatar.

### Phone

*Needs you* is `bank` feature's questions screen, renamed and widened to every kind, reached from
the app bar. Banks is the existing Bank connections screen under Settings. The inbox card is one
widget shared with Home. Same copy keys (`needsYou.*`).

### Tests

One test per card kind: its endpoint, its answers' bodies, its note's words; the order; a failing
kind hides alone; kind 5 picks only due, unpaid, unlinked bills and records the transaction (assert
the account balance, CLAUDE.md #13); the count; a `VIEWER` sees no answers. Banks: the status chip
per `status`, Check now held with its reason, no `provider-accounts` call on load. Goldens: Needs you
with every kind and empty; Banks. User guide: *answer-bank-questions*, *sync-your-bank-and-check-balances*,
*turn-regular-charges-into-bills*, *match-bills-to-your-bank-statement* are recaptured.

### As built (phase 2)

- **The page** is `features/needs-you/` on the web: one store (`NeedsYouStore`) gathers the kinds in
  order: bill questions, card extras, claims, held rows, card payments, *Same one?*, pair questions
  and asks, *Kept by hand*, bill suggestions, uncategorised. Home's card and the page share it, so
  the count, order and answers cannot drift. `/bank-connections/questions` redirects here.
- **Every answer calls the endpoint it called before**, with the same body; *Needs you* adds no
  endpoint and no server change. A stale or 409 refusal re-reads the questions instead of showing a
  hard error; writes carry an `Idempotency-Key`.
- **Skip is "Skip for good"** and asks once more (*"Skip this for good?"* → *Yes, skip it*), because
  it keeps the bank row out for good.
- **Kept by hand** lists due bills paid from an account with no bank link, overdue or due within
  seven days. **It's paid** records the payment into the bill's own account, as Mark paid does, and
  says so under the button. A bill with no account, or with a recorded row that may already be the
  payment, opens the Mark paid sheet instead. So does a debt's bill, as on Bills (#127): whether it
  pays the debt down is the person's to say, and a debt paid through a card is offered *Pay a card*.
  Undo removes only what the tap recorded (ADR-0045): it reads the occurrence first and, if anyone
  has restated the payment since, leaves it and says so. **Not yet** hides it until tomorrow, on
  this device. After any answer every kind is read again, so one bill asked about twice cannot
  linger; one answer is in flight at a time across all kinds.
- **Bill suggestions**: *Add as a bill* opens Bills with the suggestion's form filled
  (`/bills?suggest=`); *I have this bill* links it; *Not a bill* dismisses it, with Undo.
- **Uncategorised** is one line with a count; *Sort them* opens Transactions filtered to them.
- **Next bank check** is the soonest connection's `nextCheckAt`, which the server already sends;
  with none scheduled the footer shows the last check only. The badges read `GET /api/needs-you/summary`
  plus kind 5 on the client (web `ShellState`, phone `needsYouCountProvider`); the page's heading
  counts the cards it lists.
- **Phone, as built.** *Needs you* is `lib/features/needs_you/`, a More entry at `/more/needs-you`;
  the shell reads the count from `needsYouCountProvider` (sign-out empties every read, so it drops
  to zero). Home's card is the same `NeedsYouList` with `limit: 3`. The existing bill, *Same one?*
  and pair sections are reused with a per-kind cut, so their answers send the bodies they always
  sent; `NeedsYouAnswering` holds one answer at a time across every kind and re-reads every read
  when it lands. *It's paid* sends `PUT /api/bills/{id}/occurrences/{date}` with `status`, `today`,
  `paidFromAccountId` and `requireTransaction` (never `recordDebtPayment`); its Undo is
  `GET /api/bills/{id}?period=` then the `DELETE` only while the occurrence is still `PAID` with the
  same transaction and account. *Add as a bill* opens the bill sheet filled in directly. *Remove
  the bank's copy* (an after-the-fact row, which deletes a ledger row) keeps its warning dialog;
  plain *Skip for good* asks in place. The footer reads `nextCheckAt`, which the server already
  sends on each connection. The Bank connections screen still lists its own questions.

