# Feature: Rules, one place for every automatic rule (#196)

- **Status:** Built for 0.9.2 — API, web, phone and user guide (#196)
- **Owner:** Repository owner
- **Last updated:** 2026-12-29
- **Related:** [transaction-rules.md](transaction-rules.md) (the categorise rules, #97),
  [weekly-check-in.md](weekly-check-in.md) (step 2's *Remember these shops next time*),
  [bills-and-income.md](bills-and-income.md) (statement names and charge rules, ADR-0083),
  [bank-connections.md](bank-connections.md) (remembered answers, V90, ADR-0082),
  [envelopes.md](envelopes.md) ("Assigning spending to an envelope is user-managed"),
  [mobile-app.md](mobile-app.md) ("Redesign (A)", the shell), ADR-0016, ADR-0017, ADR-0045

## Purpose

Nightjar Budget keeps several kinds of "do this on its own" rule, each written somewhere different: a
rule on a transaction, *Remember these shops next time* in a check-in, *Remember this payee* on a
bill, *None of these* on a bank question. Until now the only obvious way to see them was to edit a
transaction. **Rules** is one page, in More, that lists every kind in plain words, says what each
one matched lately, and lets a person change or remove it. It is the one home: the old
categorise-rules page is this page.

## User stories

- As a member with a bank linked, I want one place to see everything Nightjar Budget does on its own,
  so I can tell whether it is doing the right thing.
- As a member, I want to see what a rule matched lately, so a wrong rule is easy to spot.
- As a member, I want to change or delete any rule from that one place.
- As a member, I want a rule I make from a transaction to land on the same page.
- As a member without a bank and without rules, I want More to stay short.
- As a viewer, I want to see the rules, and I must not be able to change them.

## Rules and behavior

1. **One page, one list, three sections**, each shown only when it has something in it, in this
   order. Each section's header says what its rules do:
   - **Give it a category** — the rules of [transaction-rules.md](transaction-rules.md): match a
     payee (and optionally an account and an amount range), file it under a category or as money
     moved with an investment, and/or rename it. *Remember these shops next time* in a check-in
     writes these same rules (weekly-check-in.md, step 2), so the "remembered shops" are here,
     not in a section of their own. Everything that page did stays: the order, Move up and down,
     Edit, Apply to past rows and its Undo, Delete, and *Add a rule*.
   - **It pays a bill** — every bill's **statement names** (ADR-0083): the text a row's payee
     contains, starts with or is, optionally in one account, and the bill it marks paid, with the
     bill's amount (its range when the amount varies). A charge rule (*Remember this payee*, the
     check-in's *Always*, "Looks like a bill") keeps a copy of itself as a statement name since
     V91, so listing the names lists them too; the line says *Remembered from a payment* for one.
   - **Bank rows** — the remembered answers to bank questions (`bank_row_answers`): *None of these*
     (never paired automatically or asked again) and *Paid from an account Nightjar doesn't
     track*. Each is one row of the ledger: payee, amount, date and account.
2. **Put it in an envelope has no section.** No rule files a row into an envelope, and none may:
   envelopes.md, *"Assigning spending to an envelope is user-managed. A transaction never files
   itself."* The issue's "remembered shops → envelope" was a misreading: those shops go under a
   category (rule 1). If the owner wants envelope rules, that is a decision that reverses
   envelopes.md and needs its own ADR (see Open questions).
3. **Clear by default.** One list with section headers, no tabs. When the household has no rule of
   any kind the page shows one empty state that says what rules are and how one is made, and *Add a
   rule* for a writer.
4. **What it matched recently.** Every rule shows one line: *"Matched 4 rows in 90 days, latest
   Kroger · $54.20 · Dec 2"*, or *"Nothing in the last 90 days"*.
   - The window is the **last 90 days**, the **2,000 newest rows** with a payee, not a transfer leg
     and not a balance correction. One query for the whole page; everything else is matched in
     memory with the rules' own `RuleMatcher`, so it costs no query per rule.
   - **Give it a category:** a row counts for the **first** rule it meets, in the order rules are
     tried (transaction-rules.md rule 3), so a rule another rule shadows reads *Nothing*. The ledger
     holds a row's payee after a rule renamed it, so a row whose payee is exactly a rule's *Rename
     to* also counts for the first rule that renames to it.
   - **It pays a bill:** money out only. Each name is matched on its own (`RuleMatcher.all`): a name
     two bills share is seen by both, as ADR-0083 requires.
   - **Bank rows:** the line is the row itself.
   - It is a "what matches" figure, not a log of what a rule did: a rule acts only on new rows
     (ADR-0076), and a bill is marked only when the amount and date fit too.
5. **Money that moves (non-negotiable 13).** A statement name marks a bill paid with the row it
   matches: linked, not recorded, so no second transaction is written (ADR-0045). When the bill
   pays a debt, the mark may log that debt's payment too (#176, ADR-0086). Every *It pays a bill*
   rule says so on screen: *"Records the row as the bill's payment."*, and for a bill a debt names,
   *"Can log the payment on {debt} too, paying it down."*. **A bill that pays a card says neither**:
   `BillMatchDecider` never marks such a bill by name, the card payment does
   (`AutomaticBillPayment.paysACard`, #176 G4), so its names read *"A card payment marks this bill,
   not this name."* The overview's `paysACard` is that same predicate, asked once per bill. A
   category rule says nothing: it only labels (transaction-rules.md
   rule 5). A bank-row answer moves nothing (bank-connections.md: *"Card charges stay unpaid"*).
6. **Changing and deleting, through each kind's own endpoints.** No second write path:
   - *Give it a category*: `/api/rules` as before (edit, delete, order, apply, undo).
   - *It pays a bill*: **Edit** changes the name's text, how it matches and its account
     (`PATCH /api/bills/{billId}/statement-names/{nameId}`); **Delete** removes it (`DELETE` on the
     same path). Each touches that one name only, so a name added meanwhile by another member's
     *Match to a bill* or a sync copying a charge rule is never resent or lost (the security
     review's Low-1: reading the list and `PUT`ting it back lost such a name). Removing or editing
     a name a charge rule copied removes that charge rule with it, as the bill form does
     (bills-and-income.md, *Carried over*); the edit dialog says so for one (*"Saving a change
     makes it a plain name, no longer a remembered payment."*).
   - *Bank rows*: **Ask again** takes the answer back (`DELETE /api/bank-pairs/rows/{id}/answer`):
     the row is matched and asked about again. There is nothing to edit.
7. **Shown in More only when it is useful.** The entry is listed when the household **has a bank
   connection** or **has at least one rule of any kind** (`GET /api/rules/summary`'s `listed`).
   The server decides, so both clients decide the same way. Otherwise the entry stays out of the
   menu; the page is still reached from Household → *Rules*, Categories → *Manage rules*, the web's
   jump bar, and *Create a rule* on a transaction.
8. **Where it sits.** Web: in the sidebar's *Every week* group, after *Needs you* (and so in the
   drawer More opens below 64 rem). Phone: More → *Every week*, after *Needs you*, with the count as
   its meta, *"12 rules"*. Every week is where the rows that arrive on their own are dealt with;
   rules are what make that work smaller.
9. **Adding a rule from a transaction** (transaction-rules.md rule 9) opens this page with the form
   filled in, as before. The draft still travels in navigation state, never in a URL.
10. **Old ways in redirect here.** The web keeps `/rules` (it is this page), now its own place in
    the shell (`placeOf('/rules')` is `rules`, not Settings). The phone's Categories → *Manage
    rules* and Household → *Rules* open `/more/rules` instead of pushing a second screen; only a
    transaction's *Create a rule* still pushes the screen (with a back arrow) over its sheet. The
    page's old *Back to categories* link goes: Rules is a place of its own now.

### Decisions where the issue left a choice open

- **Remembered shops are categorise rules** (rule 1), and envelope rules do not exist (rule 2).
- **Statement names, not charge rules, are the bill rules.** Since 0.8.0 the names are what mark a
  bill paid on their own; each charge rule keeps a name copy, so the names are the complete list and
  one Delete removes both halves. A charge rule with no copy (its payee name was over 80 characters,
  or the household was at its 1,000 names) is not listed; it stays on its bill's row in Bills &
  income with *Unmap*.
- **No new write endpoint.** Every change goes through the kind's existing route (rule 6).
- **Two reads, not one.** `summary` is three counts and an `exists`, cheap enough for the shell to
  read on every place change; `overview` does the matching and is read only by the page.
- **The phone falls back.** A phone ahead of its server (`404` on `overview`) shows the categorise
  rules from `GET /api/rules` alone, and no More entry (`404` on `summary`), as before.

## Data model

None. No migration: the page reads `payee_rules`, `bill_statement_names`, `bank_row_answers`,
`bank_connections`, `bills`, `debts`, `transactions`, `payees` and `accounts` as they are.

## API

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/rules/summary` | `{listed, count}`: whether More lists Rules, and how many rules of every kind | any member |
| `GET` | `/api/rules/overview` | Every rule of every kind, with what each matched recently | any member |
| `PATCH` | `/api/bills/{billId}/statement-names/{nameId}` | `{matchText, matchKind?, accountId?}`: that one name changed; the bill's others untouched. Returns the name (a changed name has a new id) | `OWNER`, `MEMBER` |
| `DELETE` | `/api/bills/{billId}/statement-names/{nameId}` | That one name removed, with its charge rule if it is a copy. `204` | `OWNER`, `MEMBER` |

All are additive; every existing route is unchanged (the bill form's list `PUT` included). The
per-name routes lock the bill (`findByIdAndHouseholdIdForUpdate`), refuse a `VIEWER` before any
lookup, and answer `404` for a bill, name or account not this household's, or a name of another
bill. A change to what another of the bill's names already says folds into that one.

`overview`:

```json
{
  "recentDays": 90,
  "categorise": [{ "rule": { /* exactly a GET /api/rules item */ }, "recent": Recent }],
  "bills": [{
    "id", "billId", "billName", "billActive",
    "matchKind", "matchText", "accountId", "accountName",
    "amountFrom", "amountTo", "currency", "debtName", "paysACard", "remembered", "recent": Recent
  }],
  "bankRows": [{
    "transactionId", "answer": "NONE | OUTSIDE",
    "date", "amount", "currency", "payeeName", "accountName"
  }],
  "bankRowsMore": 0
}
```

`Recent` is `{count, latest}`, `latest` null or `{date, amount, currency, payeeName}`. Amounts are
strings (ADR-0006) and carry the row's account currency; a bill's `amountFrom`/`amountTo` are the
server's expected amount less and plus its tolerance (equal for a fixed bill), in the household's
currency. `categorise` is in the order rules are tried; `bills` by bill name, then match text;
`bankRows` newest first, at most **200**, `bankRowsMore` counting the rest. `remembered` is true
for a name a charge rule copied. `debtName` is the name of a debt whose bill this is, or null.

## UI

- **Web** `/rules` (`features/rules/pages/rules.page`): `h1` *Rules*, a lede, the notices, then the
  sections of rule 1, each a `card` with an `h2`. Each rule is a row: a title (*"Payee contains
  KROGER"*), its lines, the recent line, and its actions as small secondary buttons (a `VIEWER`
  sees none). A categorise rule shows **Edit**, and **More actions**, a `<details>` disclosure (as
  Bills & income's row More) holding Move up, Move down, Apply to past rows and Delete; Escape
  shuts it and returns focus to its button. *It pays a bill* opens a small dialog (`statement-name-dialog.component`) with *Which
  rows*, *Payee text* and *Only in this account*. Delete and Ask again confirm first.
- **Phone** `/more/rules` (`features/rules/presentation/rules_screen.dart`): the same sections as
  overlines over `GroupedRow`s; a tap opens the row's actions (as before for categorise rules); a
  bill name edits in a sheet (`statement_name_sheet.dart`).
- **Shell:** web `core/shell/places.ts` gains the place `rules` and `ShellState.rulesListed`; phone
  `destinations.dart` gains `rules` with `Audience.rules`, read from `ruleSummaryProvider`.

## Security considerations

- **Assets:** a map of where the household shops, which payee settles which bill, and which rows
  were paid from an outside account. All of it is financial data (ADR-0016) and never leaves the
  instance.
- **Ownership.** Both reads take the household from the caller's membership
  (`requireMembership`), never from the request, and every query names it in every table it
  joins. Neither takes an id. `RuleCrossHouseholdIT` seeds a second household (rules, a name, an
  answer, rows our rules would match, a bank connection) and proves none of it reaches the owner's
  overview or summary, on the cookie and on a bearer, and that the per-name routes answer `404`
  for its bill and its name. The writes go through each kind's routes, household-scoped and
  `requireWriteAccess` first.
- **Roles.** A `VIEWER` reads both and sees no write control. The two `GET`s are in
  `RuleIT.everyRoute()` and the per-name routes in `BillStatementNameIT.everyRoute()`: the
  `Authorization*IT` sweeps prove the `401` on every route and both transports, the CSRF refusal
  on the writes, and the `VIEWER`'s `403` on the writes. For the `GET`s the sweeps prove only the
  `401`; their scoping is `RuleCrossHouseholdIT`'s.
- **Input.** The reads take none. The per-name `PATCH` takes the bill form's `NameRequest`, under
  Bean Validation, and the service's own text and account checks.
- **Cost.** `overview` is bounded: at most 1,000 category rules, 1,000 names, 200 bank rows and
  2,000 recent rows, matched in memory with `contains`/`startsWith`/`equals`, never a pattern.
- **Logs.** Nothing is logged by the reads. No payee, text or amount ever is.

## Edge cases

- **Nothing at all:** the empty state, and no More entry unless a bank is connected.
- **A category rule whose payee was deleted** is skipped, as `RuleBook` does (it is about to go
  with its payee).
- **A bill no longer active:** its names are listed with *"The bill is not active, so this marks
  nothing paid."*
- **A name added while the page is open** (another member's *Match to a bill*, a sync): kept,
  since Edit and Delete touch only their own name. **The same name edited twice at once**: the
  bill's lock orders them; the second finds its name gone (`404`) and the page says *"That name
  changed since this page loaded."* and reloads.
- **A bill that pays a card**: its names are listed with the card line (rule 5), and never with
  a recent mark, since no name marks it.
- **A row deleted** takes its remembered answer with it (`ON DELETE CASCADE`).
- **Another currency:** a recent row from a foreign-currency account shows in its own currency.
  The recent line counts it like any row; only the bill check itself keeps to the household's
  currency.

## Out of scope

- Rules that file into an envelope (rule 2).
- A log of what each rule did, or "used 41 times" statistics (transaction-rules.md, Out of scope).
- Editing a bank-row answer: it is an answer about one row; *Ask again* is the change.
- Creating a bill rule here: a statement name is made in the bill form or by *Match to a bill* on a
  row, where the bill is in front of you.

## Open questions

- **Envelope rules** — the owner's first example. Today envelopes.md forbids automatic filing on
  purpose. Owner to decide whether to reverse that (an ADR), or keep envelopes hand-filled.
- **The More group** — *Every week* is a judgement (rule 8). *Settings* beside Categories is the
  alternative.

## Testing notes

- `RecentMatchesTest`: first-match attribution, the rename fallback, money out only for names, a
  name two bills share counted for both, the latest row, the bounds.
- `RuleOverviewIT`: every kind listed with its recent line; a `VIEWER` reads; the summary's
  `listed` with nothing, on a bank connection alone and on a single rule; a varying bill's range
  and its debt; `paysACard` for a card's bill and not for a loan's; Edit and Delete of one name
  keep a name added after the page read; a bad text, a name of another bill, a `VIEWER`.
- `RuleCrossHouseholdIT`: rule 1's ownership, above.
- Web: `rules.page.spec.ts` (sections, empty state, viewer, bill edit and delete through their
  own routes, the card line, More actions, Ask again), `places.spec.ts`, `shell-state.service.spec.ts`; `tools/ui/specs/app/rules.spec.ts`.
- Phone: `rules_screen_test.dart` (sections, fallback on `404`, viewer, per-name `PATCH` and
  `DELETE`, the card line), More's entry; goldens. `bill_matches_test.dart`: the bill form refuses
  to resend a name whose kind the phone cannot read (`MatchKind.tryParse`), rather than rewrite
  it as *contains*.
