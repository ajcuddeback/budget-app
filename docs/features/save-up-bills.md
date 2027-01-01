# Feature: Saving up for a bill

- **Issue:** #212, for 0.12.0
- **Status:** **Server (check-in item and Reports included) and clients built, behind a flag;
  the clients' Home line, check-in line and Reports drill-down not built.**
  `budgetowl.save-up.enabled` is false by default and deliberately not in `application.yml`, so
  no instance can switch a bill on until the rest ships; see [As built](#as-built-012-server-only).
  The owner's decisions are fixed (below), and D6, D10 and D11 were confirmed by the owner on
  2026-12-31. Revised after the security review of 7a282e53
  (H1–H2, M1–M6, L1–L5), its re-review of f0c4043f (N1–N8), and the review of 843b446d (L1–L3).
  ADR-0093 records the core decision.
- **Depends on:** bills & income, goals, the weekly check-in, reporting. Builds on #210's *Every few
  months* schedule (`EVERY_N_MONTHS`, `everyMonths` 2–11, migration V102): **#210 merges first**;
  if this lands first, V103 is renumbered.
- **Related:** ADR-0045 and ADR-0086 (money that moves, moves an account), ADR-0049 and ADR-0064
  (`left = income − committed`), ADR-0040 (the check-in's figure comes from `left`), ADR-0032 (no
  jobs), `bills-and-income.md`, `goals.md`, `money-flow.md` ("Goals: From an account"),
  `reporting.md`, `weekly-check-in.md`

## The problem

*"I now pay bi-annually for my car insurance. I plan to put the amount every 6 months into a
savings account month by month and then pay it all in one go, but this will make my spending look
crazy."*

Today a $600 bill due every 6 months puts $600 in that month's `bills`, so `left` falls by $600 in
June and is $100 too high in the five months before. A goal beside it does not help: the goal's
$100 counts every month, and in June the goal's withdrawal offsets only `notInPlan`, never `bills`,
so June still loses the $600.

## Owner's decisions (fixed)

1. **One switch on the bill, *Save up for it*, and which savings account.** Budget counts the
   monthly share every month as saving; the month it is paid is not hit. Underneath it is the goal
   engine: a fund the bill owns.
2. **Reports spread it** over the months saved; the bank row keeps its real date and amount.
3. It applies to *Every few months*, *Every year* and a future *One time* bill.
4. Simple, short copy, works by hand, one place per action. Where safety needs a rule, the simpler
   refusal wins over handling the case.

## Decisions

| # | Decision | Rejected |
|---|---|---|
| D1 | **The fund is a `goals` row with `bill_id` set.** It reuses contributions, set-aside transfers, ownership, undo, `saved` and the effective-dated steps. | A second savings mechanism on bills: two engines for one idea, and every goal fix done twice. |
| D2 | **The fund is not in Goals**, and the boundary is structural (see [The fund boundary](#the-fund-boundary)). | Show it in Goals, read-only: two places for one thing; Goals' actions would break the link. |
| D3 | **Only bills paid every 2 months or more save up:** `EVERY_N_MONTHS`, `YEARLY`, `ONE_TIME` with a date. Otherwise `400 validation-failed`, reason `save-up-schedule`; the clients hide the switch. | Weekly to monthly: the share is the bill. Irregular: no next date. |
| D4 | **Not on a bill that pays a debt**, from either side: `409 save-up-pays-a-debt`. | Mixing with the moved-bill rule for no known use. |
| D5 | **Savings account:** the household's, base currency, open, not a card (`400`, reason `save-up-account`). | A card: money cannot be saved on one. |
| D6 | **The share is committed** (owner, 2026-12-31). A month counts `max(planned, set aside)` whether or not money moved. | Count only what moved: `left` rises exactly when nothing was saved. |
| D7 | **The fund covers only money actually in it** (`covered`). It is **stored on the occurrence at payment** (`fund_covered`, N1); before payment it is projected. Nothing writes a negative contribution. | A stored withdrawal per payment: one `goalWithdrawals` would count. Deriving it after payment: a later edit of a set-aside re-derives it after money has moved. |
| D8 | **What the fund does not cover counts in the due month** (`uncovered = A − covered`). | A fund that goes short silently: `left` reads high. |
| D9 | **A set-aside records or links real money into the savings account** (H1). A link is never a non-transfer outflow (N3). Earmarks and *Already saved* are capped by the account's unclaimed balance (M4, N6). | Any row as "evidence": linking a purchase hides it from `notInPlan`. |
| D10 | **Paid from another account:** *Also move from Savings* starts ticked (owner, 2026-12-31) and moves `covered` back in the same save. Not for a card (M5). | Count the full amount that month: the crater returns. |
| D11 | **Reports spread by what was set aside** (owner, 2026-12-31). | Spread evenly: spending shown in months nothing was saved. |
| D12 | **Switching off applies from next month**; the money stays in savings. Switching on again before then reopens the same fund (L1). | From this month: this month changes after the fact. |
| D13 | **While a move back exists, the payment's amount is frozen** (`409 bill-fund-moved`; *"Undo the move from Savings first."*). Any later set-aside or set-aside edit affects only the next cycle, because `covered` is stored (N1, N4). A fund contribution keeps the label month it was created with and never follows a date change. | Close the paid cycle to every edit: misses the paths that follow a bank's date or a transfer edit. |
| D14 | **The check-in offers only the share still to set aside, at exactly that amount**, unticked (H2). | A free amount, ticked by default: moves money the surplus also counted, and records for a phone that never showed it. |

## How it counts

Notation as in the glossary's **Left over**. For one saving-up bill `b`, fund `f`, month `P`:

- **The cycle** of `P` runs from the later of `f.savingFrom` and the month after the previous
  occurrence's due month, to `D`, the due month of `b`'s first occurrence due in or after `P`. `A`
  is that occurrence's amount: `actualAmount` if paid, `expectedAmount` if due, `0` if skipped.
  Occurrences belong to a cycle by **due month**; set-asides by their **label month**, fixed at
  creation: a bank's *Same one* or a transfer edit may move a set-aside's date or amount, never its
  label (N1).
- **Funds read for `P`** are those active in it: `saving_from ≤ P < coalesce(saving_until, ∞)`, in
  the summary, the Planner and Reports. "Open" (`saving_until` null) is used only for the caps and
  for accepting set-asides (N2).
- `step(P)`: the fund's effective-dated monthly amount, written only when a person acts (below).

```
held(P)      = f.startingAmount + Σ set-asides labelled before P − Σ covered(o), o due before P
setAside(P)  = Σ set-asides labelled P
covered(D)   = fund_covered, stored at payment                        once paid
             = max(0, min(A, held(D) + setAside(D)))                  while due, and when stored
uncovered(D) = max(0, A − covered(D))
need(P)      = max(0, A − held(P))
planned(P)   = min(step(P), need(P))                 -- never more than the cycle still needs
saveUp(b, P) = max(planned(P), setAside(P))                     for P before D
saveUp(b, D) = max(planned(D), setAside(D) + uncovered(D))      while due
             = setAside(D) + uncovered(D)                       once paid
```

`covered` is fixed when it is stored, never more than the fund held then, and the move back takes
exactly it (M3). Once paid, the due month asks for nothing more; a set-aside after it (a
corrective one after a short-funded payment, N4) counts in its month and toward the next cycle.
`held` drops below zero only if a set-aside is reduced or removed after its cycle was paid; the next
cycle then needs more, which reads low; `covered` is still at least 0, so Mark paid never fails the
`CHECK`. **When a paid occurrence's amount changes and no move back exists**, the listener that
already makes it follow its row (ADR-0086) sets `fund_covered = min(fund_covered, A)` in the same
transaction, so a payment edited from $600 to $550 never leaves `uncovered` at −$50 and `left` $50
high. With a move back, the amount is frozen (D13). Un-paying clears `fund_covered`. Rounded up at the currency's minor unit, as `requiredMonthly`
is; the cap in `planned` absorbs the rounding ($500 over 6 months: $83.34 five times, $83.30 last).

### The `left` formula, term by term

```
left = income − bills − envelopesAllocated − debtMinimumsNotInBills − debtPlanExtra − plannedExtras
     − goalsSetAside − overPlan − notInPlan − movedToInvestments
```

| Term | Change |
|---|---|
| `bills` | A saving-up bill counts `saveUp(b, P)` in **every month of its cycles**, in place of its occurrences' amounts. Other bills: unchanged. From `savingUntil` it counts its occurrences again. |
| `goalsSetAside` | Funds excluded. Their share is in `bills`, once. |
| `notInPlan` | No rule change for funds: the payment is owned by its occurrence; set-asides and moves back are transfers; funds are outside `goalWithdrawals` and have no withdrawals. **For every goal, new links follow D9** (H1), so no link takes spending out of `unplanned`. |
| every other term | none (D4: no saving-up bill pays a debt) |

`committed` takes the same `bills` change. `breakdown.bills.items` lists the bill at `saveUp(b, P)`.

### Worked example

$600 every 6 months, due 15 June, switched on in January with nothing saved, so `step` = $100.
Income $4,000; other bills $1,500. Set aside from Checking to Savings on the 1st; paid from Savings
on 15 June.

| Month | Income | Other bills | Car insurance in `bills` | Set aside | Saved, month end | `goalsSetAside` | `notInPlan` | `left` |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Jan | 4,000 | 1,500 | 100 | 100 | 100 | 0 | 0 | **2,400** |
| Feb | 4,000 | 1,500 | 100 | 100 | 200 | 0 | 0 | **2,400** |
| Mar | 4,000 | 1,500 | 100 | 100 | 300 | 0 | 0 | **2,400** |
| Apr | 4,000 | 1,500 | 100 | 100 | 400 | 0 | 0 | **2,400** |
| May | 4,000 | 1,500 | 100 | 100 | 500 | 0 | 0 | **2,400** |
| Jun | 4,000 | 1,500 | 100 | 100 | 0 (paid 600) | 0 | 0 | **2,400** |

June: `held` 500, `setAside` 100, `covered` 600, `uncovered` 0, `planned` 100, so `saveUp` =
max(100, 100 + 0) = 100. The $600 row is owned by the occurrence, so `notInPlan` is 0.

**Today, for comparison.** Bill alone: June **1,900**. Bill plus a $100 goal: June **1,800**.

**Variants** (only the changed months):

| Case | What changes | `left` |
|---|---|---|
| March not set aside | March still counts 100 (D6). June: `held` 400, `covered` 500, `uncovered` 100, `saveUp` 200 | Jun **2,300** |
| June not set aside before paying | `covered` 500 stored, `uncovered` 100, `saveUp` 0 + 100 = 100. A $100 set aside afterwards makes June 200 and July's cycle needs $100 less (N4) | as main |
| Paid $660 | `covered` 600, `uncovered` 60, `saveUp` 160 | Jun **2,340** |
| Premium known in April | Steps rewritten: Apr–Jun ⌈(660 − 300) ÷ 3⌉ = 120 | Apr–Jun **2,380** |
| Switched on in April, nothing saved | Apr–Jun 200, then 100 | Apr–Jun **2,300** |
| *Already saved* $300 in April | Apr–Jun 100; the $300 is in no month | as main |
| $150 set aside in May | May 150. June: `held` 550, `planned` 50 | May 2,350 · Jun **2,450** |
| Paid early, 20 May | `covered` 500 stored; June `saveUp` 0 + 100 = 100 | as main |
| Paid late, 3 July | June counts 100 while due, 100 + 0 once paid; July starts the next cycle | as main |
| Paid from Checking, moved back | Checking −600 then +600; Savings −600 | as main |
| June 30 set-aside, bank posts it 1 July | Its date follows the bank; its label stays June, so `covered` and `held` do not move | as main |
| Skipped | `A` 0; the $500 held carries to the next cycle | Jun 2,500 |

A month not set aside counts twice, once as committed and once as `uncovered`. That reads low,
never high (D6).

## Moving money (rule 13)

| Action | Records | Owned by | Undo |
|---|---|---|---|
| **Set aside** from Checking | a transfer Checking → Savings; the contribution linked to its arriving leg | the contribution | deleting either deletes both |
| **Set aside** from Savings itself | the contribution alone (an earmark), within the unclaimed balance | — | deletes it |
| **Set aside**, linking a row | the contribution, at the row's amount (D9) | not owned | deletes the contribution only |
| **Mark paid** from Savings | the spending row in Savings | the occurrence | un-pay |
| **Mark paid** from Checking, move ticked | the spending row, and a transfer Savings → Checking of the stored `covered` | the occurrence (`fund_move_transaction_id`, the leg arriving in Checking) | un-pay removes both |
| A bank row matched or linked to the bill | `fund_covered` | not owned | detach = un-pay |

**Deleting or detaching the payment row is un-paying it** (N1): the move back it recorded goes with
it (a linked one is unlinked), and `fund_covered` is cleared. No `409`; nothing is left behind.
| **Switch off** | nothing | — | switch on again this month: the same fund |

- **A link (D9, H1, N3).** The invariant: **a link is never a non-transfer outflow**, so it can
  hide nothing from `notInPlan` or `unbudgeted`, which ignore inflows and transfers (ADR-0064's
  amendment). In the shared engine, for every goal and fund (`GoalService.requireUnattachedTransaction`
  and the contribution create):
  - a positive contribution links money in to the account the goal is kept in (for a fund, its
    savings account; for a goal kept in no account, any money-in row in its currency);
  - a withdrawal links a transfer leg leaving that account, or, for a goal kept in no account, a
    money-in row in its *Into* account (the #89 flow, unchanged).

  The row is owned by nothing (no plan item, move back or other contribution). On create the
  contribution takes the row's amount (`correct()` can still re-amount it later, which only lowers
  `left`). A fund's link is dated in the current month or up to 7 days before its 1st (bank lag;
  labelled the current month). Upgrade-visible for goals: a link that breaks the invariant is now
  `400 validation-failed`, reason `link-is-spending`; existing links are left as they are.
- **Dates (M4).** A set-aside is dated in the current month (the household's day, `today`), no later
  than tomorrow; the only exception is the link above. Past cycles cannot gain money.
- **Unclaimed balance (M4, N6).** The savings account's balance over all its rows, any status (as
  the balance is), dated on or before today; less every unarchived goal's `saved` kept in it; less
  what goals kept in no account have linked to rows in it, net; less every other active fund's
  `held` there, each counted as at least 0. *Already saved* ≤ min(`A`, unclaimed); an earmark ≤ unclaimed: `400`, reason
  `more-than-unclaimed`. A check-in earmark (`fromAccountId` = the savings account) is capped again
  at completion under the account and fund locks; above it, nothing is recorded. When a goal is kept there, the form says *"Savings
  also holds goals. Already saved can't include their money."* No goal is converted.
- **Paid from another account, not moved.** An older client, an automatic match, or the tick off:
  Savings keeps the money and the paid row offers **Move $600 from Savings** until the next cycle.
  If the bank has brought an unowned transfer from Savings to that account of `covered`, within 14
  days of the payment, the offer is **Link the bank's transfer** instead, so a deleted move back is
  never recorded twice (N8).
  Refused with `409 bill-paid-from-savings` when it was paid from Savings, `409 account-archived`
  when Savings is archived, `400` for a card (M5, L4). For a card, pay the card from Savings.
- **A card** is never a set-aside's `fromAccountId` (`400`, reason `save-up-account`).

### When steps are written

No job writes anything (ADR-0032). Steps are written in the same save as a person's edit, from the
current month forwards, replacing later steps:

| Edit | Steps |
|---|---|
| Switch on | from this month `⌈max(0, A − alreadySaved) ÷ months to D⌉`; from the month after `D`, `⌈A ÷ cycle months⌉` (not one-time) |
| Amount, schedule, *Already saved* | the same two, from `held` now |
| Payment, set-aside, skip | none |

### Later edits (M6)

- **A schedule that leaves D3** (monthly, weekly, fortnightly, irregular), from any client and
  whether or not the `PATCH` sends `saveUp`: `409 save-up-schedule` unless the same request sends
  `saveUp: null`. An older phone shows the error's text and the bill is unchanged.
- **A debt pointed at a saving-up bill** (`paysOffDebt` on the bill, a debt's bill link): `409
  save-up-pays-a-debt`. Both writes lock the bill row, so neither slips past the other.

### Edge cases

- **Off.** `savingUntil` = next month, fund archived. Months before it keep their figures; from it
  the bill counts in full. *"Your $300 stays in Savings. June counts the full $600."* On again in the
  same month reopens the fund (no second share); later, a new fund. Caps: 50 open funds per
  household, 12 funds per bill (`409 save-up-limit`), so every fund query stays bounded (L1).
- **Retire** closes the fund; **Restore** does not reopen it. **End date:** no cycle after the last
  occurrence. **Delete the bill:** the fund and its contributions go; the transfers stay.
- **Savings archived:** the fund keeps counting; Set aside and Move are `409 account-archived` until
  Savings is reopened or the switch points at another account.
- **Currency:** base only, every account and the bill. **Two bills, one Savings:** allowed, within
  the unclaimed balance.
- **Taking money out** of a fund is not offered (known gap).
- **Planner:** computes `saveUp` from `PlanInputs`; the switch is not a scenario change.

## The fund boundary

One rule: **a fund is reached only through its bill.**

- `GoalService.require` and every goal-id lookup use `findByIdAndHouseholdIdAndBillIdIsNull`. Funds
  are read only by `BillFundRepository.findForBill(billId, householdId)`,
  `findActiveIn(householdId, period)` (figures, N2) and `countOpen(householdId)` (caps). The engine's contribution methods take an already-resolved
  `Goal` and are package-private; the bill package calls them through one `BillFunds` facade. An
  `ArchitectureTest` fails the build if anything outside `bill` uses `BillFunds` or
  `BillFundRepository`, and a second fails on any JPQL naming `Goal` outside `BillFundRepository`
  without `billId is null`, against an allow-list with a reason each (`CheckInLedgerRepository.goalNames`
  and the transaction-keyed queries below) (N7). (`@SQLRestriction` on `Goal` is not used: it would
  hide funds from the transaction-keyed paths.)
- **Goal-id paths that must not see funds** (each `404`, or "not offered"): every `/api/goals` route;
  the goal list, its 50-goal cap and name check; the goals term and `goalWithdrawals`; Home's Goals
  card; `CheckInService` (:679, which calls the repository directly) and the check-in `ALLOCATION`
  `goalId`; `POST /api/transfers {goalId}` (`TransferController`:78); the Planner's
  `TargetType.GOAL` (`PlannerService`:484, `LiveWrites`:88).
- **The ledger chip.** `GoalContributionRepository.findFunding` → `TransactionService`:1271's
  `GoalChip`: a fund's contribution shows a bill chip, *"Saved for Car insurance"*, linking to the
  bill, never a goal link that would `404`.
- **Transaction-keyed paths that must still see funds**, on purpose, so ownership holds:
  `findByTransaction(s)`, `existsRecordedBy`, `lockByTransaction`, `TransferService` update, delete,
  split and pair, `GoalService.on(Amended)`, `BankDateFollowers`, the native SQL in `BankFeedStore`
  (:456) and `RecordedRows` (:111), `PlanLinkRepository` (:42).
- **The move back is owned everywhere (M2)**, by its occurrence, both legs: `RecordedTransactionGuard`
  refuses linking either leg elsewhere (`409 transaction-recorded-by-bill`); `TransferService` refuses
  pair, split and amount or date edits (`409`, *"Undo the payment first."*); deleting it in
  Transactions clears the link and the Move (or its link, N8) is offered again; `GoalService.requireUnattachedTransaction`,
  `RecordedRows`, `BankFeedStore` and `PlanLinkRepository` treat it as owned; it is a named write in
  `MoneyMovementCoverageTest`.

## Reports (D11)

Computed on read. For a saving-up bill's fund:

- **Each set-aside is the bill's spending in its label month**, under the bill's category
  (uncategorised when it has none); the transfer stays a transfer elsewhere.
- **Each payment counts its `uncovered`**, in the month it is dated, taken off the row's own category
  lines in proportion. `covered` is stored at payment and labels never move, so an early or late
  payment, or a bank re-dating a leg, changes no earlier month (L2, N1).
- **Switching off rewrites nothing.** The fund's `held` at `savingUntil` is reported in that month as
  a negative line, *"Returned to savings · Car insurance"*.
- `kept` uses the same spending, so its identity holds. The server's check becomes two: the identity,
  and `Σ kept + Σ spread adjustments = the ledger's net movement` for the range. The CSV marks each
  adjusted figure *"includes saving for {bill}"*. Balances and net worth stay real.

Main example: Insurance $100 a month, January to June, nothing extra in June. March missed: March $0,
June $200. A fund's months sum to its payments once it is empty.

### The check-in surplus: understated, given these controls

`free(M) = left(M) + notInPlan(M) − unbudgeted − CHECK_IN debt payments` moves real money. It reads
no higher than without the switch **because**:

- `left` counts the committed share every month and `uncovered` in the due month, and `covered` is
  only money that is in the fund (D7, M3, M4).
- No link removes an outflow from `notInPlan` or `unbudgeted` (D9, for goals too); funds have no
  withdrawals and are outside `goalWithdrawals`.
- **Step 3 (D14):** the item is offered only while part of this month's share is still to set aside,
  at exactly that remainder, which `left` already counts as committed, so it is never surplus
  money. The answer carries no amount. An unanswered `save.*` item records nothing. At completion,
  under the bill's and the fund's locks, the remainder is recomputed and recorded only if still
  above zero (at the new remainder, never more), the key's `billId` must be one the step offered
  (`404` otherwise), and its `yyyy-mm` must be the month of the household's day at completion, or
  nothing is recorded and the step says *"Not set aside: the month changed."* Provenance
  `USER_LOGGED`, so it counts inside `max(planned, setAside)`, never on top.
- A fund is never a surplus target (D2).

A link made before 0.12.0 under the old rule can still hide a row from `notInPlan`; it is left alone
and listed as a known gap.

## Screens (web and phone, same change)

Every string under 90 characters. Phone: one column, the form as a sheet. Both viewports, dark mode,
tokens only.

**Bill form** (add and edit alike; shown only for D3's schedules):

```
 [x] Save up for it
     Into        Savings ▾          Already saved  $0.00
     $100 a month until Jun 15.
```

**Budget, Bills & income.** A **Saving up** card above *Not due this month*:

```
 Saving up
 Car insurance                    $100/mo   [Set aside]
 ███████░░░░░░  $300 of $600 · due Jun 15
 Home insurance                    $45/mo   ✓ Set aside
 ███░░░░░░░░░░  $135 of $540 · due Oct 1 · $45 behind
```

In the due month, also in **Still to pay**: *"From Savings · $600 saved · $100 counts this month"*.
Once paid, the card reads *"Paid · saving again from Jul"*.

**Set aside sheet:** Amount (the remainder, editable), From (no cards), Date (this month), and
*"Already moved it? Link it"*, which lists money-in rows in Savings only.

**Mark paid sheet:** Paid from preselects Savings; another non-card account shows
*"[x] Also move $600 from Savings"* (`covered`). If an unowned transfer from Savings to that
account of `covered` exists within 14 days (the bank's, or legs left by an un-pay), the line reads
*"[x] Link the bank's transfer from Savings"* instead, so no second move is recorded (M-B, as N8).

**Deleting the payment row** in Transactions, when it recorded a move: the confirmation says
*"This also removes the $600 move from Savings."* When it linked the bank's transfer
(`fundMoveRecorded: false`), one line instead: *"This unlinks the bank's transfer from Savings."*

**Home.** *Coming up*: *"Set aside $100 · Car insurance"* until done, and the due date as any bill.

**Check-in, step 3:** *"[ ] Car insurance · $100 · Checking → Savings"*, unticked.

**Reports:** the drill-down row reads *"Saved for Car insurance"*.

`VIEWER`: every figure, no Set aside, switch or Move.

## API (grows only)

| Method | Path | Body / notes | Roles |
|---|---|---|---|
| `POST` · `PATCH` | `/api/bills[/{id}]` | Optional `saveUp: {accountId, alreadySaved?}`; `PATCH` three-way (absent leaves it, `null` off) | `OWNER`, `MEMBER` |
| `GET` | `/api/bills?period=` | Each bill saving up adds `saveUp` (left out otherwise): `accountId`, `accountName`, `accountArchived`, `monthly`, `setAside`, `toSetAside`, `saved`, `target`, `dueOn`, `behind`, `paidThisCycle` | any member |
| `POST` | `/api/bills/{id}/set-asides` | `{date, amount, fromAccountId}` or `{date, transactionId}`; `201`. `409 bill-not-saving-up` | `OWNER`, `MEMBER` |
| `GET` | `/api/bills/{id}/set-asides` | Paginated, newest first | any member |
| `DELETE` | `/api/bills/{id}/set-asides/{setAsideId}` | `204`; removes what it recorded | `OWNER`, `MEMBER` |
| `PUT` | `/api/bills/{id}/occurrences/{date}` | `PAID` adds optional `moveFromSavings`. Absent: no move. Each occurrence (list, bill and write answers) adds `fundCovered`, `fundMoveTransactionId` and `fundMoveRecorded` (`true` recorded, so deleting the payment deletes it; `false` the bank's transfer linked, only unlinked), each left out with no fund or no move | `OWNER`, `MEMBER` |
| `POST` | `/api/bills/{id}/occurrences/{date}/move-from-savings` | The move, later: `{}` records it, `{transactionId}` links the bank's transfer (N8). `409` already moved, not paid, `bill-paid-from-savings` | `OWNER`, `MEMBER` |
| `GET` | `/api/bills?period=` · `/api/bills/{id}?period=` | A saving-up bill's date adds `bankTransferToLink: {transactionId, date, amount}` when its move back would link the bank's transfer rather than record one (N8), by the write's own query: a `PAID` date with nothing moved, by its payment's account, stored `fundCovered` and paid date; a `DUE` date, by the bill's paid-from account, what the fund would cover of the budgeted amount, and today. Left out when none, when the flag is off, and for a card or savings itself. A hint: the write checks again | any member |
| `PUT` | `/api/check-ins/{week}/answers/save.{billId}.{yyyy-mm}` | `{"choice": "SET_ASIDE" \| "LEAVE", "fromAccountId"}`; no amount | `OWNER`, `MEMBER` |

Money as strings. The role is checked before any lookup (`VIEWER` `403`), CSRF on the session
transport, identical under bearer (ADR-0018). Every id resolves through the caller's household, and
a `setAsideId` through the bill named in the path: another household's or another bill's is `404`.

**An older phone** decodes everything: `saveUp` is ignored, the summary's figures are the new ones,
the fund is not in its Goals list. Its edit leaves the switch alone, except that a schedule change
out of D3 is refused. Its Mark paid moves nothing back; its check-in never shows a `save.*` item, and
an unanswered one records nothing. The server upgrades first.

## Data model: V103 (additive, after #210's V102)

```sql
ALTER TABLE goals
    ADD COLUMN bill_id      uuid,
    ADD COLUMN saving_from  date,
    ADD COLUMN saving_until date,
    ADD CONSTRAINT fk_goals_bill FOREIGN KEY (bill_id, household_id)
        REFERENCES bills (id, household_id) ON DELETE CASCADE,
    ADD CONSTRAINT ck_goals_bill_fund CHECK ((bill_id IS NULL) = (saving_from IS NULL)),
    ADD CONSTRAINT ck_goals_saving_until CHECK (saving_until IS NULL
        OR (bill_id IS NOT NULL AND saving_until > saving_from)),
    ADD CONSTRAINT ck_goals_saving_months CHECK (extract(day FROM saving_from) = 1
        AND extract(day FROM saving_until) = 1);
CREATE UNIQUE INDEX ux_goals_open_fund ON goals (bill_id)
    WHERE bill_id IS NOT NULL AND saving_until IS NULL;
DROP INDEX ux_goals_household_name_unarchived;
CREATE UNIQUE INDEX ux_goals_household_name_unarchived
    ON goals (household_id, lower(name)) WHERE NOT archived AND bill_id IS NULL;

ALTER TABLE bill_occurrences
    ADD COLUMN fund_covered numeric(19,4),     -- what the fund paid, stored at payment (N1)
    ADD COLUMN fund_move_transaction_id uuid,  -- the move back's leg arriving in the paid-from account
    ADD COLUMN fund_move_recorded boolean NOT NULL DEFAULT false,  -- false: a bank transfer linked
    ADD CONSTRAINT ck_bill_occurrences_fund_covered CHECK (fund_covered IS NULL OR fund_covered >= 0),
    ADD CONSTRAINT fk_bill_occurrences_fund_move FOREIGN KEY (fund_move_transaction_id, household_id)
        REFERENCES transactions (id, household_id) ON DELETE SET NULL (fund_move_transaction_id);
CREATE UNIQUE INDEX ux_bill_occurrences_fund_move ON bill_occurrences (fund_move_transaction_id)
    WHERE fund_move_transaction_id IS NOT NULL;
```

- The fund's `target_amount` is `A` at switch-on, for its `CHECK`; figures read the bill.
- **Backfill: none.** No existing row gets a `bill_id`, a `fund_covered` or a move, so every figure, goal list and
  report is unchanged to the cent; the index swap keeps the same rows unique. Proved on the demo
  fixture data.

## Locks (L3)

Added to `money-flow.md`'s lock orders, in the same direction as a ledger edit (card → debts → row →
bill): **accounts in id order → transaction rows → bill → fund**. Set aside: the from and savings
accounts, the linked row, the bill, the fund. Mark paid with a move: the paid-from and savings
accounts, the rows it replaces, the bill, the fund. A ledger edit of a set-aside or move-back leg:
the row, the bill, the fund. A saving-up bill has no debt (D4), so no path takes a debt.

## Threat model

**Assets:** account balances, `left` and the check-in surplus (which moves money), ownership links.

| Attack | Control |
|---|---|
| IDOR on a bill, account, transaction, set-aside or another bill's fund | Household resolution (`404`); `setAsideId` through its bill; composite FKs |
| Reach the fund as a goal | The fund boundary: filtered lookups, package-private engine, `ArchitectureTest`, every path listed |
| `VIEWER` writes | `403` before lookup on every new write |
| Hide spending with a link | D9 in the shared engine: money in, to the account, unowned, at its amount |
| Inflate the surplus | The four controls above; step 3 at exactly the remainder, re-checked under lock |
| Fund money that is not there | `covered` ≤ money in; caps on *Already saved* and earmarks; current-month dates |
| Move back more than saved, or let it drift | `covered` stored at payment and moved exactly; labels fixed; payment amount frozen while moved |
| Double counting | Payment owned; transfers excluded; share in `bills` only; reopen in-month |
| Races | One lock order; `stale-version` |

## Test plan

- **`SaveUpPlanTest`** (pure): the example and every variant; properties: on track reads
  `⌈A ÷ N⌉` capped; `held` ≥ 0 unless a paid cycle's set-aside shrank; `covered` ≤ money in; at all times, after any
  sequence of set-asides, payments, edits and un-pays, `uncovered` ≥ 0, `covered` ≥ 0 and
  `fund_covered` ≤ `A`; `Σ saveUp` over a cycle ≥ `A − held` at its
  start.
- **`BillSaveUpIT`:** on, off, reopen in-month, caps; steps; D3–D5 refusals; M6 (schedule out of D3
  with and without `saveUp`, from an older-client body; a debt link both ways).
- **`BillSaveUpSummaryIT`:** January to June to the cent through the summary; switch-off (the current
  month still counts its share, a past month's summary unchanged, N2), retire, end, skip; funds outside
  `goalsSetAside` and `goalWithdrawals`.
- **`BillSetAsideIT`:** transfer recorded (balances asserted); earmark and *Already saved* capped;
  date rules; H1 refusals (money out, another account, owned row, a move-back leg, another amount);
  delete removes only what it recorded; a corrective set-aside after a short-funded payment counts
  toward the next cycle; a check-in earmark above the unclaimed balance records nothing.
- **`GoalLinkRuleIT`:** the same refusals for an ordinary goal; the #89 regression (a goal kept in
  no account links its *Into* withdrawal to the bank's deposit); an existing link survives upgrade.
- **`BillFundPaymentIT`:** paid from Savings; from Checking with the move (Checking net 0); move =
  the stored `covered` when June was not set aside; un-pay removes both; the payment's amount edited
  after the move `409 bill-fund-moved`; deleting or detaching the payment with a move removes the
  move and clears `fund_covered`; after payment, a date, amount or delete edit of a set-aside leg in
  Transactions and a bank *Same one* across a month boundary leave `covered` and the move unchanged;
  a deleted move back with the bank's transfer present offers the link, not a second move; un-pay,
  then re-pay with the move ticked, links the left-behind transfer and records no second one; a
  payment edited from $600 to $550 with no move sets `fund_covered` to $550 and `left` does not
  rise; Mark paid after a paid cycle's set-aside was removed succeeds with `covered` 0; a card
  gets no move; `bill-paid-from-savings`.
- **`BillFundIsolationIT`:** every goal-id path in [The fund boundary](#the-fund-boundary) `404`s or
  leaves the fund out; every transaction-keyed path still sees it; the chip names the bill; the move
  back is refused by each owner check.
- **`SaveUpReportsIT`:** the spread, early and late payments, switch-off return; both `kept` checks;
  CSV marks; balances and net worth unchanged.
- **`CheckInSaveUpIT`:** an excess set-aside plus a surplus in one completion never exceeds `free`; a
  share set aside from Budget is not offered again; a second week offers only the remainder; an older
  client completing records nothing for `save.*`; a foreign `billId` `404`; the month boundary.
- **Security:** `VIEWER` `403` on every new write; cross-household `404` for `accountId`,
  `fromAccountId`, `transactionId` and `setAsideId` (including another bill's); CSRF `403` with no
  token; bearer-token runs.
- **`MoneyMovementMatrixIT` rows** with every consumer and undo: set aside from Checking; set aside
  linked; paid from Savings; paid from Checking with the move; a Savings bank row matched by
  statement name; check-in set-aside. **`MoneyMovementCoverageTest`** names the new writes.
- **`SaveUpUpgradeIT`:** V103 on the demo fixture, everything unchanged to the cent.
- **Web and phone:** form, card, sheets, older-response decoding; `tools/ui-check.sh` in both
  viewports and dark mode.

## As built (0.12.0, server only)

Built on `claude/save-up-bills`, all of it behind `budgetowl.save-up.enabled` (default false).
While it is off, `saveUp` on a bill is `400 validation-failed`, reason `save-up-unavailable`, no
fund can exist, and so no other path here is reachable; `GET /api/bills` sends
`saveUpOffered: true` only when it is on, and the clients are to show the switch only then.

- **V103** exactly as [Data model](#data-model-v103-additive-after-210s-v102), plus
  `ix_goals_bill_id` for the foreign key. No row changes (`SaveUpUpgradeIT`, demo household from
  V102). `SchemaMigrationIT` and `migration-versions.txt` list it.
- **The figures.** `SaveUpPlan` (pure) is the formula in [How it counts](#how-it-counts), clamps
  included; `SaveUpPlanTest` runs the worked example and every variant to the cent, the rounding
  case and a property test. `BillInputs.funds` carries the fund that counts in the month (N2), so
  the summary, the Bills list, `breakdown.bills.items` and the Planner read one computation.
  `BillsForPeriod.total` counts `saveUp(b, P)` in place of the occurrences; `outstanding` counts
  what is left to set aside, plus `uncovered` while the payment is due.
- **The fund boundary.** `GoalRepository` filters `billId is null` everywhere
  (`findByIdAndHouseholdIdAndBillIdIsNull`, the list, the cap, `findAllForHousehold`);
  `goalWithdrawals` and the check-in's goal lookup too. Funds are read only by
  `BillFundRepository` through `goal.service.BillFunds`, whose engine calls are package-private in
  `GoalService`. `BillFundBoundaryArchitectureTest` holds both rules, with its allow-list
  (`CheckInLedgerRepository.goalNames`, `GoalContributionRepository.findFunding` and `.isFund`,
  `BillRepository.isSavingUp`). The ledger shows a fund's set-aside as `savedFor` (bill id, name),
  never as a goal chip. A fund's set-aside keeps its label month when its transfer is edited or the
  bank re-dates it (`followKeepingLabel`, `redateKeepingLabel`).
- **The link rule (D9), live for every goal now:** `GoalService.requireLinkRule` on new links, and
  again, exactly once, on any amount or sign change of a linked contribution, whether or not the
  `PATCH` also resends the `transactionId` it already links (N1, and the review of 843b446d, L1);
  `400 validation-failed`, reason `link-is-spending`. #89's deposit link for a goal kept in no
  account still works. The clients word the reason (below).
- **Writes.** The switch on `POST`/`PATCH /api/bills` (`saveUp`, three-way on `PATCH`), D3–D5,
  M6 (`409 save-up-schedule` unless the same edit sends `saveUp: null`), retire closes, off from
  next month, on again in the month reopens (D12), caps (`409 save-up-limit`), steps written on
  switch-on and on an amount or schedule edit. Set-asides (`POST/GET/DELETE
  /api/bills/{id}/set-asides`): a transfer, an earmark capped at the unclaimed balance (M4, N6), or
  a link (bank lag of 7 days). `fund_covered` is stored on every path that saves a paid bill date
  (`BillService` saves through one hook). `moveFromSavings` on the occurrence `PUT` and `POST
  .../move-from-savings` link the bank's unowned transfer of `covered` within 14 days when there is
  one, else record one (N8); never for a card, `409 bill-paid-from-savings`. Un-pay (`DUE`,
  `SKIPPED`, forget, detach, deleting the payment row, undoing the import that matched it) removes
  the move it recorded, through the transfer service, with the move's accounts locked before the
  bill. An import's undo reads the moves of the dates it matched as values before its locks and
  again under the bills' locks, and stops with `409 stale-version` on any difference (N2; read past
  the persistence context, L2). D13: `409
  bill-fund-moved`. The move's legs are owned (M2): `RecordedTransactionGuard` and
  `TransferService` refuses an amount or date edit and a split (a leg is never paired again: it is
  already half of a transfer). A debt link to a saving-up bill is `409
  save-up-pays-a-debt` from the debt side too, both under the bill's lock.
- **Tests.** `BillSaveUpIT` (the worked example on a settable clock, `left` asserted every month;
  refusals; set-asides with both balances; Also move and un-pay; D13; the fund on every goal path;
  the link rule; `VIEWER`, CSRF, bearer). ITs compile here and run in CI (no Docker locally).

**The flag is a kill switch** (the review of 93a31058, L1). Off, switching a bill on, Set aside,
Also move from Savings and Move later are refused (`save-up-unavailable`), and so is the check-in's
Set aside (it records nothing). What is already there keeps working, on purpose: a fund switched on
while the flag was on keeps counting its share in the summary (which reads low, never high), and
un-paying, removing a set-aside and switching it off stay open, so nothing is stranded.

**Deleting a move back from savings is refused** (`409 transaction-recorded-by-bill`, reason
`bill-fund-move`, M2, N3): undo the payment instead, which takes the move with it. So are splitting
it and editing its amount or date. An import's undo that reaches a bank transfer linked as a move
stops with the same refusal, rather than unlinking it, which would offer again a move the person
already made. An account a fund is kept in cannot change currency (`409
account-saves-for-a-bill`); the currency change locks the account before it looks for a fund, and
switching a bill on locks its savings account before the bill, so the two serialise (L3). Both
guards read "this month" on the server's clock, as the fund does.
Deleting the account a fund is kept in, while the fund is open or still counts this month, is `409
account-saves-for-a-bill`. A debt link to a bill whose fund still counts this month is `409
save-up-pays-a-debt`, switched off this month included (L6).

**Refusal reasons the clients word** (`error.validation-failed.<reason>`, under `params.reason`):
`link-is-spending`, `link-amount` (a linked withdrawal is its row's amount, M1), `save-up-schedule`,
`save-up-account`, `more-than-unclaimed`, `set-aside-month`, `not-the-move`, `save-up-unavailable`;
and the codes `save-up-schedule`, `save-up-pays-a-debt`, `save-up-limit`, `bill-not-saving-up`,
`bill-paid-from-savings`, `bill-fund-moved`, `account-saves-for-a-bill`.

**The check-in item (D14), as built.** V104 widens `check_in_answers` for `item_kind = SAVE_UP`
(`SET_ASIDE` with the from-account, or `LEAVE`; the bill and the first of the month as its
subject; `amount` written only by completion). The Bills step carries `saveUps` lines
(`save.<billId>.<yyyy-mm>`, the remainder, the savings account, a suggested from-account: the
bill's Paid from when it is not a card or the savings account), **apart from `items`**, so a phone
a release behind never sees one; they are never questions and not in the basis. The answer `PUT`
takes `fromAccountId` (or `accountId`) and no amount. Completion locks the from and savings
accounts with the week's other accounts, then, after the debts, the bill and its fund; recomputes
the remainder; and records it only if still above zero, only when the household's day is still in
the item's month, and an earmark only within the unclaimed balance. The completed week reports
each in `savedUp` (`recorded`, or `notSetAside`: `MONTH_CHANGED`, "Not set aside: the month
changed.", or `NOTHING_LEFT`), apart from `outcome`. `CheckInSaveUpIT`, including N6: a week-34
draft read in September offers September's item and the same charges, and no item names a September
date.

**Reports (D11), as built.** `BillSaveUpService.spreadIn` and `ReportService`: set-asides by label
month under the bill's category (uncategorised without one), each payment's stored
`fund_covered` off the payment row's category in the row's month, and a switched-off fund's
remaining set-aside money (what it held, less its *Already saved*, at least 0) as a negative line in
its last month. Base currency only, never under a tag filter. The ledger's identity is checked,
then `kept + spread = net`. Months carry `savingFor`; the income-and-spending CSV gains a `note`
column, *"includes saving for Car insurance"*, only when some month has one. What a fund covered of
a split payment row comes off each of its category lines in proportion, the last line taking the
rounding (N5). `SaveUpSpreadTest`, `SaveUpReportsIT`.

### As built: the clients (`claude/save-up-clients`)

Web and phone in the same change, both behind the server's `saveUpOffered`: an older server sends
no save-up field and both clients read exactly as before (tested on each).

- **Bill form / sheet.** *Save up for it* and *Into* (open accounts in the base currency, never a
  card) show only when `saveUpOffered` is true (or the bill already saves up), the schedule is
  `EVERY_N_MONTHS`, `YEARLY` or a dated `ONE_TIME`, and the bill pays no debt; the debt box steps
  aside while it is on. *Already saved* on switch-on; while saving, one line *"$100 a month until
  Jun 15."*; switched off, *"$300 stays in Savings."* `PATCH` sends `saveUp` only when it changed,
  and `null` when it is switched off **or the schedule leaves D3 in the same edit** (M6). A bill
  saving into an account no longer offered (archived) keeps it, named *"Savings (archived)"* on the
  phone, so an edit that does not touch *Into* saves without choosing again and sends no `saveUp`.
- **Budget, Bills & income.** A *Saving up* card lists each saving bill **once** (it leaves *Not due
  this month*), with More: *"Saving $100/mo · $300 of $600"*, *"Due Jun 15"*, a *"$45 behind"*
  chip when `behind` > 0, **Set aside** while `toSetAside` > 0 and the switch is on, and a *Set
  aside* chip once it is moved. Once paid: *"Paid · saving again from July"*. `VIEWER`: no Set
  aside, and no Move or Link on a paid row.
- **Set aside.** Amount (`toSetAside`, editable, above zero), From (no cards; the savings account
  itself makes an earmark), Date (this month, no later than today); or *Already moved it? Link it*,
  listing money-in rows (above zero) in the savings account from 7 days before the 1st to today
  that nothing else has taken. The amount, date and From are filled in **once**: a list read again
  while it is open changes none of them, and what is sent is exactly what From shows. An account
  gone from the list meanwhile empties From, so it is asked again rather than sent unseen.
- **Mark paid.** A saving bill always opens the sheet. Recording from another non-card account shows
  *"Also move $X from Savings"*, ticked, at exactly `covered`, sent as `moveFromSavings: true`. A
  paid row with `fundCovered` > 0, no `fundMoveTransactionId`, paid from another non-card account,
  offers **Move $X from Savings** (`POST .../move-from-savings`).
- **The bank's transfer (N8), web and phone.** When the date carries `bankTransferToLink` and the
  sheet still pays from the bill's own Paid from, with `covered` equal to the transfer's amount, the
  line reads *"Link the bank's transfer from Savings"*, ticked, and is sent the same way
  (`moveFromSavings: true`); otherwise *Also move*. On a paid row the action reads **Link the bank's
  transfer**, and sends that `transactionId` (without the hint, `{}` as before), so a transfer gone
  since the read is refused (`not-the-move`, its existing words) rather than a second move
  recorded. Done: *"Linked the bank's transfer from savings."*
- **Ledger.** `savedFor` is the chip *"Saved for Car insurance"*; such a row is never offered to a
  bill, goal or debt link. Deleting a row that pays a bill reads the bill's month and, when its
  occurrence has a move, the confirmation leads with one line. The month is read, retired bills
  included, only when the bills already read show the server offers saving up or that bill saves
  up, so a server a release behind is asked nothing more; the confirmation opens at once and the
  line fills in when it answers (on the phone, within 2 seconds, else not at all): *"This also removes the $600 move
  from Savings."* when `fundMoveRecorded` is `true` or absent (a server a release behind), *"This
  unlinks the bank's transfer from Savings."* when `false`, on both clients. No move, no line.
- **The link rule.** `link-is-spending` reads *"That's spending, not money saved. Pick a transfer
  into savings."* on both clients; so do the save-up refusals (`save-up-schedule`,
  `save-up-pays-a-debt`, `save-up-unavailable`, `save-up-account`, `more-than-unclaimed`,
  `set-aside-month`, `not-the-move`, `save-up-limit`, `bill-fund-moved`, `bill-paid-from-savings`).
  No client has a goal picker that links by `transactionId`, so the only new picker (Link it) lists
  money in alone.
- **Tests.** Web: `save-up.spec.ts`, the page's `#212` block (the bank's transfer to link, on Mark
  paid and a paid row, present and absent, matching and not), the ledger chip, the delete line
  (`fundMoveRecorded` true, false, absent) and the error words. Phone: `save_up_test.dart` (the
  bank's transfer on Mark paid present, absent, another account, another amount; a paid row's Link
  and Move with their bodies, and the `not-the-move` refusal), `save_up_delete_test.dart` (the
  delete line with `fundMoveRecorded` true, false, absent with a move, and no move) and goldens.
  The review of the clients' Lows added, on both: zero refused in Set aside and never offered by
  Link it, From kept through a re-read and asked again when its account leaves, a `VIEWER` with no
  Move or Link on a paid row, and the delete read (retired bills included; none for a server that
  offers no saving up); on the phone also the archived *Into* kept on edit, and the confirmation
  opening at once and filling in, or not after 2 seconds. Goldens
  `bills-saving-up*`, `bills-set-aside`, `bills-mark-paid-move`, `bills-mark-paid-link`,
  `bills-paid-link`, `bills-save-up-switch`. `tools/ui/specs/app/save-up-bills.spec.ts` in
  both viewports and themes, with the due month and the bank's transfer as the mock's `saveUp:
  'due' | 'paid'` and `saveUpBankTransfer` (`DEMO_SAVE_UP_DUE`); the guide is `userguide/features/save-up-for-a-bill.md`.

**Not built yet** (before the flag is turned on):

- Clients: Home's *Coming up* line *"Set aside $100 · Car insurance"*, the check-in's step-3 line
  (`saveUps`, `savedUp`), and the Reports *"Saved for …"* drill-down; the CHANGELOG line.
- `MoneyMovementMatrixIT` rows for the six movements: not written, because each row states every
  consumer's figure and none of them can be run here (no Docker); `BillSaveUpIT`,
  `BillFundPaymentIT` and `CheckInSaveUpIT` assert both balances and the undo of each movement.

## Out of scope and known gaps

Automatic set-asides (ADR-0032); pairing a synced transfer without asking; taking money out of a
fund; another currency; the switch in a Planner scenario. Links made before 0.12.0 are not
re-checked.
