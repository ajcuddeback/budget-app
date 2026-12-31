# Feature: Saving up for a bill

- **Issue:** #212, for 0.12.0
- **Status:** Designed, not built. The owner's decisions are fixed (below), and D6, D10 and D11
  were confirmed by the owner on 2026-12-31. ADR-0093 records the core decision.
- **Depends on:** bills & income, goals, the weekly check-in, reporting. Builds on #210's *Every few
  months* schedule (`EVERY_N_MONTHS`, `everyMonths` 2–11, migration V102).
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
4. Simple, short copy, works by hand, one place per action.

## Decisions

Each is a decision, with the alternative it rejects.

| # | Decision | Rejected |
|---|---|---|
| D1 | **The fund is a `goals` row with `bill_id` set.** It reuses contributions, set-aside transfers, ownership, undo, locking, `saved` and the effective-dated steps. | A second savings mechanism on bills: two engines for one idea, and every goal fix done twice. |
| D2 | **The fund is not in Goals.** Every goal read filters `bill_id IS NULL`: the list, the cap, name uniqueness, the goals term, goal withdrawals, Home's Goals card, the check-in's surplus targets. `/api/goals/{fundId}` is `404`. | Show it in Goals, read-only: two places showing one thing, and Goals' Archive, Plan and Withdraw would either break the link or need refusing one by one. |
| D3 | **Only bills paid every 2 months or more save up:** `EVERY_N_MONTHS`, `YEARLY`, and `ONE_TIME` with a date. Others: `400 validation-failed`, reason `save-up-schedule`; the clients hide the switch. | Weekly, fortnightly, monthly: the share is the bill. Irregular: no next date to save for. |
| D4 | **Not on a bill that pays a debt** (`409 save-up-pays-a-debt`). | Mixing with `debtMinimumsNotInBills` and the moved-bill rule for no known use. |
| D5 | **The savings account** is one of the household's, base currency, not archived, not a card (`400`, reason `save-up-account`). | A card: money cannot be saved on one. |
| D6 | **The share is committed** (owner, 2026-12-31). A month counts `max(planned, set aside)` whether or not money was moved, the goals rule. | Count only what was moved: `left` would rise exactly when nothing was set aside. |
| D7 | **The payment draws from the fund, derived, never stored.** A paid or due occurrence takes what the fund holds for it; nothing writes a negative contribution. | A stored withdrawal per payment: a second copy of the payment that every edit, link and undo must follow (ADR-0086's lesson), and one that `goalWithdrawals` would count. |
| D8 | **What the fund cannot cover counts in the due month** (`uncovered`). | Let the fund go short silently: `left` would read high. |
| D9 | **A set-aside always records or links** a movement: `fromAccountId` (transfer, or an earmark when it is the savings account itself) or `transactionId`. No bare record. | Bare set-asides: the fund drifts from the account, the #115 defect. |
| D10 | **Paid from another account:** the fund still pays, and *Also move from Savings* starts ticked (owner, 2026-12-31), moving the money back in the same save. | Count the full amount that month: the crater returns and the saved money is stranded. |
| D11 | **Reports spread by what was set aside** (owner, 2026-12-31): each set-aside is the bill's spending in its month; a payment counts only what the fund did not cover. | Spread evenly by the share: shows spending in months nothing was saved, and the payment month must be rewritten when the amount differs. |
| D12 | **Switching off applies from next month.** The money stays in savings; nothing moves. | From this month: this month's figure would change after the fact. |

## How it counts

Notation as in the glossary's **Left over**. For one saving-up bill `b`, fund `f`, month `P`:

- **The cycle** of `P` is the months from the later of `f.savingFrom` and the month after the
  previous occurrence's due month, to `D`, the due month of `b`'s first occurrence due in or after
  `P`. `A` is that occurrence's amount: `actualAmount` if paid, `expectedAmount` if due, `0` if
  skipped. Occurrences belong to a cycle by **due month**, not by payment date.
- `step(P)`: the fund's effective-dated monthly amount (goal steps), written only when a person
  acts (below).

```
held(P)      = f.startingAmount + Σ set-asides dated before P
             − Σ draw(o) over occurrences o of b due in [savingFrom, P)      -- before P, by due month
need(P)      = max(0, A − held(P))
planned(P)   = min(step(P), need(P))                       -- never more than the cycle still needs
setAside(P)  = Σ set-asides labelled P
uncovered(P) = max(0, A − held(P) − max(planned(P), setAside(P)))   when P = D, else 0
saveUp(b, P) = max(planned(P), setAside(P)) + uncovered(P)
draw(o)      = A − uncovered(D)                                       -- what the fund paid
```

Rounded at the currency's minor unit, up, as `requiredMonthly` is (`goals.md`). The cap in
`planned` absorbs the rounding: $500 over 6 months is $83.34 five times and $83.30 in the due month.

### The `left` formula, term by term

```
left = income − bills − envelopesAllocated − debtMinimumsNotInBills − debtPlanExtra − plannedExtras
     − goalsSetAside − overPlan − notInPlan − movedToInvestments
```

| Term | Change |
|---|---|
| `income` | none |
| `bills` | A saving-up bill counts `saveUp(b, P)` in **every month of its cycles**, in place of its occurrences' amounts. Every other bill: unchanged. For `P` on or after `savingUntil` the bill counts its occurrences again. |
| `envelopesAllocated`, `overPlan` | none |
| `debtMinimumsNotInBills`, `debtPlanExtra`, `plannedExtras` | none (D4: no saving-up bill pays a debt) |
| `goalsSetAside` | Funds are excluded (`bill_id IS NULL`). Their share is in `bills`, once. |
| `notInPlan` | No rule changes. The payment is owned by its occurrence, so it is not unplanned; a set-aside and a move back are transfers. `goalWithdrawals` excludes funds, and a fund has no stored withdrawal anyway (D7), so nothing offsets other spending. |
| `movedToInvestments` | none |

`committed` takes the same `bills` change. `breakdown.bills.items` lists the bill at `saveUp(b, P)`;
a month where it is zero lists it as `NOTHING_THIS_MONTH`.

### Worked example

$600 every 6 months, due 15 June, switched on in January with nothing saved, so `step` = $100 from
January. Income $4,000; other bills $1,500; nothing else. Set aside from Checking to Savings on the
1st; paid from Savings on 15 June.

| Month | Income | Other bills | Car insurance in `bills` | Set aside | Saved, month end | `goalsSetAside` | `notInPlan` | `left` |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Jan | 4,000 | 1,500 | 100 | 100 | 100 | 0 | 0 | **2,400** |
| Feb | 4,000 | 1,500 | 100 | 100 | 200 | 0 | 0 | **2,400** |
| Mar | 4,000 | 1,500 | 100 | 100 | 300 | 0 | 0 | **2,400** |
| Apr | 4,000 | 1,500 | 100 | 100 | 400 | 0 | 0 | **2,400** |
| May | 4,000 | 1,500 | 100 | 100 | 500 | 0 | 0 | **2,400** |
| Jun | 4,000 | 1,500 | 100 | 100 | 0 (paid 600) | 0 | 0 | **2,400** |

June: `held` 500, `A` 600, `need` 100, `planned` min(100, 100) = 100, `setAside` 100, `uncovered`
max(0, 600 − 500 − 100) = 0, so `saveUp` = 100 and `draw` = 600. The $600 row in Savings is owned
by the occurrence, so `notInPlan` is 0; the set-asides are transfers.

**Today, for comparison.** Bill alone: Jan–May 2,500, June **1,900**. Bill plus a $100 goal: Jan–May
2,400, June **1,800** (`bills` 2,100, goal max(100, 100 − 600) = 100, `notInPlan` max(0, 0 − 600) = 0).

**Variants** (same household; only the changed months shown):

| Case | What changes | `left` |
|---|---|---|
| March not set aside | March still counts 100 (D6). June: `held` 400, `uncovered` 100, `saveUp` 200, `draw` 500 | Mar 2,400 · Jun **2,300** |
| New premium, paid $660 | June: `A` 660, `need` 160, `planned` 100, `uncovered` 60, `saveUp` 160 | Jun **2,340** |
| Premium known in April (terms change) | Steps rewritten: Apr–Jun ⌈(660 − 300) ÷ 3⌉ = 120 | Apr–Jun **2,380** |
| Switched on in April, nothing saved | Steps: Apr–Jun ⌈600 ÷ 3⌉ = 200; from July 100 | Apr–Jun **2,300** |
| Switched on in April, *Already saved* $300 | Steps: Apr–Jun 100. The $300 is in no month (goals rule) | Apr–Jun **2,400** |
| Overfunded: $150 set aside in May | May counts 150. June: `held` 550, `need` 50, `planned` 50 | May 2,350 · Jun **2,450** |
| Paid early, 20 May | Nothing changes: the occurrence is June's | as the main table |
| Paid late, 3 July | June counts 100 with the occurrence due; July is the next cycle's first month | as the main table |
| Paid from Checking, moved back | Same figures. Ledger: Checking −600, then +600 from Savings | as the main table |
| Skipped | `A` = 0: June's `need` is 0, and the $500 held carries into the next cycle | Jun 2,500 if nothing set aside |

A month not set aside counts twice: once as committed and again when the payment needs it. That
reads low, never high (D6).

## Moving money (rule 13)

| Action | Records | Owned by | Undo |
|---|---|---|---|
| **Set aside** $100 from Checking | a transfer Checking → Savings, and a contribution linked to its arriving leg (`recorded_transaction`) | the contribution | deleting either deletes both (`money-flow.md`) |
| **Set aside** from Savings itself | the contribution alone (an earmark: the money is already there) | — | deletes the contribution |
| **Set aside**, linking a transfer the bank brought | the contribution, linked (`transactionId`) | not owned | deletes the contribution; the transfer stays |
| **Mark paid** from Savings | the spending row in Savings (existing Paid from) | the occurrence | existing un-pay; the draw is derived, so nothing else |
| **Mark paid** from Checking, *Also move from Savings* (ticked by default) | the spending row in Checking, and a transfer Savings → Checking of `draw(o)` | the occurrence (`fund_move_transaction_id`) | un-pay removes both |
| A bank row linked or matched to the bill | nothing new; the draw is derived | not owned | detach, as today |
| **Switch off** | nothing (D12) | — | switch on again: a new fund |

- **The draw moves no money.** It is the plan saying which savings paid the bill. The money moved
  when the person set it aside, and moves again when they pay or move it back. Each is a ledger row.
- **Paid from another account, not moved back.** An older client, an automatic match, or the tick
  off: the fund still pays (D10), Savings keeps the money, and the paid row on Budget offers
  **Move $600 from Savings** until it is moved or the next cycle starts. One place, no Needs you.
- **A set-aside from the check-in** is recorded at completion through the same service, with
  provenance `USER_LOGGED`. It is the share, not a surplus: `CHECK_IN` would count on top of the
  plan and lower `left` twice.
- **Dates and edits** follow goal contributions: no later than tomorrow; a back-dated or removed
  set-aside moves `held` for the months after it, as editing any past contribution does today.

### When steps are written

No job writes anything (ADR-0032). Steps are written only in the same save as a person's edit, from
the current month forwards, replacing later steps (the goals rule):

| Edit | Steps |
|---|---|
| Switch on | from this month: `⌈max(0, A − alreadySaved) ÷ months to D⌉`; from the month after `D`: `⌈A ÷ cycle months⌉` (not for one-time) |
| Amount (terms change), schedule, or *Already saved* | the same two, recomputed from `held` now |
| Payment, set-aside, skip | none: `held`, `need` and `uncovered` follow |

Switching on in the due month with nothing saved gives a step of `A`: that month counts the bill in
full, as today, and saving starts with the next one.

### Edge cases

- **Turning it off.** `savingUntil` = next month; the fund is archived. Months before it keep their
  figures; from it, the bill counts its occurrences in full. Confirm: *"Your $300 stays in Savings.
  June counts the full $600."*
- **Retire.** The fund closes in the same transaction; a retired bill counts nothing, as today.
  **Restore** does not reopen it.
- **End date.** No cycle after the last occurrence, so nothing counts. Money left over shows on the
  bill: *"$20 left over in Savings"*.
- **Delete the bill.** The fund and its contributions go (`ON DELETE CASCADE`); the transfers stay
  in the ledger, as deleting a goal leaves them.
- **The savings account archived or deleted.** The fund keeps counting; Set aside asks for another
  account, as Mark paid does for an archived Paid from.
- **Currency.** Base currency only, like every term of `left`. The bill and both accounts are in it.
- **Two bills, one savings account.** Allowed: each fund is its own figure.
- **Taking money out of the fund** without paying the bill is not offered. A transfer out of Savings
  is an ordinary transfer and changes no plan figure (known gap).
- **The Planner** computes `saveUp` from `PlanInputs` like any term; a scenario's amount edit moves
  only `uncovered`, since it writes no steps. Toggling the switch is not a scenario change.

## Reports (D11)

Computed on read, like every report. For a saving-up bill's fund:

- **Each set-aside is the bill's spending in its month**, under the bill's category (uncategorised
  when it has none). The transfer stays a transfer in every other figure.
- **Each payment counts only what the fund did not cover**: `A − covered`, where `covered` is the
  smaller of `A` and the set-asides already reported towards it (earlier cycles' leftover included,
  starting amount not). It is taken off the payment row's own category lines, in proportion.
- **A closed fund's set-asides after its last payment are savings again**: not spending.
- `kept` uses the same spending, so `kept = income − spending + uncategorisedIn − uncategorisedOut`
  still holds. **Account balances and net worth are real**: the payment lowers them on its date.

The main example reports Insurance $100 a month, January to June, and $0 extra in June. With March
missed, March is $0 and June $200 (set aside $100, uncovered $100): Budget said the same in June. A
fund's months add up to its payments exactly once it is empty; while it holds money, Reports have
counted that money as spent. The drill-down says so on the bill's row: *"Saved for Car insurance"*.

### The check-in surplus can only be understated

The surplus moves real money, so its inputs must never read high. `free(M) = left(M) + notInPlan(M)
− unbudgeted − CHECK_IN debt payments`:

- `left` counts the share every month even when nothing was moved, and `uncovered` in the due month.
- Nothing raises `notInPlan`'s offset: a fund has no withdrawal (D7) and is outside `goalWithdrawals`.
- `unbudgeted` leaves out the set-aside and move-back transfers and the owned payment, the same rule
  `notInPlan` uses, so both sides stay one sum.
- A fund is never a surplus target (D2), and a check-in set-aside is `USER_LOGGED`.

The only way `left` rises over today's is the due month losing the full amount, and that money was
counted in the months it was saved.

## Screens (web and phone, same change)

Copy is short; every string under 90 characters. The phone uses the same layout in one column, the
form as a sheet. Dark mode and both viewports from tokens.

**Bill form** (add and edit: the same fields, in the same place):

```
 Car insurance
 Amount        $600.00
 Repeats       Every few months · 6 · next Jun 15, 2027
 Paid from     Everyday Checking ▾
 [x] Save up for it
     Into        Savings ▾          Already saved  $0.00
     $100 a month until Jun 15.
```

Shown only for D3's schedules. The one line under it is the computed step, live.

**Budget, Bills & income tab.** A **Saving up** card in the right column, above *Not due this month*:

```
 Saving up
 Car insurance                    $100/mo   [Set aside]
 ███████░░░░░░  $300 of $600 · due Jun 15
 Home insurance                    $45/mo   ✓ Set aside
 ███░░░░░░░░░░  $135 of $540 · due Oct 1 · $45 behind
```

The figure is this month's `saveUp` (with `uncovered` it reads *"$200 this month"*). *Behind* is
the earlier months of this cycle whose share was not set aside. In the due month the bill is also
in **Still to pay**:

```
 15 JUN   Car insurance                         $600.00   [Mark paid]
          From Savings · $600 saved · $100 counts this month
```

**Set aside sheet:**

```
 Set aside for Car insurance
 Amount   $100.00
 From     Everyday Checking ▾        Into Savings
 Date     Mar 1
 [Set aside]        Already moved it? Link the transfer
```

**Mark paid sheet**, Paid from preselects the savings account. Changed to another account:

```
 Paid from  Everyday Checking ▾
 [x] Also move $600 from Savings
```

**Still free / What's left breakdown:** the Bills line lists *"Car insurance · saving  $100"*.

**Home.** *Coming up* lists *"Set aside $100 · Car insurance"* with **Set aside** until this
month's share is set aside, and the due date as any bill: *"Jun 15 · Car insurance · from Savings"*.

**Weekly check-in, step 3 (Bills).** A short list under the table, ticked by default, recorded on
completion:

```
 Set aside this month
 [x] Car insurance        $100   Checking → Savings
```

**Reports.** No new control. The category's months show the spread; the bill's drill-down row
reads *"Saved for Car insurance"*, and the payment row *"$600 paid · $600 from savings"*.

`VIEWER`: every figure, no Set aside, no switch, no Move.

## API (grows only)

| Method | Path | Body / notes | Roles |
|---|---|---|---|
| `POST` · `PATCH` | `/api/bills[/{id}]` | Optional `saveUp: {accountId, alreadySaved?}`. `PATCH` is three-way: absent leaves it, `null` switches off, an object switches on or changes it | `OWNER`, `MEMBER` |
| `GET` | `/api/bills?period=` | Each bill adds `saveUp` or `null`: `accountId`, `accountName`, `accountArchived`, `monthly` (`saveUp(b, P)`), `setAside`, `saved` (`held + setAside`), `target` (`A`), `dueOn`, `behind`, `leftOver` | any member |
| `POST` | `/api/bills/{id}/set-asides` | `{date, amount, fromAccountId \| transactionId, note?, today?}`, `201` + `Location`. `409 bill-not-saving-up` | `OWNER`, `MEMBER` |
| `GET` | `/api/bills/{id}/set-asides` | Paginated, newest first | any member |
| `DELETE` | `/api/bills/{id}/set-asides/{setAsideId}` | `204`; removes what it recorded | `OWNER`, `MEMBER` |
| `PUT` | `/api/bills/{id}/occurrences/{date}` | `PAID` adds optional `moveFromSavings` (boolean). Absent: no move | `OWNER`, `MEMBER` |
| `POST` | `/api/bills/{id}/occurrences/{date}/move-from-savings` | Records the move later; `409` when already moved or not paid | `OWNER`, `MEMBER` |
| `PUT` | `/api/check-ins/{week}/answers/save.{billId}.{yyyy-mm}` | A new item key in step 3: `{"choice": "SET_ASIDE" \| "LEAVE", "amount", "fromAccountId"}`, recorded on completion | `OWNER`, `MEMBER` |
| `GET` | `/api/periods/{P}/summary` | No new field: `bills`, `committed`, `left` change as above | any member |

Money as strings; a JSON number is `400`. The role is checked before any lookup (`VIEWER` `403`, not
`404`). The fund's id is never a request field.

**An older phone** decodes every response: `saveUp` is ignored, the summary's figures are the new
ones, the bill's row in the breakdown is an ordinary item, and the fund is not in its Goals list.
Its bill edit sends no `saveUp` and leaves the switch alone. Its Mark paid draws from the fund and
moves nothing back; the web or a new phone offers the move. It cannot set aside; the share still
counts. The server upgrades first; a new phone relies on `saveUp` only from 0.12.0.

## Data model: V103 (additive)

```sql
ALTER TABLE goals
    ADD COLUMN bill_id      uuid,
    ADD COLUMN saving_from  date,     -- first month the fund counts
    ADD COLUMN saving_until date,     -- first month it no longer counts; null while on
    ADD CONSTRAINT fk_goals_bill FOREIGN KEY (bill_id, household_id)
        REFERENCES bills (id, household_id) ON DELETE CASCADE,
    ADD CONSTRAINT ck_goals_bill_fund CHECK ((bill_id IS NULL) = (saving_from IS NULL)),
    ADD CONSTRAINT ck_goals_saving_until CHECK (saving_until IS NULL
        OR (bill_id IS NOT NULL AND saving_until > saving_from)),
    ADD CONSTRAINT ck_goals_saving_months CHECK (extract(day FROM saving_from) = 1
        AND extract(day FROM saving_until) = 1);
CREATE UNIQUE INDEX ux_goals_open_fund ON goals (bill_id)
    WHERE bill_id IS NOT NULL AND saving_until IS NULL;
-- A fund takes its bill's name; names stay unique among the household's own goals only.
DROP INDEX ux_goals_household_name_unarchived;
CREATE UNIQUE INDEX ux_goals_household_name_unarchived
    ON goals (household_id, lower(name)) WHERE NOT archived AND bill_id IS NULL;

ALTER TABLE bill_occurrences
    ADD COLUMN fund_move_transaction_id uuid,
    ADD CONSTRAINT fk_bill_occurrences_fund_move FOREIGN KEY (fund_move_transaction_id, household_id)
        REFERENCES transactions (id, household_id) ON DELETE SET NULL (fund_move_transaction_id);
CREATE UNIQUE INDEX ux_bill_occurrences_fund_move ON bill_occurrences (fund_move_transaction_id)
    WHERE fund_move_transaction_id IS NOT NULL;
```

- The fund's `target_amount` is `A` at switch-on, to satisfy its `CHECK`; figures read the bill.
  `account_id` is the savings account; `currency` the base currency.
- **Backfill: none.** Every existing goal gets `bill_id` null and every occurrence no move, so every
  existing figure, goal list and report is unchanged to the cent. The index swap keeps the same rows
  unique, because no existing row has a `bill_id`.
- Names, constraints and column-list `SET NULL` follow `database-style.md`; the migration is proved
  on the demo fixture data.

## Threat model

**Assets:** account balances, `left` and the check-in surplus (which moves money), the ledger's
ownership links.

| Attack | Control |
|---|---|
| IDOR: set aside on, or switch on, another household's bill; name its account or transaction | Every id resolved through the caller's household (`404`); composite FKs on `(id, household_id)` make a cross-household link impossible in SQL |
| Reach the fund through `/api/goals/{id}` to rename, archive, withdraw or delete it | Goal reads and writes filter `bill_id IS NULL`, so it is `404`; one repository predicate, tested on every goal endpoint |
| `VIEWER` writes | `403` before lookup on every new endpoint, the `saveUp` field and the check-in answer |
| Inflate the surplus | No stored withdrawal; funds outside `goalWithdrawals` and `goalsSetAside`; committed share; `uncovered`; check-in set-asides `USER_LOGGED` (see above) |
| Double counting | Payment owned by its occurrence; set-aside and move back are transfers; the share is in `bills` only; one movement links once (existing `409`) |
| Link one transfer to two set-asides, or to a set-aside and a bill | Existing "one movement, recorded once" rule, both legs locked in id order |
| Race: set aside while switching off, or pay twice | Bill row then goal row locked in that order on every write; `stale-version` on change |
| Huge or odd amounts | `Money` rules: strings, scale checked, `> 0` |

## Test plan

- **`SaveUpPlanTest`** (pure): the worked example and every variant to the cent; properties over
  random cycles: on track reads `⌈A ÷ N⌉` (capped) each month; `Σ saveUp` over a cycle ≥ `A − held`
  at its start; `uncovered` ≥ 0; rounding never leaves a cent short.
- **`BillSaveUpIT`:** switch on, off, change account and *Already saved*; steps written as the table
  says; refusals (D3, D4, D5, other household `404`, archived `409`, `VIEWER` `403` before lookup);
  `PATCH` without `saveUp` from an older client leaves it.
- **`BillSaveUpSummaryIT`:** January to June through `GET /api/periods/{P}/summary`, `left`,
  `committed` and the bills breakdown to the cent; switch-off, retire, end date, skip; funds absent
  from `goalsSetAside` and `goalWithdrawals`.
- **`BillSetAsideIT`:** records a transfer (Checking −100, Savings +100 asserted); earmark moves
  nothing; links a synced transfer; `409` for a row another plan item owns; delete removes the
  transfer it recorded and not one it linked.
- **`BillFundPaymentIT`:** paid from Savings (Savings −600, `left` unchanged); paid from Checking with
  the move (Checking net 0, Savings −600); un-pay removes both; without `moveFromSavings` nothing
  moves; move later, then `409` the second time; a row edited in Transactions moves `A` and `draw`.
- **`BillFundIsolationIT`:** the fund is in no goals list, cap, name check, Home card or surplus
  target; `/api/goals/{fundId}` `404` for every verb.
- **`SaveUpReportsIT`:** the spread for the main case and missed March; `kept` identity; balances and
  net worth unchanged by the spread; a closed fund's set-asides revert.
- **`CheckInSaveUpIT`:** a set-aside answer recorded at completion, `USER_LOGGED`; `free(M)` and the
  surplus never above the same household without the switch.
- **`MoneyMovementMatrixIT` rows**, each with every consumer stated and undo putting it back:
  *set aside from Checking*; *set aside linked to a synced transfer*; *saving-up bill paid from
  Savings*; *paid from Checking with the move back*; *a Savings bank row matched by statement name*;
  *check-in set-aside*. Consumers that change: accounts, bills, Budget left, Planner, Reports, the
  check-in; goals, debts, net worth (for transfers) `unchanged()`.
- **`MoneyMovementCoverageTest`** names the three new write paths.
- **`SaveUpUpgradeIT`:** V103 on the demo fixture: every month's summary, the goals list and the
  reports unchanged to the cent.
- **Web and phone:** form (switch shown only for D3, the live line), Saving up card, both sheets,
  older-response decoding; `tools/ui-check.sh` screenshots in both viewports and dark mode.

## Out of scope

Automatic set-asides (a monthly job, ADR-0032); pairing a synced transfer to a set-aside without
asking; taking money out of a fund; saving up for a debt's bill; another currency; toggling the
switch in a Planner scenario.
