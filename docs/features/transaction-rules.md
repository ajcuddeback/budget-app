# Feature: Rules (file and rename new rows)

- **Status:** Shipped in 0.7.0 — API, web, phone and user guide (#97). Ships with "Looks like a
  bill" (#98, [bills-and-income.md](bills-and-income.md))
- **Owner:** Repository owner
- **Last updated:** 2026-12-29
- **Related:** ADR-0076 (rules act on new rows), ADR-0041 (payee rules, amended), ADR-0016,
  [file-import.md](file-import.md) (rule 8, decision 8), [bank-connections.md](bank-connections.md)
  (rules 19 and 26), [weekly-check-in.md](weekly-check-in.md) (step 2),
  [categories.md](categories.md), [bills-and-income.md](bills-and-income.md) ("Looks like a bill",
  #98, ships with this)

## Purpose

Every imported or synced row used to arrive in **Needs a category**, so linking a bank grew the
sorting work with every row. A rule says *"anything from KROGER goes under Groceries, and call it
Kroger"*, once. New rows from a file import or a bank sync then arrive filed and named.

## User stories

- As a member, I want rows from my bank to arrive already filed, so I only sort the new ones.
- As a member, I want "SQ \*BLUE BOTTLE 0412" to read "Blue Bottle", so the ledger is readable.
- As a member, I want to make a rule from a row I am looking at, without typing it out.
- As a member, I want to see what a rule did to an import before it is saved, and leave a row out.
- As a member, I want to file my old rows with a new rule only when I ask, and to undo it.
- As a viewer, I want to see the rules, and I must not be able to change them.

## Rules and behavior

1. **What a rule matches.** The row's payee text, as the file or the bank gave it (before any
   rename), **case-insensitively**: *contains*, *starts with*, or *is exactly*. Optionally also an
   **account** and an **amount range**. The range is on the size of the amount (a $12 charge and a
   $12 refund are both 12), both ends included, either end optional. A row with no payee matches
   no rule.
2. **What a rule does.** It sets a **category**, renames the **payee**, or both. At least one. Or,
   instead of a category, it files the row as **money moved** with an investment (#161,
   [assets.md](assets.md#money-in-and-out-of-an-investment-161-080)): a contribution when money left,
   a withdrawal when it arrived. Never both a category and an investment. A `PATCH` that does not
   name `investmentId` (a client a release behind) keeps the rule's investment, unless it files the
   rule under a category; an explicit `null` clears it.
   - The category must be the household's and not archived when the rule is saved. A rule whose
     category is archived later still matches, renames, and files nothing until it is restored.
   - The new payee name is cut and checked like any payee (1–80 characters).
3. **Order is explicit, and the first match wins.** Rules are listed in the order they are tried.
   A new rule goes **first**, so the rule you just made is the one that acts. The order can be
   changed. Nothing else is tried after the first match, even if it would have set something the
   first did not.
4. **Where rules act: new rows only.** A plain row written by a **file import**, and a row written
   by a **bank sync** (including *New one* answers to *Same one?*). Rules never act on a row typed
   by hand, a row an import adopts (*Same one*), a card payment or pairing an import records, or
   any row already in the ledger. Nothing re-files on upgrade.
5. **A rule only labels.** It never moves money, never creates, deletes, pairs or splits a
   transaction, and never attaches a row to a bill, envelope, debt or goal. Filing a row as money
   moved with an investment (#161) is a label too: the row is written as it is; a rule that cannot
   file it (another currency, a sold investment, a withdrawal the cash line cannot cover, money that
   could take the investment past its value cap, an investment busy at that instant) leaves it in
   *Needs a category*. The row is written
   anyway; the rule sets two of its labels on the way in. (CLAUDE.md non-negotiable 13 does not
   apply: no money moves.)
6. **The import review shows it.** The preview lists the rows a rule will file or rename, with
   the rule and what it does (*"KROGER #123 → Groceries, as Kroger"*). Each can be left out with
   **Don't apply**; that row is saved as the file has it, in *Needs a category*. A rule changed
   between the preview and saving acts as it stands at saving.
7. **A bank sync has no review.** Its rows arrive filed and the ledger shows them filed. A wrong
   one is changed like any row.
8. **Apply to past rows** is a separate, previewed action on one rule:
   - It looks only at rows that **still need a category**: no category, not a transfer leg, not a
     balance correction, not part of a card payment, not filed in an envelope, and not split
     (#96: a split row's lines carry its categories). A row someone has filed is never changed, so
     a rule cannot overwrite a person's choice.
   - It files a row only where this rule is the **first** rule that matches it, as rule 3 says.
   - The preview gives the count and up to 20 rows. *Apply* then files up to **2,000** rows,
     newest first, and says how many. Run it again for more.
   - **Undo** puts back each row the run changed, if it is still as the run left it: category back
     to none, payee back to what it was. A row changed since is left alone and counted.
9. **"Create a rule from this row"** on a transaction (web and phone) opens the rule form with
   *is exactly* and the row's payee, its category, and nothing else. It saves a rule. It does not
   change the row; *Apply to past rows* is offered next.
10. **The check-in's "Always file {payee} here"** writes the same kind of rule (*is exactly*, the
    payee, the category), at the top. One such rule per payee; a different answer replaces its
    category. The check-in's step 2 still pre-answers from the payee's own rule.
11. **Rules you had carry over.** Every existing payee rule is a rule after upgrading, unchanged:
    *is exactly* that payee, filing under the same category. From now on they also act on new
    imported and synced rows (ADR-0076). Nothing already in the ledger changes.
12. **A household has at most 1,000 rules** (the cap the payee rules had). Each new row is matched
    against them in memory, once per import or sync, after one query.

### Decisions where the issue left a choice open

- **Envelopes are not set by a rule.** A transaction never files itself into an envelope
  ([envelopes.md](envelopes.md), "Assigning spending to an envelope is user-managed").
- **A rule does not mark a row as a transfer.** A transfer is two rows joined by the pairing
  action; one row cannot be one, and import and sync never create one (file-import rule 10,
  bank-connections rule 28).
- **Tags and fixed splits** wait for the splits issue; there are no tags to set.
- **Typed rows are not ruled.** A person typing a row is choosing its category as they type.
- **The amount range is a size, not a sign**, so one rule covers a charge and its refund.
- **New rules go first** rather than last, so "Create a rule from this row" always does what it
  says, even under a broader rule.

## Data model

`payee_rules` is extended in place (`V81__rules.sql`), so the payee rules are the rules:

| Column | Notes |
|---|---|
| `payee_id` | Now nullable. Set for a rule from the check-in or carried over: it matches that payee's current name exactly. Cleared when the match is edited |
| `match_kind` | `CONTAINS`, `STARTS_WITH`, `EXACT`. Null only with `payee_id` (then `EXACT`) |
| `match_text` | 1–80 characters. Null only with `payee_id` |
| `account_id` | Optional. Composite FK to `accounts (id, household_id)`, `ON DELETE CASCADE`: a rule for a deleted account goes rather than widening |
| `amount_min`, `amount_max` | `NUMERIC(19,4)`, optional, `≥ 0`, min ≤ max |
| `category_id` | Now nullable: a rule may only rename |
| `rename_to` | Optional, 1–80 characters |
| `position` | `integer`, the order. Backfilled in the old list's order (payee name) |

Checks: a match (payee or kind and text); something to do (category or rename).

`rule_runs` and `rule_run_rows` record *Apply to past rows* for its undo: the run (rule, who,
when, how many, undone when), and per row the transaction, the payee it had, and the category and
payee the run set. Rows go with their transaction (`ON DELETE CASCADE`); a run goes with its rule.

Migration: `V81__rules.sql`.

## API

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/rules` | Every rule, in order (at most 1,000, so one page) | any member |
| `POST` | `/api/rules` | Create, at the top | `OWNER`, `MEMBER` |
| `PATCH` | `/api/rules/{id}` | Replace the rule's fields; requires `version` | `OWNER`, `MEMBER` |
| `DELETE` | `/api/rules/{id}` | Remove | `OWNER`, `MEMBER` |
| `PUT` | `/api/rules/order` | `{ids}`: every rule's id, in the new order; anything else is `409 stale-version` | `OWNER`, `MEMBER` |
| `POST` | `/api/rules/{id}/apply-preview` | Count and up to 20 rows it would file. Writes nothing | `OWNER`, `MEMBER` |
| `POST` | `/api/rules/{id}/apply` | File past rows (rule 8); returns the run | `OWNER`, `MEMBER` |
| `POST` | `/api/rule-runs/{id}/undo` | Undo a run | `OWNER`, `MEMBER` |

A rule: `{id, position, matchKind, matchText, payeeId, accountId, accountName, amountMin,
amountMax, categoryId, categoryName, categoryArchived, renameTo, lastRun, version}`. `lastRun` is
the rule's latest run not undone, `{id, filed, createdAt}`, or null. Amounts are strings.

Create and `PATCH` take `{matchKind, matchText, accountId?, amountMin?, amountMax?, categoryId?,
renameTo?}` (`PATCH` adds `version`). `PATCH` replaces every field: absent means none.

**Import** (only grows): the preview gains `rules: [{row, ruleId, matchText, categoryId,
categoryName, renameTo}]` (bounded like `attention`) and `rulesTruncated`. The commit takes
optional `skipRules: [row]`. An older client sends none, and every rule applies.

**`/api/payee-rules` stays** for a phone a release behind: it lists and removes the rules that
name a payee and file under a category, as before.

Error codes: `rule-limit-reached` (`409`), `validation-failed`, `stale-version`, `not-found`.

## UI

- **Rules** — web `/rules` (`features/rules`), phone `/more/rules`
  (`features/rules/presentation/rules_screen.dart`). Since #196 (0.9.2) this is the *Give it a
  category* section of the one Rules page for every kind of rule, listed in More where it is useful
  ([rules.md](rules.md)); Categories' *Manage rules* opens it. The Categories page's old *Payee rules*
  disclosure is replaced, on both, by a short note and **Manage rules**. In order, each rule reads
  *"Payee contains KROGER · Files under Groceries · Renames it to Kroger · Amounts of $10.00 or
  more"*, with the account when set and *"Filed past rows on {date}: {count} · Undo"* after an
  Apply. Web: Move up, Move down, Edit, Apply to past rows, Delete on each row. Phone: the same
  behind a tap on the row. An empty state says what a rule is for. A `VIEWER` sees the list and
  no write control.
- **Rule form** (dialog on the web, full-screen sheet on the phone): *Which rows* (three choices),
  *Payee text*, *File under*, *Rename the payee to*, *Only in this account*, *Amount from / to*.
  It says *"New rules are tried first."* and refuses a rule with nothing to do before sending.
- **Apply to past rows**: a confirmation with the count (and, on the web, up to 20 of the rows);
  then *"Past rows filed: 37."* with **Undo**.
- **Create a rule**: in the transaction dialog (web) and sheet (phone), for a row with a payee
  that is not a transfer or a balance correction. It opens the Rules screen with the form filled
  in (*is exactly*, the payee, the row's category). The draft travels in navigation state, never
  in a URL.
- **Import review**: *Filed by your rules* lists each row a rule will change with a tick to keep;
  unticking saves that row as the file has it. The sample's *Needs a category* reads the rule's
  category instead.

## Security considerations

Threat model (`/threat-model`, folded in):

- **Assets:** the rules (a map of where a household shops), and the categories and payees of the
  ledger.
- **Ownership.** Every query names the household from the caller's membership. A rule id, run id,
  account id or category id from a request is a lookup key: another household's is `404`
  (ADR-0008). Composite FKs on `(id, household_id)` are the backstop (ADR-0017).
- **Roles.** `VIEWER` reads and never writes; `requireWriteAccess` runs before any lookup, so a
  viewer learns nothing about which ids exist. Every route is in `AuthorizationEndpoints`, which the `Authorization*IT` sweeps read.
- **Input.** Bean Validation on every DTO: the kind is an enum, text 1–80 code points after
  trimming, amounts the API's amount pattern, `ids` at most 1,000. Matching is `String`
  `contains`/`startsWith`/`equals` on lower-cased text, never a regular expression, so a rule
  cannot be a ReDoS.
- **Cost.** 1,000 rules × 10,000 rows is bounded; rules load once per write. Apply is capped at
  2,000 rows and locks them in id order.
- **Money.** A rule changes no amount, no account and no link. It changes only `category_id` and
  `payee_id` of a row being written, or of a row that still needs a category.
- **Logs.** Ids and counts only. Match text and payee names are never logged.
- **Nothing leaves the instance.**

## Edge cases

- A category deleted: the rules filing under it go with it (`fk_payee_rules_category ... ON
  DELETE CASCADE`, unchanged from V20), renames included. Archiving is the way to keep them.
- A payee deleted: a carried-over rule naming it goes with it, as before.
- Two members reordering at once: the second sends an id list that no longer matches and gets
  `409 stale-version`.
- A rename to a name that already exists: the row joins that payee (get-or-create).
- A rule that matches every row (`contains "a"`): it files them all; the import review shows them.

## Out of scope

- Rules on typed rows, regular expressions, tags and splits, and envelope filing (see Decisions).
- Rule statistics ("used 41 times").
- Suggesting rules automatically.
