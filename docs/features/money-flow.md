# Feature: Money flow

- **Status:** Agreed 2026-11-28 — steps 1 to 5 shipped on the web and the phone; step 6's Over by
  by account and tips (#30, #31) and card reminders on the phone (#23) built for 0.7.0
- **Owner:** Repository owner
- **Last updated:** 2026-12-24 (card reminders, #23; cash back, #148; card limits, #64; over by and
  tips, #30, #31)
- **Related:** ADR-0045 (this rule), ADR-0033 (transfers), ADR-0035, ADR-0043, ADR-0044, ADR-0080,
  `transactions.md`, `envelopes.md`, `bills-and-income.md`, `goals.md`, `debt-plan.md`, `file-import.md`

## Purpose

Nightjar Budget keeps two kinds of record: **what you planned** (bills, paychecks, envelopes, goals,
debts) and **what happened to your money** (transactions in accounts). Today they are separate, so
one real payment can take two or three steps and account balances drift from the plan. This doc
says how every way money moves is recorded, so one action records it once, in the right place,
and every plan item can show what fulfilled it.

## The rule

1. **Every real movement of money is a transaction in the account it touched.** Money between
   two of your accounts is a transfer: two linked transactions (ADR-0033).
2. **A plan item can point at the transaction that fulfilled it.** A bill occurrence, a paycheck,
   an envelope entry, a goal contribution and a debt payment each carry an optional link.
3. **One step, from either side.** Recording the plan item can record its transaction ("Paid
   from Riverbank Checking"), and recording a transaction can fill a plan item ("Put in envelope").
4. **Nothing files itself unless it is certain.** A person chooses every link the app could get
   wrong. Where the evidence is certain (a statement name in range, a charge rule), Nightjar Budget
   files it, says so on Home with an Undo, and asks one plain question in Needs you otherwise
   (ADR-0083, ADR-0086).
5. **"Not from an account" stays valid everywhere.** Cash, gifts, and households that don't track
   accounts keep today's behaviour: the plan item is recorded with no transaction.
6. **Money that moves, everything follows (#176, ADR-0086).** Whatever a movement pays — a bill, a
   debt, a paycheck, a goal — moves with it, whichever side it was recorded or edited from, and
   undo takes back exactly what was recorded. `MoneyMovementMatrixIT` states, for every way money
   moves, what each of the fourteen places that show money must see.

## What each action records

| You do                                                | Recorded                                                                                                          | Account effect                               |
| ----------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- | -------------------------------------------- |
| Log spending in an envelope, **Paid with** an account | envelope entry + spending transaction (category from the envelope), linked                                        | that account down; a card goes more negative |
| Record a transaction, **Envelope** chosen             | transaction + envelope entry, linked                                                                              | as the transaction                           |
| **Put in envelope** on an existing transaction        | envelope entry linked to it                                                                                       | none (already recorded)                      |
| **Mark paid** on a bill, **Paid from** an account     | occurrence paid + spending transaction, linked                                                                    | that account down                            |
| **Mark received** on a paycheck, **Into** its account | paycheck receipt + income transaction, linked; or link the deposit already there                                  | that account up                              |
| **Pay from** on card items, or "pay the statement"    | one transfer from the chosen account into the card; the items are marked paid by it                               | checking down, card up                       |
| Log a **debt payment** (or **Pay extra**), **Paid from** an account, *Record the payment* on | debt payment + one money-out transaction from that account (payee the debt, category the paying bill's), linked; the debt's bill date that month is marked paid by it (#176; with two dates due, the sheet asks which) | that account down |
| A bill **marked paid by Nightjar Budget** (statement name, charge rule) or Needs you's **Mark paid** | the bill date linked to the row; and the debt payment, when the bill pays a debt Nightjar Budget can be sure about (#176, bills-and-income.md) | none (already recorded); the debt down |
| **Edit** the amount or date of a row a plan item recorded or is paid by | the row; the bill date, debt payment, paycheck or withdrawal follows it (#176, transactions.md rule 7a) | as the edit |
| The check-in's **surplus to a debt**, from an account | the `CHECK_IN` debt payment + the same money-out transaction, written when the check-in completes                  | that account down                            |
| **Take money out** of a goal, **Into** an account     | withdrawal + a transfer out of the goal's "kept in" account, or a money-in transaction when it is kept in none; nothing more when it is that account | as recorded |
| The check-in's **surplus to a goal**, **From** an account | the `CHECK_IN` contribution + the same transfer a set-aside records, written when the check-in completes | as the transfer |
| **Set money aside** for a goal, **From** an account   | contribution + transfer to the goal's "kept in" account when that differs; an earmark when it is the same account | as the transfer                              |
| A transfer marked **Counts toward a goal**            | transfer + contribution linked to its destination leg                                                             | as the transfer                              |
| **Add money** to an investment, **From** an account   | money-out transaction + investment move owning it (#161, ADR-0079); not spending                                  | that account down                            |
| **Take money out** of an investment, **Into** an account | money-in transaction + investment move owning it; not income                                                   | that account up                              |
| **Moved to / Came from an investment** on a row       | investment move linked to the row (#161); the row needs no category and is in no total                            | none (already recorded)                      |
| **Match to a bill or debt** on a row, a debt chosen   | debt payment linked to the row (#170), at its amount and date; nothing written; *Remove* keeps the row            | none (already recorded); the debt down       |
| *Needs you*: **Count the extra?** answered            | the bill date paid by the row + a debt payment linked to it at its whole amount; Yes also counts the extra toward the planned extra (#170) | none (already recorded); the debt down |
| **Pay a card**, *Counts toward {Month}'s planned extra* on | the card payment's transfer as always, and the planned extra counts the part (#172); a planning figure | as the transfer |
| *Needs you*: **Count the extra?** about a card payment, or **Stop counting this** | nothing written but the count, or its removal (#172) | none |
| *Needs you*: **Was this a payment to {card}?** answered Yes | Pay a card's transfer, with the bank's row as the money that left (#176, G11) | none for the bank account (already recorded); the card up |
| *Needs you*: **Your bank paid {bill} … Record it on {debt}?** answered Yes | a debt payment at the row's amount, dated on the row, naming the row and the bill date; *No, leave the debt as is* records nothing (#176) | none (already recorded); the debt down |
| **Log interest** / the **annual fee** on a card       | spending transaction on the card, category "Interest & fees"                                                      | card down                                    |
| **Import a statement**                                | transactions; each one that matches something already recorded is merged, not added (below)                       | as imported                                  |

**Lock orders (#176).** Each path takes its rows in one order, so two at once queue instead of
deadlocking: a **ledger edit or delete** of a row a payment follows takes the card the row is on,
then the debts, then the row, then the bill; **Move money into a card** the card, the debts, the
planned extras, the bills; **Log a payment** the account, the debt, the bill, and **Log a payment
naming a row** (#170's *Match to a debt*, `transactionId`) and **correcting a payment** (`PATCH`,
the row it names before and after) the row, then the debt; an **automatic mark**
(statement name, charge rule, Needs you's *Mark paid*) the row, then the debt, then the bill,
because which debt it pays is known only once the row is held. That last is the one inversion,
and it is not waited out: a ledger edit reads the debts its row dates before the row's lock and
again after it, and a payment an automatic mark logged in between is `409 stale-version`, so the
person tries again and no debt changes without its lock (#176 review, F4). Should two paths still
meet in opposite orders, PostgreSQL's deadlock detection ends one of them, which is answered `409
record-busy` and writes nothing: the backstop, not the plan.

**Saving up for a bill (#212, server built behind a flag).** Accounts in id order, then transaction rows, then the
bill, then its fund: **Set aside** (the from and savings accounts, a linked row, the bill, the fund),
**Mark paid with a move from Savings** (the paid-from and savings accounts, the rows it replaces, the
bill, the fund), a **ledger edit** of a set-aside or move-back leg (the row, the bill, the fund), and
**switching it on** (the savings account, the bill, the fund), which an account's currency change
meets by locking the account first (L3). A saving-up bill pays no debt, so none of these takes a debt ([save-up-bills.md](save-up-bills.md)).
Switching it on locks the bill (D4); an edit that does not switch it on does not, so a bill edit that
also pays off a debt keeps taking the debt and then the bill. Deleting a payment row whose bill
recorded a move back locks the move's other account with the accounts, before the row.

**Held bank payments (#176, the review of 993b8a2f).** **Deleting, un-claiming or correcting a
payment logged by hand** takes the rows of the held bill dates it claims or may claim, then the
debt (the automatic mark's order), so the bank's payment can be recorded under the same locks; it
reads those rows again under the debt's lock, and one a mark held back in between is `409
record-busy` (N4). It never takes first a held row that also dates a payment of the same debt (the
hand payment re-pointed at the bank's row): a ledger edit of that row takes the debt before the row,
as in F4 above, so locking the row first would invert that order (N5). Such a date is left to
Needs you's *"Record it on {debt}?"*, which takes the row, then the debt, as Yes and No do.

The **Paid with / Paid from / From / Into** field remembers the last account used per kind of
action, so the common case stays one tap. Leaving it empty records the plan item alone. The memory
is **per person, on the device** (the web keeps it in the browser, the phone in a file of its own,
each under the signed-in user's id; both forget it when the session ends: sign-out, an expired or
revoked session, a password change); it is never
server state, so one member's habit is not another member's default.

The account must be the household's (`404` otherwise), open (`409 account-archived`) and in the
plan item's currency — the household's — or the save is refused with `400 validation-failed`,
reason `currency-mismatch`. Both records are written in one database transaction, or neither is.

## Linked pairs

A plan item **owns** a transaction it recorded (`recorded_transaction`), and only **links** to one
that already existed (put in an envelope, a check-in's charge).

- **Envelope entry + the transaction "Paid with" recorded** are one purchase. Changing the date,
  amount or payee on either changes both; deleting either deletes both. A transaction made into
  money arriving is refused while it is in an envelope.
- **An entry put in an envelope from an existing transaction** follows that transaction's edits
  too: its amount, its payee when the payee changed, and its date. Deleting either leaves the
  other, as below.
- **A date in another month moves the entry** to that month's copy of the same envelope: the same
  repeat if it has one (its missing copies are written first, as listing the month does), else the
  unarchived envelope of the same name and category. With none, the save is refused (`409
  envelope-missing-in-month`, params `envelope` and `period`) and nothing is written.
- **Only what the transaction set follows it.** An entry's date follows only if it equalled the
  transaction's old date; an entry put in an envelope with a date of its own keeps it. The entry
  moves months only if its envelope was the old date's month; one filed in a neighbouring month on
  purpose (ADR-0031) keeps its envelope and its date. Editing the date on the envelope side of a
  "Paid with" entry obeys the same rule; one merely put in an envelope may carry its own date, and
  editing it there leaves the transaction alone.
- **Bill payment + the transaction "Paid from" recorded.** Re-stating the payment keeps the
  transaction in step (an older phone that sends no account keeps the link); naming another
  account moves it. **Mark as due**, **Skip** and **Forget** delete it. Deleting the transaction
  leaves the bill paid, no longer linked. It can't also go in an envelope
  (`409 transaction-recorded-by-bill`): one plan item per recorded transaction.
- **A row linked from a bill payment is never paired into a transfer** (`409
  transfer-leg-pays-bill`), as a row in an envelope is not. A recorded row that is already half of
  a transfer counts as merely linked: un-paying only unlinks it, and naming an account or
  re-stating the payment is refused (`409 bill-payment-linked`) rather than recording it twice.
  Naming an account on a payment merely linked to a charge is refused the same way.
- **A paycheck's recorded deposit, replaced by the bank's row (0.10.2).** *Use this bank deposit
  instead* re-points the receipt at the bank's row and deletes the deposit the receipt recorded, and
  only it, in one save, so the account counts the money once. It is refused when that deposit is
  reconciled, a bank row, half of a transfer, or has details a person gave it
  (`bills-and-income.md`, "Matching a bank deposit to income").
- **A link the plan item did not make** is never deleted by it: deleting the entry only takes the
  transaction out of the envelope, and un-paying a bill only unlinks it. Deleting a linked
  transaction leaves the entry and its amount, as it always has.
- Deleting a whole envelope or bill deletes no transaction: the money was spent.

## Card items

- A **card item** is a spending transaction (negative, not half of a transfer) on a `CREDIT_CARD`
  account, recorded on or after the account's `card_items_since` (none: every one). It is
  **unpaid** until payments into the card cover all of it.
- **Pay from** opens a sheet listing the card's unpaid items, oldest first. Entering an amount ticks
  the oldest first, each one the amount covers in full; the person can change the ticks. Saving
  records **one transfer** from the chosen account into the card and pays exactly the ticked items
  in full. What the amount has left over goes to the oldest unticked items in turn, so an item it
  reaches only in part stays unpaid showing what is still owed; anything beyond every item is
  simply paid into the card. Ticks that need more than the amount are refused. **Pay the whole
  balance** enters what the card owes and ticks every item.
- An unpaid item shows its **age** from its date (*"unpaid 6 days"*). After 5 days the phone shows
  **one** local notification for it, and none once it is paid (*Card reminders*, below).
- **A card payment made by pairing two rows** settles the card through one path,
  `CardPaymentSettlement` (ADR-0082): the card leg pays the unpaid items oldest first, then the
  debt payment and the card's bill follow through `CardPaymentEffects`, dated on the card leg. The
  hand pairing from the ledger ("These two rows are one transfer"), the bank matcher
  ([bank-connections.md](bank-connections.md) rule 28c), an answered "Which account paid this?" and
  an import's pair (file-import.md rule 13) all call it. What it allocated is recorded against the
  pair (`card_settlement_allocations`, V90); splitting or undoing the pair takes back that and only
  that, and is refused (`409 card-payment-allocated`, reason `paid-since`, *"Undo the later card
  payment first, then split this one."*; `bank-pair-changed` for the matcher's Undo) only when more
  was paid with this pair's own payment since; another payment on the same card never blocks it. A
  pair across two currencies settles nothing, as Pay a card refuses one. **Upgrade:** hand pairs made before 0.8.0 settled nothing and stay as they are; there is
  no backfill.
- **A card payment marked as paid from an account Nightjar Budget doesn't track** settles nothing (the
  owner's decision, 2026-12-25): its charges stay unpaid, no debt payment is logged, no balance
  moves, and the card reminders keep coming for those charges.
- **Undo** is deleting the payment's transfer: its items return to unpaid. A paid or part-paid item
  can't be deleted, re-stated, moved or made into a transfer leg until its payments are undone
  (`409 card-item-paid`), and a payment can't be split, re-stated below what it paid or moved off
  the card (`409 card-payment-allocated`), so a payment never covers nothing.
- **Log interest** and **Log the annual fee** record a spending transaction on the card, category
  *Interest & fees* (made the first time it is needed; left uncategorised if the household has a
  different category of that name or is at its category limit), marked with what it is. Both are
  card items like any other.
- A card has an optional **credit limit**, **statement day**, **due day** and **APR** (#31). Its
  page shows what it owes, the limit, and owed ÷ limit (*"34% of your $5,000.00 limit"*), and,
  since 0.7.0, the available credit, a usage bar and the household's note for it (below, *Credit
  limits and usage*).
- The card's page (web `/accounts/{id}/card`; the phone opens it from the account) shows those
  figures, the unpaid items with their ages, the recent payments with **Undo**, and **Pay from**,
  **Log interest**, **Log annual fee** and **Add to debt plan** (or *In your debt plan*). A
  `VIEWER` sees everything and none of the actions. The accounts list links each card to its
  page, and a ledger row on a card shows *Unpaid · 6 days* or *Paid · Riverbank Checking · Nov 3*.
- The card's page also lists the **bills paid from it** (a bill's **Paid from**,
  `bills-and-income.md`) and what they come to this month. Marking one paid records a card item.

### Data model (`V25`)

- `accounts`: `credit_limit numeric(19,4)` (> 0), `statement_day` and `due_day` (`smallint`,
  1–31), `apr numeric(6,3)` (0 ≤ apr < 1000, the debt plan's bound), all nullable and only on a
  `CREDIT_CARD` (`ck_accounts_card_terms_on_cards`; changing the type away clears them), and
  `card_items_since timestamptz` (see Upgrade). A day past a month's end means its last day.
- `transactions.card_charge`: `INTEREST`, `ANNUAL_FEE` or null; only on money leaving.
- `card_item_payments`: `id`, `household_id`, `item_id` (the card item), `payment_id` (the card's
  leg of the payment transfer), `amount numeric(19,4) > 0`, `created_at`. Composite foreign keys
  on `(id, household_id)`, unique `(item_id, payment_id)`. Deleting the payment leg cascades
  (undo); deleting a paid item is refused by the foreign key. A trigger keeps both rows on the same
  card, the item spending and the payment a transfer leg arriving, and neither over-paid; another
  refuses the edits listed under Undo.
- `debts.balance_from_account boolean NOT NULL DEFAULT false`, true only with an `account_id`, at
  most one per account.

What is owed on an item is `−amount − Σ allocations`. Nothing stores "paid"; it is derived.

### API

| Method | Path | |
| ------ | ---- | - |
| `POST` · `PATCH` | `/api/accounts`, `/api/accounts/{id}` | optional `creditLimit` (amount string), `statementDay`, `dueDay`, `apr` (rate string); on `PATCH` absent keeps, `null` clears. On another type: `400 validation-failed`, reason `not-a-card` |
| `GET` | `/api/accounts`, `/api/accounts/{id}` | each account adds those four (null when unset) |
| `GET` | `/api/accounts/{id}/card` | `owed`, `creditLimit`, `utilization` (owed ÷ limit, 4 places, or null), the four terms, `unpaidTotal`, `unpaidCount`, `items` (unpaid, oldest first, at most 200: `transactionId`, `date`, `payeeName`, `note`, `charge`, `amount`, `owed`), `itemsTruncated`, `payments` (latest 20: `transferGroupId`, `date`, `amount`, `fromAccountId`, `fromAccountName`, `itemsPaid`), `debtId`. `404` for a non-card |
| `POST` | `/api/accounts/{id}/card-payments` | `{fromAccountId, amount, date, itemIds[≤200], note?}` → `201` the payment. One transfer and its allocations, in one database transaction |
| `POST` | `/api/accounts/{id}/card-charges` | `{kind: INTEREST \| ANNUAL_FEE, amount, date}` → `201` the transaction; any other `kind` is `400` naming it |
| `POST` | `/api/accounts/{id}/debt` | **Add to debt plan**: `{minimumPayment, apr?}` (the card's APR when absent; one of them required) → `201` the debt |
| `DELETE` | `/api/transfers/{id}` | unchanged; on a payment it is **Undo** |

Ledger rows add `cardItem` (`owed`, `paid`, `paidOn`, `paidFromAccountName`, `transferGroupId`) on a
card item and `cardCharge`; debts add `balanceFromAccount`. Refusals: `404` for an account, item
or source that is not this household's or not this card's (an id is never evidence of ownership);
`409 account-archived`; `400 validation-failed` naming the field, with reason `currency-mismatch`
(the source is in another currency), `same-account`, `not-a-card-item` or `items-exceed-amount`;
`409 card-item-paid` for a ticked item already paid; `409 card-in-debt-plan`; `409
debt-balance-from-account`.

### Who can pay, see or undo

Assets: what a household owes and what it paid, and the link between them. Every endpoint resolves
the household from the caller's membership and every id through it, so another household's card,
item or account is a `404`, never a `403`. An `OWNER` or `MEMBER` may pay, log a charge, set the
terms, add the card to the plan and undo; a `VIEWER` sees the page and gets `403` on every write,
under the session and the bearer transport alike, and CSRF applies to the session. A payment locks
the card's row first, so two people paying the same items at once are serialised and the second is
told `card-item-paid` rather than both being recorded against one item. Editing, deleting or pairing
a row on a card takes the same lock first, so an edit racing a payment of that item waits and is
then told `card-item-paid`, never leaving a payment larger than the item. The rules that keep a payment
honest (same card, never over-paid, never left covering nothing) are in the database as well as the
service; the trigger holds the item and payment rows (`FOR UPDATE`) while it judges them, so a path
that skips the service still queues. No amount, name or digit is logged; log lines carry ids. Not addressed: who made a payment
(the same gap transfers have), and `Idempotency-Key`, which no money endpoint has yet: a retried
**Pay from** after a timeout can record a second payment, which the person can see and undo.

## Card reminders (#23, 0.7.0)

One notification on the phone when a card item has sat unpaid for 5 days, so a forgotten one is
paid before it costs interest. The owner's design (#23, decision 3), built as ADR-0080 records.
Phone only: the web shows no notifications, so it has no switch.

### What a person sees

- At **9 am, 5 days after a card item's date** (in the phone's time zone), the phone shows **one
  notification per card for that day**, however many of its items fall due then (0.9.1; before,
  one per item, which stacked three identical notifications for three charges). Whether it names
  the card follows **either** of two switches (0.9.2, #199; the owner's request, the OR the
  recommended reading): this phone's own **Name the card in reminders** (below), or the member's
  server-side **Include names and amounts** (notifications.md), read from the server at each sync
  when this phone's switch is off:
  - **Named** (either on): *"Time to pay {card name}"* / *"3 charges unpaid for 5 days"*
    (*"1 charge …"* for one). The name comes from the phone's cached accounts; with no cached copy,
    the text is as for not named.
  - **Not named** (both off, the default; or this phone's is off and the server's can't be read):
    *"Time to pay a card"* / *"3 card charges unpaid for 5 days"*. No card named, because the lock
    screen shows it to whoever holds the phone.
  - **Never an amount or payee**, in either case: the API does not send them.
  On Android it may arrive a little after 9 (an inexact alarm); never before.
- **Grouped:** every card reminder shares one notification group (Android group key, iOS thread).
  When two or more cards are due at the same time, Android also books a summary, *"Time to pay your
  cards"* / *"2 cards have charges unpaid for 5 days"*, which names no card and opens the app
  without opening a card.
- Tapping a card's reminder opens the card's page, with the items, their ages and **Pay from…**.
- Once per card and day at most, and none once all of that day's items on it are paid, on this
  phone or anywhere else. Paying one of several lowers the count at the next sync.
- **Preferences → Reminders and calendars → Card reminders** turns it off or on, for this phone
  only. It is on by default.
- **Name the card in reminders** (0.9.2, #199) sits under it, shown only while Card reminders is
  on: *"Shows the card's name on your lock screen, never amounts. This phone only."* **Off by
  default** (lock-screen privacy), kept on this phone only (a one-word file in Application
  Support beside the Card reminders choice, `budget_owl.card_reminder_names`; not wiped by a
  sign-out, never sent to the server). Moving it syncs at once, so the booked reminders change
  text straight away. The web has no such switch, as it has no card reminders; no server change.
  Why a phone switch and not only the server's: *Include names and amounts* is off by default and
  shown only once server notifications are set up, so most people saw *"Time to pay a card"* with
  no way to choose otherwise. Either one on names the card; turning this one off does not hide a
  name the server's setting asks for. A `VIEWER` is not offered it and gets none: there is nothing they could pay. It sits in
  the same card as the server's notifications (notifications.md, ADR-0074), whose row is named
  **Bills, debts and bank sync**: one place for every nudge, two rows that each say what they
  cover. The server sends no alert about card charges, so nothing is reminded of twice.
- Notifications are asked for the **first time a reminder is booked**, never at install or sign-in.
  If the person says no, the switch turns off, so they are not asked again. Turning it back on asks
  there and then; if the phone still says no, the switch stays off and says *"Notifications are off
  for Nightjar Budget. Turn them on in your phone's settings."*

### How the phone keeps them

Each **sync** reads `GET /api/card-reminders`, groups the listed items whose time is still to come
by card and reminder day, books (again, which replaces it) one reminder for each group and a
summary for each time with two or more, and cancels every booked one no longer wanted. A
reminder's id is FNV-1a over `card|{accountId}|{reminder day}`, a summary's over
`summary|{reminder day}`, so the same card and day keep one id on every sync. When there is
something to book and this phone's *Name the card in reminders* is off, the sync also reads
`GET /api/notification-settings` for `includeDetails`; when either names the card, it reads the
accounts only from the phone's own cache (no request). A sync runs at sign-in, after
every write, when the app comes back to the front, and when either switch moves. Signing out, a
`VIEWER` or the switch off cancels every one. A failed read keeps what is booked.

- **Once at most, with nothing remembered:** a reminder whose time has passed is never booked, so
  the next sync after it shows (or after its time, if the phone was off) books nothing for it.
- **Limits (accepted, ADR-0080):** there is no re-check just before it shows, so a phone that has
  not synced since the item was paid elsewhere can still show it; and an item this phone first
  sees after its 9 am gets no reminder. An iPhone that is never opened books nothing new. Neither
  says anything private, and the card's page always shows the ages.
- After a restart, Android books them again (`RECEIVE_BOOT_COMPLETED`); iOS keeps them.

### API (only grows)

| Method | Path | |
| ------ | ---- | - |
| `GET` | `/api/card-reminders` | `{items: [{transactionId, accountId, date}]}`: the household's unpaid card items dated in the last 7 days on its open cards, newest first, at most 200. No amount, payee or note. Any member. |

The same card-item rule as the card's page (money out, not a transfer leg or a balance correction,
recorded since the card's items count, not yet paid in full), on unarchived `CREDIT_CARD` accounts.
Seven days covers the 5 in every time zone; older items have had their reminder. No migration.

### Security

- **Assets:** that a household has unpaid card spending, and when. Already visible to every member
  on each card's page; this read returns less (no amounts, payees or notes).
- **Attacks considered:** another household's items: the household comes from the caller's
  membership and the query holds both the transaction and the account to it (no id in the
  request), so there is none to forge. A stranger: `401` (the `Authorization*IT` sweeps). A `VIEWER` reading it:
  allowed, as the card pages are; the phone books nothing for them. Size: at most 200 rows from a
  one-week window. The lock screen: generic text naming no card unless the member has turned on
  *Include names and amounts*, which they set for exactly this, or this phone's *Name the card in
  reminders* (#199), which the person holding the phone turned on for this phone alone; both off
  by default, the server's read fresh at each sync, so turning it off takes effect at the next one,
  and a failed read counts as off. Neither ever adds an amount. A forged tap: any Android app can
  send the intent the plugin reads a tap from, so its payload is untrusted. It is acted on only if
  it is shaped like an id, and the card page resolves it through the household like any other id
  (`404` otherwise). It opens nothing before sign-in or behind the app lock, the gate a share
  waits at, and it waits as a share does (`ReminderTapInbox`): forgotten when the session ends or
  the app locks, and dropped if it arrives once the phone has settled signed out, so it never
  opens a card for whoever signs in next. What stays on the phone: the plugin keeps its bookings (the fixed
  text and a card's account id) in the app's private native storage, which is excluded from
  backups, and cancelling removes them. Ruled out: tampering and replay (a read); repudiation
  (nothing is written).
- **Controls:** `CardService.reminders` resolves the household with `requireMembership`;
  `CardItemPaymentRepository.unpaidItemsSince` filters `householdId` on `t` and `a`; the response
  record has three fields; the sync's text is fixed strings plus a count of charges and, only with
  the member's *Include names and amounts* or this phone's *Name the card in reminders* on, the
  card's name; a tap passes
  `canOpenFromOutside` and an id-shaped check before it opens anything; no push service, no background
  work, no exact-alarm permission, receivers not exported (`platform_config_test`).
- **Tests:** `CardReminderIT` (window, newest first, the three fields, paid and part-paid, undo,
  open cards only, `card_items_since`, empty, every role on the session and the phone, `401`);
  the `Authorization*IT` sweeps; `card_reminders_test.dart` (times across month ends and a leap day, once
  only, grouping by card and day, a charge paid since, a day boundary, ids, both privacy modes, this
  phone's naming switch on and off and either switch naming the card, the switch in Preferences
  (off at first, only while reminders are on, hidden from a `VIEWER`), the
  summary, booking, cancelling on payment, sign-out, the switch, a `VIEWER`, permission asked
  once, a refusal, a failed read, a pass that fails during sign-out, the tap, a tap that opened the
  app, a tap behind the lock, a payload that is not an id); `platform_config_test` (permissions, receivers, the iOS
  delegate).
- **Accepted risks:** the limits above.

### Upgrade

Nothing on the server changes meaning and nothing is stored. An older phone never asks for the
read. A new phone against an older server gets a `404`, which it takes as a failed read, so it
books nothing. At the first sync after the new APK, unpaid items from the last 5 days get
reminders; older ones get none.

0.9.2's *Name the card in reminders* needs nothing from the server and stores nothing on it: an
updated phone starts with it off, so its reminders read exactly as before until the person turns
it on.

## Credit limits and usage (#64, #31 parts 1–2, 0.7.0)

How much of a limit is used, where the household can see it, and a short note when a card fills up.
Tips (#31 part 3) are separate and built on the same figures.

### What a person sees

- **A card's page**, under its figures, when the card has a limit: *"34% used"*, *"$3,275.00
  available"* (or *"Over the limit by $100.00"*), and a bar. Under the bar, the household's note for
  the level reached, if any:

  | Above (default) | Level | Says |
  | --- | --- | --- |
  | 30% | `NOTE` | *"Over 30% used. Keeping it lower can help your credit score."* (small, muted) |
  | 50% | `WARNING` | *"Over 50% used. Paying some of it off soon would help."* (a tinted block) |
  | 90% | `HIGH` | *"Over 90% used. This is close to the limit."*; past 100%, *"Over the limit. New spending may be declined."* |

  "Above" is strict: a card at exactly 30% gets no note. Then *"Notes above 30%, 50% and 90% of a
  limit."* (or *"Usage notes are off."*) and, for an `OWNER`/`MEMBER`, **Usage notes**.
- **Usage notes** (web dialog, phone sheet): *Show a note as a card fills up*, and the three whole
  percentages, each above the last, 1 to 100. They are the **household's**, for every card and line
  of credit; any `OWNER` or `MEMBER` may move them, and a `VIEWER` reads them.
- **The accounts list**: each card with a limit shows *"34% used · $3,275.00 available"* and a thin
  bar under its type. Under *Credit cards*, when two or more cards in one currency have a limit:
  *"Cards with a limit: 20% used of $10,000.00, $8,000.00 available"* — the household's figure.
  One figure per currency, never added across currencies (ADR-0022), open cards only; a card in
  credit counts as owing nothing.
- **A debt's page** (Overview, under the balance) shows the same bar for a revolving debt (*Credit
  card*, *Line of credit / overdraft*) with a limit: the debt's balance against the card's limit
  when it is held at a card, else against its own.
- **A debt's form** offers **Credit limit** on a revolving debt that is **not** held at a card. On
  one held at a card it says *"The limit is the card's. Change it on the accounts page."* instead.
- **Nothing new without a limit**: a card or debt with none shows exactly what it did.
- The bar is a `meter` (web) / one semantic sentence (phone): *"Credit used, 34% of the limit
  used"*; the level is in words, never colour alone. Fill: olive below the warning, the accent
  above it, the deep accent above the high threshold. Tokens only.

### Where the limit lives (entered once)

- **A card's limit is its account's** (`accounts.credit_limit`, V25), set with **Edit** on the
  accounts page, as before.
- **A revolving debt with no card behind it** — a line of credit, an overdraft, a card the household
  tracks only in the plan — has its own, `debts.credit_limit` (V72).
- **A revolving debt held at a card** (`account_id` is a `CREDIT_CARD` account, card-ledger or
  manually tracked) uses the card's, and refuses one of its own (`400`, reason `limit-on-card`). A
  limit it had before it was linked is kept, ignored while linked, and used again if unlinked.
- Changing a debt's type to an installment one clears its limit; setting one on an installment debt
  is `400`, reason `not-revolving`.
- A debt held at a card shows its own **balance** against the card's limit. For a card-ledger debt
  the two are the card's own figures; for a manually tracked one the balance is the plan's.

### Data model (`V72`, additive)

- `debts.credit_limit numeric(19,4) NULL`, `ck_debts_credit_limit`: null, or positive on the
  revolving kind only.
- `card_usage_settings`: `household_id` (primary key, `ON DELETE CASCADE`), `warnings_on`,
  `note_percent`, `warning_percent`, `high_percent` (`smallint`, defaults 30/50/90),
  `ck_card_usage_settings_order` (1 ≤ note < warning < high ≤ 100), `created_at`, `updated_at`. **No
  row means the defaults**; the row is written by one upsert, so two members saving at once never
  collide.

### API (only grows)

| Method | Path | |
| ------ | ---- | - |
| `GET` | `/api/accounts/{id}/card` | adds `usage`: a `CreditUsage`, or null with no limit |
| `GET` | `/api/card-usage` | any member: `{thresholds: {warningsOn, notePercent, warningPercent, highPercent}, cards: [{accountId, archived, usage}], totals: [{usage, cardCount}]}`. `cards`: every card with a limit, archived marked; `totals`: per currency, open cards only, the base currency first |
| `PUT` | `/api/card-usage/thresholds` | `OWNER`/`MEMBER`: the four fields, all required → the thresholds. `400 validation-failed` naming the field, reason `thresholds-out-of-order`, checked after the role |
| `POST` · `PATCH` | `/api/debts`, `/api/debts/{id}` | optional `creditLimit` (amount string); on `PATCH` absent keeps, `null` clears. Reasons `not-revolving`, `limit-on-card` |
| `GET` | debts | each adds `creditLimit` (its own, or null), `creditLimitFromCard`, `creditUsage` (or null) |

`CreditUsage` is one shape everywhere: `{currency, owed, creditLimit, available, utilization,
level, levelPercent}`. `owed` is positive while owing; `available` = limit − owed, negative past the
limit; `utilization` = max(owed, 0) ÷ limit to four places, half-even; `level` is `NONE`, `NOTE`,
`WARNING` or `HIGH` (`NONE` when the notes are off; a client treats an unknown value as `NONE`);
`levelPercent` the threshold it is above, or null. Worked out in one place, `CreditUsage.of` with
`UsageThresholds.levelOf` (card domain), served through `CardUsageService`.

### Security

The limit and the thresholds are household data: every read resolves the household from the
caller's membership, ids through it. A `VIEWER` gets `403` on `PUT /api/card-usage/thresholds` and
on a debt's limit, before the body is judged, under the session and the bearer alike; CSRF applies
to the session. Amounts are `BigDecimal`, strings on the wire; nothing logs an amount or a limit.

### Upgrade

`V72` writes no settings row and gives every debt a null limit. An existing card with a limit shows
its usage at the default thresholds straight after the upgrade; a card without one shows nothing
new; no debt shows usage unless it is held at a card with a limit. Proved on the demo household by
`CardUsageUpgradeIT`. A phone a release behind ignores the new fields; a new phone against an old
server gets `404` on `/api/card-usage` and no `usage`, and shows what it did before. Server first.

#### As built (#64, #31 parts 1–2)

- Backend: `card/domain` `CreditUsage`, `UsageThresholds`, `UsageLevel`, `CardUsageSettings`;
  `CardUsageService` (`thresholds(householdId)`, `usage(householdId, owed, limit)`, `household`,
  `setThresholds`); `CardUsageController`; `DebtService` validates and shows a debt's limit. Tests:
  `CreditUsageTest`, `UsageThresholdsTest`, `CardUsageIT`, `CardUsageUpgradeIT`.
- Web: `shared/credit-usage.ts` (models) and `shared/components/credit-usage.component.ts`
  (`app-credit-usage`, `compact` for lists); `UsageThresholdsComponent`; the card page, the accounts
  list, the debt dialog and detail. UI harness: `cardUsage` mock option (`fixtures/card-usage.ts`,
  hand-written shape), `specs/app/card-usage.spec.ts`.
- Phone: `features/accounts/data/credit_usage.dart` (models, `cardUsageProvider`,
  `cardUsageWriterProvider`), `shared/widgets/credit_usage_view.dart` (`CreditUsageView`),
  `UsageThresholdsSheet`; the card screen, the accounts list, the debt sheet and detail. The fixture
  server answers an unrecorded `GET /api/card-usage` with `404`, as a server a release behind.

## Goals: From an account, and Counts toward a goal

Step 3 (#24). A goal contribution is still a plan record (`goals.md`); these are the two ways one
can now record the real movement with it, in one save.

- **Set money aside, From an account** (`fromAccountId` on `POST /api/goals/{id}/contributions`),
  on a goal kept in an account (its `accountId`):
  - from **another** account: one **transfer** from it into the kept-in account, of the
    contribution's amount on its date, and the contribution **linked to the transfer's arriving
    leg**, `recorded_transaction` true;
  - from the **kept-in account itself**: an **earmark**, the contribution alone, because the money is
    already there.
  - Refused with `400 validation-failed` (field `fromAccountId`): with a `transactionId`; on a
    withdrawal (reason `withdrawal`); on a goal kept in no account (reason
    `goal-not-kept-in-an-account`); from an account in another currency (reason
    `currency-mismatch`). Another household's account is `404`; an archived one, or an archived
    kept-in account, `409 account-archived`.
- **Counts toward a goal** (`goalId` on `POST /api/transfers`): the transfer, and a contribution to
  that goal of what **arrived**, dated the transfer's date and linked to the arriving leg,
  `recorded_transaction` true. The goal must be the household's (`404`), not archived (`409
  goal-archived`) and in the destination account's currency (`400 validation-failed`, field `goalId`,
  reason `currency-mismatch`); the date no later than tomorrow, as for any contribution.
- **One movement, recorded once.** A contribution and the transfer it recorded are one pair:
  deleting either deletes both, and changing the transfer's date or amounts moves the contribution
  to the arriving leg's date and amount. Such a contribution's own date, amount and link are changed
  through the transfer (`409 conflict`); its note is its own. Splitting the transfer leaves the
  contribution linked to the arriving row, no longer owning it. A contribution merely **linked** to a
  transaction (`transactionId`) is unlinked when that goes, as before.
- **A transfer counts toward one goal, once.** Linking a `transactionId` that is a leg of a transfer
  whose other leg already carries a contribution is `409 conflict`, on create and on correction, and
  so is pairing two rows that each carry one. Both legs are locked before the check, so racing
  requests cannot both pass it.
- **What's left counts it once.** `goalsSetAside` counts a contribution the same however it was
  recorded, `max(planned, recorded)`; the transfer is neither income nor spending.
- A contribution adds `recordedTransaction`, `fromAccountId` and `fromAccountName` (the account the
  transfer left; null for an earmark or no account). A ledger row adds `goal` (`goalId`, `name`,
  `contributionId`) on the leg a contribution is linked to.
- A `VIEWER` gets `403` on both, before any id is looked up. Every id resolves through the
  caller's household: another household's account, goal or transfer is `404`.
- **Upgrade:** `V44` adds `goal_contributions.recorded_transaction`, false for every existing row, so
  every existing link stays a link and nothing is recorded or deleted.

## Cards and the debt plan

A card joins the debt plan **only** when you press **Add to debt plan** on it. That debt is linked
to the card with `balance_from_account`, and takes its **balance from the card's ledger** (what the
card owes, the account being the record of it) as `CONFIRMED` today, never estimated. Payments
into the card this month count as paid towards it; interest logged on the card this month books the
month (ADR-0043). The plan's projections work from that balance as for any debt. A card owing
nothing is listed and not ranked, and returns to the plan when it owes again.

It is paid from the card's page, not the debt's: logging, previewing or correcting a debt payment,
confirming a balance or unlinking the account are refused with `409
debt-balance-from-account` (a bill may be linked, since #66: it is marked paid by card payments), and the weekly check-in does not offer it. Deleting or archiving the
debt takes the card out of the plan. A card not in the plan is never counted as debt. Debts linked
to an account before this keep the balance they had (`balance_from_account` false).

A debt kept by hand for the same card can **follow the linked card** (0.10.1, ADR-0092): it is
archived with its history and a card-backed debt takes its place, so Add to debt plan's
`card-has-debt` dead end has a way on. See `debt-plan.md`, *Follow the linked card*.

## Pay a card (#66, 0.6.0)

Paying a card already exists on the card's page (**Pay from**, one transfer, above). #66 makes it a
thing the app knows about everywhere: it can be started from Transactions, can cover more than one
card at once, and tells the debt plan, the bill and the check-in. It stays a **transfer**: never
spending, never categorised, and no new kind of money movement (ADR-0058).

### What a person sees

- **Transactions** gets **Pay a card** beside **Move money** (web header; phone top bar), shown to
  an `OWNER`/`MEMBER` when the household has an open card. It opens the **Pay a card** sheet:
  - **Card** (open cards, those owing first), **Paid from** (open non-card accounts in the card's
    currency), **Date** (today), and **Amount** with quick choices **Balance** (what the card owes
    now), **Minimum** (the card's debt's minimum in force, only when the card is in the debt plan
    or linked to a debt) and **Other amount**.
  - **Add another card** adds a row (card + amount, same quick choices), up to **5** cards, all
    paid from the one account on the one date: a **lump sum**. The sheet shows the total.
  - The sheet does not tick items: each card's amount pays its unpaid items oldest first, exactly
    as an untouched **Pay from** would. The card page keeps **Pay from** with its ticks.
  - After saving, the toast says what else happened: *"Paid Citi $300.00. Counted in your debt
    plan. Citi payment bill marked paid."*
- **The card's page** adds, under what it owes: **Paid this month** and **Paid last month** (the
  card's incoming transfer legs dated in each calendar month), and, when known, its **minimum**
  and **next due date** (from the card's due day). **Pay from** stays.
- **Debt plan:**
  - A card-ledger debt (`balance_from_account`) already counts every payment into the card; that
    is unchanged.
  - A **manually tracked debt linked to the card** (`account_id` = the card,
    `balance_from_account` false, not archived, not paid off) gets a **debt payment logged for
    it** with the same amount and date, linked to the card payment. Its payments list says
    *"From a card payment · Riverbank Checking"* and has no **Edit** or **Delete** of its own: undo the
    card payment instead. If the debt refuses the payment (a date before its first known balance,
    say), the card payment still records and the toast says the plan was not updated and why.
- **Bills:** a bill that pays off the card's debt (the debt above, either kind, with the bill
  linked) is **marked paid automatically** for its occurrence in the payment's month, when that
  occurrence is not already paid or skipped. It shows *"Paid by a card payment · Nov 3"*, marked
  as auto-matched. Undoing the card payment returns it to unpaid. Marking it by hand still works
  and is never overwritten. A card-ledger debt may now **link a bill** (previously refused with
  `409 debt-balance-from-account`): the bill is then paid by card payments, as above.
- **Weekly check-in**, step **Bills**: *"Did you pay Citi?"* for each open card that owes money,
  has a **due day**, whose due date fell in the **last 7 days or falls in the next 7**, and has
  had **no payment since its last statement day** (since the start of the month before the due
  date when no statement day is set). It shows what is owed and the minimum, with **Pay it now**
  (opens **Pay a card** for that card) and **Not yet**. Nothing is stored for **Not yet**; the
  question comes back next week if it still applies. A card with no due day is never asked about.
- **Undo** is unchanged: deleting the card's payment transfer. It also deletes the linked debt
  payment and returns an auto-matched bill to unpaid, in the same database transaction. Undoing
  one card of a lump sum leaves the others.
- A `VIEWER` sees all of it and none of the actions.

### Data model (`V51`, additive)

- `card_payment_groups`: `id`, `household_id`, `from_account_id`, `date`, `total numeric(19,4) > 0`,
  `currency`, `created_at`. One row per lump sum (2+ cards); a single-card payment has none.
  Composite foreign keys on `(id, household_id)`.
- `transactions.card_payment_group_id uuid NULL` on both legs of each transfer in the group,
  composite foreign key to the group, `ON DELETE SET NULL (card_payment_group_id)`. The group row
  is deleted when its last transfer is undone, and its `total` follows what is left. For #65:
  the one bank line is matched to the group.
- `debt_payments.card_payment_transfer_group_id uuid NULL`, unique where not null: the auto-logged
  debt payment points at the card payment's `transfer_group_id`. Deleting that transfer deletes
  it (service, same database transaction; a trigger on the card leg's delete is the backstop).
- Bill occurrence status gains the card payment that auto-matched it (`transfer_group_id`,
  `status_source = AUTO_MATCHED`). Undo clears it only when the status is still that auto match.
- Nothing existing changes meaning. Existing transfers have no group, existing debt payments no
  link, existing bill statuses no transfer.

### API (only grows)

| Method | Path | |
| ------ | ---- | - |
| `POST` | `/api/card-payments` | `{fromAccountId, date, note?, cards: [{accountId, amount}] (1–5, distinct)}` → `201 {groupId \| null, total, payments: [{accountId, transferGroupId, amount, debtPaymentId \| null, debtNotUpdated: reason \| null, billPaid: {billId, name} \| null}]}`. All or nothing in one database transaction |
| `POST` | `/api/accounts/{id}/card-payments` | unchanged request; the response adds `debtPaymentId`, `debtNotUpdated`, `billPaid`. It runs the same side effects |

Both take an optional `bankMatchTokens`: a leg with a synced bank row uses it instead of recording
one, and undo keeps the row ([bank-connections](bank-connections.md), rule 30).
| `GET` | `/api/accounts/{id}/card` | adds `paidThisMonth`, `paidLastMonth`, `minimumPayment` (or null), `nextDueDate` (or null), and on each payment `groupId` |
| `GET` | check-in | the Bills step adds `cardsDue: [{accountId, name, dueDate, owed, minimumPayment, currency}]` |
| `DELETE` | `/api/transfers/{id}` | unchanged; on a card payment it also undoes the linked debt payment and auto-matched bill |

Debt payments add `fromCardPayment` (`transferGroupId`, `fromAccountName`); `PATCH`/`DELETE` of
such a payment is `409 debt-payment-from-card` (undo the card payment). Bill occurrences add
`paidByCardPayment` (`transferGroupId`, `date`).

Refusals: `404` for any account not this household's (an id is never evidence of ownership);
`400 validation-failed` for 0 or more than 5 cards, a repeated card, a non-card, a card as the
source, `same-account`, or `currency-mismatch` (every card and the source share one currency:
no rate is invented, as for **Pay from**); `409 account-archived`.

### Security and integrity

- Every account is resolved through the caller's membership; `VIEWER` is `403` on every write,
  under session and bearer, and CSRF applies to the session.
- Card rows are locked in **id order** before any allocation, so two lump sums sharing cards
  can't deadlock, and the existing per-card lock keeps items from being paid twice.
- The debt payment is logged under the debt's lock, after the card locks (cards → debts → bills),
  the same order everywhere.
- Amounts are `BigDecimal` and strings over the wire; logs carry ids only.

### Upgrade

Nothing changes until someone pays a card. Older phones keep using **Pay from**, which now also
updates the plan and the bill; the response only gains fields. Server first.

### Every way money reaches a card settles it (#176 phase 2, 0.8.1)

One rule, whichever screen moved the money: money arriving on a card from an account that is not
a card, in the card's currency, pays the card's unpaid items oldest first, logs the payment on the
manually tracked debt held at the card, and marks the card's bill, through `CardPaymentSettlement`
and `CardPaymentEffects`. Undo takes back exactly that.

- **Move money (G2).** `POST /api/transfers` into a card goes through `PairingService.moveMoney`:
  the card's row lock first, then the transfer, then the settlement (cards, debts, planned extras,
  bills). Pay a card, Pay from and an import settle in their own paths and never come through it,
  so nothing settles twice. The sheet's *A card payment settles purchases already counted as
  spending* is now true. Deleting the transfer is its undo.
- **A payment on a debt held at a card (G3).** *Log a payment* and *Pay extra* with *Take it out
  of* an account, or with the bank's row, are recorded as Pay a card records them
  (`CardHeldDebtPayments`): a transfer from that account into the card, which logs this debt's
  payment, pays the items and marks the bill. A planned extra the sheet counts goes with it. The
  payment alone (no account) is unchanged. A card that is in the plan, or whose Pay a card would log
  on an older debt held at the same card, is `400 validation-failed`, `reason: pay-the-card`.
- **Pointed to Pay a card (G3).** A bill's *Paid from* for a debt held at a card, the check-in's
  *Mark paid* from an account for one, the check-in surplus taken out of an account, and the debt
  box on a row from another account (`recordDebtPayment`), and a row already in the ledger named as
  the debt's payment (`transactionId`, #170's *Match to a debt*; #176 review F3) are refused with
  `pay-the-card`
  ("This bill pays a credit card. Use Pay a card on the Transactions page."): each would move an
  account and leave the card owing the same. Following through there would change who owns the
  row (the bill, not a card payment), which Pay a card already does in one step.
- **The bank side is the card's (G4).** A bill whose debt is a card's (in the plan, or kept by
  hand and held at a card) is never marked by a statement name or a charge rule: the card payment
  marks it when the two sides pair. **After a sync the automations run in a declared order:
  pairing first, then the bill matcher** (`BankRowsWritten.pairingFollows`,
  `BankSyncService`, `BillAutoMark.afterPairing`). A "New one" answer has no pairing to wait for and
  is decided at once, as before.
- **"Was this a payment to {card}?" (G11, AG4).** A card the household keeps by hand has no
  card-side row for the bank's payment to pair with, so the checking row "US BANK ONLINE PMT"
  used to sit as spending: What's left fell by it a second time, Reports counted it twice, and the
  card's purchases stayed unpaid. Now Needs you asks about it (`CardPaymentQuestions`). **Always
  asked, never decided**: there is nothing to make it certain. Asked when the row is a bank's
  (synced), leaves a non-card account, reads as a card payment (ADR-0082's own word test), nothing
  owns it or has been said about it (rule 30's *unattached*, no bill question about it), and the
  household has an open card in its currency that no bank keeps. While a bank-kept card in that
  currency could still send its own side, it waits out the pairing window (5 days). This month and
  last, at most 20.
  - **Yes** (*"Yes, it paid US Bank"*; with several such cards, *"Yes, choose the card"* lists
    them) is `POST /api/card-payments/from-row/{transactionId}` `{cardId}`: Pay a card, with the row
    as the money that left (rule 30's token, issued for the row). No new money path: the transfer
    pays the card's purchases oldest first, the debt kept for it and its bill, under Pay a card's
    locks (the card, then the debts, the planned extras and the bill). Checking does not move again;
    the card does. `201` with Pay a card's answer; `409 conflict` when the row is no longer asked
    about (a repeat, or something took it) or the card is not one offered; another household's row or
    card `404`; `VIEWER` `403`. `@Idempotent`. **Undo** is the card payment's own (`DELETE
    /api/transfers/{id}`, on the card's page), which leaves the bank's row in checking, as spending
    again, and asks again. Both clients then say what Yes did, as *Same one* does: *"Recorded as a
    payment to US Bank."*, with **Undo** beside it, which deletes that transfer (the id is the
    answer's `payments[0].transferGroupId`; with none named, no Undo is offered).
  - **No** is `POST .../not-a-card-payment`: remembered in `bank_row_answers` (`NONE`), so the row
    is never asked about or paired again. Nothing moves.
  - **Yes racing No** (the review of 84ae9df9, L3): No takes the row's lock and asks again under
    it; Yes takes Pay a card's own locks first (accounts in id order, then the row) and asks again,
    so whichever commits second is `409`. Both clients send Yes with an `Idempotency-Key`.
  - Listed in `GET /api/bill-matches` as `cardPaymentAsks[]` (`{transactionId, date, amount,
    currency, payeeName, accountName, cards: [{cardId, cardName}]}`), absent from a server a release
    behind; both clients count it with the other questions. Tests: `CardPaymentQuestionIT` (Yes with
    every balance, the repeat, undo leaving the row; No; what is not asked; `404`/`409`/`400`/`403`),
    the matrix row *"Was this a payment to Visa? answered Yes"*, `AuthorizationIT`; web
    `card-payment-question.spec.ts`; phone `bill_matches_test.dart`.
- **Paid each month (G10).** Under the debt chart a card in the plan counts what transfers into
  it, by month, the plan's own rule for "paid this month"; its "of which planned extra" counts the
  parts recorded in `card_payment_extras` (#172).

### A card payment toward a planned extra (#172, 0.8.1)

A payment onto a card can count toward the month's planned extra on the card's debt
([debt-plan.md](debt-plan.md), *A card payment toward a planned extra*, which is the contract). It
stays a transfer (ADR-0058); the count is a planning figure and moves nothing.

- **Pay a card** shows *Counts toward {Month}'s planned extra* on a card's row when its debt (the
  card page's new `paysDebtId`: the ledger debt, else the tracked debt a payment is logged on) has a
  planned extra open in the payment's month. Off by default; on when opened from *Pay extra* on the
  card's debt. Each card of `POST /api/card-payments` takes optional `plannedExtraId`,
  `plannedExtraPart` and `countExtra` (`false`: offered and left off); each payment of the answer
  gains `plannedExtra`. The planned extras are locked after the debts and before the bills.
- **Any other card payment** (a pairing by hand or by the bank, an answered pair, an import's pair,
  Pay from) is asked about in Needs you when there is something beyond the month's regular payment:
  `GET /api/bill-matches` gains `cardExtras[]`; `POST /api/card-payments/{transferGroupId}/count-extra`
  answers it.
- **The card's page** says what a payment counts (each payment gains `plannedExtra`) and offers
  **Stop counting this** (`DELETE /api/card-payments/{transferGroupId}/count-extra`) beside Undo.
  Undoing or splitting the payment removes the count. A counted payment's amount and date are held:
  `409 card-payment-has-effects`.

#### As built (backend, #66)

The server half is in; the web and phone halves land later in the same ticket. Every addition is a
new route, a new optional response field or a new column, so a client that ignores them keeps
working, and the server upgrades first.

- **Storage (`V51`).** As specified, plus: `card_payment_groups.from_account_id` is nullable with
  the column-list `ON DELETE SET NULL` (an account's deletion keeps the payments it made); a check
  that `transactions.card_payment_group_id` is set only on a transfer leg (splitting clears it in
  the same update); a check that `bill_occurrences.card_payment_transfer_group_id` is set only on
  a `PAID`, `AUTO_MATCHED` row; a unique index on each of the two `card_payment_transfer_group_id`
  columns (one payment logs one debt payment and marks one occurrence). The backstop trigger runs
  `AFTER DELETE` of a transfer row and `AFTER UPDATE OF transfer_group_id` that clears it (a split):
  it deletes the debt payment and returns the occurrence to unpaid, only while it is still
  `AUTO_MATCHED`. It is idempotent: the service has usually done both first. It does not recompute
  a debt's `paid_off_at` or a group's total, which only the service does.
- **One service for every way of paying.** `CardPaymentEffects` runs the debt payment and the bill
  for `POST /api/card-payments` and for `POST /api/accounts/{id}/card-payments`, in the payment's
  own database transaction (`Propagation.MANDATORY`). `Pay from` keeps its request and gains
  `debtPaymentId`, `debtNotUpdated`, `billPaid` and `groupId` (null) in its `201`.
- **Allocation is shared.** `CardService.recordPayment` is the transfer and the allocation (ticked
  items in full, then the oldest unpaid in turn). `Pay from` calls it with its ticks, a lump sum
  with none.
- **A lump sum.** Validation is in this order: the card count (`card-count`: none or more than 5,
  also a Bean Validation `400`) and a repeated card (`duplicate-card`); then every id through the
  household (`404`: the source, then every card); then `same-account`, `source-is-card`,
  `not-a-card`; then the cards are locked in id order; then `account-archived` (`409`) and
  `currency-mismatch`. Nothing is written before all of it has passed. A group row is written for 2
  or more cards, then each card's transfer, then both legs of each are pointed at it. The response
  adds `currency`; `payments` are in the order asked.
- **Which debt, which bill.** The debt payment goes on the first **manually tracked** debt held at
  the card (`account_id` = the card, `balance_from_account` false, not archived, not paid off),
  oldest first when there are several. The bill is the first, ledger debt before manual, of the
  card's debts that is not archived and has a bill, whose occurrence in the payment's month is not
  paid or skipped (the earliest such one, for a weekly bill). Only one bill is marked per payment.
  A debt that is archived, paid off or the card's ledger debt is **not** a refusal: no payment and
  `debtNotUpdated` null. A bill is skipped, silently, when it is retired, when the card is not in
  the household's base currency (a bill is always in it), or when the bill is at its occurrences
  cap. The occurrence's amount is what the card payment paid, its paid date the payment's date; it
  records no transaction and writes no debt payment of its own.
- **`debtNotUpdated` is a reason code.** `invalid-date` (a date the debt refuses: in the future
  anywhere on Earth, or before 1900), `conflict` (the debt is at its payment limit) or
  `currency-mismatch`. The refusals it knows of are answered rather than thrown, so they do not
  mark the card payment's transaction rollback-only; a database failure still rolls it back.
- **The debt payment** is `USER_LOGGED` with the normal interest split, `paid_from_account_id` set
  to the source and `card_payment_transfer_group_id` set. Its `PATCH` and `DELETE` are `409
  debt-payment-from-card`, checked before the version. `fromCardPayment` is `{transferGroupId,
  fromAccountName}` on every payment response, null for the rest.
- **Linking a bill to a card-ledger debt** is allowed (`POST/PATCH /api/bills` with `paysOffDebt`,
  `PATCH /api/debts/{id}` with `billId`). Every other `debt-balance-from-account` refusal stands.
- **Undo** is `TransferService.delete`. It locks the card first, then the debt, then the bill,
  deletes the debt payment (a statement, so it runs before the transfer's rows go) and reopens the
  debt if the payment had paid it off, returns an auto-matched occurrence to `DUE`, and then
  shrinks the group (locked `FOR UPDATE` after the card) or deletes it with the last transfer.
  **Splitting** a card payment back into two rows does the same: two ordinary rows are not a
  payment. A status somebody set by hand has no card payment on it (every other way of marking an
  occurrence clears the field), so undo cannot touch it.
- **Editing a card payment's transfer** (`PATCH /api/transfers/{id}`) takes the card's lock first.
  When the payment logged a debt payment or auto-marked a bill, a change of `amount`,
  `amountReceived` or `date` is `409 card-payment-has-effects` (undo and pay again): those carry the
  payment's amount and date. A note-only edit is allowed, and so is any edit of a payment that did
  neither. The group's total is refreshed after an edit.
- **Fixes after the security review (#66).**
  - M1: the rule above, and the card lock on update.
  - M2: a card tracked by its ledger debt gets no manual debt payment (`manualDebt` is empty when a
    non-archived `balance_from_account` debt is held at it). New writes that would make both are
    `409 card-has-debt`: creating or moving a manual debt onto a card in the plan, and *Add to debt
    plan* on a card a non-archived manual debt is held at. Existing data is not touched.
  - L1: the manual debts of a lump sum are collected, locked once in `DebtLocks.lockOrder`, then
    logged in that order.
  - L2: the bill row is locked `FOR UPDATE` after the debts and before its occurrences are read,
    here, in undo, and when an occurrence is set by hand, so the two serialise.
  - L3: after an undo returns a bill to due, the oldest remaining payment into the card in that
    month, if any, matches it again (once the undone transfer's rows are gone).
  - L4: a payment dated after the household's latest possible today (as the debt's) does not mark
    the bill.
  - L5: marking an occurrence paid with `paidFromAccountId` on a bill that pays a card-ledger debt
    is `400 validation-failed`, reason `pay-the-card`.
  - The group's remaining total sums the arriving legs, with no dependence on the account type.
- **The card page.** `paidThisMonth` and `paidLastMonth` are sums of the card's incoming transfer
  legs by their own date in each calendar month of the instance's clock; `minimumPayment` is the
  minimum in force this month of the card's ledger debt, else of its first manual debt that is not
  paid off (read through `DebtTermsTimeline`, never the debt's dated getters); `nextDueDate` is the
  next date on or after today the due day falls on, with a due day past a month's end meaning its
  last day. Each payment adds `groupId`.
- **Bill occurrences** add `paidByCardPayment` (`{transferGroupId, date}`), null unless a card
  payment's auto match is what marks it paid.
- **The check-in.** `cardsDue` is on the Bills step and null on every other. It is `CardService.
  cardsDue` through `CheckInSources`, computed from the date arithmetic in `CardsDue` (due date
  within 7 days either way; since the last statement day before the due date, never one that has
  not come yet, or the first of the month before the due date; owes more than zero; open; has a
  due day). It adds `{accountId, name, dueDate, owed, minimumPayment, currency}` and is **not part
  of the week's basis** and stores nothing. The Bills step is shown when there is a card to ask
  about even with no charge to answer, and is then already answered.
- **Tests.** `CardsDueTest`, `CardPaymentIT`, `CardPaymentCheckInIT`, `PayACardUpgradeIT`.
- **Not logged:** no amount, name or note; log lines carry ids.

#### As built (web, #66)

The Angular half is in; the phone half lands later in the same ticket. It only reads fields the
server grew, and each is optional, so a server a release behind draws none of it.

- **One sheet, two doors.** `PayACardComponent` (presentational) is wrapped by
  `PayACardSheetComponent`, which reads the accounts when it opens (so "owes" is as of now), asks
  each shown card's page for its `minimumPayment` once, posts `POST /api/card-payments` and returns
  the toast sentences. Transactions opens it (owner or member, with an open card) and the check-in
  opens it for the card in the question.
- **The first row sets the currency.** Other rows and **Paid from** offer only that currency; picking
  another first card drops rows in a different one. Quick choices are **Balance** (the account's
  balance the other way up, only while it owes), **Minimum** (only when the page reports one) and
  **Other amount**. Amounts are strings throughout; the total shown is display only.
- **The toast is built from the response** (`card-payment.models.ts`): the money, then *Counted in
  your debt plan*, *`<bill>` bill marked paid* and the `debtNotUpdated` reason in words (`invalid-date`,
  `conflict`, `currency-mismatch`, else a general line). A lump sum names the card on each extra.
  **Pay from** uses the same builder.
- **Errors** map through `en.json`: `card-count`, `duplicate-card`, `source-is-card`, `not-a-card`,
  `currency-mismatch`, `pay-the-card`, `card-payment-has-effects` (shown in the transfer sheet),
  `card-has-debt`, `debt-payment-from-card`. `not-a-card` and `currency-mismatch` share keys with
  older uses, so their sentences were made general.
- **Card page** adds Paid this month, Paid last month, Minimum, Next due, and a *Part of a lump sum*
  tag from `groupId`. **Debt payments** with `fromCardPayment` read *From a card payment · account*
  with a pointer to undo it on the card (the history has no Edit or Delete). **Bills** show
  `paidByCardPayment` beside the existing *Matched automatically* tag. **Check-in** shows `cardsDue`
  with **Pay it now** and **Not yet**; *Not yet* is page state only. A viewer sees all of it and
  none of the buttons.
- **Checks.** Unit specs for the models, the sheet and each page; `tools/ui/specs/app/pay-a-card.spec.ts`
  runs on the mock's `payACard` option (`demo`, default `unsupported`; `fixtures/pay-a-card.ts`).

#### As built (phone, #66)

The Flutter half is in, so the ticket is done on server, web and phone. It reads only fields the server
grew, each optional, so a phone talking to a server a release behind draws none of it. A phone with
this build relies on the new fields and on `POST /api/card-payments` only once the server has them
(server first).

- **One sheet, two doors.** `PayACardSheet` (`features/accounts/presentation/pay_a_card_sheet.dart`)
  is opened from Transactions (top bar, beside **Move money**, for an owner or member when an open
  card exists) and from the check-in's **Pay it now** on that card. It reads the accounts when it
  opens, takes each card's minimum from the card page's own cached read (`cardProvider`), posts
  `POST /api/card-payments` and pops with the toast's sentences, joined by newlines.
- **The same rules as the web's sheet.** The first row sets the currency, and the other rows and
  **Paid from** offer only that currency; choosing another first card drops rows in a different one.
  Quick choices are **Balance** (only while the card owes), **Minimum** (only when the page reports
  one) and **Other amount**; up to 5 cards; the total shown is for the person to read. Amounts are
  `Decimal` or the wire string, never `double`; the body carries them as strings. **Paid from**
  remembers the last account used, per person on this phone (`AccountAction.cardPayment`).
- **The toast** is `lumpSumNotice` / `payFromNotice` (`features/accounts/domain/card_payment.dart`),
  the same lines in the same order as the web's `card-payment.models.ts`, from the shared
  `en.json` keys. **Pay from** on the card's page says them too. Errors map through the generated
  `error.<code>[.<reason>]` lookup, which already carries `card-count`, `duplicate-card`,
  `source-is-card`, `not-a-card`, `currency-mismatch`, `pay-the-card`, `card-payment-has-effects`,
  `card-has-debt` and `debt-payment-from-card`.
- **An older server.** The route does not exist there, so a `404` from `POST /api/card-payments`
  is taken to mean it. The sheet says the general not-found sentence and stays open (as the web's
  does), and **Pay a card** is hidden from Transactions for the rest of that sign-in
  (`cardPaymentsUnsupportedProvider`, never persisted). A `404` for a card that was removed in the
  meantime hides it too, until the next sign-in; the card's own **Pay from** is unaffected.
- **Card page** adds, in its figures, **Next due** (under the due day), **Minimum payment**, **Paid
  this month** and **Paid last month**, and **Part of a lump sum** under a payment with a `groupId`.
  **Debt payments** with `fromCardPayment` read *From a card payment · account*, say to undo it on
  the card's page and offer **Open the card** (the history has never had Edit or Delete on the
  phone). **Bills** show *Paid by a card payment · date* beside the *Matched automatically* tag.
- **Check-in**, Bills step: each `cardsDue` is a card with *Did you pay X?*, what it owes and the
  minimum, **Pay it now** and **Not yet**. *Not yet* is screen state only. The buttons need a role
  that may write and a reachable server; they are not tied to the draft, because paying a card is
  not an answer. After paying, the week is read again, so the card drops out of the question.
- **A viewer** sees all of it and none of the actions. The server refuses the writes regardless.
- **Layout.** `Screen`'s top-bar actions are a `Wrap`, so two text buttons and the filter wrap
  beneath the title at large text instead of overflowing.
- **Checks.** `card_payment_test.dart` (models and toast builder),
  `pay_a_card_screens_test.dart` (the sheet with one card and a lump sum, currency, refusal,
  large type, a viewer, an older server, the card's page, **Pay from**'s extras) and
  `pay_a_card_markers_test.dart` (check-in question, debt payment, bill). Goldens:
  `pay_a_card_golden_test.dart`, and the Transactions goldens whose top bar gained the action.
  `POST /api/card-payments` is hand-written in `test/support/pay_a_card_shape.dart` (the backend's
  fixture generator has not been taught it), so a test reads the body the phone sent.

## Cash back (#148, 0.7.0)

Most of a household's cards pay cash back. **Record cash back** on a card's page says it arrived,
and records the money where it went (CLAUDE.md #13).

### What a person sees

- On the card's page, a **Cash back** section: what the card earned **this year** and **last
  year** (calendar years in the instance's time zone), the cash back recorded recently with
  **Undo**, and **Record cash back** (`OWNER`, `MEMBER`; a `VIEWER` sees the figures only).
- **Record cash back** asks for the amount, the date and **where it went**:
  - **Statement credit**: a credit on the card. It owes less; the row is on the card.
  - **Deposit into**: an account the person chooses, open and in the card's currency. The money
    arrives there and the card owes what it did.
- With a bank connection, a synced row that is already the cash back is offered first, as every
  money action does (bank-connections.md rule 30): *Use the $25.00 from the bank on Dec 3* or
  *Record a new one*. The account asked about is the card for a statement credit and the chosen
  account for a deposit.
- **Reward rate** (optional, e.g. 1.5%): set on the same section. It shows *"About $3.00 from this
  month's $200.33 of purchases"*, labelled **an estimate that moves no money**. Purchases are this
  month's spending rows on the card; refunds, interest, fees, payments and balance corrections are
  not counted. The server works it out (rate × purchases, rounded to the currency's minor unit).
- **Insights** shows cash back earned this year and last, in total and per card.
- Points that are not yet cash are out of scope.

### How cash back counts in the plan (decision)

Cash back is **money in**. It is not spending reversed and it is not income from work.

| Figure | Effect | Why |
|---|---|---|
| The account's balance | Up by the amount (a card owes less) | It is real money (#13) |
| What's left | No change | It counts planned income (paychecks, ADR-0049); cash back is not planned, like a gift or a refund |
| Spent outside your plan | No change | The row is **owned** by its cash back (`PeriodLedgerRepository.OWNED`); money in never counts there anyway (#111) |
| Insights: income | Up, under the category **Cash back** | It is filed under a built-in **income** category, so `kept` stays the true net movement |
| Insights: spending, by category | No change | It is never filed under a spending category, so no category's spending falls |
| Needs a category | Not listed | It has a category (unless the household already has a non-income category of that name, or is at the category limit, when it is left uncategorised rather than refused, as *Interest & fees* is) |

The category is made the first time it is needed, as *Interest & fees* is (`CardService`), and is a
normal category afterwards: renamed, it is no longer found by name and the next cash back makes a
new one.

A statement credit lowers what the card owes but **pays no card items**: like a refund, it is not a
payment, so the unpaid items stay until *Pay from* pays them. A card in the debt plan with its
balance read from the card (`balance_from_account`) owes less at once.

### The rule it follows (ADR-0045)

- The cash back **owns the row it recorded**. Undo deletes that row and nothing else.
- A row it **used** from the bank is linked, not recorded: undo leaves the row, an ordinary row
  again, and takes off the *Cash back* category only if using it put it there.
- A row it **recorded** that was since matched to a bank or statement line (an `external_id`,
  after *Same one?*) or reconciled carries the bank's word: undo is refused with
  `409 cash-back-transaction-linked`, as a bill payment's (`bill-payment-transaction-linked`) and an
  envelope entry's are. The person deletes the row from the ledger, which takes the cash back with
  it.
- Undo locks the row, then reads the cash back again: a second undo of the same cash back, or a
  stale one racing a newer cash back on the same row, finds nothing (`404`) and changes nothing.
- A card with cash back stays a card: changing its type is refused with
  `409 account-has-cash-back` until its cash back is undone, so no cash back belongs to an account
  that is not a card.
- Deleting the row from the ledger deletes its cash back (`ON DELETE CASCADE`): there is no cash
  back without the money.
- One owner per row. A cash back's row cannot be linked to a bill, paycheck, debt payment, goal or
  envelope (`409 transaction-already-planned`), paired into a transfer (the same code), moved to
  another account by a bank relink, or edited to zero or below (`400 validation-failed`, reason
  `cash-back-money-in`). Its amount and date may be edited, and the cash back follows: totals are
  read from the row, never copied.

### Data model (`V76`, additive)

- `card_cash_backs`: `id`, `household_id`, `card_account_id` (the card that earned it),
  `transaction_id` (unique; the money), `recorded_transaction` (true: it wrote the row),
  `filed_bank_row` (true: using the bank's row filed it under Cash back), timestamps. Composite
  foreign keys on `(id, household_id)`; the card's deletion and the row's deletion both cascade.
  A trigger refuses a cash back whose row is not a positive, non-transfer, non-correction row of
  a card's household, and refuses an update that would make a cash back's row zero or negative,
  a transfer leg, a correction, or move it to another account (`ck_card_cash_backs_money_in`).
- `accounts.cash_back_rate numeric(6,3)`: percent, above 0 and at most 100, only on a card (cleared
  when the type changes away).

### API (only grows)

| Method | Path | Body / answer | Who |
|---|---|---|---|
| `GET` | `/api/accounts/{id}/cash-back` | `{cardAccountId, currency, year, thisYear, lastYear, rate, month, purchasesThisMonth, estimateThisMonth, recent[]}` | any member |
| `POST` | `/api/accounts/{id}/cash-back` | `{amount, date, depositAccountId?, note?, bankMatchToken?, bankRowsDeclined?}` → `201` + `Location`, the cash back. `@Idempotent` | `OWNER`, `MEMBER` |
| `DELETE` | `/api/accounts/{id}/cash-back/{cashBackId}` | `204` | `OWNER`, `MEMBER` |
| `PUT` | `/api/accounts/{id}/cash-back-rate` | `{rate: "1.5" \| null}` → the section. Moves no money | `OWNER`, `MEMBER` |
| `GET` | `/api/reports/cash-back` | `{year, cards[{accountId, name, lastFour, archived, currency, thisYear, lastYear}], totals[{currency, thisYear, lastYear}]}` | any member |

A cash back is `{id, cardAccountId, transactionId, date, amount, currency, accountId, accountName,
statementCredit, recordedTransaction, fromBank}`. Amounts are strings in the card's currency;
`amount` is positive. A card that is not this household's, or an account that is not a card, is
`404`; an archived card or deposit account is `409 account-archived` (reads and undo still work);
undo of a recorded row since matched or reconciled is `409 cash-back-transaction-linked`;
an amount not above zero, a date after tomorrow or outside 1900–9999, or a deposit account in
another currency is `400 validation-failed` naming the field. Totals add only within a currency.

**Locks.** Record locks the card and the deposit account in id order (as *Pay a card* locks its
accounts), checks both open under the lock, and only then claims a bank row. Undo locks the row.

**Use the bank's row.** As every rule-30 action: `POST /api/bank-candidates` with one leg (the card
or the deposit account, the positive amount, the date), then `bankMatchToken`. The row keeps its own
date. Repeating a request that already used the token's row, for the same card, account and amount,
answers with that cash back and writes nothing; anything else is `409 bank-match-stale`.
`bankRowsDeclined: true` when the person was shown a bank row and recorded a new one.

### As built (web and phone, #148)

- **Web.** One self-contained section, `accounts/components/cash-back/card-cash-back.component`,
  placed on the card page after *Recent payments*; it reads its own figures and accounts and says
  `changed` so the page re-reads what the card owes. `record-cash-back.component` is the dialog
  (amount, date, *Statement credit on this card* or *Deposit into an account* with *Paid into*, and
  `app-bank-row-offer` for one leg); `cash-back-rate.component` is the rate dialog, refusing 0, over
  100 or more than three decimals before sending. Insights shows `insights/components/cash-back-insight`
  under the two report cards, only when a card has any. A `404` (a server a release behind) draws
  nothing on either page. `BankRowOfferComponent` gained an `offered` output; the dialog sends
  `bankRowsDeclined: true` when a row was offered and *Record a new one* is chosen.
- **Phone.** `features/accounts/presentation/card_cash_back.dart`: the same section on the card
  screen (`CardCashBack`, with `RecordCashBackSheet` and `CashBackRateSheet`), and
  `insights/presentation/cash_back_insight.dart` on Insights. `BankRows.declined` says the same as
  the web's `offered`. Fixtures: `cash-back.generated.json`, recorded by
  `MobileAccountsFixtureIT`; every other recording predates cash back, so the fake server answers
  its reads `404` there, as an older server does, and those screens are unchanged.
- The rate is set from the section, not the account form, so it moves no money and needs no
  account edit.

### Upgrade

`V76` adds an empty table and a null column. An existing install sees an empty **Cash back**
section on each card, no rate, and no change to any balance, report, What's left or check-in. A
phone a release behind never asks for the new endpoints; a new phone against an older server finds
`GET /api/accounts/{id}/cash-back` missing (`404`) and draws no section. Proved on demo-shaped data
by `CashBackUpgradeIT`.

## Planned and unplanned spending

- A spending transaction is **planned** when it is linked to an envelope entry, a bill occurrence,
  a debt payment or a goal contribution. Transfers and income are neither.
- Everything else is **unplanned**, and listed so each one can be put in an envelope or left.
- For a month, the page shows:
  - **What's left** — expected income (paychecks received + the plan's low end for the rest,
    ADR-0044) minus bills, envelopes, goals and the debt plan's monthly amount, and since ADR-0064
    minus what was spent past the plan. Built: `bills-and-income.md`, "Over plan and not in your
    plan" (#108, #111).
  - **Unplanned so far** — built as *Spent outside your plan* under Committed (#108).
  - **Room for unplanned** — what's left itself, now that it already counts unplanned spending.
  - **Over by** — when What's left is below zero, shown **where each charge actually is**, not in a
    fixed order (below, #30, 0.7.0).
- **Tips** (#31) are worked out from these same figures and always show their arithmetic (below,
  0.7.0).

### Over by, named by account (#30, 0.7.0)

When What's left is below zero the month is **over by** `−left`. Bills & Income and Home say where
that came from, under the headline; a card's page says its own share.

```
amount       = −left
fromSpending = min(amount, overPlan + notInPlan)     the latest charges past the plan
planned      = amount − fromSpending                 the plan needs more than income
```

- **Which charges.** The ones What's left already counts as past the plan: unplanned outflows (the
  rows `notInPlan` sums, by the same query predicates) and each envelope's entries past its
  allocation (all of an archived one's). **The latest first:** the amount is taken from the newest
  charges back, because those are what was spent once the plan had run out. An envelope's part past
  its allocation is its newest entries. On one day the larger charge comes first.
- **Named by the account the charge was in**, largest share first:
  - a bank account: *"$140.00 more than planned came out of Riverbank Checking."* With *"You could cover
    it from Ally Savings, which holds $5,000.00."* when an open savings account in the base currency
    holds at least the share (the one holding most). A savings account's own share names none.
  - a card: *"$90.00 more than planned is on CITI, due Dec 15."* (the due date for the current
    month, from its due day) — a valid choice. **Flagged** only when the pay before the due date
    won't cover it: *"Your pay before Dec 15 won't cover the $1,240.00 it owes, so interest may
    start."* It is flagged when no open checking account, with its balance now, the pay expected in
    it and the bills due from it by the due date ("What counts before a due date", below), can pay
    what the card owes **on** the due date. Without a due day there is no date and no flag.
  - an envelope entry with no transaction: *"$80.00 was spent from envelopes without an account."*
  - `planned`: *"$20.00 is planned spending your income doesn't cover. No money has moved for it."*
- **A planning figure** (CLAUDE.md #13): the block ends *"Worked out from your plan and your
  accounts. Nothing here moves money."* Covering it is a transfer or a card payment the person makes.
- **Other months.** A past month names its accounts, without due dates or flags; a future month has
  spent nothing, so all of it is `planned`.

### Tips (#31, 0.7.0)

Rule-based, from the household's own figures: no model, no outside service. A tip **never moves
money**; the most it offers is a button that opens the existing Pay a card flow, where the person
chooses and saves (and that flow records the transfer, above). Tips are only for the current month.

1. **Pay a card to avoid interest.** *"Pay CITI $1,240.00 from Riverbank Checking before Jan 15 to avoid
   about $34.00 of interest."* For each open card in the base currency that owes something, with an
   APR above zero and a due day:
   - **The amount** is the card's whole balance (paying it in full is what avoids interest).
   - **The interest** is `balance × APR ÷ 100 × days ÷ 365`, rounded to a whole unit, where `days`
     is the balance's average age by the due date: each unpaid card item weighted by what it still
     owes, and any balance no item explains (from before card items were kept) counted as 30 days.
     Under one whole unit, no tip. It is an estimate, and says "about".
   - **Shown only when a checking account can pay it today and still meet every bill** due from it
     by the due date: the account's balance, less the payment now, then the bills and pay in date
     order (a bill before pay on the same day), never goes below zero. Pay that arrives later does
     not help a payment made today. Cards are taken most interest first, and each tip's payment is
     held against its account for the next, so two tips together are affordable. The open checking
     accounts are tried most money first.
   - **Its arithmetic** is shown: *"$1,240.00 × 24.99% a year ÷ 365 × 40 days carried: about $34.00."*,
     *"Riverbank Checking has $3,000.00."*, *"By Jan 15: $850.00 of bills due from it and $1,900.00 of
     pay expected."*, *"Paid today, it still never drops below $310.00."*
   - **Pay CITI** opens Pay from on the card's page with that checking account chosen and the whole
     balance ticked (from elsewhere it links to `/accounts/{id}/card?pay={account}`). Offered to an
     `OWNER` or `MEMBER` only. `?pay=` is acted on **once** and then taken out of the address
     (`replaceUrl`), so a reload, Back or the re-read after paying never reopens a sheet prefilled
     to pay the card again. On the phone it is a one-shot flag on the card screen, with no address
     to replay.
2. **Card spending past what's left.** *"Your card spending outside your plan ($250.00) is more than
   what's left ($50.00)."*, with each card's part, when this month's unplanned spending on cards is
   more than a What's left that is not below zero (below zero, Over by says it). It links to *Spent
   outside your plan*.

- **Dismiss** hides a tip **for the whole household** until its occasion is new: a card tip's key
  names the card and its due date, the card-spending tip's names the month. `OWNER` or `MEMBER`
  only. Home shows tips and does not dismiss them (Home writes nothing, `dashboard.md`).
- Every tip ends *"A tip never moves money. Pay opens Pay a card, where you choose."*

### What counts before a due date

For a checking account between today and a due date:

- **A bill** counts when still due (not paid, not skipped), dated on or before the due date, and
  paid from this account or from no account named. One overdue this month counts today. A bill
  paid from another account or charged to a card does not, and neither does a bill that pays the
  card in question (its debt is held at the card): paying the card in full pays it.
- **Pay** counts when not yet received, dated today to the due date, into this account, at its plan
  figure (the low end for hourly pay, ADR-0044). Pay with no account named counts only when the
  household has one checking account.
- Debt minimums without a bill, envelopes and goals are not cash leaving on a date and do not count.

### API (only grows)

- `GET /api/periods/{period}/advice` — any member, a `VIEWER` included. `{ period, currency, today,
  overBy, tips }`. `overBy` is null when the month is not over: `{ amount, fromSpending, planned,
  notFromAnAccount, accounts: [{ accountId, accountName, accountType, amount, coverFrom: { accountId,
  accountName, balance } | null, dueDate, owed, incomeCovers }] }`. `tips` is the current month's
  undismissed tips: `{ key, kind, accountId, accountName, fromAccountId, fromAccountName, amount,
  dueDate, interest, apr, days, fromBalance, billsBefore, incomeBefore, lowestBalance, left, cards:
  [{ accountId, accountName, amount }] }`, fields a kind does not use null. `kind` is
  `PAY_CARD_TO_AVOID_INTEREST` or `CARD_SPENDING_PAST_LEFT`; a client skips a kind it does not know.
  Amounts are strings in `currency`; nothing is formatted.
- `POST /api/tips/dismissals` `{ key }` — `204`, also when already dismissed. `OWNER` or `MEMBER`
  (`403` for a `VIEWER`). A key not of the server's shape is `400`; one that is not a tip the
  household is offered now is `404`, so no key a client makes up is stored.
- Nothing else changed; the summary and the card page are as they were.

### Security and integrity

- Read through the caller's verified membership, as every figure is. Every query names the household
  on every table; the unplanned split uses `PeriodLedgerRepository`'s own predicates, so it cannot
  disagree with the total What's left subtracts. Another household's card is never a tip and its key
  is a `404` (`AdviceIT`).
- Read-only apart from the dismissal row; no transaction, transfer or balance changes
  (`AdviceIT`, `DismissedTipsUpgradeIT` assert the balances).
- Money is `BigDecimal` throughout; the interest is rounded once, half up, to a whole unit.
- **Cost.** Every card's unpaid items are read in one query (the newest 2,000 across the
  household; older ones count as part of the balance no item explains, at 30 days). A dismissal
  works out only the kind its key names: a card tip reads no month summary, the card-spending tip
  reads no card, bill or paycheck.
- **Tested at the edge.** The `Authorization*IT` sweeps check both routes for a `401`; `AdviceIT` has a
  viewer's bearer dismissal refused `403`, a browser dismissal without its CSRF token refused `403`,
  and a member's bearer dismissal without one accepted `204`, each asserting what was written.
- Nothing logs a name or an amount; every view's `toString` is redacted.

### Data model (`V73`, additive)

`dismissed_tips (id, household_id, tip_key, dismissed_by, dismissed_at, created_at, updated_at)`,
unique `(household_id, tip_key)`, the key's shape checked in the database. The dismissing user is
`ON DELETE SET NULL (dismissed_by)`; the household's deletion removes its rows. Two members
dismissing at once both succeed (`on conflict do nothing`).

### Upgrade

One new, empty table. No existing row is read, changed or moved. After upgrading, a household that
is over sees Over by named by account, and every tip that applies shows until somebody dismisses it.
Proved on demo-shaped data by `DismissedTipsUpgradeIT` (migrated to `V67`, seeded, upgraded, the tip
offered and dismissed, the balances unchanged). A phone a release behind keeps working: it never
asks for the new route. A new phone against an older server gets a `404` and shows neither.

## Imports and double counting

Something recorded by hand ("Paid from Riverbank", a card payment, a goal transfer) will also arrive in
the next statement import. The import preview looks for existing transactions in the same account
with the same amount and a date within 3 days. **It never merges on its own:** each likely match is
shown as a question — *"Looks like the $120.00 payment to CITI you recorded on Nov 3. Same one?"* —
with **Same** (one record: the bank's date and payee text fill in, the links stay) and **Different,
keep both** (for a payment that really was made twice). Rows with no likely match import as new.
Built in 0.6.0 as **Same one / New one / Skip**, with card payments in statements attributed to a
card: `file-import.md`, rule 13 (#57, #65).

## What each screen says about the others

- Every main page opens with one line saying what it is for and how it connects:
  - Bills: "Bills are what you plan to pay. Mark one paid from an account to record the payment."
  - Envelopes: "Envelopes are what you've decided to spend. Log spending paid with an account to
    record it there too."
  - Transactions: "Transactions are what actually happened in your accounts. Put one in an
    envelope to count it against your plan."
- An account links to its transactions; a card shows unpaid items, limit and due day.
- A transaction row shows chips for what it fulfils (envelope, bill, goal, debt, paycheck) and, on
  a card, Paid · account · date.
- A bill occurrence, paycheck, envelope entry, contribution and debt payment show "Paid from Riverbank
  Checking" (or "Not from an account") and open the linked transaction.

## Retrying a recorded movement (#55, ADR-0063)

Every action above that records money accepts an optional `Idempotency-Key` header, so a retry
after a dropped connection returns the first answer and records nothing a second time. The phone
sends one key per user action (a UUID) and reuses it when it retries that action. The covered
requests are listed in ADR-0063: a transaction, a transfer, an envelope entry, a goal set-aside or
withdrawal, a paycheck received, a bill paid (one-time included), a debt payment, a card payment
(one card or a lump sum), a card charge, a holding created with what was paid, Add more, a sale, and
completing the check-in. A key matches within the household and the user for 24 hours; the same key
on a different request is `422 idempotency-key-reused`; a malformed one is `400
idempotency-key-invalid`; a failed request stores nothing, so its retry runs fresh. The server
answers a replay with `Idempotent-Replayed: true`. Without the header nothing differs, and the
server upgrades first: a phone that does not send a key is as safe as it was, and no more.

#### As built (web, #55)

No user-visible change; nothing is drawn differently, so there is no screenshot.

- **One helper, not an interceptor.** `core/idempotent-writes.ts` (`IdempotentWrites`) is the only
  place the header is made. The feature services for the covered requests call
  `writes.post` / `writes.put` instead of `http.post` / `http.put`: transactions and transfers `create`,
  envelope `logEntry`, goal `contribute`, income `receive`, bill `record`, debt `logPayment`, card
  `pay` / `payCards` / `charge` / `addToPlan`, account `create` (opening balance), debt `create`, `addPastBalance`, asset `create` and `sell`, metal `add`, and check-in `complete`.
  There is deliberately no interceptor that adds a key to every `POST`.
- **One key per action, found by what was sent.** A key is made when a submission starts (at
  subscribe) and is remembered, in memory, under the method, URL and body. Sending the same thing
  again — the person submits again after an error, or double-clicks — carries the same key. A
  different body (the person edited the form) is another action with a new key, and a success
  forgets the key, so the next identical tap is a new payment. No component changed.
- **Always on.** The web is the same version as its server, so there is no gate.
- The three new errors read through the existing `error.<code>` mapping:
  `idempotency-key-invalid`, `idempotency-key-reused`, `idempotency-body-too-large`.

#### As built (phone, #55)

The phone relies on the header only on a server that has it, so **the server upgrades first**; a phone
build with this change against a server a release behind sends exactly what it sent before.

- **The seam is `ApiClient.write(..., idempotent: true)`.** The 14 covered requests (plus three more, below) are marked in the
  feature writers (`transactions_repository`, `envelopes`, `goals_repository`, `bills_repository` for
  the paycheck and the bill occurrence, `debt_repository`, `cards`, `assets_repository`,
  `metal_history_repository`, `check_in_repository`, plus `accounts` create, debt create, card-to-plan and a debt's past balance: 18 in all, ADR-0063). Nothing else sends a key. The envelope
  "put in envelope" call shares the entries endpoint and is marked too.
- **One key per action.** `core/server/idempotency.dart` (`IdempotencyKeys`) keeps a UUID v4 per
  method, path and body. There is no automatic retry in the client (a failed write is shown and the
  person taps again), so "a retry" is the same tap sent again with the form unchanged: it carries the
  same key. An edited form is a new action and a new key; a success ends the action.
- **The gate.** `serverHasIdempotency` applies `serverHasReleaseAfter(versions, '0.6.1')` to
  `GET /api/release-notes`. The client asks once, on the first covered write of a launch, and keeps a
  yes (a server only moves forward) and a no (until the next launch, as the version check is). **Unknown
  is no:** a covered write **waits** for the read (the one in flight, shared by concurrent writes, or a
  fresh one) for at most 5 seconds; only a read that failed, was unreadable or timed out sends no key,
  and the write still goes. The next covered write asks again. A write that is not covered never waits.
- The three new errors have sentences in `frontend/src/i18n/en.json` (shared with the web) and the
  generated phone strings.

## Upgrade

- No existing record changes meaning, and nothing is linked by guessing. Existing `SYNCED`
  envelope entries are already links.
- New fields are optional; an older phone keeps recording plan items as today. The server
  upgrades first (CLAUDE.md #11).
- **Card items count from the upgrade.** `V25` sets `card_items_since` to the moment it runs on
  every account that already exists, so spending recorded before then is neither unpaid nor paid:
  an existing card shows no unpaid items on day one rather than a year of *"unpaid 400 days"*. Its
  balance is unchanged, and **Pay the whole balance** still pays all of it. An account created
  afterwards has none, so all its spending is card items; changing a type does not move it. Every
  card term starts empty, no transaction is a charge, and every existing debt keeps its own
  balance (`balance_from_account` false). Proved on the demo household by `CardItemsUpgradeIT`.
- **Unplanned** counts from the month this ships, so an install with history isn't shown a year of
  "unplanned" spending on day one. A one-time "review last month" is offered instead.

## Build order

1. Links and the **Paid with / Paid from** field on envelopes, bills and transactions; **Put in
   envelope**; the screen chips. (#23 part, #30 part)
2. Card items, **Pay from**, interest, annual fee, limit/statement/due/APR, unpaid ages,
   **Add to debt plan**. (#23, #31 part)
3. Goals **From** an account and transfers **Counts toward a goal**. (#24)
4. Import matching.
5. Unplanned spending and room/over figures. (#30) — shipped: What's left counts it (#108, #111).
6. Card reminders (local notifications) and tips. (#23, #31) — Over by named by account, the tips
   and the card reminders built for 0.7.0.

Each step ships on its own, with its own migration, tests, user-guide pages and upgrade proof.

## Decisions

1. **Import matching** (owner, 2026-11-28): same amount within 3 days, and always asked — never
   merged silently.
2. **Over by** (owner, 2026-11-28): follows the account each charge was paid from; money left on a
   card is a choice, flagged only when it can't be paid by the due date.
3. **Pay from** (owner, 2026-11-28): the sheet opens with the oldest unpaid items ticked up to the
   amount, the ticks can be changed before saving, and "Pay the whole balance" ticks every item.

4. **Existing card spending is not a card item** (agent, pending owner): counted from the
   upgrade (`card_items_since`), rather than marked paid by a payment nobody recorded or shown as
   months unpaid.
5. **What a Pay from amount has left over** (agent, pending owner) goes to the oldest unticked
   items, so the items still owed add up to what was not paid; ticks never exceed the amount.
6. **Pay from takes the card's currency** (agent, pending owner): a source in another currency is
   refused (`currency-mismatch`), though a transfer may cross currencies (ADR-0033), because the
   items are paid in the card's currency and a rate would have to be invented.
7. **A card in the plan is paid from its page** (agent, pending owner): debt-payment writes are
   refused on it, so one payment can't be counted by both the ledger and a debt payment row.
8. **Card terms belong to a card** (agent, pending owner): refused on another type, and cleared
   when a card's type is changed away.
9. **Cash back is money in, filed under an income category** (agent, pending owner, #148): never
   spending reversed (an expense category would lower that category's spending in Insights) and
   never planned income (What's left counts paychecks). Its row is owned by the cash back, so
   nothing else can claim it and *Spent outside your plan* never sees it. See "Cash back".
10. **A statement credit pays no card items** (agent, pending owner, #148): it is not a payment,
    and ticking items with it would mark spending paid that no money from the household paid.
11. **A limit is entered once** (#64, agent, pending owner): on the card's account; on the debt only
    for a revolving debt with no card behind it. A debt held at a card refuses its own.
12. **Usage thresholds are the household's** (#31, agent, pending owner), not each member's: a note
    is about the household's card. Any `OWNER` or `MEMBER` may move them, and they can be switched
    off; usage itself always shows where a limit exists.
13. **The household's figure is cards only** (#64, agent, pending owner), on the accounts list
    under *Credit cards*: a line of credit tracked only as a debt is not an account on that page, so
    it shows its usage on its own debt page and is not in the total.
14. **Over by takes the latest charges first** (agent, pending owner, #30): the owner chose "by the
    account each charge was paid from"; which charges make up the amount when more was spent past
    the plan than the month is over by is the newest ones, the money spent once the plan ran out,
    rather than a share of every charge, so each line names whole recent purchases.
15. **A card tip pays the whole balance, from money there today** (agent, pending owner, #31): the
    amount is what the card owes (paying in full is what avoids interest; the app has no statement
    balance), and the tip shows only when a checking account can pay it **today** and still meet
    every bill before the due date. Pay arriving later does not count, because the button opens a
    payment dated today: a tip saying the money is there when it is not is the harm to avoid.
16. **Dismissing is per household and per occasion** (agent, pending owner, #31): one member's
    dismissal hides the tip for everyone, as the issue asks, and it returns with the card's next
    due date or the next month. Home shows tips but does not dismiss them, because Home writes
    nothing; Bills & Income and the card's page do.
17. **A card reminder is never booked for a time that has passed** (agent, pending owner, #23): an
    item is reminded of once at most with nothing remembered, and a first sync shows no burst for
    items the person is looking at. There is no re-check with the server just before it shows
    (ADR-0080): that needs the token in the background, and iOS cannot.
18. **9 am, 5 days after the item's date** (agent, pending owner, #23): the issue's "charge date +
    5 days", at an hour that is not the middle of the night; the text says *5 days*, as the owner's
    wording does.
19. **Refusing notifications turns reminders off on that phone** (agent, pending owner, #23), so the
    person is asked once, and turning the switch back on is the way to be asked again.

## Out of scope

Bank connections (slice 16) and automatic matching without a person choosing; AI wording of tips
(slice 17, local only). A tip that pays part of a balance, or that names the statement balance
rather than the whole balance.
