# Feature: Debt plan and debt detail

- **Slice:** 10
- **Status:** Done (slice 10). The API, schema, both screens, the log-a-payment and confirm sheets,
  the **Owed** card, the demo fixtures and the user guide have all shipped. See
  [What slice 10 has built](#what-slice-10-has-built) and [Known gaps](#known-gaps)
- **Owner:** Repository owner
- **Last updated:** 2026-12-24 (future months leave out debts the plan has cleared, #84); 2026-12-02 (actual progress, Today line and old statements, #73; the detail page's sections are tabs, #59; a bill pays its debt on its cadence; groups by type; interest saved; roll-over in words; no saving without a rate; the baseline starts at the next payment month)
- **Depends on:** accounts (3), transactions (5), bills & income (7)
- **Related:** ADR-0006 (money), ADR-0017 (households), ADR-0022 (currency), ADR-0025 (a plan
  record is not a transaction), ADR-0031 (one transaction, one entry), ADR-0032 (projected, not
  generated), ADR-0033 (a linked pair), ADR-0043 (interest once per debt per month), ADR-0047 (a bill pays on its cadence),
  `bills-and-income.md`, `transfers.md`,
  `../domain/model.md`
- **Designs:** `design/canvas/` section `v1` — six artboards: *Debt plan, two structures* ·
  *Debt plan absorbs the debt table* · *Debt detail — terms in, payments out* · *Debt detail on
  mobile* · *The three ways a balance moves* · *The same two actions on desktop*. Onboarding step
  2 (*What the steps are*) and the Bills & Income **Owed** card are the two places outside those
  artboards that this slice touches.

## Purpose

A debt is **a balance you are reducing, with terms**. Bills say what leaves on a date and
envelopes say what you chose to spend; a debt is the only one of the three where the number you
care about is going *down*, and where arithmetic — not a schedule — decides when it reaches zero.

Two screens, one question each:

> **Debt plan:** in what order do I attack these, and when am I free?
> **Debt detail:** what are this one's terms, and what has actually been paid against it?

The plan answers the first by ranking the household's debts and projecting both strategies side by
side. The designs refuse to pick for them — *"Avalanche costs $780 less. Snowball clears the Visa
three months sooner, which some people need to keep going. Either is a good answer."* That
sentence is the feature's posture: compute both, show both, let the household choose.

The detail page answers the second with a **terms solver** — the household supplies the numbers it
can read off a statement and Nightjar Budget derives the rest, labelling every derived field `Solved` (shown on screen as **Estimated**, #60) so
a figure the app worked out is never mistaken for one the household asserted. It is the same
discipline `statusSource` gives a bill occurrence and `balanceSource` gives a balance, applied to
arithmetic.

## User stories

- As a member, I want my debts in one place with their balances and rates, so I can see what I owe
  without opening three lender portals.
- As a member, I want to be told which order to pay them in, and why that order and not the other
  one.
- As a member, I want to know what paying £50 more a month would buy me, before I commit to it.
- As a member, I want to type the four numbers my statement gives me and have the app work out when
  this is gone — not be asked for the one number I do not have.
- As a member, I want to log a payment I made and see the balance move, with the interest and
  principal split shown, so the balance has an audit trail rather than being a figure I typed.
- As a member, I want my card's minimum counted **once** — it is already a line on Bills & Income
  and I do not want to be told I owe it twice.
- As a `VIEWER`, I want to see the plan and every balance, and change nothing.

## Prerequisites

Accounts (3) for the optional link to a credit-card account, transactions (5) for the optional link
from a payment to the real movement, and bills & income (7) for the minimum-counted-once rule and
the **Owed** card. Not connections, not import, not the check-in: a debt plan must be fully usable
on an instance that has never spoken to a bank. The designs say so in as many words — the student
loan in every artboard is *"Nelnet · manual entry"*.

## Rules and behaviour

### The terms solver

This is the hardest part of the slice and the reason this doc exists before any code.

**Four quantities are mutually constrained by one equation:**

| Quantity | In the API | Notes |
|---|---|---|
| Current balance | `balance` | **Always supplied. Never solved** — see below |
| Annual rate | `apr` | A percentage, e.g. `"22.900"`. Nullable: null means solved |
| The payment being made | `payment` | Not the minimum. Normally **supplied by the plan** |
| The horizon | `monthsLeft` / `payoffMonth` | **One unknown with two faces**, not two fields |

One equation and four quantities means **three degrees of freedom**: give any three and the fourth
follows.

**The solve target is whichever one slot of `apr`, `payment` and the horizon is not supplied.**
"Supplied" means entered by the household — or, for `payment` only, assigned by the payoff plan.

- With a plan in place, `payment` is the plan's allocation for that debt (its minimum, plus the
  extra if it is rung 1), so **the horizon is the default solve target**. With no plan yet — a
  debt one minute old, created from onboarding's balance, APR and minimum — `payment` falls back to
  `minimumPayment`, which is what makes *"enough to rank them"* true.
- Entering a horizon (*"I want this gone by Dec 2027"*) makes **`payment`** the solve target. The
  plan then shows that debt's required payment instead of its allocation, and says so when its
  monthly amount cannot cover it.
- Entering both a horizon and a payment makes **`apr`** the solve target — the installment-loan case
  where the statement gives a balance, a payment and a term but never names the rate.
- An entered `payment` overrides the plan's allocation and becomes that debt's floor in the plan.
- Entering all three is `422 terms-over-determined`.

Three fields in the designs' *Loan terms* panel look like solver inputs and are not:

- **`minimumPayment`** is always entered. It never participates in this debt's own projection; it
  is the floor the plan allocates to every debt below rung 1, and the second input to the *"if
  you'd paid the minimum"* comparison line on the chart.
- **`originalBalance`** is a progress baseline — *"$4,470 paid off · 42% of $10,650"* — and
  nothing else. It is optional, and progress is simply absent when it is absent.
- **`totalInterestLeft`** is always derived. It is a sum over the projection.

**Every cell therefore carries one of three labels, not two:** entered, `Solved`, or *from your
plan*. That is what makes the artboard's own count — *"4 entered · 3 solved"* over eight cells —
add up: entered are original balance, APR, current balance and minimum; solved are months left,
payoff date and total interest left; and *"Payment I'm making $445.00 / mo"* is the eighth, which
comes from the plan and is neither. (Since #59's follow-up the payoff date is not a Terms cell, so
the panel shows seven and reads *"4 entered · 2 solved"*.)

**Why the balance is never solved.** It is the one number a household can read off a statement, and
it is the number `balanceSource` exists to qualify. An app that *derives* what you owe from a rate
and a payment schedule has replaced a fact with an inference and then shown it in the headline
position. Everything else on the page can be an inference as long as it says so; this one may not
be.

### How a projection is computed

Monthly compounding on the balance, interest first, payment at the end of the period:

> `interest(m) = round(balance(m-1) × apr ÷ 100 ÷ 12, minor unit, HALF_EVEN)`
> `balance(m)  = balance(m-1) + interest(m) − payment`

The debt clears in the first month `m` where `balance(m) ≤ 0`. *Minor unit* is the currency's own
(`Currency.getDefaultFractionDigits()`: two places for USD, none for JPY), and four places for a
currency that defines none; the result is still stored at `NUMERIC(19,4)` (decision 9).

Three things follow, and all three are deliberate:

1. **The projection is computed by iterating that recurrence, not by the closed-form annuity
   formula.** The closed form disagrees with a row-by-row ledger by a few cents, and a few cents
   compounded eventually disagrees by a whole month — so the payment table on screen and the payoff
   date above it would contradict each other. The iteration is the definition.
2. **Solving for a non-horizon field is a bounded search, not algebra.** `payment` and `apr` are
   each monotonic in the number of months to clear, so each is found by bisection over the
   iteration, seeded from the closed form, to a stated tolerance: `payment` to the currency's scale
   and `apr` to `0.001` percentage points. A solved `apr` is an approximation of a real rate and the
   UI says `Solved`, which is exactly what that label is for.
3. **Projections are approximate, and the product says so out loud.** Real lenders accrue daily,
   bill on statement cycles, and change rates. Monthly-on-the-balance is a simplification chosen
   because it is the one a household can check with a calculator, and because the designs already
   state it as the rule — *"Interest is balance × APR ÷ 12 until a statement says otherwise — then
   the statement wins and the gap is logged as a correction."* It must never be presented as what
   the lender will charge.

`apr ÷ 100 ÷ 12` is the **nominal** monthly rate, not the effective `(1 + apr)^(1/12) − 1`. That
is what
card issuers quote, and it is what the sentence above promises.

### Payoff dates are months, not days

A payoff date derived from monthly arithmetic cannot be day-accurate. `payoffMonth` is a
`YearMonth` (`"2027-04"`) everywhere in the API, and every screen renders it as *Apr 2027*, which
is what the designs show. Day-precision deltas are false precision — see the note on the check-in
copy under [Where the designs and the docs disagree](#where-the-designs-and-the-docs-disagree).

The projection's first period starts at the debt's **next payment date**: the linked bill's next
occurrence if the debt is linked to one, otherwise the day-of-month of the most recent recorded
payment, otherwise today. Month-end clamps the same way a bill schedule does — the 31st becomes the
28th in February (`bills-and-income.md`).

### When the numbers do not work

Three failure shapes, all of them real and none of them an error page.

**A payment that never clears the balance.** When `payment ≤ interest(1)` the balance grows every
month and there is no horizon to solve for. This is not a user mistake — a card's real minimum is a
percentage of the balance, and a household entering a flat minimum from last month's statement will
hit it legitimately. So:

- The terms are **accepted and stored**. Refusing to record a debt because its minimum is too small
  tells somebody in trouble that their situation is invalid input.
- `monthsLeft`, `payoffMonth` and `totalInterestLeft` come back `null` with a reason code of
  `never-clears`, and the screen says it in the arithmetic's own terms: *"At 22.9%, $118 a month is
  less than the $118.44 of interest this balance accrues — the balance grows."*
- The plan still ranks the debt and still produces dates for the debts that do clear. A plan that
  refuses to render because one debt is underwater is a plan nobody can use to fix it.

**An over-determined set.** If the request marks all three of `apr`, `payment` and the horizon as
entered, the server answers `422 terms-over-determined` naming the fields. It does **not** silently
drop one: a number the household typed must never be quietly replaced by a computed one. The
*client* is what releases a field — the designs make this the interaction (*"Change a solved field
and it becomes yours — I'll re-solve around it"*) — and the sheet says which field it released and
that it is now solved.

**A set with no solution at all** (a horizon the balance cannot reach at any non-negative rate, a
negative payment, a payoff month in the past): `422 terms-unsolvable`, with the field at fault
named. The bisection is **iteration-bounded**, never run to convergence-or-forever — see
[Security considerations](#security-considerations).

### What is stored and what is recomputed

| | Stored | Derived on read |
|---|---|---|
| Terms | Only the **entered** values. A solved field is `NULL` in the row | Every solved field, every time. `payment` when the plan supplies it |
| Balance | An **anchor**: `anchorBalance` + `anchorDate` + `balanceSource` | `balance` = anchor rolled forward by the payments recorded after `anchorDate` |
| A payment's split | `interest`, `principal`, `balanceAfter` as at the time | — |
| Rung | Only for `CUSTOM` (`customOrder`) | Derived from the strategy for `AVALANCHE` and `SNOWBALL` |
| Plan | `strategy`, `extraAmount` | The monthly total, order, per-debt allocation, per-debt payoff month, total interest, debt-free month, both strategies' comparison, the minimums-only comparison |
| The previous plan's projection | A **snapshot** per plan change | — |

**A solved field is not stored, and nullability is the `entered` / `solved` flag.**
`../domain/model.md` asks for such a flag on every field; this is it, without a parallel set of
boolean columns that could disagree with the values they describe. A stored solved value is a
second copy of a derivable fact — which is what "overdue is derived, never stored" and "remaining
is computed, never stored" already refuse elsewhere.

**A payment's interest and principal *are* stored**, which looks like the opposite call and is not:
they are what was true under the rate in force on the day, and a statement may have corrected them.
Recomputing a payment from 2024 against today's APR would rewrite history to make it agree with
the present, which is the one thing an audit trail must not do.

**The plan's projection is snapshotted when the plan changes** (strategy, extra, or custom order),
carrying the strategy, the monthly total (minimums plus extra) at that moment, the debt-free month
and the total interest.
Without it the home screen's *"4 months earlier than last month's plan"* has nothing to compare
against, and a snapshot cannot be backfilled. Slice 10 writes the snapshot; the screen that renders
the delta is not in this slice.

### Strategies

Three: `AVALANCHE` (highest APR first), `SNOWBALL` (smallest balance first), `CUSTOM` (the
household's own order). **Both named strategies are always computed, whichever one is selected** —
the comparison card is a product requirement, not a view of the selection.

**Ordering must be deterministic**, including on ties, or the ladder reshuffles between two reads of
the same data:

- `AVALANCHE`: APR descending, then balance ascending, then name, then id.
- `SNOWBALL`: balance ascending, then APR descending, then name, then id.
- `CUSTOM`: `customOrder` ascending, then the `AVALANCHE` ordering for anything unordered.

**How a household sets that order.** Under `CUSTOM`, each rung in **Your debts** carries *Move up*
and *Move down*, in the table and in the ladder alike — **buttons, not drag and drop**: a drag
handle is unreachable from a keyboard by default, and this control decides every date on the page.
The first rung has no up and the last no down, each button's accessible name says which debt as
well as which way, and a polite live region announces where the moved rung landed.

Each move sends the **whole** order, because that is how the server reads it: a debt `customOrder`
omits has its position cleared. With debts in more than one currency the list therefore spans every
group, even though a move only ever happens within one ladder — sending a single group's ids would
silently unplace the other's. **Choosing *Your own order* sends the order already on screen**, so
switching changes nothing until something is moved; otherwise every debt would arrive unplaced, the
ladder would fall back to the avalanche ordering, and the first move would be made against an order
nobody had seen. The plan is **read back from the response**, never reordered locally: every date,
every allocation and the debt-free month follow from the order, and only the server computes them.

**The page names what the household's own order costs.** The two comparison cards are always
avalanche and snowball — that is the product requirement — so under `CUSTOM` neither of them is
the plan in force, and without a line for it the page would show two totals nobody is paying and
never name the one they are. Rearranging the demo ladder moves the interest from $2,880.41 to
$4,568.81 (ADR-0043 figures); both cards carry on reading as before. The line is omitted under the two named
strategies, where the matching card already says it.

**Choosing it from the avalanche order makes all three chart lines identical**, which is the first
thing a household sees after choosing it. The chart therefore collapses **any** number of
coincident lines to one key naming all of them, not just two — keying a subset together and
leaving the rest keyed separately over the same pixels is the original confusion rearranged.

**Allocation is the ladder.** Every active debt gets its own payment: its minimum, or what its bill
pays and its own extra ([What a debt pays each month](#what-a-debt-pays-each-month)). The extra
goes entirely to rung 1, or to the first rung that takes roll-over. When rung 1 clears, its minimum **and** the extra roll down to rung 2, and so on — *"Pay the top one hard. Everything below gets its minimum
until the rung above clears."* Both strategies use the same roll-down; the only difference between
them is the order.

**A plan never projects an overpayment.** No rung is allocated more than it owes that month; what a
rung does not need flows down to the next one **in the same month**, so the monthly total is spent
exactly until the month the last debt clears, and the roll-down starts in the month a rung clears
rather than the month after. This is deliberately *not* the single-debt recurrence, where the last
payment overshoots and is not clamped: a single debt's projection says what the household will
actually pay a lender, while a plan allocates one monthly figure across several debts, and
projecting that somebody hands a lender £175 more than the payoff figure while the next debt
accrues interest is a fiction. It is also what makes avalanche's headline property true — see
Testing notes.

**What the plan outputs**, per read:

- an **order** — the rung of each active debt;
- a **monthly amount per debt**, split as minimum plus extra (*"$185 minimum + $260 extra"*);
- a **projected payoff month per debt** (*"Clears Apr 2027"*);
- a **debt-free month** for the plan: the latest of the per-debt payoff months;
- a **total interest** figure for the plan;
- the **first win** — when rung 1 clears, because that is snowball's whole argument;
- the same five figures for **the other strategy**, so the comparison card can be rendered without
  a second request;
- a **balance-to-zero series** for the chart, one point per month per strategy;
- when it pays more than the minimums, **the selected order at its minimums alone**
  (`minimumsOnly`), and how many months sooner and how much less interest that makes the plan
  (`monthsSavedByExtra`, `interestSavedByExtra`), so no screen subtracts one projection from
  another.

**The what-if is computed, never stored.** *"Adding $50/mo to rung 1 moves the whole ladder up by 3
months and saves $780 in interest"* is the plan re-run with `extraAmount + 50`. It is a `GET`
with query parameters and it writes nothing.

**The household sets an extra; the monthly amount is worked out** (ADR-0046). The plan stores
`extraAmount`: what goes towards debt each month on top of the minimums. The monthly total is
`Σ minimums of the active debts + freedAmount + extraAmount`, computed on every read, so adding a
debt raises the total by its minimum and leaves the extra alone. **A debt paid off frees its
minimum**: `freedAmount` is the minimums of the unarchived debts that left the ladder by reaching
zero — settled, or brought to zero by the balance estimate — at or after `freed_since`, while a debt
in that currency is still ranked. It stays in the plan and rolls down like the extra, and the total
and every later rung's date are unchanged by the payoff.
`freedFrom` names those debts, and both clients say *"Extra $260 · plus $185 freed from Visa"*
under the header strip. Archiving or deleting a debt frees nothing; reopening one takes its minimum
back into the ladder. Minimums are always paid, so no total is below them. An extra of zero plans the minimums alone, and
a household with no plan row is planned at its minimums. A debt with no minimum still gets the extra
when it is its turn. A plan that pays nothing at all — no debt has a minimum, there is no extra, and
no debt pays anything of its own — ranks nothing and dates each debt as `never-clears`, decided
before iterating (`PayoffLadder.clearsNothingEver`). So does one whose most in any month is under
one minor unit (a debt's own extra of `0.0001`) when every balance's interest outgrows it; at 0%
such dust does reduce a balance, so that plan is iterated to the 600-month cap like any other. Another currency's group is planned at its own
minimums, because the extra is in the base currency.

`monthlyAmount` stays in every plan response as that total, for a client that predates the extra.
Such a client may still write `monthlyAmount`, read as the extra `max(0, total − minimums −
freedAmount)`. Sending
both is `400`, and so is an extra whose total would not fit `numeric(19,4)`, naming the field. A
phone on a server that predates the extra reads `monthlyAmount` as the plan and offers no extra.

### What a debt pays each month

A debt's own payment in a month is its **floor** in the ladder and the payment its own projection
makes (ADR-0047). Without a linked bill, or with a bill that has no cadence, it is the minimum, as
it always was.

**A debt linked to a bill is paid what the bill pays toward the loan, when the bill pays it.** The
bill has a cadence when it is active, in the debt's currency, and `MONTHLY`, `FORTNIGHTLY`,
`WEEKLY`, `YEARLY` or `EVERY_N_MONTHS` (#210). An `IRREGULAR` or `ONE_TIME` bill, a retired one, or
one in another currency has none, and the debt is paid its minimum every month. With a cadence:

| Figure | Rule |
|---|---|
| Payments a year | 12 monthly, 26 fortnightly, 52 weekly, 1 yearly; every N months `12 ÷ N` rounded down (a label only) |
| Minimum per payment | `round(minimum × 12 ÷ payments a year, minor unit, HALF_EVEN)`. Monthly: the minimum itself. Yearly: `minimum × 12`. Every N months: `minimum × N` |
| Parts | `escrowPerPayment + insurancePerPayment + feesPerPayment`, each optional, none meaning 0 |
| Toward the loan, per payment | `max(0, bill − parts)`. **Until the split is confirmed** (below), the minimum per payment instead |
| Extra, per payment | `max(0, toward − minimum per payment)`. Shown, never added again |
| The debt's payment in month *m* | `toward × the bill's dates in m` (`Recurrence.datesIn`), plus `extraPerMonth` |

So a fortnightly bill pays 26 times a year: two months a year carry three payments. **Interest
within a month is the monthly rule, unchanged** (ADR-0043): interest is charged once, on the balance
at the start of the month, and every payment dated in the month comes off after it. A second or
third fortnightly payment earns no interest saving within its month; a biweekly schedule saves
interest only because 26 half-payments pay one more month a year.

**The split is confirmed before a difference counts as extra.** A bill above the minimum per
payment may be carrying escrow, insurance or fees. Until the household says what the rest is
(`billSplitConfirmed`), the debt is projected at the minimum per payment on the bill's cadence, and
the page asks: *"Your $2,100.00 bill is $753.32 more than the $1,346.68 minimum. What is the
rest?"* with escrow, mortgage insurance and fees, and whatever is left counted as extra. Answering,
or saving the split from the form, confirms it. A bill at or below the minimum per payment needs no
answer and is treated as confirmed. Linking a debt to a different bill asks again. The owner's
mortgage: minimum $1,346.68, bill $2,100.00, escrow $600.00 → toward $1,500.00, extra **$153.32**,
and the page says *"$2,100.00 payment: $1,500.00 to the loan ($153.32 extra), $600.00 escrow"*.
Parts above the bill are stored, the loan is paid nothing from it, and the page says so; it is not a
`400`.

**A debt can carry its own regular extra** (`extraPerMonth`), paid every month on top of the rest,
linked to a bill or not. It is the household's, not the plan's: the plan's extra still goes to the
top rung and is not reallocated. Where the debt's bill is monthly, its split is confirmed and it pays
something above the minimum, the form shows that figure read-only as **Extra from your bill**, above
the editable field, which is then named **Extra you pay on top of the bill**: the bill's extra is
already counted, and typing it into the field would count it twice. Wording only, from the
`billPayment` the server already sends; the page adds *"Extra each month: $160.41 from the bill +
$0.00 on your own."* When the debt clears, its own payment rolls down like a minimum, and
when it is paid off for real it frees its minimum **and** its own extra (ADR-0046). What its bill
paid above the minimum is not freed: the bill stops.

**The ladder's total follows.** A month's total is `Σ minimums + freedAmount + extraAmount`, plus each
rung's own payment that month less its minimum, cleared rungs included, because their money rolls
down. With no linked cadence and no own extra that is the total it always was. `monthlyAmount`
still reports `Σ minimums + freed + extra`.

**What's left still counts the whole bill once.** The bills term carries the whole $2,100.00,
escrow included, and the minimum it carries is not counted again. A debt's own `extraPerMonth` is
money paid outside any bill, so the summary's `planExtra` includes it, beside `left` and never
subtracted, as the plan's extra is.

**A bill that skips months (#210, 0.12.0).** A `YEARLY` or `EVERY_N_MONTHS` bill that **covers the
months it stands for** pays the debt on its own dates and nothing in the months between
(`OwnPayments.skips`). Covers means one payment puts at least the minimum per payment toward the
loan: the minimum × 12 for a yearly bill, × N for one every N months
(`BillSplit.coversItsMonths`), judged per month with the minimum in force then, and against every
dated amount of the bill a projection can reach, so a minimum raised or a bill lowered from a later
date stops the skipping (ADR-0056). Then the debt's projection pays nothing of its own in a skipped
month, and the month's summary counts **no** minimum for it (`debtMinimumsNotInBills` adds 0, its
share is 0): a $300 quarterly bill on a $100 a month loan takes exactly $300 a quarter off what is
left. Before the bill's start date or first due date, and from the month it ends, the debt pays its
minimum as if no bill were linked.

A bill that **does not** cover them (a $342 card fee once a year on a card whose minimum is $342 a
month) is given no cadence: the debt pays its minimum every month, exactly as before 0.12.0, so
`left` never rises by more than the bill pays. A debt made from such a bill (*Create the debt now*)
takes the bill's amount ÷ 12, or ÷ N, rounded down to the cent, as its monthly minimum, so the bill
covers it. Its split is treated as confirmed (what the bill pays goes to the loan, less any parts),
and `billPayment` is left out of the debt's response for these kinds, as before, because a phone a
release behind has no words for them.

*What an existing install sees:* only a debt whose **yearly** bill covers twelve months of its
minimum changes. It used to count that minimum in all eleven months the bill skips; from 0.12.0 it
counts nothing in them, so **what is left rises in those months** by that minimum, and the debt plan
pays the loan once a year on the bill's date, so its payoff month moves later. A yearly bill below
twelve minimums (an annual fee, say), and every monthly, fortnightly or weekly bill, are unchanged,
except that no bill now pays its debt on a date before the bill's own start date.

**When the bill ends (#85, 0.7.0).** A linked bill with an end date pays the debt on its dates up to
and including that day. A month in which it has no such date (every month after the end, and the
end month itself when its date falls after the end) pays the debt's **own minimum**, plus its own
extra, exactly as if no bill were linked. That is the bills term's own rule: a bill that falls in a
month carries the debt's minimum there, and one that does not leaves the minimum to be counted on
its own (`debtMinimumsNotInBills`), so What's left and the plan agree in every month. Before the end
nothing changes. It applies wherever a month's own payment is read (`OwnPayments.paymentIn`): the
debt page's projection and schedule, the payoff ladder, the payoff and debt-free months, the
interest saved and the debt plan's chart. `OwnPayments.mostInAMonth` bounds the minimum as well, so
the ladder's early exit stays a bound. The Planner reads a month's debt term through the same
summary rule, so a scenario that ends a debt's bill counts the minimum on its own from the month
after (`ScenarioDatedBillChangeIT`). `DebtBillEndIT` pins it: the payments either side of the end,
the payoff month and interest equal to the same loan with no bill paying $100 of its own until that
month, the debt plan's rung, and What's left's `debtPayments` in both months.

**A future month leaves out a debt the plan has cleared** (#84, ADR-0081). What's left for a month
after this one reads each debt's payoff month from this page's own projection (`PlanPayoffs`, the
selected strategy, the extra and the planned extras). From the month after a debt's payoff month:

- it asks for no minimum and has no share; the debt payments list it as not counted, *"paid off by
  then in your debt plan"* (`PAID_OFF_BY_PLAN`);
- its linked bill stops, as if it ended on the last day of the payoff month (#85), listed with the
  same reason; a recorded occurrence still counts;
- what it paid of its own (`OwnPayments.paymentIn`: the bill's payments toward the loan, or the
  minimum, plus its own extra) rolls on inside the plan's extra while a ranked debt that takes
  roll-over still owes, exactly as the ladder rolls it. **What's left does not rise while the money
  moves to the next debt;**
- once no debt that takes roll-over owes (the month after the debt-free month, or only debts that
  refuse roll-over are left), the plan's extra, freed minimums and rolled payments leave the month,
  and What's left rises by them.

The payoff month itself, this month and past months count the debt as before. A household with no
plan row is projected at its minimums, which roll on in the same way. The Planner runs the same rule
on each side's own plan. `DebtPayoffMonthsIT` pins the agreement month by month, with an extra, a
planned extra, no plan row, and a scenario's extra against `/debt-plan/projection`.

**A payment recorded from a bill records what went to the loan.** The check-in's *"Also record this
against …"* writes the occurrence's amount less the parts, or, unconfirmed and above the minimum per
payment, the minimum per payment; nothing when that is zero. A payment logged by hand is the amount
typed.

### Rolling over, and a debt that takes none

**The roll-over is said in words** (#56). Each rung below the first that takes roll-over says from
which month, how much and from where: *"From Dec 2030, when Suncoast clears, $4,279.20 a month goes
to the mortgage: its $1,346.68 minimum plus $2,932.52 freed and your extra."* The month is the one in
which the last rung above it that takes roll-over clears; the amount is what the ladder pays it in
the month after (in that month itself if it clears then); "freed and your extra" is that amount less
its own payment. The first rung that takes roll-over gets the extra from month 1 and says so.

**A debt can refuse roll-over** (`noRollOver`, off by default, so every existing plan is unchanged).
It stays in the plan, paid its own payment, and the extra and freed money skip it to the next rung.
When no rung that takes it is left, the plan stops spending it: the plan says *"From Mar 2031,
$2,932.52 a month is no longer needed and stays in What's left"*, and from then the summary's
`planExtra` no longer counts the plan's extra or freed minimums. The ladder spends the total exactly
only while a rung takes it.

### Groups by type

`groups` on the plan response (#48): one per debt type the household has (unarchived), per currency,
each with its debt-free month (the latest payoff month of its ranked debts under the selected
strategy), what it owes, how many debts, its balance line, and its interest saved. A type whose
debts are all paid off says *paid off &lt;month&gt;*, the latest `paid_off_at`. Groups are sorted by
that month, soonest first, never-clears last, under the headline debt-free month, which stays.
**Grouping is a reading of the one ladder and never changes the order or a payment.**

### Interest saved, and the two baselines

Two baselines, each named exactly where it appears (#50, #56):

- **No extra**: the selected order at the minimums alone, with no plan extra and no own extra;
  freed minimums still roll down. This is `minimumsOnly`, the dotted line on *Balance to zero*,
  and the sentence under it says *"…than with no extra (freed minimums still roll)"*.
- **Each debt at its own minimum**: every debt paid its minimum monthly, on its own, nothing rolling
  anywhere. This is what *interest saved* compares against, per debt, per group and for the plan.

Interest saved is `baseline interest − plan interest`, both shown with the subtraction, and the
months between the baseline's payoff month and the plan's. Per debt the plan's interest is its rung's
`totalInterest`; a group's and the plan's are sums, and their months compare the latest payoff
months. A debt whose minimum alone never clears has no baseline, and a group or plan containing
it shows no saving, with the reason. Everything is an estimate on the monthly-interest rule and is
labelled so.

**A debt with no rate has no saving** (`reason: rate-unknown`, every figure null). A rate that was
neither entered nor derivable is ranked as 0% ([Known gaps](#known-gaps)), and at 0% both the
baseline and the plan charge it nothing, so its saving would read as a confident $0. Both clients
say *"Add the interest rate to see interest saved."* instead. A group's or the plan's total
**leaves it out** — its interest, its months and its lines on both before-and-after charts — and
says so: `excludedNoRate` counts what was left out, and the clients add *"This excludes 1 debt with
no rate."* (*"Saves $5,980.00 against each at its own minimum (excludes 1 debt with no rate)."* on
a type's line). A total whose every debt has no rate is `rate-unknown` itself. An older client
ignores `excludedNoRate` and words `rate-unknown` as its catch-all *"this plan does not clear every
debt"*: wrong words, no wrong figure.

**Before and after** is drawn twice: cumulative interest, and remaining balance, each baseline
against the plan, on the plan page for the plan and on the debt page for the debt. The debt page's
balance chart already carries the baseline as its at-minimum line.

**A debt in the plan shows both dates** on its own page: *"Gone by May 2052 on its own payment ·
April 2035 in your plan (roll-over from Dec 2030)"*. *Gone by* is still the debt's own projection,
which the chart's last point matches. It says *payment*, not *minimum*: the debt's own projection
includes its own regular extra and the confirmed part of its bill above the minimum.

**The baseline starts where *Gone by* does: the debt's next payment month** ([Payoff dates are
months, not days](#payoff-dates-are-months-not-days)), on the plan and on the debt's page alike, so
a debt has one saving wherever it is shown. A debt that pays only its minimum therefore has its
baseline in its *Gone by* month, with the same total interest, and saves $0 against a plan that
gives it nothing extra (`DebtInterestSavedIT`). Before the audit follow-up of 2026-11-29 the
baseline started at the plan's month 1, and the demo mortgage (bill on the 1st, read on the 20th) read *Gone by* February 2052 against a
January 2052 baseline. On the plan's before-and-after charts the lines are summed by calendar month,
and a debt whose baseline starts next month is owed its balance until then.

*In your plan* still starts at the plan's month 1, which is this month for every rung. A debt
whose payment day has passed this month with nothing recorded is paid again in month 1 by the plan
and not by its own projection, so *in your plan* can be a month before *Gone by* for the same
payments, and the saving's months then say *a month sooner* at $0. Recorded as a known gap; moving
the ladder's month 1 would move every such debt's plan date on upgrade.

### The schedule

`GET /api/debts/{id}/schedule` (#50): the debt's month-by-month amortization, read-only, household
scoped, and a `VIEWER` may read it. It is the rung's rows from the selected ladder, so its total
interest is the rung's `totalInterest` and its last row is the payoff month at a balance of 0. A
debt the ladder does not rank is scheduled by its own projection instead, and `source` says which.
Rows are grouped by year with each year's interest, principal and closing balance, and the clients
collapse each year. At most 600 rows. The phone asks for it only when *Show the schedule* is
pressed, and only from a server whose debt response carries `interestSaved` (the release that serves
the schedule); a server a release behind is never asked for a route it does not have.

**On the phone**, the plan carries the same roll-over line on each rung, *By type*, *Interest:
before and after* with both charts, the payoff markers (numbered in two rows above the plot,
marks a month or so apart sharing one number label, all listed under it and named for a screen reader as *"When each debt
clears"*), and *"Snowball gives the same date"*. A debt's page carries both dates, the origination
note, the bill's split or the question, and the schedule. The edit sheet takes the debt's own
extra, its original term (not offered for a revolving type) and *Don't roll money onto this debt*;
the bill's escrow, insurance and fees are answered on the debt's page.

### A mortgage's original terms

An optional `originalTermMonths` (with `originalBalance` and the rate) lets the page check the
minimum against the annuity formula `P = B·r ÷ (1 − (1 + r)^−n)`, `r = apr ÷ 1200`, rounded to the
minor unit. When the minimum differs from it by more than one minor unit, the page notes it: *"The
formula gives $1,342.05 for $250,000.00 over 360 months at 5%; your minimum is $1,346.68."* It never
replaces the minimum, which stays what the household entered. A debt has one rate, so the check
uses it; an adjustable rate is out of scope.

### Actual progress and the Today line (#73, 0.6.0)

The owner asked for *Balance to zero* to carry its own history: from the month the plan started, what
actually happened, then a **Today** line, then the projections. Answers on #73 and in the 0.6.0
session:

- **The Actual line is the real total debt balance**, the same figure the plan's headline shows
  today: interest and new card spending included. Paying $500 on a card and spending $300 on it moves
  the line $200.
- **Never reset.** Changing the strategy, the extra or the order keeps everything already done. Each
  such change is a small marker on the timeline (*"Switched to snowball"*, *"Extra $500 → $700"*),
  from `payoff_plan_snapshots`, ignoring snapshots where none of the three changed.
- **No original-plan line and no ahead/behind sentence.** Months that have passed show what happened;
  the rest shows the projection from today.
- **Old statements** (owner, 0.6.0 session): a debt can be given an old statement balance so its
  history reaches further back, without changing today's balance or the plan.

**Where the line starts.** At the later of the plan's start (the day of the household's first
`payoff_plan_snapshots` row, in the instance time zone) and the debts' history start (the latest first
known day among the plan's debts held today, the rule in `net-worth-history.md`). With no snapshot
there is no plan, and no Actual line. The response names what set the start, as net worth does.

**Which debts.** Every unarchived debt the plan counts, in the plan's currency (one line per currency
the plan shows, as the projection is drawn today). A debt paid off counts until it is paid, then 0;
its payoff day is a milestone marker (*"Visa paid off"*). A debt read from a card's ledger is the
card's balance, as on the plan. Archived debts are left out on every day (no archive date is
stored; the known gap in `net-worth-history.md`).

**How it is computed.** The net worth history engine (ADR-0055) already rebuilds each debt's balance
as of any day. Its rebuild also writes `debt_plan_points (household_id, day, currency, balance)`, so
the plan's history is rebuilt by the same dirty marks and the same nightly safety net. Today's point
is live: the plan's own total.

**Paid each month.** Under the chart, a compact table of passed months: total paid toward the plan's
debts that month, from `debt_payments`, and for a card in the plan, which never gets a debt payment,
the transfers that arrived on its account that month: the plan's own rule for "paid this month"
(#176, G10). The split into minimum and extra waits for #68, whose planned extra part is the honest
source of "extra"; until then the table shows the total. *Of which planned extra* adds a card
payment's counted part from `card_payment_extras` (#172).

**The API** grows: `GET /api/debt-plan/history?range=1y|all` (default `all`): `currency`, `startsOn`,
`startsWith`, `points[]` of `{ day, balance }` (daily for the last year, month ends before it, plus
today), `milestones[]` of `{ day, kind: PAID_OFF | PLAN_CHANGED, debtName?, strategy?, extra? }`, and
`paidByMonth[]` of `{ month, paid }`. Any member; household from the session.

**The chart.** The Actual line is solid and day-placed; the projection lines start at today and are
day-placed on each month's first day; a labelled vertical **Today** marker; milestones are small
markers listed under the chart like the payoff markers. Before history exists (fewer than 2 points)
the chart is as it was, with the Today marker only. Web and phone, both viewports, dark mode.

**Old statements.** `POST /api/debts/{id}/past-balances` `{ date, balance }` (members; household from
the session; the debt must be the household's). The date must be before the debt's current anchor
date and not before 1900; the balance follows the anchor's rules. It appends to `debt_anchors` with
source `PAST_STATEMENT`. **It never changes the debt's current anchor, `/api/debts`, or the plan.**
The as-of rule becomes: drop every anchor superseded by a later-written confirmation dated on or
before it; of the rest, take the latest dated on or before the day. A past statement supersedes
nothing. On the debt's **Payments** tab: **Add an old statement**, and the list of kept balances,
each removable unless it is the debt's current balance (#74: an old statement, a confirmation since
replaced, or the balance the debt was created with once another has replaced it). Removing marks the
history dirty. Web and phone.

#### As built (backend, #73)

- **Storage.** V48 adds `debt_plan_points (household_id, day, currency, balance)` (a cache, ADR-0055)
  and `debt_plan_starts` (the start, and what set it: `PLAN`, or `DEBT` with the debt's id; the
  name is read when asked for). Both are household-scoped with `ON DELETE CASCADE`. V48 marks every
  household for a full rebuild, so the first run of the net worth job is the backfill. `debt_anchors.source`
  needed no change (its check bounds the length only).
- **One pass.** `NetWorthHistoryRebuilder` writes both caches in the same oldest-first walk of the
  days. Net worth and the plan read each debt through one reader that remembers the day it last
  answered (`NetWorthHistoryEngine.sameDayOnce`), so a debt's payments are walked once. Each cache is
  replaced from its own start. No second job.
- **A day's figure** (`DebtPlanSweep`) is the plan's own rule: per currency, the sum over unarchived
  debts known by that day of what each owed, counting 0 once paid off and 0 when at or below zero
  (the plan does not rank a debt with nothing owed). A card-ledger debt is the card's balance. A day
  with no debt known in a currency has no row for it. `DebtPlanHistoryIT` pins every sampled day
  against `PayoffPlanService.plan` run with the clock at that day (rows dated after it removed, rolled
  back).
- **The start.** The later of the first snapshot's day (in the instance zone) and the latest first
  known day among the household's unarchived, unpaid debts (any currency; a debt at or below zero
  today still counts, because it was owed before). A tie names the plan. No snapshot, or a held
  debt with no known day: no start, no points. A new snapshot marks the history from its day, so
  saving the plan the first time starts the line at the next run of the job.
- **`GET /api/debt-plan/history?range=1y|all`** (default `all`; `3m` or anything else is `400
  validation-failed`, field `range`). It reports the **household's base currency** only, which is the
  plan's own currency; the other currencies are cached and not yet served. `startsWith` is `{ part:
  PLAN | DEBT, name }` (name null for the plan). With no start: `startsOn` null and empty lists, with
  no point for today. `points`: `1y` is every day from a year ago; `all` adds each month's last day
  before that, and the start day, then today live. `milestones` and `paidByMonth` start where the
  line is drawn from.
- **Milestones.** `PAID_OFF` is the day of each unarchived base-currency debt's `paid_off_at` (instance
  zone). `PLAN_CHANGED` comes from the base-currency snapshots after the first (which is the plan's
  start). **A snapshot stores `strategy` and `monthly_amount` (minimums, freed minimums and extra) but
  neither the extra nor the custom order**, so no extra is reported. A change is reported when the
  strategy or the monthly total differs from the snapshot before it, and when the strategy is `CUSTOM`
  with neither moved (a snapshot is only written when something changed, so that can only be the
  order). A change to the order of a plan that is not custom shows nothing on the timeline and is
  skipped. The marker carries `strategy`, `monthlyAmount`, `previousStrategy`, `previousMonthlyAmount`; the
  clients word the change from those. The *"Extra $500 → $700"* wording in this doc needs the extra
  recorded in the snapshot (a future change; it cannot be backfilled).
- **Paid each month.** Per completed month from the month the line is drawn from (the month in
  progress is left out, months with no payment read 0): the sum of `debt_payments.amount` for
  unarchived debts in the plan currency, never a `STATEMENT_CORRECTION`. Whole calendar months.
- **Old statements.** `POST /api/debts/{id}/past-balances` (`201`, `{ id, date, balance, source,
  removable }`), `DELETE /api/debts/{id}/past-balances/{anchorId}` (`204`) and `GET
  /api/debts/{id}/balances` (paginated, newest date first, every kept balance with `removable`).
  Members write, a `VIEWER` reads (`403 read-only-role`); a debt that is not the household's is
  `404`. The date must be before the debt's current balance date, not before 1900 and not in the
  future; the balance is a non-negative decimal string. **The statement is stored as typed**: unlike
  a confirmation it is not adjusted for payments dated on its own day, so that day reads the figure
  less that day's principal. A card-ledger debt is refused (`409 debt-balance-from-account`); a debt
  takes at most 240 (`409 past-balance-limit-reached`). Every kept balance but the debt's
  **current** one is removable (#74): the current one is the latest-written non-old-statement anchor
  with the debt's own date and balance (else the latest written), worked out under the debt's lock
  and excluded in the `DELETE`'s own `WHERE`, so it is `409 conflict` and today's balance can never
  be removed; one that is not the debt's is `404`. Removing a confirmation brings back what it
  superseded; removing the earliest moves the debt's first day later. Before #74 only a
  `PAST_STATEMENT` row was removable. Both writes take the debt's row lock (as a confirmation does)
  and mark the history from the statement's date, in the same transaction.
- **The as-of rule** is `DebtTimeline.notSuperseded` + `anchorOn`. The net worth history reads the
  same one.

#### As built (phone, #73)

Rule for rule the web's (`debt-history.models.ts`); the phone's own code is `features/debt/domain/history.dart`
(the shapes) and `history_view.dart` (the composition, with the unit tests in `debt_history_test.dart`).

- **Reads are failure-tolerant.** `GET /api/debt-plan/history` and `GET /api/debts/{id}/balances` are their own
  cached reads, never part of the page's. A `404` (a server a release behind), a read that fails with nothing
  cached, or a body the phone cannot read leaves *Balance to zero* exactly as it was: no Actual line, no range
  switch, no *Paid each month*, no *Today* marker, and no error. A cached copy is still shown stale. While a
  range loads the last answer stays drawn, so the chart does not jump. The history is drawn only for the
  currency it reports (the plan's), as on the web.
- **The chart.** The Actual line is solid, day-placed, in the second accent (`accent-2`, the role the web
  uses), kept *apart*: never folded into projections that coincide, and keyed on its own. Once it is drawn,
  every projection is day-placed from today (`projectionPoints`: months already over are dropped, only the
  latest past month is kept, and only when no point opens this month, and nothing is placed before today).
  *Today*, then each milestone, then the payoff markers are listed under the chart as *"Today, milestones and
  payoffs"*; *Today* is written on the plot, the others are numbered. With no line yet (fewer than two points)
  the chart is as it was, with the *Today* marker only and one hint.
- **1 year | All** defaults to *All*, is offered once there is a line to range over, and asks the server again.
  *Paid each month* is most recent first, capped at twelve with *Show all N months*.
- **Kept balances** is on the debt's **Payments** tab, absent when the balances `404`. *Add an old statement*
  is hidden for a `VIEWER` and for a debt read from a card's ledger, and so is *Remove*, which only an old
  statement the server marked `removable` has, after a confirm. The sheet mirrors the server's date rules
  (not before 1900, not in the future, before the current balance's date) and the balance rule (digits and a
  dot, four decimals, zero allowed), and sends the balance as the string typed. What the server refuses is said
  in words (`past-balance-limit-reached`, `debt-balance-from-account`, a `validation-failed` field).
- **The chart widget grew** a series `apart` and `accent2`, a marker's `short` label, and a marker band whose
  rows grow with the text size (two rows of labels overlapped at 2x type).
- **A phone build with this relies on the server having `/api/debt-plan/history` and the balances routes**,
  and shows nothing of them from a server that does not: upgrade the server first.
- **Tests.** The history routes are hand-written shape fixtures (`test/support/debt_history_shape.dart`)
  because the backend's fixture generator has not been taught them, as for net worth history.

### Terms change from a month (#61, 0.6.0)

A debt's terms (APR, minimum, payment and term, escrow, insurance, fees, own extra) are dated by
month (ADR-0056). Month *m* uses the row in force in *m*, in past summaries, the rebuilt histories
and projections alike. The rules, the API and the tests are in `bills-and-income.md`,
"Bill and debt terms change from a date".

### Payoff markers on *Balance to zero*

The plan's chart draws a vertical marker at each rung's payoff month, listed under the chart as *"Visa · Jan 2028"*
(*"Credit cards · Jan 2028"* where that rung's month is also its type group's debt-free month). A
marker's month is the rung's *Clears* month, from the same response. On the plot each marker is
labelled with its number in the numbered list under the chart, which carries the names (marks within
4% of the width share one label, *"4, 5"*); each marker has an accessible label. Colours are tokens (`design/README.md`, the `dataviz` guidance). Labels sit in a band above
the plot, in two alternating rows, so no label covers a line. Under the headline, when the plan in
force is not snowball and snowball's debt-free month is the same as the plan's, the page says
*"Snowball gives the same date"*; under snowball there is nothing to compare it with.

### Planned extra payments and Pay extra (#68, 0.6.0)

ADR-0057. The issue #68 proposal, with the owner's answers, is the source. This section is the
contract.

**What a planned extra is**

- A planned extra is an amount for one **month**, either for one debt or for
  **Let the plan decide** (`debt_id` null). It sits on top of the minimums and the regular extra,
  for that month only. For example: "December has a third paycheck: $2,000 more to debt".
- Rows live in `debt_planned_extras`:
  - `household_id`, `debt_id` (nullable), `month` (the first of the month), `amount` (positive,
    `NUMERIC(19,4)`), `note` (optional), `version`;
  - foreign keys are composite on `(id, household_id)`;
  - deleting a debt deletes its rows (cascade);
  - several rows may share a month, and they add up.
- Currency: a debt's row is in that debt's currency. A *Let the plan decide* row is in the base
  currency.
- `debt_payments` gains two nullable columns:
  - `planned_extra_id`, with `ON DELETE SET NULL (planned_extra_id)` in the column-list form;
  - `planned_extra_part`: how much of the payment fulfils the planned extra. It is positive and no
    more than the payment amount.
- The server refuses a link (`422`) when:
  - the payment's month is not the row's month;
  - the row names a different debt (a *Let the plan decide* row accepts any debt in the plan in
    its currency);
  - the parts linked to one row would sum above its amount.
- Creating a row for a month before the current one is `422`. Rows that are already past stay,
  as history.

**How the plan uses it**

The projection keeps starting from today's balance.

- **Past months** are ignored: the logged payments already moved the balance.
- **The current month** counts `max(0, amount − Σ linked parts)`. That is what prevents counting
  a planned extra and a logged payment twice.
- **Future months** count the whole amount.
- **A debt's row** is added to that debt's payment in its month. Anything beyond the balance rolls
  to the next rung that takes roll-over, like freed money. If the debt has cleared by then, the
  whole amount rolls on.
- **A *Let the plan decide* row** joins the month's pool with the plan's extra and goes to the top
  rung, with overflow rolling down. The target is derived on read, never stored, **per month**
  (#134): it is the first rung, in the selected strategy's order, that takes roll-over and still
  owes **after the plan's own payments** in the row's month, in the plan's own projection with the
  household's planned extras (a row's closing balance plus what planned extras added to it). That is
  where the money lands, and it is how the add/edit sheet names its rung too, so in the month the
  plan's payments clear the top rung, a saved row and the sheet both name the next one (#146;
  before, a saved row named the rung owing at the month's *start*). Naming the next rung in that
  month is intended, not a fallback: the plan's roll-over goes there, so the extra does too. So the
  current month's row names today's top rung, and once that rung clears a later month's row names
  the next one. It is shown as *"Let the plan decide (Visa now)"* for the current month and *"Let
  the plan decide (Jordan Card in June 2027)"* for a later one; when no rung owes in the month it
  is plain *"Let the plan decide"* and the row is *not needed*.
- **Archived debts** don't count their rows until they are unarchived.
- **No rung left to take it:** the row is not committed, and the plan says *"not needed"*.
- **Everything follows from that one projection:** payoff dates, interest saved, *Balance to zero*,
  the schedule (a new planned-extra column) and the roll-over sentences.
- Adding, changing or deleting a row writes a plan snapshot.
  - #73's `PLAN_CHANGED` milestones stay limited to a change of strategy or monthly total.
  - A snapshot that only reflects planned extras adds no marker.

**Budget** (extends ADR-0052 and ADR-0049)

- Each planned extra in the viewed month is its own row under Debt payments, in
  `breakdown.debtPayments.plannedExtras[]`: `{ id, debtId|null, debtName|null, target, amount,
  counted }`.
- `counted` is the part the plan can spend, and it is the only part counted.
  - It is counted in `debtPayments`, `committed` and `left`, whether paid yet or not, because
    logging a payment never moves What's left.
  - Base currency only, the same rule the plan's extra follows.
  - Other months are unaffected.
- An older phone shows the new totals without the new row.

**Logging a payment, and Pay extra**

- When the debt has an unpaid planned extra in the payment's month (its own, or a *Let the plan
  decide* row whose derived target is this debt), the log form shows *"This includes December's
  planned extra"*.
  - The part is pre-filled with what's left of the planned extra, capped at the payment, and can
    be edited.
  - The request carries optional `plannedExtraId` and `plannedExtraPart`.
- Deleting a payment returns its part to unpaid. Deleting a planned extra keeps its payments and
  clears their link.
- **Pay extra** is a quick action on the debt page and on each debt row of the plan, on the web and
  the phone.
  - It opens the same log-a-payment form, titled *"Pay extra on Visa"*, with the amount empty.
  - It writes the same `DebtPayment`; no new table or column.
  - With a planned extra in the month, the link is pre-filled as above.
  - On a card the plan reads from its account it opens **Pay a card** for that card instead, with
    the planned extra counted (#172, *A card payment toward a planned extra*).

**#73's Paid each month**

- Each row gains an optional `plannedExtra`: the sum of linked `planned_extra_part` in that month.
- The table shows it as *"of which planned extra"* when it is non-zero.
- This replaces the split between minimum and extra that #73 deferred.
- Payments logged before this release have no link, so they show the total only.

**Screens (web and phone)**

1. **Debt page, Planned extra payments** card (on the Payments tab, beside Kept balances):
   - each row is *"Dec 2026 · $2,000.00"*, then *Not paid yet*, *Paid $1,500.00 of $2,000.00* or
     *Paid*; past rows are shown as history;
   - add, edit and delete, with a month picker that starts at the current month;
   - a warning when the amount is more than the debt will owe: *"Visa is paid off with $340.00 to
     spare; that goes to Citi."*
   - **The balance chart** gains an *"In your plan, with planned extras"* line (#126), drawn from
     the plan's allocation for this debt, when a planned extra reaches it (its own row, or a
     *Let the plan decide* row it receives), with the note *"Gone by uses your regular {amount} a
     month..."*. *Gone by* and the *pace* and *at minimum* lines stay the debt's own projection,
     which never includes a planned extra.
2. **Budget page:** *Add a planned extra debt payment* for the viewed month, when it is the current
   month or a later one. It asks for a debt, with *Let the plan decide (Visa now)* listed first,
   and an amount.
3. **Debt plan page:**
   - the chart dips in those months;
   - the schedule has a planned-extra column;
   - an *Upcoming planned extras* list sits under the chart.
4. **Log a payment / Pay extra:** as described above.

A VIEWER reads everything and writes nothing.

**API (grows only)**

- `GET` / `POST` `/api/debt-plan/planned-extras`, with `?debtId=&month=&from=` filters. `PATCH` and
  `DELETE` `/api/debt-plan/planned-extras/{id}`.
  - Household-scoped; members write.
  - Each row carries its `paid` and `remaining` and the derived `target` (`{debtId, name}` or null
    with a reason).
- The payment request gains optional `plannedExtraId` and `plannedExtraPart`, and the payment
  response gains the same two fields.
- Plan, period summary and history responses gain only optional fields.
- `GET /api/debts/{id}` (and every response that carries the debt detail) gains a last field
  `inYourPlan` (#126): `[{ "month": "2026-08", "balance": "6180.0000" }, ...]`, the same shape as
  `pace`, from the plan's month 1 and from the plan's allocation for this debt. Never null. It is
  `[]` unless the allocation is non-empty and a planned extra adds to at least one of its months,
  so a household without planned extras sees no change. `seriesMonthStride` is the largest of the
  three lines' strides.
- Upgrade: V50 is additive. No plan, date or What's left moves until somebody adds a planned extra.

**Edge cases:** more than the remaining balance; a past month; an archived or deleted debt; a debt
paid off before the month; several rows in one month for the same debt or for different debts; a
payment deleted; a planned extra deleted; no rung left. Each behaves as the issue's edge-case table
says.

**Tests:**

- The December $2,000 example moves the payoff date, interest saved and the chart in December
  only, and every other month's figures stay identical to the cent.
- Current month: a partly paid row counts only what's left, and a payment plus the planned extra
  is never counted twice.
- Overflow past payoff rolls to the next rung. *Let the plan decide* follows avalanche and snowball.
- Budget row and totals: only the viewed month changes, and only the counted part counts.
- Link refusals.
- Isolation, VIEWER, CSRF, and an upgrade IT on demo data proving nothing moves.

#### As built (backend, #68)

The server half is in; the web and phone halves land later in the same ticket. A client that
ignores everything below keeps working: every addition is a new route or a new optional field, and
the server upgrades first.

- **Storage (V50).** Additive. `debt_planned_extras` (`household_id`, nullable `debt_id`, `month`,
  `amount`, `note`, `version`) with composite foreign keys, cascade from the debt, `amount > 0`, the
  first of a month between 1900 and 9999, and indexes on `(household_id, month)` and
  `(household_id, debt_id)` (plus one led by `debt_id`, which the foreign key needs). `debt_payments`
  gains `planned_extra_id` and `planned_extra_part` with the column-list `ON DELETE SET NULL
  (planned_extra_id)`, a check that the part is positive and at most the amount, and a check that
  both are set or neither is. Those two checks forbid the state a bare `SET NULL` would leave (an id
  cleared, a part kept), so a `BEFORE DELETE` trigger on the planned extras clears both, and bumps
  the payment's `version`; the foreign key's own action is the backstop that then finds nothing.
  `payoff_plan_snapshots.cause` (`PLAN` default, or `PLANNED_EXTRA`) is the one new column on an
  existing table. **A household holds at most 600 rows**, past ones included (`409
  planned-extra-limit-reached`).
- **Where the projection reads them.** `PlannedExtraLedger` reads the household's rows and what has
  been paid against them once per request (one query with no rows) into a `PlannedExtraBook`, and
  `PlannedExtras` hands one currency's ladder a month-indexed map: one hash probe per projected
  month, never a scan. Past months are dropped, an archived debt's rows are dropped, a row for a
  debt that has cleared joins the pool (it rolls on), and a *Let the plan decide* row is in the
  base currency only. `PayoffLadder.project(…, plannedExtras)` runs the one allocation it always
  did and, in a month with rows, a second with the planned money added, so each rung's row says how
  much of its payment a planned extra added (`ProjectionMonth.plannedExtra`, the schedule's new
  column). A debt's row is given to that debt first, up to what it owes, and what it cannot take
  rolls down with the pool; a debt that takes no roll-over still takes a row that names it. What no
  rung can take stays unspent, which is the plan's *not needed*, and is never handed back as
  `returned`. The regular extra, the standing allocation and `rollOver` are computed without
  planned extras, so none of them moves.
- **The early exit stays a bound.** `clearsNothingEver` adds the fullest month of planned extras
  inside the 600 months to the most a month can pay, rather than switching off when any row exists,
  so a row beyond the window changes nothing and scheduling rows cannot make a plan unbounded.
- **The current month, and the double count.** A current-month row counts `max(0, amount − Σ linked
  parts)`, as specified. The payments that carry those parts are also taken out of what month 1
  treats as already spent from the regular month (`firstMonthOf` in `PayoffPlanService`): they are
  the row's money, and leaving them in would charge the month's regular amount for a payment the
  row already accounts for. A $2,000 row with $1,500 linked adds $500 and the month keeps its whole
  regular amount; deleting the payment returns the month to the regular amount plus $2,000.
- **Two readings of "counted".** `counted` on a planned extra (the CRUD list, the plan's upcoming
  list) is the plan's: what is left in the current month. What the budget counts is the whole
  `amount` for the current month or a later one, paid or not, because logging a payment never
  moves What's left; it is `breakdown.debtPayments.plannedExtras[].counted`. Both are nothing for a
  past month, for an archived debt, and where no base-currency debt in the plan can take the money
  (a *Let the plan decide* row, or a row for a debt that has cleared). The budget does not run a
  projection to find how much of a row the ladder can absorb, as `extraFor` does not: a row is
  counted whole, and a row bigger than everything the plan still owes is therefore counted whole.
- **Budget.** `breakdown.debtPayments.plannedExtras[]` is `{ id, debtId, debtName, target, amount,
  counted }` for the viewed month, base currency only, always present (empty with none). It is
  counted in `debtPayments.amount`, `debtPayments`, `committed` and `left`, from the same objects
  that are listed, so a row and a total cannot disagree. The weekly check-in's figure is derived
  from `left` (ADR-0040), so it falls by the same amount in that month and in no other.
- **`target`** is `{ debtId, name, reason }`: the debt that takes the money (a debt's own row, or
  for a *Let the plan decide* row the first rung that takes roll-over and still owes after the
  plan's own payments in the row's own month, #134, #146), or no `debtId` with
  `reason` `no-rung`; a debt's row carries `archived` or `paid-off` (it rolls on to the top rung).
  Never stored.
- **Routes.** `GET /api/debt-plan/planned-extras` (`debtId`, `month`, `from`, `page`, `size`; the
  usual page envelope, the read bounded by the 600-row cap), `POST`, `PATCH /{id}` (with `version`;
  `debtId` and `note` may be set to null), `DELETE /{id}`. Each row: `id`, `debtId`, `debtName`,
  `month`, `currency`, `amount`, `note`, `paid`, `remaining`, `counted`, `target`, `notNeeded`
  (only on the plan's upcoming list), `version`. A past month on create or move is `422
  planned-extra-month-past`; a row already past is history: listed, not editable, deletable; a row
  with payments linked to it cannot move month or debt or go below what is paid (`422
  planned-extra-has-payments`, `params.reason` `has-payments` or `below-paid`); an archived debt
  is `409 conflict`.
- **The cap (#128).** A create or an update that changes a row's amount, month or debt is refused
  `422 planned-extra-over-balance` when the amount would overpay the debt in the row's month. The
  most a row can be is the debt's opening balance for that month, plus that month's interest, minus
  everything else the plan already pays it then (its minimum or regular payment, its share of the
  regular extra, rolled-over money and the other planned extras), floored at `0`. It is read from
  the plan's own projection without this row (an update leaves out the row being edited), so
  exactly the maximum clears the debt in that month with nothing overpaid and one cent more is
  refused. A debt the plan clears that month or earlier even without the row has a maximum of `0`.
  A *Let the plan decide* row is capped at that figure for **the rung it pays that month** (the
  debt its picker names, `targetDebtId` below), never the sum across the ladder (owner, 0.6.11):
  the picker promises one debt, so money past it would be an extra nobody chose; a second extra
  covers the next debt. With no rung owing that month the cap is `0`. The sheet says *"At most $X:
  that clears {rung} that month."*; an older server without `targetName` keeps the whole-plan
  sentence, which is true of its whole-ladder cap.
  `params`: `field` (`amount`), `maximum` (a plain money string, in the row's currency) and `month`
  (`2026-12`). Only writes are checked: rows already over the cap stay listed and counted as
  before, and an edit that leaves amount, month and debt alone (a note) is not refused. A debt that
  is archived is not checked.
- **Limits (#128).** `GET /api/debt-plan/planned-extras/limits?month=2026-12[&excludeId=<row>]`
  (any member, `VIEWER` included) returns `{ month, limits: [{ debtId, currency, maximum }] }`: the
  *Let the plan decide* limit first (`debtId` null, base currency), then one per open debt, each
  `maximum` the figure above that the write is checked against (`excludeId`: the row being edited,
  left out of the projection). A `maximum` of `0` means the debt is cleared that month without the
  row, so the picker leaves it out; a row being edited keeps its own debt in the list (#124). A
  past month is `422 planned-extra-month-past`. The sheet shows *"at most $X"* from `maximum`.
  The *Let the plan decide* entry (and only it) also carries optional `targetDebtId` and
  `targetName` (#134): the rung its money pays in the month asked, from the same projection. Both
  are absent when no rung still owes then. The sheet words its first option from them: *"(X now)"*
  for the current month, *"(X in June 2027)"* for a later one, plain when absent. A server without
  them leaves the label as it was (today's rung, named *now*).
  Each limit also carries an optional `figures` object (owner, 0.6.11): `{ opening, interest,
  planPayment, otherExtras }`, plain money strings for the month asked: what the debt owes at the
  start, that month's interest, what the plan pays it (minimum or regular payment, its share of
  the regular extra and rolled-over money) and the other planned extras (the row being edited left
  out). `opening + interest - planPayment - otherExtras`, floored at `0`, is `maximum`. On *Let the
  plan decide* it is the target rung's. Absent when the plan has no row for the debt that month
  (cleared before it, or past the plan's end). The sheet shows it as a short breakdown above the
  amount, so the person sees the balance the extra would pay down; a server without it shows only
  *"at most"*.
  `GET /api/debt-plan` needs no change: its rungs already carry `payoffMonth`.
- **Payments.** `plannedExtraId` and `plannedExtraPart` are optional on the log and on the edit
  request, and on the response. With an id and no part the part is what is left of the row, capped
  at the payment. A refusal is `422 planned-extra-link-invalid` with `params.reason`: `month-differs`,
  `other-debt`, `currency-differs` (a *Let the plan decide* row is in the base currency),
  `part-exceeds-payment` or `exceeds-planned-extra`; a part with no id is `400`; an id that is not
  this household's is `404`. The check runs with the debt's row lock held and then the planned
  extra's (`DebtLocks.lockPlannedExtra`, always in that order, so two writers wait and never
  deadlock): a *Let the plan decide* row takes payments to any debt, so the debt's lock alone would
  let two payments to two debts both fit. An edit releases the old link before it moves anything and
  sets the new one last, because deciding it runs a query and a query flushes the lowered amount
  against a part still recorded.
- **Snapshots and the history (#73).** Every write writes a `PLANNED_EXTRA` snapshot (one per
  currency per instant). The history reads plan snapshots only: a planned extra neither starts a
  plan's history, nor adds a `PLAN_CHANGED` marker (even under `CUSTOM`, where every plan snapshot
  is one), nor marks the history dirty, because nothing a rebuilt history reads changed (past
  balances do not move). `paidByMonth[].plannedExtra` is the sum of linked parts in the month, or
  null with none.
- **The plan response** gains `plannedExtras[]` (this month and later, for debts still in the plan
  and for *Let the plan decide*), and a schedule month gains `plannedExtra`. Nothing else moves:
  with no rows, `GET /api/debt-plan`, the schedule and the summary differ from the previous release
  by those empty or null fields only.
- **Decisions made building it.**
  1. Linked parts leave month 1's already-paid, so a payment and its row are not counted twice.
  2. A `BEFORE DELETE` trigger clears a payment's link and part together (bumping `version`), so the
     both-or-neither check holds on a row or debt delete.
  3. `payoff_plan_snapshots.cause`: planned-extra snapshots neither start a plan's history, nor mark
     it, nor add a milestone; the history query filters `Cause.PLAN` in SQL.
  4. The plan's `counted` is what is left of the current month; the budget's is the whole amount.
  5. The link is validated under the debt's lock, then the planned extra's `FOR UPDATE` lock.
  6. The 600-row cap is now race-free: create locks the household row (`FOR NO KEY UPDATE`) first.
  7. Past rows are read-only and deletable; a row with payments cannot move, retarget or drop
     below what is paid; an archived debt takes no new row.
  8. New fields are always present (`plannedExtras: []`, `plannedExtra: null`).
- **Review fixes.**
  - A note-only or no-change `PATCH` saves the row but takes no snapshot.
  - A retarget into another currency without an `amount` is `422 planned-extra-amount-required`.
  - A payment edit that does not mention the link keeps it (part capped at a lowered amount) or
    drops it (payment moved to another month); only a client that sets the link is refused.
  - `PageResponse.of` computes the offset in `long`: a huge `?page=` is an empty page, not a 500.
  - Isolation tests: another household's debt or row, on create, retarget and payment edit, is a
    `404` identical to an id that is nobody's; `?debtId=theirs` is an empty page.
- **Tests.** `PayoffLadderPlannedExtrasTest` (the ladder, and a seeded property that no rows
  computes what it did), `PlannedExtrasIT` (the December example with every other month identical,
  the current month and no double count, overflow, both strategies, the budget, every link
  refusal, concurrency, archived and deleted rows, isolation, VIEWER, CSRF and the bearer
  transport, the history) and `PlannedExtrasUpgradeIT`, whose expected figures were recorded from
  the release before this one on the same data. The committed fixtures were regenerated: only the
  new optional fields were added.

#### As built (web, #68)

- **Payments tab:** a *Planned extra payments* card beside Kept balances, from `GET
  /api/debt-plan/planned-extras?debtId=`. Rows this month and later come first, then past months
  as history. A past row is deletable and never editable. A row with payments linked has its month
  and debt locked in the sheet, and the server's `planned-extra-has-payments` reason is shown. A
  VIEWER sees the rows and no control. A server a release behind (404) draws no card.
- **Budget page:** *Add a planned extra debt payment* for the viewed month (this month or later,
  members only, only when the breakdown carries `plannedExtras`). The picker lists *Let the plan
  decide (Visa now)* first; the name is the rung the plan pays in the month on the sheet (the
  limits' `targetName`, #134), so a later month reads *(Jordan Card in June 2027)*. Each `breakdown.debtPayments.plannedExtras[]` row is its own line under Debt
  payments, at its `counted`.
- **Plan page:** an *Upcoming planned extras* list under the chart, per currency, with *Not needed*
  where `notNeeded`. *Paid each month* says *of which planned extra* when non-zero. The planned-extra
  column is on the debt's Schedule tab (the only schedule there is), shown only when a month has one.
- **Log a payment / Pay extra:** the link *Counts toward {Month}'s planned extra* appears when the
  debt has an unpaid row in the payment's month (own, or *Let the plan decide* targeting it). A plain
  payment leaves it off; Pay extra turns it on. The part is pre-filled with what is left, capped at
  the payment, and follows the amount until edited. `plannedExtraId` and `plannedExtraPart` are sent
  only when linked. Pay extra on the plan opens the debt page with `?payExtra`; on a card-ledger
  debt the debt page then opens Pay a card for that card with the planned extra counted (#172). The
  web has no payment-edit screen; the correction request types carry the link fields for it.
- **Change or remove a planned extra (#124, web):** each row gets *Edit* and *Delete* in the two
  places that list a household's rows without a debt-scoped card: the Budget page's rows under Debt
  payments, and the Debt plan page's *Upcoming planned extras*. This is the only way to reach a
  *Let the plan decide* row (no `debtId`), which a debt's card never lists. Both reuse the debt
  page's sheet and delete confirmation (and its `planned-extra-has-payments` reason). Members only; a
  VIEWER sees the rows and no control. A past month has *Delete* and no *Edit*; a row with payments
  linked has its month and debt locked in the sheet. The plan page already holds the full rows
  (`plan.plannedExtras[]`); the Budget breakdown row carries only `{ id, debtId, debtName, target,
  amount, counted }`, so *Edit* reads `GET /api/debt-plan/planned-extras?month=` and finds the row by
  id for its version, paid state and note. After a change the page re-reads its own data.
- **Not built:** the *"Visa is paid off with $X to spare"* warning, as no API field carries it.

#### As built (phone, #68)

The same screens as the web, in `mobile/lib/features/debt/` (`domain/planned_extra*.dart`,
`presentation/planned_extra_sheet.dart`) with the web's strings. Needs a server with the #68 routes;
against a release behind (404) every part below is simply absent.

- **Payments tab:** a *Planned extra payments* card from `GET /api/debt-plan/planned-extras?debtId=`,
  rows this month and later first, then past months as history. A past row has Delete and no Edit. A
  row with payments linked has its month and debt locked in the sheet. The server's `422` reasons
  (`planned-extra-has-payments`, `planned-extra-month-past`, the link reasons) are shown through the
  usual `error.<code>.<reason>` lookup. A VIEWER sees the rows and no control. The sheet's month is
  a drop-down of this month and the next sixty (the row's own month is added if it lies outside).
- **Budget:** each `breakdown.debtPayments.plannedExtras[]` row is its own line under Debt payments
  at its `counted`, with *"No debt can take it, so it is not counted."* at zero. *Add a planned
  extra debt payment* is offered to members for this month or a later one, only when the breakdown
  carries `plannedExtras`. The sheet names the month; the picker lists *Let the plan decide (Visa
  now)* first.
- **Plan and schedule:** *Upcoming planned extras* per currency under the chart (*Not needed* where
  `notNeeded`), *of which planned extra* under a month of Paid each month, and on the debt's
  Schedule tab a *Planned extra: $X* line in the months that have one (the phone's rows stand in
  for the web's column).
- **Log a payment / Pay extra:** one sheet, `LogPaymentSheet(payExtra:)`. The link *Counts toward
  {Month}'s planned extra* is off in a plain payment and on in Pay extra; the part is pre-filled
  with what is left, capped at the payment, and follows the amount until edited. Pay extra starts
  from what is left of the month's open row, else blank, never the regular payment, and offers
  neither one-tap amount. `plannedExtraId` and `plannedExtraPart` are sent only when linked.
- **Pay extra** is on the debt page and on each plan row (titled *"Pay extra on Visa"*); hidden for
  a VIEWER, and on the debt page for a paid-off one. From the plan it opens the sheet in place,
  where the web navigates to the debt page with `?payExtra`. For a card-ledger debt it opens Pay a
  card for that card with its planned extra counted (#172; it was hidden before).
- **Not built:** the *"paid off with $X to spare"* warning (no API field), and a payment-edit screen
  (the phone has none; the web has none either).

#### As built (phone, #124)

A *Let the plan decide* row has no debt, so it never shows on a debt's *Planned extra payments*
card. It is listed on the Budget and on the plan, and both now carry its controls.

- **Where:** each planned-extra row under Debt payments on the Budget, and each row of *Upcoming
  planned extras* on the plan screen, has **Edit** and **Delete** buttons, named for the debt (or
  *Let the plan decide*) and the month for a screen reader, since several rows share a month.
- **Rules, as on the debt page:** members only (a VIEWER sees the rows and no control; the server
  still enforces the role). A month that has passed offers Delete and no Edit. A row with payments
  counted toward it has its month and debt locked in the sheet, and the server's
  `planned-extra-has-payments` refusal is shown in its own words.
- **One implementation:** `presentation/planned_extra_actions.dart` holds the confirm-and-delete
  flow (`confirmDeletePlannedExtra`, also used by the debt page), the edit sheet opener and the
  buttons (`plannedExtraButtons`). The Edit sheet is `PlannedExtraSheet(row:, pickDebt: true)`, so
  the debt can be changed or set back to *Let the plan decide*.
- **The Budget's row is thin:** `breakdown.debtPayments.plannedExtras[]` carries
  `{ id, debtId|null, debtName|null, target, amount, counted }`, with no note, paid part or
  version. Edit and Delete first read the whole row with the existing
  `GET /api/debt-plan/planned-extras?month=` (`plannedExtraReaderProvider`) and pick it out by
  `id`. A row somebody else deleted meanwhile is gone from that list; the page re-reads and the row
  disappears. The plan's rows are whole already.
- **Refresh:** a successful write bumps the data revision, so the Budget and the plan re-read. A
  `409` or `404` refusal re-reads them too.
- **Server:** no change; works against any server with the #68 routes.

### Payments

**A `DebtPayment` is a plan record that can record its own transaction** (ADR-0035, amended by
ADR-0045 in #88). Only a real `Transaction` is ever income or expense, and the app must not become
the authority on whether money moved without the person saying so. So logging a payment **writes no
transaction and moves no account balance by default**, and it carries a nullable `transactionId`
naming the real movement when one is known — the same shape, and the same optionality, as
`bill_occurrences.transaction_id`. **When the person names the account it was paid from and asks for
it to be recorded** (`recordTransaction: true`, see *Recording the payment* below), the same save
also writes the money-out transaction in that account, exactly as a bill's *Paid from* does; the
payment owns that transaction (`recorded_transaction`) and deleting the payment deletes it.

This used to read "a deliberate departure from `transfers.md`": a debt payment is a statement about
a balance held by a third party, of which the money leaving the account is only one half, and that
half is very often already in the ledger or about to arrive by import. That is still why recording
is opt-in per payment, why a payment that names an existing `transactionId` records nothing, and
why a later import offers the recorded row as *Same one* rather than adding a second.

This is a deliberate departure from `transfers.md`, where creating a transfer *does* write two
transactions (ADR-0033). The difference is what the household asked for: a transfer is an
instruction to record a movement between two accounts it owns, and both legs are rows in its own
ledger. A debt payment is a statement about a balance held by a third party, of which the money
leaving the account is only one half — and that half is very often already in the ledger, or about
to arrive by import or sync. Writing it would duplicate it. This is the kind of call that deserves
its own ADR; see [Open questions](#open-questions).

Consequences, stated so nobody rediscovers them:

- **The debt's balance derives from its payments; the account's balance moves only if the payment
  was recorded.** A household that logs a debt payment without recording it (an older client, or a
  household that imports statements) has a correct debt balance and an account balance that is too
  high. The same gap bills have, for the same reason, and the same fix: *Record the payment*.
- **A transaction settles at most one debt payment, ever**, enforced by a unique index — ADR-0031's
  argument about one transaction and one envelope entry, and the same rule bills apply across
  occurrences. Counting one charge against two debts would understate both balances plausibly.
- **Deleting the linked transaction does not delete the payment and does not move the balance.** The
  foreign key is `ON DELETE SET NULL (transaction_id)` — the column-list form, because a bare `SET
  NULL` would try to null `household_id` too and the delete would fail (`transactions.md` learned
  this on `category_id`). The payment stands with its link cleared, its provenance unchanged, and a
  row that says the charge it came from is gone. The alternative — removing the payment with the
  transaction — would mean tidying up a mistyped ledger row silently changed what the household
  owes.
- **`provenance` says how the row got here**, exactly as `statusSource` does for a bill:
  `USER_LOGGED`, `AUTO_MATCHED`, `STATEMENT_CORRECTION`. Slice 10 writes `USER_LOGGED` and
  `STATEMENT_CORRECTION` only. `AUTO_MATCHED` needs a connected account (slice 16); the column
  exists now so that a figure somebody asserted never becomes indistinguishable from one the app
  inferred.

**The split: interest is charged once per debt per calendar month** (ADR-0043, decided by the
owner on 2026-11-27). The **first** payment recorded for a debt in a calendar month, by the
payment's date, carries that month's interest, `round(balance × apr ÷ 100 ÷ 12, minor unit,
HALF_EVEN)` on the balance at the time. **Every further payment for that debt dated in the same
month has interest 0** and is all principal. `principal` is `amount − interest` and `balanceAfter`
is the previous balance minus `principal`. `interest + principal = amount` exactly, by construction:
the interest is rounded and the principal takes the remainder, so no payment ever loses or invents
a cent. Because the interest is a whole number of cents, a payment in cents splits into two cent
figures that each display exactly and still add up, and the balance it leaves is on the cent grid
too.

Until this rule, every payment was charged a whole month of interest, so two payments in one month
paid two months. Slice 14's check-in found it: a $63 surplus on the canvas Visa (22.9%) was charged
$117.94, its balance went up, and the payoff moved later. Slice 14 patched only the check-in, with
a special case on `CHECK_IN`. That special case is gone. **One rule applies to every way a payment
is recorded**: by hand, a past payment, the check-in's bill prompt (_"Also record this against
…"_), and its surplus. All of them build the row through `DebtPaymentService.draft`, which asks
`MonthInterest.decide`, the only place the decision is taken. A statement correction is not a
payment: it carries no interest and never books a month.

The canvas Visa, $6,180.00 at 22.9%, accrues `6180 × 22.9 ÷ 1200 = 117.935 → $117.94` a month:

| Recorded | Date   | Interest | Principal | Balance after | Why                                 |
| -------- | ------ | -------- | --------- | ------------- | ----------------------------------- |
| $445.00  | Aug 5  | $117.94  | $327.06   | $5,852.94     | August's first payment              |
| $50.00   | Aug 20 | $0.00    | $50.00    | $5,802.94     | August's interest is already booked |
| $445.00  | Sep 2  | $110.74  | $334.26   | $5,468.68     | September's first payment           |

How the edge cases are decided, so nobody re-derives them:

1. **"First" is read off the stored rows, not the order things arrive in.** A month is _booked_ when
   a stored payment for the same debt, dated in that month, carries non-zero interest. A payment
   back-dated to earlier in a booked month (a $100 payment dated Aug 3, logged after the Aug 20
   one above) is principal only. The month's interest is already in the history, and the stored
   split of the payment that carries it is **not rewritten**. Splits are stored as at the time,
   because they record what was true then and a statement may have corrected them since (_What is
   stored and what is recomputed_, above). A month whose only rows carry no interest (a statement
   correction, a payment made while nothing was owed, a slice-14 check-in row stored
   principal-only) is not booked. Its next payment carries the interest, so the month never loses
   it.
2. **Deleting the payment that carried a month's interest un-books that month.** The API allows it
   (`DELETE /api/debts/{id}/payments/{paymentId}`). The other payments in that month keep their
   stored principal-only splits, because history is not re-split. **The next payment recorded in
   that month carries the interest again**, against the balance at that time. If none is, the month
   stands uncharged until a statement says otherwise, and the confirmation's correction row is
   where the difference shows. Never lost silently, never charged twice. For example: delete the
   Aug 5 carrier above and the $50 stays $0.00 / $50.00. The balance is $6,130.00, so a $100
   payment logged on Aug 20 carries `6130 × 22.9 ÷ 1200 = $116.98`, its principal is −$16.98, and
   it leaves $6,146.98. August is charged $116.98, once. **A correction (`PATCH`) that moves a
   payment carrying interest into another month that is already booked makes it principal only**,
   as a payment logged there would have been, and un-books the month it left. Moving a
   principal-only payment never gives it interest, because that would be a split against a balance
   from another day.
3. **A check-in surplus that is the month's first payment carries the month's interest.** In the
   canvas week the regular Visa payment is due on the 28th and the check-in is on the 21st, so the
   surplus comes first. At 22.9%, $63 carries $117.94: principal −$54.94, balance after $6,234.94,
   **higher than before**. The regular $185 later in August is then all principal, so August ends
   at $6,049.94, exactly $63 below the $6,112.94 the regular payment alone would leave. The month is
   charged once. Three consequences are built in:
   - **(a) No projection charges the booked month again.** The plan's month 1 is the current month
     (`PayoffPlanService.firstMonth`), and a debt's own projection starts at its next payment
     month, often this one. Each charged month 1 its interest on today's balance. That is right
     when the month is unbooked and a double count when it is booked. Now `DebtFacts` carries
     whether the current month is booked, and a projection whose month 1 is that month charges it
     nothing: `FirstMonth.interestBooked`, carried on `LadderDebt` in the ladder and on `DebtTerms`
     in `DebtTermsSolver`'s projection, payment search and rate search. `monthsLeft`, `payoffMonth` and `totalInterestLeft` all follow from those. The
     check-in's what-if (`PayoffPlanService.oneOffPayment`) is told whether the surplus would book
     the month, so the projection after it does not charge the month a second time.
   - **(b) The guarantee holds: a surplus never moves the payoff later, and never makes total
     interest higher than not paying it.** The plan after the surplus starts $63 lower than the
     plan without it, once the booked interest is counted on both sides. On the demo ladder ($905 a
     month, avalanche) the plan projects $2,847.88 of interest without the surplus. With it, the
     plan projects $2,701.45 plus the $117.94 already booked, $2,819.39 in all, $28.49 less. The
     Visa clears in Dec 2027 either way. Without (a) it would have been $2,874.29 + $117.94 =
     $2,992.23. The canvas test's "never later" assertion fails if (a) is removed: the canvas's
     24.99% Visa then moves later. `PayoffLadderTest` asserts the property over 200 random
     surpluses, booked and unbooked.
   - **(c) The copy explains a balance that rises.** The preview carries `monthInterest`
     (`CARRIED` · `ALREADY_CARRIED` · `NONE`) and `interestMonth`, and the check-in's debt choice
     carries `monthInterest` (the interest the surplus would carry, or null). The web and the phone
     word them: _"This includes August 2026's interest of $117.94. Interest is charged once a month,
     on the first payment dated in that month…"_, _"No interest on this one: August 2026's interest
     was charged on an earlier payment…"_, and on the check-in, _"It would be Visa's first payment
     this month, so it carries this month's interest of $117.94…"_. Neither client computes
     anything.
4. **Confirmed estimates and the check-in's matched charges take the same path.** There is one
   split function, `DebtPaymentService.draft` → `MonthInterest.decide`, and every writer of a
   payment row calls it: `log` (by hand, a bill occurrence's _"also record this"_, and the
   check-in's bill prompt for a marked or attached charge), `logFromCheckIn` (the surplus), and both
   previews. The two rows that are not payments do not split: a balance confirmation's
   `STATEMENT_CORRECTION`, which carries interest 0, and confirming an estimate, which writes only an
   anchor. `AUTO_MATCHED` has no writer yet (slice 16). When it gets one, it must call `draft`.
5. **Two payments at once cannot both take the interest.** Every payment write (`log`,
   `logFromCheckIn`, `correct`, `delete`, and `DebtService.confirmBalance`) first locks the debt
   row `FOR UPDATE` through `DebtLocks`: a household-scoped find, then `EntityManager.refresh` under
   `PESSIMISTIC_WRITE`. The second writer waits, then sees the first one's row. **The lock is a
   refresh, not a query**, because a query hands back an entity the transaction already loaded
   exactly as it was loaded. A check-in completion reads its picture (and so its debts) before it
   writes, so a locking query would have let it decide against a paid-off flag or an anchor from
   before the wait (`DebtLockingIT.a_completion_decides_against_the_debt_as_it_is_once_locked…`).
   **Every wait is bounded**: `DebtLocks` sets `SET LOCAL lock_timeout = '3s'` before it locks, and
   running out, like losing a deadlock, is `PessimisticLockingFailureException`, which
   `ApiExceptionHandler` answers with a retryable **`409 record-busy`** in the normal problem shape
   (_"Someone else is changing this right now. Nothing has been saved — try again in a moment."_ on
   both clients). Without the bound, a transaction that hung holding a debt would hold every writer
   to it, and the request thread with them. The two writers that take debt rows without
   `DebtLocks.lock`, your own order and a debt's delete, set the same bound
   (`DebtLocks.boundWaits`, `DebtLockingIT.your_own_order_and_a_delete_on_a_held_debt…`), and the
   handler logs which lock failure it was at `DEBUG`, the exception's class only. **A debt deleted
   while a writer waits for it is `404`, not `500`.** `DebtLocks` locks the row by id (`SELECT id …
   FOR UPDATE`, household-scoped) and only then refreshes the entity. PostgreSQL re-checks a row it
   waited on and returns nothing when it has gone, so the writer finds no debt: `404` for a payment,
   and for a completion a skip, after which the write that names the debt answers `409
   check-in-stale`, subject gone. Refreshing a row that no longer exists throws
   `EntityNotFoundException` and marks the transaction for rollback, which surfaced as a `500`
   (`DebtLockingIT.a_debt_deleted_while_a_payment_waits…`, `…_a_completion_waits…`). `@Version` could not do this, because a payment does not touch
   the debt row unless it settles it. Without the lock, six concurrent $100 payments produced three
   or four interest-carrying rows. With it, exactly one (`MonthInterestIT`). The preview reads
   without the lock: it writes nothing, and a stale preview is corrected by the recorded split.
   **A transaction that writes to two debts takes both locks first, in one global order** (the id's
   text, which is PostgreSQL's `uuid` order): `DebtPaymentService.lockInOrder`, which a check-in's
   completion calls before it records a bill prompt's payment and the surplus. Each write would
   otherwise lock its own debt in item order, and two transactions taking the same two debts the
   other way round deadlock. **Setting your own order** (`PayoffPlanService.applyCustomOrder`), the
   one other write that touches several debt rows, writes them in the same order
   (`DebtLocks.lockOrder`). Two writes outside this rule are recorded rather than reordered:
   deleting an account or a bill nulls `debts.account_id` / `debts.bill_id` (`ON DELETE SET NULL`)
   in whatever order PostgreSQL visits the rows. A bill links at most one debt (`bill_id` is
   unique), so it takes one debt row and cannot deadlock on debts alone. An account can link
   several. If such a delete does deadlock with a completion, PostgreSQL aborts one of the two and
   that one is answered `409 record-busy`, with nothing half-written. `DebtLockingIT` proves the
   completion's order deterministically, and proves the locks on
   `correct` (six concurrent moves into one month leave one carrier, not six), `delete` (a delete
   racing a payment never leaves a debt settled with a balance) and `confirmBalance` (a statement
   racing a payment still chains in the history).
6. **Existing data is not rewritten.** No migration touches a stored row. Slice-14 `CHECK_IN` rows
   keep their principal-only split, and because they carry no interest they do not book their month
   (rule 1). Months that were charged twice before this change stay charged twice in the history,
   and the next statement confirmation reconciles the balance. No schema change was needed:
   `ix_debt_payments_debt_paid_date` already serves the month look-up, and "this row carries the
   month" is `interest <> 0`, not a second column that could disagree with it.
7. **A month's interest that rounds to $0.00 books nothing, and that is the right answer.** What the
   rule guarantees, stated exactly, is **at most one non-zero interest charge per debt per month**.
   `round(balance × apr ÷ 1200)` is zero only on a dust balance, `balance × apr < 6` in dollars:
   under $6 at 1%, under 27 cents at 22.9% (`MonthInterestTest`). Such a first payment charged the
   month nothing. A later payment in the same month then carries interest only if the balance
   grew in between, which only a statement correction does, and that is the month's one real
   charge, on the balance the statement gave. A marker column to treat the zero row as the carrier
   was considered and rejected: it needs a migration and a three-state rule for old rows (slice-14
   check-in rows carry interest 0 and must not book their month), to prevent a case that charges
   at most one real month of interest anyway.
8. **The month comes from the household's date, so the server accepts it** (`DebtDates`). There is
   no household time zone, and the server's clock is UTC. A household in Sydney paying on the
   morning of Sept 1 is still on Aug 31 by the server. Refusing Sept 1 as "in the future" would
   push them to date it Aug 31, into a month already booked, and September would never be charged.
   So a `paidDate` on log, preview and correct, and a `balanceDate` on a debt or a statement
   confirmation, may be **as late as today in UTC+14**, the latest date anywhere on Earth: the
   device's own date is always accepted, and the interest month follows it
   (`MonthInterestIT.a_payment_dated_the_first_by_a_household_east_of_utc…`: at 23:00 UTC on Aug 31
   a payment dated Sept 1 carries September's interest, `111.69 / 333.31 → 5,519.63`, and a Sept 2
   payment is principal only). The slack is the same as the check-in's week range and reporting's
   months. The same dates may be **no earlier than 1900-01-01**: `-5000-01-01` parsed and reached
   PostgreSQL as a `500`, and is now `400 validation-failed` naming the field. The web and phone
   date pickers stop at the device's own today, so the slack is never offered, only accepted.
   **The check-in's bill payments take the household's date too.** The completion carries the
   device's own date (`today`, `weekly-check-in.md`, Completing a check-in), within today somewhere
   on Earth. A bill marked paid, and its debt payment, are dated that day
   (`MonthInterestIT.a_bill_marked_paid_on_the_first_east_of_utc…`: at 23:00 UTC on Aug 31 a store
   card marked paid with `today` Sept 1 records `2026-09-01 · 3.08 / 21.92`, September's first;
   dated by the server it was Aug 31, all principal, and September went uncharged). Taking the
   occurrence's due date instead was rejected: it invents a payment date, and a late payment would
   land in the month it was owed, not the month it was paid. A matched charge's payment keeps the
   charge's own date, capped at the device's day, or, from a client too old to send one, at the
   latest date on Earth, so a true date is never moved into the month before (`HouseholdDay`).
   **The check-in's surplus keeps the server's date** (`balances.today()`, UTC): its preview, the
   debt choice's _"carries this month's interest"_, is computed by the server before the
   completion, and a payment dated differently from its preview would record a split the household
   was not shown. Near a month boundary that can put the surplus in the household's previous month.
   It is still charged by the one rule there, so no month is charged twice. The month it lands in
   may be a day off the household's calendar, which is the same accepted risk as reporting's months.

**A statement wins.** When the household confirms a balance that disagrees with the arithmetic, the
difference is recorded as a `STATEMENT_CORRECTION` payment row — *"Statement corrected +$4.10"* —
and the anchor moves. History is never silently adjusted to agree with the present.

**Overpaying is not clamped.** A payment whose principal exceeds the balance takes it below zero and
the screen says the debt is overpaid by that amount. Clamping would hide a real error in somebody's
favour, and bills already set the precedent that a figure is rendered negative when it is negative.

**Using the bank's row.** `POST /api/debts/{id}/payments` takes an optional `bankMatchToken`
instead of `recordTransaction` or `transactionId`: the payment links the synced row, takes its date,
records nothing, and deleting the payment keeps the row ([bank-connections](bank-connections.md),
rule 30).

### Match a row to a debt, and Count the extra (#170, 0.8.0)

The owner's request: an extra debt payment could be linked only to a row the bank synced, and only
from the Pay extra sheet. Now any money-out row can be named as a debt's payment, and starting from
the row.

**Match to a bill or debt** (web: the transaction dialog; phone: the transaction sheet). #163's
*Match to a bill* button is renamed; it stays **one button**, in the form's body (not the sticky
footer), and never on a split row. It opens *Match this row to*: the month's active bills (as
before, only for a row with a payee: a bill choice saves the payee as a statement name) and the
household's **open debts** (not archived, not paid off, in the row's currency, and **not a card the
plan reads from its account**, `balanceFromAccount`, which is paid with *Pay a card*; when the
household has one, a line says *"Paying a card? Use Pay a card on Transactions."*). Each is a chip,
and **a tap applies it**: the form keeps its one Save and Cancel (owner, 0.8.0).

- Picking a debt calls `POST /api/debts/{id}/payments` with `transactionId` (the row),
  `paidDate` and `amount` from the row and `recordTransaction: false`. **No second row is written:
  the money already moved** (rule 13, ADR-0045). The account does not move; the debt does.
- With a planned extra for that debt in the row's month with something left (its own, or *Let the
  plan decide* sending it here, the log form's `openExtrasFor`), *Counts toward {Month}'s planned
  extra* appears under the result, unticked. Ticking it corrects the payment at once (`PATCH` with
  `plannedExtraId` and the part: what is left, capped at the row); unticking clears the link. The
  existing part rules apply, checked under the debt's and the planned extra's locks.
- A row already a debt's payment (the ledger's new `debtPayment` chip, *Debt: Car loan*) shows
  *Paid toward {debt}* and **Remove** in the button's place. Remove is `DELETE
  /api/debts/{id}/payments/{paymentId}`: the payment goes, **the row stays** (undo removes only what
  the item recorded, which is nothing). A payment that recorded its own row shows nothing there:
  it is removed from the debt page, which deletes its row.
- The button is offered on a money-out row that is not a transfer or a balance correction, when
  there is something to offer: a payee (for a bill), or a row nothing owns (for a debt), or the
  payment to remove.

**What the server accepts as `transactionId`** (`DebtLinks.requireSpendingRow`, under the row's lock
and then the debt's, for a log and for a correction that re-points the link). Any row the household
recorded, typed, imported or synced alike, that is: money out (`422 plan-link-not-applicable`,
`params.reason` `WRONG_DIRECTION`); not half of a transfer (`TRANSFER`), a card payment
(`CARD_PAYMENT`) or a card's interest or fee (`CARD_CHARGE`); in the debt's currency
(`FOREIGN_CURRENCY`); not split (`409 transaction-split`); owned by nothing else in the plan (`409
transaction-already-planned`: a bill, a paycheck, a goal, an envelope, a card payment's allocation,
cash back, an asset bought or sold, an investment move, or a debt payment a bill's mark logged for
it); and not already a debt payment (`409 conflict`, as before). The payment **takes the row's
date**, as a bank row's does, and may not be more than the row (`400 validation-failed`,
`params.reason` `more-than-the-row`); it may be less (a mortgage payment whose escrow is not the
loan's). Before #170 the server accepted any row of the household here; nothing the clients sent
relied on that.

**A linked row is owned.** Nothing else may claim it, and every route says so: a second debt (`409
conflict`), an envelope entry, a goal contribution, a bill's *Paid from* link or a paycheck's
deposit (`409 transaction-already-planned`, `RecordedTransactionGuard.requireNotRecordedByDebtPayment`,
which refuses a row any payment names, linked or recorded), a bill's attach (`409
transaction-already-planned`, `PeriodLedgerRepository.OWNED`),
the statement-name matcher (decides nothing), an investment filing (`409`), the bank's auto-pair
(`BankPairRowRepository` excludes `OWNED`), *Same one?* (`RecordedRows.amountHolds` says `DEBT`), and
**splitting** (`409 transaction-split`, `params.reason` `debt-payment`). A row a payment *recorded*
may still be split, as before (#96).

**A linked row keeps its amount, sign and month** while the payment names it (security review,
0.8.0): a ledger edit that changes the amount or sign, or moves the date into another month, is `409
transaction-pays-a-debt` (*"This paid toward a debt. Remove that payment first to change the amount
or month."*). Payee, category, note, status and a date in the same month stay editable. A
correction of the payment is checked against the row after both its changes, so a bigger amount or a
move to a smaller row is `400 more-than-the-row`, as a log is.

**One guard holds it** (`TransactionSplits.requireNotADebtPaymentsMoney`, `requireMonthKept`, and
`requireAmountKept`, which every writer that re-states a row's amount already asks), so every way a
row could change under its payment is refused the same way: a ledger edit, the bank's *Same one?*
amount (`takeBankAmount`), pairing two rows into a transfer by hand (`409 transaction-pays-a-debt`)
or any other way a row becomes a transfer leg (`TransferService.asLeg`), and the import's pairing,
which never offers such a row (`ImportLedgerRepository.findUnpairedBetween`; the bank's auto-pair
already leaves out every owned row). An import's *Same one* keeps such a row's month: the
statement's day is taken only within it. The edit reads ownership under the row's lock (taken after
the account's), linking a row moves its version so an edit read before the link is refused as
stale, and a correction locks the row its payment names before the debt.

**Count the extra** (in the one *Needs you*). When a money-out row matches a debt's bill by its
statement name (#163), its amount is **above the top of the bill's range**, and the row's month has a
planned extra for that debt with something left, the bill's usual out-of-range question is asked as
**"Count the extra $X toward {Month}'s planned extra?"**, with the detail *"Car loan: $450.00 on
Aug 19, 2026. Usually $342.00."*. `X` is the row less the scheduled amount (the bill's expected
amount on that date, not the top of its range), capped at what is left of the planned extra
(`ExtraCount`).

- **Yes, count it**: the bill date is marked paid with the row and the debt payment recorded,
  linked to the row, at the row's whole amount (the hand attach's `recordDebtPayment`, so the loan's
  escrow split applies as always), counting `X` toward the planned extra.
- **No, just mark paid**: the same, without counting the extra.
- **Not this bill** stays reachable under *Other answers*, so the item has two answers.
- **Undo** is the row's existing unlink from the bill (*See bill link*, *Unlink*): the date goes
  back to due and the debt payment the answer recorded goes with it, so the planned extra's
  progress and the debt's balance are exactly as before; the account never moved.
- The offer is worked out on every read and again under the row's and the item's locks when it is
  answered; an offer that has gone since (the planned extra deleted or paid) is `409 conflict` and
  nothing is written. It is never asked for a card read from its account.

**API (only grows).** The question stays `reason: OUT_OF_RANGE` and gains an optional `countExtra`
(`{plannedExtraId, month, amount, debtId, debtName}`, null on every other question), so a phone a
release behind asks its usual question and its *Mark paid* behaves as before. `POST
/api/bill-matches/{id}/mark-paid` gains an optional `countExtra` boolean; without it the answer is
the plain *Mark paid*. The ledger row gains an optional `debtPayment` (`{debtId, name, paymentId,
recordedTransaction}`). No migration.

**Bank-linked loans (#165).** A loan the bank keeps is re-anchored to the bank's figure each sync
through `DebtService.reanchor`, which absorbs the payments dated on or after the anchor's day. So a
payment linked to a row and then a sync whose figure already includes it leaves the debt at the
bank's figure, not that figure less the payment (`BankLoanIT.aPaymentLinkedToARow…`). A payment
linked *after* that day's sync shows below the bank's figure until the next sync re-anchors it.

**Tests.** `ExtraCountTest` (the extra and its edges, which planned extra), `DebtLinkIT` (typed,
imported and synced rows; the row's date; never more than the row; the planned extra; Remove keeps
the row; every refusal; envelopes and goals refusing a linked row; amount, sign and month held;
corrections checked; ownership against bills, the matcher, splits and investments; Count the
extra Yes, No, the cap, no offer, undo, a gone offer; VIEWER `403` and another household's ids
`404`; the account balance never moving), `BankPairIT.aRowADebtPaymentNames…`,
`BankLoanIT.aPaymentLinkedToARow…`; web `debt-link.spec.ts`; phone `debt_link_test.dart`,
`bill_matches_test.dart` and the `check-in-count-extra` and `transaction-match-debt` goldens.

### A card payment toward a planned extra (#172, 0.8.1)

The owner's request: money put onto a credit card as the month's planned extra should count toward
that planned extra, as #170 does for other debts. Before this, a planned extra's progress was only
the debt payments linked to it, and a card's payments never got there: a card the plan reads from
its account (`balanceFromAccount`) has no debt payment (its payments are transfers into it), and a
tracked debt linked to a card had its card payment's debt payment logged unlinked. The balance side
was already right; only the progress was wrong. **A planning figure:** counting moves no money, and
the screen says so.

**Where the count lives (V92).**

- **A card read from its account:** a `card_payment_extras` row names the card's leg of the
  transfer (the money arriving on the card), the card's debt, the planned extra and the part
  (`NUMERIC(19,4)`, `> 0`). One row per card payment (unique on the leg); a row with no planned
  extra and no part is a **"No"**, and the payment is never asked about again. Composite foreign
  keys on `(id, household_id)`; deleting the leg (undoing the card payment), the debt or the planned
  extra deletes the row, and a trigger deletes it when the transfer is split back into two rows. A
  second trigger deletes a count if the leg's amount falls below the part or its date leaves the
  planned extra's month by a path that skips the service (every service path refuses those edits,
  below), so nothing counts and the payment can be asked about again: nobody said No.
- **A tracked debt linked to a card:** the count is set on the debt payment `CardPaymentEffects`
  logged for the card payment (`plannedExtraId`, `plannedExtraPart`, V50's columns). A row in the
  new table for such a payment is only ever a "No".
- **One reading.** `PlannedExtraLedger` adds the card rows to the debt payments' parts, both for a
  row's `paid` and for the current month's `linkedThisMonthByDebt` (the card leg's date is the
  payment's date), so the plan, the budget, the planned-extra list and views, the link checks and
  the "has payments" guard all agree. `PlannedExtraLinkRules` is the one set of link rules (month,
  debt, currency, part ≤ payment, parts ≤ amount), shared by a debt payment's link and a card's.
- **Not counted:** #73's *Paid each month* (`paidByMonth[].plannedExtra`) reads debt payments only,
  and a card read from its account has none, so its months show no *of which planned extra*. As
  before, its total paid is not on that chart either.

**Pay a card** (web and phone). When the card's debt has a planned extra with something left in
the payment's month (its own, or *Let the plan decide* sending it there, the log form's
`openExtrasFor`), the card's row shows *Counts toward {Month}'s planned extra*, with the part
pre-filled from what is left, capped at the payment, following the amount until edited: Log
payment's toggle, words and rules. It is **off** for a plain payment and **on** when the sheet was
opened from *Pay extra* (the amount then starts at what is left of the planned extra). The card's
page carries `paysDebtId` (its ledger debt, else the tracked debt a payment is logged on), which is
how the sheet knows the debt; it reads the month's planned extras once.

- Each card of `POST /api/card-payments` takes optional `plannedExtraId`, `plannedExtraPart` (a
  money string; absent is what is left, capped at the payment) and `countExtra`. `countExtra:
  false` (offered and left off) records a "No", so Needs you does not ask later; `countExtra: true`
  without an id, a part without an id, or `false` with an id is `400 validation-failed`. Without
  any of them the server behaves as before.
- A refusal is `422 planned-extra-link-invalid` with the usual reasons (`month-differs`,
  `other-debt`, `currency-differs`, `part-exceeds-payment`, `exceeds-planned-extra`), and the whole
  payment is refused with it: nothing is recorded. Another household's planned extra is `404`.
- The response's payment gains `plannedExtra` (`{plannedExtraId, month, part}` or null), and the
  toast says *"$1,400.00 counts toward December 2026's planned extra."*
- A tracked debt that refused the card payment (`debtNotUpdated`) counts nothing, and the payment
  still records.
- **Pay extra** is offered on a card's debt now, on the plan's rows and the debt page (web and
  phone), and opens Pay a card for that card with the toggle on. It was hidden before, which was
  where the owner looked for it.

**Needs you** (the one list; the bill questions' item). A card payment that landed any other way
(the bank's auto-pair, an answered pair, an import's pair, a hand pairing, or Pay from on the
card's page), this month or last, on a card whose debt has a planned extra open in that month, asks
**"Count the extra $X toward {Month}'s planned extra?"**, detail *"Visa: $1,400.00 from Checking on
Dec 3."*, answers **Yes, count it** and **No**. Nothing is asked when Pay a card already said
either.

- `X` is `ExtraCount.cardExtra`: the payment less what is still due of the month's regular payment
  (the card's bill's expected amount on that day when the debt has an active bill, else the debt's
  minimum in force that month), so the whole payment when earlier payments into the card that month
  (less what of them already counts) met it; capped at what is left of the planned extra. Nothing
  beyond the regular payment, nothing asked.
- Only card payments that could be asked about are read: the query keeps those on a card whose
  debt (its ledger debt, or the tracked debt the payment was logged on) has a planned extra with
  something left in the payment's month, or where a *Let the plan decide* row has something left
  (its target is checked after), one month at a time and at most 50 each, so many payments on
  cards with no planned extra never crowd out a real question. The card's month of payments, the
  bills and the terms are read once per request however many questions share them.
- Worked out on every read (`GET /api/bill-matches` gains `cardExtras[]`: `{transferGroupId,
  transactionId, cardId, cardName, fromAccountName, date, amount, currency, countExtra}`, with
  #170's `countExtra` shape), and again when it is answered, under the card's, the debt's and (for
  Yes) the planned extra's locks. `POST /api/card-payments/{transferGroupId}/count-extra` takes
  `{count, plannedExtraId, amount}` as the question offered them; an answer whose planned extra or
  amount is not what the question offers now, or a payment already answered, is `409 conflict` and
  writes nothing.
- Home's check-in card and the check-in's step count the card questions with the bills'.

**Stop counting this** (undo). On the card's page, a payment that counts says *"$1,400.00 counts
toward December 2026's planned extra"* and *"A planning figure: no money moves."*, with **Stop
counting this** beside **Undo** (`DELETE /api/card-payments/{transferGroupId}/count-extra`). It
removes only the count and records a "No" (so it is not asked again); the payment, both accounts
and the card's balance stay exactly as they were. Nothing counted is `409 conflict`. Undoing the
card payment removes the count with it.

**A counted card payment keeps its amount and date:** `PATCH /api/transfers/{id}` changing either
is `409 card-payment-has-effects`, as for a payment that logged a debt payment or marked a bill.

**Security.** Every query names the caller's verified household; a `VIEWER` reads the question and
the counts and gets `403` on both new routes; another household's card payment or planned extra is
`404`. Locks in the one order: the card, then the debt (with the other cards' debts, in id order),
then the planned extra (in id order), then the bill. #170's bill attach (*Count the extra* on a
bill's question) now takes the planned extra right after the debt and before the bill
(`DebtPaymentService.lockPlannedExtraBeforeBills`), so the two paths take the same order and can
only wait for each other. Pay a card refuses a card whose debt is in another currency
(`currency-differs`). Both routes are in the `AuthorizationIT` sweep;
the answer is a planning figure and not retry-safe on purpose (`IdempotentRoutesTest`: a repeat is
`409`). Logs carry ids, never amounts or names.

**Upgrade.** V92 is additive and empty: no planned extra's progress, balance or plan moves. A card
payment made this month or last, before the upgrade, on a card whose debt has a planned extra open
that month, is asked about once in Needs you (`CardPaymentExtrasUpgradeIT`). An older phone pays
cards as before (no toggle, and Needs you may then ask about its payment); it ignores `cardExtras`,
`plannedExtra` and `paysDebtId`. Server first.

**Tests.** `CardExtraIT` (Pay a card counting with the balances asserted and the plan reading the
same progress; the part capped and refused; an old client's body; *left off* not asked; `400`s;
another household's planned extra `404`; another debt's refused; a paired payment asked and Yes;
Stop counting with balances unchanged; No remembered; the whole payment once the minimum was met;
a changed or gone offer `409`; a transfer id that names no card payment at all `404`; another
household's counted and unanswered card payments `404` on both routes with no row changed, never
listed, never shown; both routes refusing a session request without its CSRF token; undo and split
removing the count; the amount held; the leg's amount or month changed by raw SQL deleting the
count so it is asked again; a real question behind more than fifty payments that could never be
asked; the tracked debt by Pay a card and by Yes; VIEWER `403`; and, with the card's row held so
the requests queue, Yes against Yes on one planned extra, Yes against undo, and Pay a card's
count against Yes, each never counting more than the planned extra), `CardExtraBankIT` (the
bank's own pair, Yes, then Stop counting), `CardPaymentExtrasUpgradeIT` (V92 on the demo Travel
Card), `ExtraCountTest`; web `pay-a-card-extra.component.spec.ts`, `card-extra-question.spec.ts`,
`card.page.spec.ts`, the debt pages' specs; phone `pay_a_card_extra_test.dart`,
`bill_matches_test.dart`.

### Balance sources

`CONFIRMED` · `ESTIMATED` · `LINKED_STATEMENT`, and **the UI never renders two of them
identically**.

- `CONFIRMED` — an anchor the household entered or confirmed, with the date it was true.
- `ESTIMATED` — the anchor rolled forward over months with no logged payment, assuming the minimum
  was paid. **Month by month (#176):** every month since the anchor with no payment in it assumes
  its minimum, before the last payment as well as after it. It used to count only from the last
  payment, so a payment logged after two missed months stopped assuming them and the balance
  jumped up. On upgrade to 0.8.1 an estimated debt with an unlogged month before its last payment
  shows that month's minimum off its balance: the owner accepted this as a correction, and the
  release's Upgrading note says how to set the balance if it is off. A month whose only payment is an extra still counts as paid (known gap below). The designs give it its own screen and its own words: *"This one's an estimate. I've
  assumed three $118 payments since June — if that's right, tap confirm and it becomes the real
  balance."* Confirming it writes a `CONFIRMED` anchor at today's date.
- `LINKED_STATEMENT` — from the bank: a loan tracked as this debt through a bank connection
  (#165, [bank-connections.md](bank-connections.md) rule 32b, ADR-0078). Each sync anchors the
  bank's figure for its day through the same step as Confirm balance (a correction row when it
  disagrees). Under *Balance now* it says, a line each, the day of the bank's figure and when Nightjar
  Budget last reached the bank, or that it cannot (`bankCheck`, #174,
  [bank-connections.md](bank-connections.md) rule 33b). From an older server, which sends no
  `bankCheck`, and on the Terms tab: *"Updated from your bank on {date}"*.
- **Kept by hand (#174).** Any other debt not held at a card says, under *Balance now* on both
  clients: *"Kept by you, not your bank. Log each payment, or mark its bill paid."* with **Log a
  payment** beside it for a writer, or, for an estimate, *"An estimate, kept by you. Confirm it from
  a statement to keep it current."* above the Confirm button it already has. A label only: nothing
  about how a balance is kept changes ([ux-clarity.md](../guides/ux-clarity.md) rule 6).

Estimation rules: never estimate past today; never estimate a month in which a payment is logged;
estimate whole months only, from the anchor date; and apply the same interest formula as everything
else, which means an estimate is *not* the anchor minus the payments (see the design-arithmetic note
below). After **twelve** estimated months the balance is reported as stale rather than estimated,
and the screen asks for a statement figure instead of extrapolating a year of guesses.

### The minimum is counted once

A debt's minimum payment is frequently *also* a bill — *"the car payment is its bill row"*. Counting
it in both places is the obvious bug in this slice, and the designs' own figures show the rule
working: three debts with minimums of $185, $342 and $118 total $645, and the Bills & Income
committed figure adds only **$303** of them — $185 + $118 — because the car loan's $342 is already
one of the seven bill rows.

**The link is explicit, never inferred.** `debts.bill_id` names the bill whose occurrence is this
debt's minimum, set by the household when it creates or edits the debt, or from the bill form's
**This bill pays off a debt**, which creates or links the debt in the same save
(`bills-and-income.md`). Matching a debt to a bill by
name, amount or category would be guessing, which is precisely why `bills-and-income.md` refuses to
match bills to envelopes that way.

So: `debtMinimumsNotInBills = Σ minimumPayment over active debts whose minimum **this month's
bills term does not already carry**`, and that is the only debt figure the Bills & Income period
summary adds to anything. The plan's extra is on top of every minimum, linked to a bill or not, so
it never counts a minimum a second time; the summary subtracts it from `left` as its own row of
the debt payments (ADR-0052).

**"Already a bill" means the month's bills term actually carried it** — not that the debt names a
bill. `PeriodSummaryService` reads the set of such bills off the very `BillsForPeriod` the bills
term is summed from, and passes it in; nothing in the debt code re-derives it. That is what makes
counted-once true **by construction** rather than by two services happening to agree, and it was
not true before: asking the debt *"do you have a `bill_id`?"* left the minimum counted in
**neither** term in three separate cases, each of which raises the headline by a figure the
household still owes.

| The link survives, but…                      | …the bills term carries nothing, because          |
| -------------------------------------------- | ------------------------------------------------- |
| the bill was **retired** (not deleted)       | an inactive bill projects no occurrences at all   |
| the bill is **yearly** and this is not its month | it projects none in eleven months out of twelve |
| the occurrence was **skipped**               | `SKIPPED` is excluded from the total by name      |

For the designs' figures, all three must leave `left` at 1,755 rather than 2,097 — and the yearly
case must also move the same 342 *back* into the bills term in June, so the headline does not move
either way. Asserted by `DebtPeriodSummaryIT.retiring_the_bill_…`,
`…a_minimum_whose_bill_is_not_due_this_month_…` and `…skipping_the_bill_…`, all three distinct from
the delete case: deleting nulls the link (`ON DELETE SET NULL (bill_id)`), none of these does.

The skipped case is the one worth saying out loud, because it reads like a bug and is not: the
household said it is not paying that bill this month, so that money **is** free, and the minimum
counts. `left` does not move, because the same figure simply changed which term carries it.

**The split lives on the period summary alone.** `GET /api/debts` returns `owed`, `debtMinimums`
and `debtCount` and **not** `debtMinimumsNotInBills`, because the split depends on which bills a
given month carries and that request names no month — it could only ever have answered by
guessing. The plan page's footer shows the **total** (*"Minimums · each counted once in Bills &
Income — $645"*), which is `debtMinimums`.

### Currencies

A debt is denominated in one currency, and **the plan's totals are per currency**. A household with
debts in two currencies gets no single debt-free date and no combined total interest — those would
need a rate the instance may not have, and a converted figure is never the input to stored
arithmetic (ADR-0022). The plan groups by currency and says so, the same way the ledger returns a
`null` page total when a page mixes currencies rather than inventing one (`transactions.md`).

A debt carries its own `currency`, defaulting to the household's. Where a debt is linked to an
account, its currency **is** that account's and is not independently settable — the account owns
that fact, exactly as it does for a transaction (`transactions.md`).

### Types

A debt has a **type**, the name the household gives it: `CREDIT_CARD`, `LINE_OF_CREDIT` (*Line
of credit / overdraft*), `CAR_LOAN`, `STUDENT_LOAN`, `MORTGAGE`, `PERSONAL_LOAN`, `MEDICAL` or
`OTHER` (*Other loan*). The type is a label. The arithmetic is the same recurrence for every one,
and a mortgage is an installment loan with one rate.

The type decides `kind`: `CREDIT_CARD` and `LINE_OF_CREDIT` are the revolving kind
(`CREDIT_CARD`), and every other type is `INSTALLMENT`. The form asks for the type only. Both are
stored and `ck_debts_type_kind` keeps them in agreement. `kind` stays on the wire for clients that
predate `type`:

- A `POST` without `type` takes the kind's own: `CREDIT_CARD` for a revolving debt, `OTHER` for an
  installment.
- A `type` whose kind disagrees with the `kind` sent beside it is `400 validation-failed` naming
  `type`.
- A `PATCH` with `type` sets both. A `PATCH` with only `kind`, from an older client, keeps the type
  when it fits the new kind and otherwise takes that kind's own.

The type is never logged, like the servicer: *Medical* says something about somebody's health.

**A revolving debt may have a credit limit** (#64, 0.7.0): its own (`debts.credit_limit`) when no
card is behind it, the card's when it is held at one. With a limit, the debt's Overview shows its
balance against it — *"34% used · $3,275.00 available"*, a bar and the household's usage note.
Moving to an installment type clears it. See `money-flow.md`, *Credit limits and usage*.

### Money rules

`BigDecimal` in Java, `NUMERIC(19,4)` in Postgres, **strings over the wire** — amounts and `apr`
both (ADR-0006). A JSON number is refused with `400`: `22.9` is not exactly representable as a
double either, and it multiplies a balance. Rounding is `HALF_EVEN` to the currency's minor unit
(four places where it has none), applied at each monthly step and nowhere else, so the figure on screen and the figure in the chain of
`balanceAfter` values are the same figure. `apr` is a **percentage**, because that is what a
statement prints; the monthly rate is `apr ÷ 100 ÷ 12` and no stored column holds it.

## Data model

New tables, `V<n>__debts_and_payments.sql` — next free number after slice 9's migrations. Extends
`Debt`, `DebtPayment` and `PayoffPlan` in `../domain/model.md`; read that first, and note the two
corrections to it below.

`debts`
: `name`, `kind` (`CREDIT_CARD` | `INSTALLMENT`), `type` (`V24`, see [Types](#types)), `servicer` (nullable text — *Northbank*, *Alpine Auto
Finance*, *Nelnet*), `currency`, `apr` `NUMERIC(6,3)` (**nullable** — null means solved),
`minimum_payment`, `original_balance` (nullable), `anchor_balance`, `anchor_date`,
`balance_source`, `payment` (nullable — entered only), `months_left` (nullable — entered only),
`payoff_month` (nullable — entered only), `custom_order` (nullable), `account_id` (nullable),
`bill_id` (nullable, unique where not null), `paid_off_at` (nullable), `archived`, `version`.
`V26` adds `escrow_per_payment`, `insurance_per_payment`, `fees_per_payment` and `extra_per_month`
(nullable, not negative) and `bill_split_confirmed` (false); `V27` adds `original_term_months`
(nullable, 1–600); `V28` adds `no_roll_over` (false).

`debt_payments`
: `debt_id`, `paid_date`, `amount`, `interest`, `principal`, `balance_after`, `provenance`,
`transaction_id` (nullable, unique where not null), `bill_occurrence_id` (nullable, unique where
not null), `note`, `version`.

`payoff_plans`
: one row per household (`household_id` unique — ADR-0026). `strategy`, `extra_amount` (`V23`,
not negative), `freed_since`, `monthly_amount`, `version`. `monthly_amount` is the
total when the row was last written, kept for a release that reads it and never read back. `V23`
filled `extra_amount` from it: `monthly_amount − today's minimums` where that is not negative, so
every existing plan reads as before, and the whole `monthly_amount` where it was below them,
because such a total planned nothing and was the household's extra entered as a total. It rewrote
`monthly_amount` as that total, and set `freed_since` to the upgrade: a debt paid off before it
frees nothing, since the stored total already allowed for it. A plan created later takes its own
creation, so a household's first plan frees no earlier payoff. SQL cannot roll an estimate forward,
so a debt only an estimate had cleared before the upgrade counted as a minimum in that backfill, and
that plan's total is lower by its minimum.

`payoff_plan_snapshots`
: `taken_at`, `strategy`, `monthly_amount` (the total, minimums plus extra), `currency`,
`debt_free_month`, `total_interest`.
Plan-level only: that is what *"4 months earlier"* compares. Per-debt snapshot rows can be added
later without rewriting these.

Constraints that carry a rule rather than decorating one:

- **Scoping is declarative**, as in slices 5–8: every foreign key is composite on
  `(id, household_id)`, so a debt physically cannot reference another household's account, bill,
  transaction or occurrence (ADR-0017).
- `CHECK` that **at most two** of `apr`, `payment`, and the horizon are non-null — the
  degrees-of-freedom rule, in the database as well as at the edge. `months_left` and `payoff_month`
  are two faces of one unknown, so both being set is also refused.
- `CHECK (apr IS NULL OR (apr >= 0 AND apr < 1000))`. Zero is a real promotional rate and must not
  be refused; so is a payday rate above 100%, and a household that cannot record its worst debt is
  worse off than one looking at an alarming number.
- `CHECK (minimum_payment >= 0)`. There is deliberately **no** check against a zero or negative
  `anchor_balance`: a confirmed zero is how a debt is paid off, and a negative one is an
  overpayment the screen must be able to show. A debt *created* at zero is a `422` at the edge,
  which is a different claim.
- `CHECK (currency = account.currency)` cannot be expressed in SQL, so the service enforces it and
  `account_currency_immutable` (slice 3) is what keeps it true afterwards.
- `fk_debt_payments_transaction … ON DELETE SET NULL (transaction_id)` and
  `fk_debts_bill … ON DELETE SET NULL (bill_id)`, both in the column-list form.
- `ON DELETE CASCADE` from `debts` to `debt_payments`: deleting a debt takes its own history and
  nothing else, exactly as deleting an envelope takes its log and no transactions.

**V17 also alters a slice-7 table.** `debt_payments.bill_occurrence_id` needs a composite foreign
key on `(id, household_id)`, and `bill_occurrences` had no `UNIQUE (id, household_id)` for it to
reference — V14 gave one to `bills` and `income_sources` but not to occurrences. V17 adds it by
`ALTER`, the way V13 did for `transactions`, because migrations are append-only and V14 is frozen
(ADR-0007). Without it the migration does not merely skip the scoping: it **fails to apply**, with
`there is no unique constraint matching given keys for referenced table "bill_occurrences"` — which
is the declarative-scoping rule refusing to be half-applied.

Three corrections to `../domain/model.md`, which was written from the canvas before this doc
existed:

1. **`rung` is not a stored field on `Debt`.** It is derived from the strategy for `AVALANCHE` and
   `SNOWBALL`; only `CUSTOM` stores an order. Storing it would give the plan two sources of truth
   for the same ordering.
2. **The solver constrains four quantities, not seven.** See
   [Where the designs and the docs disagree](#where-the-designs-and-the-docs-disagree).
3. **`currentBalance` is not a stored field.** What is stored is the anchor — `anchor_balance`,
   `anchor_date`, `balance_source` — and today's balance is derived from it and the payments
   since. A stored current balance would be a fourth figure to keep in step with the anchor, the
   payments and the linked account, and the first of them to drift.

## API

| Method | Path | Notes |
|---|---|---|
| `GET` | `/api/debts` | List with derived balance, rung, what it is paying, when it clears, progress |
| `POST` | `/api/debts` | `OWNER` / `MEMBER`. Requires `name`, `kind`, `minimumPayment`, `balance`, `balanceDate`, and `apr` unless a payment and a horizon are both given. `type` is optional. `409 debt-limit-reached` past the per-household cap |
| `GET` | `/api/debts/{id}` | Terms (each field flagged `ENTERED`, `SOLVED` or `FROM_PLAN`), progress, projection, chart series |
| `PATCH` | `/api/debts/{id}` | The terms editor. Carries the entered set and `version` |
| `DELETE` | `/api/debts/{id}` | `204`. Takes its payments, no transactions |
| `POST` | `/api/debts/{id}/archive` · `/unarchive` | Retire without deleting, as accounts do. *Remove from plan* and *Put back* on both clients (0.10.1). Put back is refused when it would count a card twice (`409 debt-follows-card`, `card-has-debt`) |
| `POST` | `/api/debts/{id}/follow-card` | *Follow the linked card* (0.10.1, ADR-0092): `{accountId, version}`, `201` with the card-backed debt that takes this hand-kept one's place |
| `GET` | `/api/debts/{id}/payments` | The history, **paginated** (page envelope, `api-style.md`) |
| `POST` | `/api/debts/{id}/payments` | Log one. Accepts an optional `transactionId` |
| `POST` | `/api/debts/{id}/payments/preview` | What logging `{"amount", "paidDate"?}` **would** record — the split, the resulting balance, and `monthInterest` / `interestMonth` (ADR-0043) — writing nothing. Built through the same code path as logging, so it cannot disagree with it. A `POST` to keep the amount out of URLs; a `VIEWER` is refused it, as for any non-`GET` |
| `PATCH` · `DELETE` | `/api/debts/{id}/payments/{paymentId}` | Correct · remove |
| `POST` | `/api/debts/{id}/balance` | Confirm or correct the balance. Writes the anchor, and a `STATEMENT_CORRECTION` row when it disagrees with the arithmetic |
| `GET` | `/api/debt-plan` | Strategy, amount, order, **both** projections and the comparison |
| `PUT` | `/api/debt-plan` | Set strategy, `extraAmount`, custom order. Requires `version`. An older client's `monthlyAmount` is read as the extra above today's minimums and freed minimums |
| `GET` | `/api/debt-plan/projection?strategy=&extraAmount=` | The what-if. Writes nothing. Also takes an older client's `monthlyAmount` |
| `POST` | `/api/debt-terms/solve` | Solve a term set without saving it, for the editor and the add form |
| `GET` | `/api/debts/{id}/schedule` | The amortization schedule, by year. Read-only; a `VIEWER` may read it |

**Optional fields added since** (an older client sends none and reads as before): on `POST` and
`PATCH /api/debts`, `escrowPerPayment`, `insurancePerPayment`, `feesPerPayment`, `extraPerMonth`,
`originalTermMonths` (absent keeps, null clears, a value sets), `billSplitConfirmed` and
`noRollOver`. Sending any of the three parts, or `billSplitConfirmed: true`, confirms the split;
changing `billId` without either unconfirms it. On every debt, those fields back, plus `billPayment`
(the split, or null without a cadence), `planPayoffMonth`, `rollOver` and `originationCheck`. On the
debt detail, `interestSaved` and the before/after series. On the plan, `groups`, and on each currency
and rung `interestSaved`, `rollOver`, `noRollOver` and `returned`. Every `interestSaved` also
carries `excludedNoRate` (0 for one debt), and its `reason` may be `rate-unknown`; both are added
fields, and a client a release behind ignores the first.

`/api/debt-plan` is **singular** because there is exactly one per household (ADR-0026), like
`/api/periods/{period}/summary`.

`POST /api/debt-terms/solve` is a **pure calculation** — it reads no household data. It is still
authenticated, still rate-limited, and still iteration-bounded; see security.

**The entered set is explicit in the request.** `PATCH /api/debts/{id}` carries, for each solver
field, either a value marked entered or an instruction to release it to solved. It never infers
"absent means release" — `transactions.md`'s three-way `PATCH` lesson applies with more force here,
because a field dropped by accident would silently change what the household believes about its own
payoff date.

**Bills & Income gains debt figures.** `GET /api/periods/{period}/summary` adds `owed` (the total
balance), `debtCount`, `debtMinimums` and `debtMinimumsNotInBills`, and **`left` now subtracts
`debtMinimumsNotInBills`** — decision 2 below, which changed a figure that had already shipped.
`owed` is **not** subtracted: it is a balance, not a monthly commitment, and taking it off would
tell a household owing £26,000 that it has nothing to spend this month. The fourth figure is on
**this endpoint only**: `GET /api/debts` returns `owed`, `debtMinimums` and `debtCount` and not the
split, because the split depends on which bills a given month carries and that request names no
month. `owed` and `debtMinimums`
are per currency — the household's base currency only — because a combined figure would need a rate
the instance may not have (ADR-0022); `debtCount` spans them all, because a count needs no
currency.

Error codes: `terms-over-determined` · `terms-unsolvable` · `never-clears` (a reason on a null
projection, not an error) ·
`debt-paid-off` on a write to a cleared debt · `debt-limit-reached` · `stale-version` as
everywhere.

## UI

Two routes, both in the main nav under **Debt plan**, both at 390 and desktop width, both light and
dark (non-negotiable #10, `design/README.md`'s two rules). Dark mode steps the accents to their 400
tints over the warm near-black grounds, like every other screen; no debt artboard invents a colour.

### `/debt-plan` — the plan

> **Superseded in 0.9.0 by *Redesign (A)* at the end of this doc** (see *As built (web and phone,
> 0.9.0)*). The layout below — strategy tabs named Avalanche/Snowball/Your own order, comparison
> cards and By type inline, the table at desktop — is the 0.8 page. Its rules (`aria-pressed`, no
> 0%, a VIEWER gets no control, the empty state, the shared chart) still hold; the strategies are
> now named *Highest rate first*, *Smallest first* and *My order*, the page is one list of rows on
> both widths, and the comparison, By type and the paid history sit under *More about this plan*.

Desktop (*Debt plan absorbs the debt table*), top to bottom:

1. A header strip: **the monthly commitment and how much of it is strategic** — *"$645/mo committed
   · $560 of it strategic"*.
2. **Debt plan**, with the subtitle that says where the money comes from: *"Three balances, one
   order of attack. Minimums come from your bills; the extra comes from what's left after goals."*
3. **Strategy tabs** — Avalanche · Snowball · Custom.
4. **Balance to zero** — a chart with one line per strategy, labelled with the assumption (*"Both
   lines assume $560/mo"*), and the headline underneath: *"$26,480 → $0 · 31 months on the current
   plan"*. With an extra, a dotted, muted **Minimums only** line — the server's projection of the
   selected order with no extra — sits beside the plan's (named *"Avalanche with your extra"*), and
   a sentence under the headline says what the extra buys: *"18 months sooner and $2,769.40 less
   interest than minimums alone"*. Minimums only never folds into the orders that are too close
   to draw: those still share one key, and it keeps its own.
5. **Two comparison cards**, side by side, each with its one-line rationale, its debt-free month and
   its total interest; then the sentence that compares them and the what-if (*"adding $50/mo to
   whichever you pick moves the date up 3 months"*). Neither card is pre-blessed beyond showing
   which one is selected.
6. **Your debts** — the table that used to live on the bills page: rung, name, `type · servicer`,
   balance, APR, progress, clears, paying (with the `min + extra` breakdown), and **Open →**.
   Headed by the order it is in (*"Avalanche order"*) and by *"Open any debt for its terms and
   payments"*, with **Add a debt** beside it.
7. A footer line carrying the counted-once rule in the household's own language: *"Minimums · each
   counted once in Bills & Income (the car payment is its bill row) — $645"*.

Mobile (*Debt plan, two structures*) renders the same data as **the ladder**: one card per rung
carrying its APR, its clear date, its balance and what it is paying — rung 1 showing *"$185 minimum
+ $260 extra"* and the rungs below it *"Minimum $342/mo until rung 1 clears"*, which is the
allocation rule said in words rather than left to be inferred from numbers. Under it, the
**what-if** sentence; under that, the same two-strategy comparison with **Use avalanche** as its
action.

The two artboards are **alternative structures for the same plan**, and the canvas resolves half of
it: *"Strategy comparison follows the side-by-side structure."* So the comparison is side-by-side
everywhere; the ranked ladder is how the phone shows the order and the table is how the desktop
shows it. The remaining ambiguity is an open question.

**Empty state:** no debts means the page explains what it is for and offers **Add a debt**. It does
not render a $0 balance, a chart of nothing, or a debt-free date of today — a household with no debt
being told it is debt-free *this month* reads as a bug, not a congratulation.

**What the built page does with the parts the designs leave open**, recorded so the next session
does not re-derive them:

- **The strategy control is a group of buttons carrying `aria-pressed`, not ARIA tabs.** They are
  not tabs over panels — pressing one *saves* a choice to the server and changes every date on the
  page — and tab semantics without tabpanels is a lie a screen reader acts on.
- **Both structures are rendered and one is hidden with `display: none`**, by a container query on
  the *Your debts* card at 53rem — the table's own width with no short value wrapped. The card is
  capped by the page's 60rem column, so a desktop gets the table and anything narrower (a tablet
  held upright, a phone) gets the ladder. `display: none` rather than an off-screen class so only
  one is ever in the accessibility tree: nobody hears the ladder read out after the table.
- **Progress is a bar and *"42.1% paid"*** in both structures; the amounts behind it are the detail
  page's. In the table the Clears cell is the month alone, under the column's own heading.
- **A debt the plan has not dated** — the plan pays nothing, so nothing is ranked — shows the
  server's `DebtResponse.payoffMonth` labelled with the payment behind it (*"March 2030 on
  minimums"*, or *"at $445.00 a month"* for an entered payment), never *"No date yet"*, and the card
  carries one line pointing to **Change the extra**. Once the plan dates a debt, only the plan's
  date is shown.
- **The chart is a shared component** (`shared/components/line-chart.component.ts`): inline SVG,
  no library and no CDN, drawing any number of labelled series plus an optional marker, so the
  detail page's *Balance over time* reuses it. It **plots what it is given and never resamples** —
  the server has already thinned the line and reported `seriesMonthStride`. Its geometry is the
  one place an amount becomes a `number`, and what is converted is a dimensionless ratio computed
  in exact `bigint` minor units (`core/money.ts#amountFraction`); the figures it *states* are the
  server's own strings.
- **A `VIEWER` gets no control at all**: no strategy group, no *Add a debt*, no *Use avalanche*, no
  *Edit terms*. The selected order is reported as a sentence instead.
- **Four backend facts are given their own wording** rather than rendered as ordinary: a negative
  `extra` reads *"£120.00 — all that is left to clear it"*; `aprDerivable: false` reads *"Rate not
  available"* and never 0%; a stale balance asks for a statement; and `never-clears` is a reason in
  the Clears cell rather than a blank.

**Add a debt / Edit terms** is not drawn as its own artboard. Its fields are the table's columns
plus onboarding step 2's three: name, type, servicer, balance (and the date it was true), APR,
minimum, optionally the card it is held at, optionally the bill that pays its minimum. **Held at
lists cards only (#176):** net worth counts the card's balance in place of a debt held at it, so a
loan "held at" checking used to drop out of net worth. The server still accepts any of the
household's accounts (an older phone lists them all, and the API only grows), and net worth counts
a debt held anywhere but a card, before 0.8.1 or after (`NetWorthRules`, `NetWorthHistoryEngine`).
A card in the plan whose account type is later changed is still counted once, through its account.
Amounts
are `type="text"` with `inputmode="decimal"`, never `type="number"` (ADR-0006).

### `/debt-plan/{id}` — the detail

#### Tabs (#59, 0.6.0)

The owner found seven stacked cards too much at once. The detail page is now a **header that always
shows** and **four tabs**, the same on web and phone. Layout only: no API or data change.

- **Header (always shown):** the name, the type line, Where to pay, the rung switcher / stepper,
  a summary line *"$6,180.00 owed · Gone by May 2052"* (the balance, then the debt's own *Gone by*;
  a debt that never clears says so instead of a month), the actions (**Log a payment**, **Edit
  terms**, **Confirm balance**), and notices.
- **Overview** (default): *Balance now* (progress, equity, confirm) with the both-dates sentence
  (*"Gone by … on its own payment · … in your plan"*) moved here from the terms card, then
  *Balance over time*.
- **Payments:** the payment history and its add/older controls.
- **Schedule:** the schedule, then *Interest saved* (the owner asked for this order in #59
  follow-up; the tab keeps its name). Hidden when the debt has neither (no rate), so
  there is never an empty tab.
- **Terms:** the loan terms card and the bill split. The card is **seven cells**: it no longer
  repeats *Gone by* (the header and Overview carry it), and *Months left* keeps the horizon and its
  `Solved` tag. The count is still derived from the cells, so it now reads *"4 entered · 2 solved"*;
  an entered horizon is still counted, through *Months left*.

**Linking and remembering.** The selected tab is in the URL as `?tab=overview|payments|schedule|terms`
on web (replace-navigation, so tabs don't pile up in history) and as the same query parameter on the
phone route. Opening a debt without `tab` uses the tab last chosen this session (web: in memory for
the app's lifetime; phone: in memory), else Overview. An unknown or hidden tab falls back to Overview.
Moving to the next/previous debt keeps the tab.

**Accessibility.** Web follows the WAI-ARIA tabs pattern: `role="tablist"` with a label, `role="tab"`
buttons with `aria-selected` and `aria-controls`, roving `tabindex`, Left/Right/Home/End move and
activate, and one `role="tabpanel"` labelled by its tab. Phone uses a Material `TabBar` under the
header with the panels in the same scroll, not a fixed-height `TabBarView`, so long panels still
scroll as one page. Colours, spacing, radii and type come from tokens; the selected tab is marked by
more than colour (an underline of `--border-strong` weight or the token the design system gives).


The canvas shows a slug (`/debt-plan/visa-8823`); the route takes the debt's **id**, like every
other detail route in the app. A slug would need a second unique key per household and would leak
the debt's name into browser history and server logs.

Desktop (*Debt detail — terms in, payments out*): a back link to the plan, the debt's name, the
`type · servicer · link` line, a **rung switcher** across the household's debts (`1 Visa · 2 Car ·
3 Student`), and **Edit terms** / **Log a payment**. Then four regions:

1. **Loan terms** — the solver panel, headed with its own count (*"4 entered · 3 solved"*) and its
   promise. Every derived cell carries a `Solved` tag, entered cells carry none, and the payment
   the plan assigned says *from your plan* — three labels, as above. Beneath it, the
   statement line and the balance source, named: *"Statement balance from Northbank on Sep 1 was
   $6,180.00 — matches my math to the cent. Balance source: linked statement."*
2. **Balance now**, with when it was confirmed and from what, and the progress figure
   (*"$4,470 paid off · 42% of $10,650"*) — absent when there is no original balance rather than
   rendered as 0%.
3. **Balance over time** — actual pace against the schedule at minimum, with the two lines labelled
   and the payoff marker; and the sentence that makes the chart mean something: *"Paying $260 extra
   is buying you 27 months and $2,890."*
4. **Payment history** — date, paid, interest, principal, balance after, and **how it got here**
   (*Auto · Northbank*, *You logged it*, *Statement corrected +$4.10*, *Waiting on you*) on every row,
   so an inferred split is never shown as a confirmed one. Headed with its provenance counts
   (*"6 auto-labeled · 1 manual"*) and **Add a past payment**. Under it, the compounding rule in
   plain words — the sentence quoted at the top of this doc.

Mobile (*Debt detail on mobile*) is **the same four regions as one scroll**: balance → terms →
chart → history, with the debt stepper (`‹ ›`) in the header instead of the rung switcher, a
condensed terms grid (Original · APR · Minimum · You pay · Months left · solved · Payoff · solved),
interest and principal as a subtitle under each payment rather than as columns, **Show all 7
payments** instead of the full list, and **Edit terms** / **Log payment** as the sticky actions.
Same fields, same order, same numbers as desktop — `design/README.md` rule 1.

**What the built detail page does with the parts the designs leave open**, recorded so the next
session does not re-derive them:

- **One region order at both viewports: terms → balance → chart → history.** The desktop artboard
  leads with the terms and the mobile one with the balance; `design/README.md`'s rule 1 asks for
  the same order in both, and reordering visually with CSS while leaving the DOM alone makes
  reading order disagree with visual order. The desktop order is the one kept.
- **The chart plots every line on a shared axis of months**, not on each line's own count of
  points. A debt's pace over 18 months and the same debt at its minimum over 55 drawn "index out
  of count" each fill the width, so the short line appears to reach zero at the far right — the
  chart saying 2031 beside a panel saying 2027. Found in a screenshot, not in the suite.
- **A series point is what is owed at the *start* of a month**, so the first point at zero is the
  month *after* the debt cleared. Both ends of the *"buying you 37 months"* sentence read the
  month before that first zero, which reproduces `payoffMonth` exactly for the line the household
  is paying — that agreement is what makes it a reading of the series rather than a guess about it.
- **The at-minimum line is named as the comparison** and carries the note that a real card minimum
  falls as the balance falls, so the comparison is kinder to the minimum than reality is.
- **A form field shows an amount without the wire's trailing zeros** (`core/money.ts#trimAmount`):
  the same figure, as somebody about to edit it would write it. `445.0000` in a text box reads as
  a glitch. It is string surgery, never a parse, and assumes nothing about a currency's scale.
- **The extra is editable beside the figure it changes**, on `/debt-plan`: *"Extra towards debt
  each month"*, hinted *"On top of your minimums. Minimums are always paid."*
- **A stale balance is read from the flag, never from the source.** Past twelve months the server
  stops extrapolating: the figure reverts to the anchor and comes back `CONFIRMED` with
  `balanceStale: true`. A screen that read `balanceSource` alone would present a fourteen-month-old
  figure as a fresh confirmation, so every stale branch is checked before the source is looked at.
- **An estimate is not described as something that only grows.** It is the anchor rolled forward
  with the interest *and* the minimum taken off, so it is frequently **lower** than the figure it
  started from — $1,196.64 from an anchor of $1,240.00 in the balance-state fixtures.
- **A debt with no projection gets a sentence where the picture would be.** A payment that never
  covers its interest has an empty series; the card says why, and the legend goes with the lines
  it was describing rather than keying lines nobody drew.
- **The payment history is rendered in the order the server sent it.** Two rows can share a date —
  a payment and the statement correction that followed it — and only the server knows which came
  first; re-sorting by date in the client would put a same-day pair back into whatever order the
  response happened to arrive in, and "Balance after" would stop reconciling down from the
  headline.

### Payment actions

*The three ways a balance moves* (mobile) and *The same two actions on desktop* give three sheets,
which become dialogs on desktop with identical fields in identical order:

1. **Confirm a matched charge** — a found charge, its interest/principal split, the balance after,
   and three answers: *Yes — and always* · *Just this once* · *This isn't a Visa payment*. **Needs a
   connected account; not in slice 10** (slice 16). The *"and always"* answer is a standing rule,
   which is a `ChargeRule`-shaped idea and lands with the same slice.
2. **Log it by hand** — prefilled with what is scheduled (*"Change the amount if you paid something
   else"*), with `+$50` (rung 1 only, decision 10) and `Other` as one-tap alternatives, a date
   (no later than the device's today), the account it was paid from,
   the live split (*"$33.38 interest · $84.62 principal"*) and the resulting balance **shown before
   it is recorded**. This is the slice-10 path.
3. **Confirm the estimate** — the estimate, what it assumed, what it was last confirmed at, and
   **Confirm $8,900** / **Correct it**, with *Stop estimating* and *Log a payment instead* beneath.

**One deviation from the sheets as drawn, and one that has been closed:**

1. **The split is shown before the payment is recorded, and it is the server's.** The designs ask
   for *"$33.38 interest · $84.62 principal"* and the resulting balance in the sheet. Producing
   those in the browser would need `round(balance × apr ÷ 1200, minor unit, HALF_EVEN)` — a second
   implementation of the one formula this feature turns on, in the one place it could drift. So
   the sheet asks the server instead, on open and whenever the amount settles, and **computes
   nothing itself, not even as a fallback**.

   Three rules the sheet keeps, because each is a way the figure could be false:

   - **A late answer is dropped.** Typing produces a stream of questions whose answers can arrive
     in any order; without a sequence check a slow reply about `44` lands after a quick one about
     `445` and the sheet shows a split that is true of nothing on screen.
   - **An amount the field cannot carry asks nothing.** Empty, or a half-typed `4.`, would be
     refused and reported as a failure.
   - **A failed or refused preview never blocks recording.** The sheet says the split will be
     shown on the payment once it is recorded, and goes on accepting it. The reply is checked
     against the shape it should have before it is rendered, so a body that is merely *shaped*
     like JSON produces that same message rather than a split with three blanks in it.

   `POST
   /api/debts/{id}/payments/preview` with `{"amount": "445.00", "paidDate": "2026-08-20"}` (the
   date the sheet will record, which both clients send and re-ask on; today when absent) returns the interest, the principal, the balance the split is taken against,
   the balance it would leave, and **why the interest is what it is**: `monthInterest` (`CARRIED`,
   the month's first payment; `ALREADY_CARRIED`, an earlier payment in `interestMonth` carried it;
   `NONE`) and `interestMonth`. The sheet words the first two under the split, so a first payment
   that leaves the balance higher, or a second one with no interest, explains itself (ADR-0043). It **cannot
   disagree** with logging: `DebtPaymentService.preview` and `.log` both build the row through one
   private `draft` method — `log` saves it, `preview` reads four figures off it and discards it —
   and `DebtIT.the_preview_is_exactly_what_logging_then_records` asserts the two match, so an edit
   that routes either around `draft` fails rather than drifts.

   **A `POST` that writes nothing, and a `VIEWER` is refused it.** It began as `GET
   ?amount=`, and a URL is the one part of a request every layer logs — a reverse proxy's access
   log by default, and Spring's `DispatcherServlet` line at `DEBUG`, which masks the decoded
   parameters but prints the raw query string anyway. The security review flagged it. Moving the
   amount into a body made the route a `POST`, and this repository treats a non-`GET` as a write a
   `VIEWER` is refused; the preview serves only the log-a-payment sheet, which a `VIEWER` never
   sees, so least privilege costs nobody anything. It sits in `DebtIT.everyRoute()` with every
   other route, so the 401, CSRF, `VIEWER` and cross-household sweeps cover it on both
   transports.

   **The plan's what-if still takes its amount in the query string**
   (`GET /api/debt-plan/projection?extraAmount=`), and that is an accepted risk rather than an
   oversight: it is the household's own figure, already shown on the page, and moving a
   shipped read to a `POST` would refuse it to the `VIEWER` who may currently run it.

2. **"Stop estimating" re-anchors on the last confirmed figure.** There is no endpoint that turns
   estimation off, and inventing one in the client would mean storing a figure the app extrapolated
   as though the household had asserted it. So the action confirms `anchorBalance` at today's date:
   it stops the extrapolation using the number they themselves last gave, and says so.

**"Paid from" names the account; recording it is a separate, default-on choice** (#88). On its own
it records which account the household paid from. With `recordTransaction: true` (the web and the
phone send it whenever an account is chosen) the same save writes the money-out transaction there —
see *Recording the payment* below.

It is `debt_payments.paid_from_account_id`, nullable, resolved through the household like every
other id in a request body, and `ON DELETE SET NULL` in the column-list form so an empty account
can still be deleted without unpicking a payment history. **Distinct from `debts.account_id`**,
which is where the debt is *held*: a card is at Northbank and paid from checking, and conflating the
two would send slice 16's matching to the wrong ledger.

The first implementation of the API dropped this field, and it was worth adding rather than
deferring to slice 16 — not because anything reads it yet, but because nothing will be able to
match a charge against a payment logged before the column existed. A field whose only value is
historical has to be collected from the first payment onwards or not at all. **Without
`recordTransaction` nothing is written to the named account**, and `DebtIT` asserts that: the
account's balance after logging a payment from it is still its opening balance, and the ledger has
no rows. That is the older request shape, and it is unchanged.

### A bill marked paid pays its loan down, by one of a few doors (0.8.2)

The AutoFin loan's bank row was linked to its bill from Transactions and the loan never moved: that
link sent no debt box, and an absent one meant never. ADR-0086's amendment closes the class:

- **One rule.** One real payment pays the loan down at most once, and a payment that really went
  to the loan always pays it down; ambiguity is never silent. `PlanLinkDebts.verdict` is the
  single test for every hand link (the plan-link `POST`, *Pays a bill*, Needs you's *Mark paid*,
  the occurrence `PUT`'s link, a check-in's linked charge), for the extra offer and, since 0.8.3,
  for the automatic marks and recording a held date (`BillClaims.verdict`). It reads claims
  **stored as the payment was written** (below): a payment that answers the chosen date means
  nothing more is logged
  (`debtPaymentSkipped: ALREADY_LOGGED`); one that may be this row's (`mayBe`) holds the pay-down
  back, the answer says `debtPaymentSkipped: ASKED` and both clients *"We'll ask you in Needs
  you"*, and Needs you asks, naming it; anything else near the row is another installment, and
  the loan is paid. Only `secondDebtPayment` logs one all the same, and never past a candidate's
  `existingPayment` marked `mayBe` (*"This may already be on the loan"*): the box starts as with
  nothing logged, and the server asks.
  The occurrence `PUT` (with a `transactionId` or a `bankMatchToken`) keeps absent = never on
  purpose: it is the Bills sheet, which older phones start ticked, so their absence is a no.
- **The doors are fixed.** Only `BillService` sets a bill date paid, and only `PlanLinkService`,
  `AutomaticBillPayment`, `PossibleClaimQuestions` and `CheckInCompletion` log the debt payment a
  bill date makes (`DebtPaymentService.logForPlanLink`). `BillPaysItsLoanArchitectureTest` fails the
  build for any other caller, so a new way of marking a bill paid is added there on purpose, with a
  row in `MoneyMovementMatrixIT`.
- **The invariant is checked after every movement.** Each row of `MoneyMovementMatrixIT` states,
  worked out by hand from what the row does, how many payments it adds to the mortgage and what
  they total, and the balance must move the same way: an oracle that never asks the rule, so
  "never none" cannot agree with the code it checks. `loansFollowTheirBills`
  then asserts that no bill date is paid down twice, that no bank row pays down two dates, and that
  a payment typed on the loan, or a tick with the debt box on, and one a row's link logged never
  claim the same date (one real payment twice). Since round 4 on ba28a2a2 the row "the mortgage
  ticked paid with the debt box, then its bank row linked to next month's date" adds nothing and
  Needs you asks: the bank's row the same day at the tick's amount may be the tick's money. The matrix gained the two rows that would
  have caught this: the Transactions link with the box left out (pays down) and with the box said
  no (does not).

### Recording the payment (#88, 0.6.0)

ADR-0045: every real movement of money is a transaction in the account it touched, and the plan
item links to it. Bills, envelopes and paychecks did this first; manual debt payments now do.

- **Request.** `POST /api/debts/{id}/payments` takes an optional `recordTransaction` (boolean).
  **Absent means the old behaviour** — the payment alone, a `paidFromAccountId` only naming the
  account — so a phone a release behind keeps working. `true` records; `false` is the same as
  absent. The web and the phone default it **on** whenever the person picks *Paid from*.
- **What is recorded.** A money-out transaction in `paidFromAccountId`, dated `paidDate`, for the
  payment's amount, `CLEARED`, payee the debt's name, category the category of the bill that pays
  the debt (`debts.bill_id`) when it has one and none otherwise (a debt has no category of its own).
  Linked through `transactionId` and flagged `recordedTransaction` on the response. **Pay extra** is
  the same `POST`; the check-in's *surplus to a debt* is below.
- **Refused.** `recordTransaction: true` with no `paidFromAccountId` (`400 validation-failed`,
  reason `needs-paid-from`), with a `transactionId` or a `billOccurrenceId` (reason
  `one-or-the-other`: those already say what recorded the movement), an archived account (`409
  account-archived`), an account in another currency (`400`, `currency-mismatch`), another
  household's account or debt (`404`), a `VIEWER` (`403`). A card (ledger) debt takes no manual
  payment at all, so it is unaffected: its payments are the transfers of *Pay a card*.
- **Locks.** The debt is locked, then the account is **re-read through the household under its row
  lock** when the transaction is written, so two payments and an archive queue.
- **Delete (undo)** removes the payment and **only a transaction it recorded**. Consistently with an
  edit, a transaction the bank has had its say in (`RECONCILED`, or matched to a statement line by
  an import's *Same one*, i.e. with an `external_id`) is not the payment's to delete: the delete is
  `409 debt-payment-transaction-linked` and nothing changes; delete that transaction from the ledger
  first. A transaction it was merely linked to, or one that is now half of a transfer, is left
  alone. Deleting the transaction
  from the ledger instead leaves the payment standing and unlinked (the database clears
  `recorded_transaction` with the link).
- **Answers its bill (#176).** A payment that moves money (*Take it out of*, or the bank's row) on
  a debt with a bill also answers the bill's date in the payment's month: the occurrence is marked
  `PAID` with the payment's row, linked, and the payment names the occurrence. Otherwise the bill
  stayed due and *Paid from* would take the money out a second time. One date due is answered on
  its own; with two (a weekly or fortnightly bill), the sheet asks *Which bill date did this pay?*
  from the preview's `billDatesDue` and sends `billDueDate`; with none chosen, the date nearest
  the payment within the claim window is marked (*Keyed on the bill date*, below), and with none
  near, nothing is (`DebtPaymentAnswersBillIT`, on a fixed clock).
  Deleting the payment returns that date to due, whether it recorded its row or used the bank's.
  Un-paying, skipping or detaching the bill leaves the payment: it is the person's, and the bill was
  its answer (`debt_payments.marked_its_bill`, V93). A date a payment still names is not answered
  again, so the month's next payment logs without a conflict. A `billDueDate` in the payment's month
  that is not still due is `400 validation-failed` naming `billDueDate`; one in another month (the
  bank's row moved the payment) is ignored, and the month's own rule applies.
- **Already paid by its bill (#176 review).** Since 0.8.1 a synced row pays the debt behind its bill
  down by itself, so a payment typed by hand in a month the debt's bill already paid it down (by the
  bank, a charge rule, Needs you, Bills or the check-in) is `409 debt-already-paid-this-month`, with
  that payment's `amount` and `paidDate` in `params`, unless the request says `confirmSecondPayment:
  true`. The preview's `paidByItsBill` carries the same payment, so both clients say "This debt's
  bill already recorded {amount} when it was paid on {date}", then, on its own line, "Tick “This is
  another payment” only if you really made a second payment" (`debt.payment.paidByItsBillOnlyIf`),
  and ask the person to tick *This is another payment* first. The first sentence is the design
  system's alert (`.alert` on the web, `NoticeBanner` on the phone), not a muted hint: it is the
  double-count guard. With `possibleDueDate`, *"Is this the {date} payment?"* sits on its own line
  with **Yes** and **No, it's extra** together under it, at any width. A payment counted toward a planned extra, or naming a row,
  is not asked: an extra is meant to be on top, and a row is evidence the money moved. An older
  client gets the `409`, which is the safe answer. The check is made under the debt's lock, so a
  mark landing at the same moment is seen; the automatic mark likewise decides again under the lock.
  **Keyed on the bill date, never the month (#176 review, F1 and its follow-up).** The statement
  matcher answers a due date from ten days before the row to five after, so the lender's pull on 2
  January pays the 1 January date. One rule (`BillClaims`) says which date a payment pays: a
  payment the bill logged names its occurrence; a payment logged by hand **claims** the
  `billDueDate` sent with it, or else the one bill date the loan still **owes** (not skipped,
  answered by no payment on the loan, whether still due or paid by a row or a tick that left the
  loan as it was) from ten days before it to five days after: **the matcher's
  own window, not its mirror** (`StatementMatch.LATE_DAYS` and `EARLY_DAYS`, never copies; the
  review of 84ae9df9, H1). **Decided once, as it is written, and stored** (0.8.3, V100
  `claim_decided`, ADR-0086 decision 14): with two owed there, the preview's `billDatesNear`
  lists them nearest first and both clients ask *"Which bill date is this for?"*, sending the
  answer as `billDueDate`; with none, it claims none. Nothing reads it again: the weekly
  installment paid early on the 20th claims the open 24th, never the paid 17th, and paying the
  17th later never moves it. A claim on a date the bill no longer has (its schedule changed, or the
  debt was linked to another bill) reads as no claim: the payment is undecided, and a link asks.
  When the one owed date near it already shows paid, the next owed date is offered beside it and
  nothing is claimed alone (round 7): an undecided payment may pay its window's dates and the
  first one after, so every link it may be asks. A payment from before V100 claims nothing and is never guessed: it
  *may* pay any of the bill's dates in its window, so a link to one holds the pay-down and Needs
  you asks. A payment counted toward a
  planned extra claims none, nor one the person called extra (*"No, it's extra"*, below), so an
  extra never stands in for the regular payment. **A payment more than about two months (62
  days) before a date claims nothing and may claim nothing**: it is an extra, a prepayment on top.
  A `billDueDate` is accepted when it is one of the bill's dates in the payment's own month (what
  the preview's `billDatesDue` offers, a weekly bill's first Monday included; M1) or from ten days
  before the payment to 62 days after.
  Then both checks are exact: the automatic mark pays the loan down only when no payment claims
  that date, and a hand payment is asked about only when the date it claims already has a payment
  its bill logged. The `409`'s `params` and the preview's `paidByItsBill` carry that date as
  `dueDate`, and both clients say *"… for the {date} payment"*. The same rule says *"{amount} is
  already logged"* on Mark paid, Use a transaction and the check-in, and which date a payment
  that moves money answers (G8; with none near, its month's as before). A payment toward a
  planned extra never marks its bill, even when it takes the money out (H2). *Stored since 0.8.3*:
  0.8.1 derived the claim on every read rather than backfill every existing payment's date and
  re-resolve it on every move. Five review rounds of inferred claims each found a new wrong date,
  so 0.8.3 stores it as it is written and backfills nothing: existing payments are undecided and
  asked about. Only the person moves a stored claim: *Yes* in Needs you, undoing it (undecided
  again), or a correction that moves the payment to a date its claim cannot be paid from (decided
  again from the new date). The *"already recorded"* `409` above still asks about the bill's date
  nearest the payment, paid or not, as it is written: a question, never a claim.

  **An early payment is asked about, never paid down twice (the possible-claim tier).** A hand
  payment that claims nothing, counts toward no planned extra, and is dated after the bill's
  previous date and before this date's window (paid on the 3rd, due on the 19th) *may* be this
  date's payment. Then:
  - an **automatic mark** (statement name, charge rule), or Needs you's **Mark paid** on a row it
    asked about (an escrow change takes a mortgage out of range; the review of 993b8a2f, N3), on
    that date marks the bill paid with the row as usual but logs no debt payment, says so on the date
    (`bill_occurrences.debt_payment_held`, V95; also when a hand payment claims the date outright),
    and Needs you asks, **however long ago
    the date was** (M3: a question never expires, so the bank's payment is never lost), *"Was your $1,800.00 payment on Dec 3
    the Dec 19 payment for Mortgage?"* (`GET /api/bill-matches` `claimAsks[]`). **Yes, that was it**
    (`POST /api/bill-matches/claims/{occurrenceId}/yes` `{paymentId}`) records the claim on the
    payment (`debt_payments.claimed_due_date`, V94); nothing is logged and the loan is paid down
    once. **No, this is another one** (`.../no`, `@Idempotent`) logs the bank's payment now, dated on
    the row, through the automatic mark's own path. A repeat of either is the same answer; a
    `VIEWER` is `403`. Undo removes only what the answer recorded: `DELETE
    /api/debts/{id}/payments/{paymentId}/claim` for Yes, the payment's own delete for No. **Undoing
    Yes asks again**: the date is derived once more, and while the hand payment may still be it,
    Needs you asks the same question. **Undoing No does not**: No spent the date's hold, so
    deleting the bank's payment it logged leaves the hand payment as the date's only payment, the
    bill paid by the bank's row, and nothing asked. Another household's bill date or payment, alone
    or mixed with one's own, is `404` on all three. Both clients say what Yes did, as *Same one*
    does: *"Counted as the Dec 19, 2026 payment."*, with **Undo** beside it (the claim's delete),
    then *"Undone."*. No says nothing more. The Undo lasts until the next answer or leaving the page.
    **No client offers No's undo** (the payment's delete): the debt page has no payment Delete, so
    the user guide (`keep-a-loan-your-bank-cant-sync.md`) takes the bill's payment back through
    Correct this → Mark as due, then Mark paid with the debt box unticked. The same way takes back
    the held question's *Yes, record it* once its Undo (below) has gone.
  - **Deleting the hand payment, taking back its claim, or editing it off the date (M2, N1, N2).**
    For each held date **the payment claimed or may have claimed** (worked out before it is
    deleted or edited) that has no payment: when no other hand payment claims it or may, the bank's
    payment is recorded on the debt now, as the automatic mark would have (the row's amount, dated
    on the row, naming the row; undo is that payment's own delete). Otherwise Needs you keeps
    asking. An edit releases a date when its paid date or its planned-extra link changes so that it
    no longer claims or may claim it. Any other held date is never recorded here: Needs you asks
    about it (below), so a payment deleted once never comes back (N1). Under the held rows' locks,
    then the debt's, the automatic mark's order; a held row that a mark committed between the read
    and the debt's lock is `409 record-busy`, and the client tries again (N4). That check reads the
    held dates as values (`findDebtPaymentHeldRows`), never as occurrence entities: one this
    transaction already read would come back as it was then and hide the mark (the security
    review of de30c0e5). The payment itself, read before the debt's lock to learn which rows to
    lock, is read again under it, so a delete racing an edit deletes what the edit left. A held row that also
    dates a payment of this debt is never locked first (N5) and is left to Needs you.
  - **The hold is spent** when any payment answering the date is logged (the automatic mark, Mark
    paid that pays, No, deleting the hand payment, Record it) or the person answers *No, leave the
    debt as is*; it is also cleared with the date's paid fields. Deleting such a payment later is
    its own undo: the bill stays paid by the bank's row and nothing records it again.
  - **The invariant (ADR-0086): a held date with no payment on it is always recorded or asked
    about, never silent.** A held date that no hand payment claims or may claim asks *"Your bank
    paid Mortgage $1,800.00 on Dec 19. Record it on Mortgage?"* (`GET /api/bill-matches`
    `heldAsks[]`, absent from a server a release behind). **Yes, record it** (`POST
    /api/bill-matches/held/{occurrenceId}/record`, `@Idempotent`, returns `{paymentId}`) logs the
    bank's payment exactly as No does, dated on the row, from no account, and spends the hold; its
    undo is that payment's delete. **No, leave the debt as is** (`.../leave`, `204`) records nothing
    and spends the hold. Both clients then say *"Recorded on {debt}."* with **Undo** (that payment's
    delete, from the answer's `paymentId`), then *"Undone. Nightjar Budget won't ask about this payment
    again."*, since the hold is spent; No says *"Left as it is."*, with no Undo (there is no route
    for one). A repeat of either is the same answer (Leave after Record is `409`); a
    `VIEWER` is `403`; another household's date is `404`. It is the backstop for every edge the
    paths above leave: data an older build left, a row that dates a payment of the debt, a date
    the deleted payment did not claim.
  - **Mark paid / Use a transaction** on that date show the payment as already logged, with the
    box unticked.
  - **M1:** a hand payment that may be a date its bill already paid gets the same `409` naming it.
    So does a **correction** that moves a hand payment's `paidDate` onto such a date (the security
    review of de30c0e5): the same claim rules under the same debt lock, and the same
    `confirmSecondPayment: true` on the `PATCH` once the person says it is another payment.
    Neither client edits a payment's date today; the API answers for any that does.
  - **Log a payment** asks, when no bill date near the payment is still open, *"Is this the Dec 19
    payment? Yes / No, it's extra"* of the first open date after its window (the preview's
    `possibleDueDate`). Yes sends `billDueDate`,
    which the payment keeps (`claimed_due_date`), so the claim is the person's and certain. **No
    sends `extraPayment: true`** (`debt_payments.extra_payment`, V96): the payment claims no date
    and may claim none, is not asked about by M1, and the bank's row for the next date pays the debt
    down as well. With a `billDueDate` or `billOccurrenceId` it is `400`, `reason:
    extra-pays-no-bill-date`. Not answering, or an older client, sends nothing and falls into this
    tier: the safe side.
  A `billDueDate` that is not one of the bill's dates near the payment is `400`, `reason:
  not-a-bill-date`. Lock orders: Yes, No, Record it and Leave all take the row, then the debt, as
  the automatic mark does, and ask again under them, so Yes racing No answers one and refuses the
  other `409` (L1). Both clients send an `Idempotency-Key` on No and on Record it (ADR-0063). A
  claim on a payment called extra is refused (`claimBillDate`, a guard).
- **Edit in Transactions (#176).** The row a payment recorded, and the row a bill's mark logged a
  payment with, take the payment along when the row is edited in Transactions: its amount (less the
  bill's escrow and fees for a bill's payment) and its date, with the month's interest handled as a
  correction handles it. Refused, and changed on the debt instead: a row turned into money in
  (`400`, `reason: plan-row-direction`), and a move into another month while the payment counts
  toward a planned extra (`409 transaction-counts-toward-a-planned-extra`), and a move into the
  future (`400`, `reason: plan-row-future`). A row a payment only names (#170) keeps its amount,
  which both clients show locked. The balance estimate never assumes minimums past today, even for a
  payment dated later by an edit before this was refused. **Locks:** the card the row is on (when it
  is on one), then the debts the row dates a payment of, then the row, then its bill: cards, debts,
  bills. Deleting the row a bill was marked paid by automatically returns that date to due and takes
  back the payment the mark logged on the debt; a date marked by hand stays paid, with its payment.
- **Edit.** An amount or date edit of a payment amends the transaction it recorded, and the bill
  date that payment answered follows the row. As for a
  paycheck's deposit, it is conservative: nothing is written when amount and date already match; a
  changed amount on a `RECONCILED` row or one with an `external_id` is `409
  debt-payment-transaction-linked` (delete the payment first); a payment whose transaction is now
  half of a transfer edits only itself. A recorded payment's `transactionId` and `paidFromAccountId`
  cannot be changed or cleared (the same `409`); naming the account it already has is allowed.
  There is no way to record a payment after the fact: delete it and log it again.
- **One plan item per recorded transaction.** A transaction a payment recorded cannot be linked to
  a goal contribution, an envelope entry, a bill occurrence from a check-in, a paycheck or another
  debt payment (`409 transaction-recorded-by-debt-payment`), and the reverse for goals (`409
  transaction-recorded-by-goal`), checked through `RecordedTransactionGuard`.
- **A later statement import** offers the recorded transaction as *Same one?* (#57), so nothing is
  counted twice.
- **The check-in's surplus to a debt** takes an optional `accountId` on the `alloc` answer (see
  `weekly-check-in.md`). Completing the check-in records the payment and, when the answer names an
  account, the money-out transaction in the same database transaction.
- **Existing payments are not backfilled**: a charge may already have been imported. They keep
  `recordedTransaction: false`, so deleting one never deletes a transaction.

**As built (web, #88)**

- *Log a payment* and *Pay extra* (one component, `LogPaymentComponent`) show a checkbox *Take it
  out of {account}* (`debt.payment.takeFrom`), ticked, as soon as *Paid from* names an account. It
  is hidden with no account, and while a transaction is linked. Ticked sends `recordTransaction:
  true` beside `paidFromAccountId`; unticked sends the body an older client sent. The old hint
  "no transaction is created" is hidden while the box is ticked, since it would be untrue.
- A payment whose `recordedTransaction` is true reads *Taken out of {account}* in the history,
  instead of *Paid from*. The plan page's *Pay extra* rows open the same sheet.
- New refusals have strings: `transaction-recorded-by-debt-payment`, `debt-payment-transaction-linked`,
  and the reasons `needs-paid-from` and `not-a-withdrawal`.

**As built (backend, #88)**

- `V56` adds `debt_payments.recorded_transaction` (default false), a CHECK that a recorded payment
  has a `transaction_id`, and a `BEFORE UPDATE OF transaction_id` trigger that clears the flag when
  the foreign key's `ON DELETE SET NULL` removes the link. It also adds `check_in_answers.account_id`
  (composite FK, `ON DELETE CASCADE`, only on a debt or goal allocation).
- Request `LogPaymentRequest.recordTransaction`; response `PaymentResponse.recordedTransaction`.
  Both additive. Upgrade the server before the phone.
- Lock order is accounts, then debts, then bills: `log` and the check-in's surplus lock the
  `paidFrom` account **before** the debt (a card is locked too, never refused). A deadlock PostgreSQL
  breaks is `409 record-busy`, as a lock timeout is. A transaction's row sits between accounts and
  debts, and the bill occurrence and paycheck writers follow the same order (#112;
  `bills-and-income.md`, "Attaching an existing transaction", Lock order).
- `DebtPaymentService.log`, `logFromCheckIn(…, paidFromAccountId)`, `correct` and `delete` go through
  `TransactionService.recordSpendingLocked` / `amendRecordedConservatively` / `deleteRecorded`,
  which join the caller's transaction.

**As built (phone, #88)**

- **Said plainly on both clients (0.8.2).** Under the box: *"Records this payment leaving
  {account}. Untick it if your bank already shows it."*; with it unticked (or the bank's row used),
  *Paid from*'s hint is *"Only notes where the money left. Nothing new is recorded in that
  account."* (it read *"Which account the money left. Nothing is recorded there; used to match a
  charge later."*, which a person read as true with the box ticked too, and nearly logged the AutoFin
  loan's $852.40 out of checking a second time). A synced row the bank already shows and nothing owns
  is still offered in the box's place (rule 30's bank-row offer); one a bill already owns is not.
- *Log a payment* and *Pay extra* (one sheet) show a **Take it out of {account}** box under *Paid from*,
  ticked by default and **only once an account is chosen**. Ticked, the body carries
  `recordTransaction: true`; unticked, or with no account, the key is absent and the body is exactly what an
  older phone sent. The phone has no *link an existing transaction* control, so the box is never hidden for
  that reason; the server's own refusal (`400 needs-paid-from`, `409 transaction-recorded-by-debt-payment`,
  `409 debt-payment-transaction-linked`) is shown through the ordinary error mapping.
- The history says **Taken out of {account}** instead of *Paid from {account}* when the payment's
  `recordedTransaction` is true (absent from an older server, read as false).
- The weekly check-in's surplus to a debt takes the same optional account: see `weekly-check-in.md`,
  "As built (phone, #88/#89)".
- Needs the server upgraded first; a phone on an older server never sees the key and behaves as before.
- Known drift to settle with the web: the *Paid from* hint (`debt.payment.paidFromHint`) still says no
  transaction is created. With the box ticked that is no longer true; its wording is the web's to change, and
  the phone follows the shared string.

A `VIEWER` sees the plan, both strategies, the table, every balance, every term, the chart and the
full payment history, and **no write control anywhere** — no strategy tab that saves, no
*Use avalanche*, no *Log a payment*, no *Confirm*.

A **user guide page ships with the slice** (non-negotiable #11), captured from the running UI
against `tools/ui/fixtures/demo-data.ts`, which needs debt fixtures adding.

## Security considerations

Threat-modelled before implementation (`/threat-model`, 2026-11-23). Baseline assumptions are in
`../architecture/security-model.md`; this section records what is specific to debts, **including
the attacks ruled out**, so the analysis is not redone from scratch.

### Assets

Debts are the most disclosing records this app holds, and more disclosing than transactions.

- **The balance** is what somebody owes. **The APR** is a statement about their credit rating.
- **The servicer name** is the sharpest of the three: *Nelnet* says this household has student
  debt, a payday lender says something else again, and a medical financing company says something
  about somebody's health. One string, no amount attached, and it still discloses.
- **The payment history** is a behavioural record — who pays late, who pays extra, and when money
  appeared.
- **The plan** (`strategy`, `extraAmount`) is a statement of disposable income.
- **The chart series** is nothing but balances over time, so it carries everything above in a form
  that is easy to forget is sensitive because it renders as a line.

### Entry points

The seventeen endpoints in [API](#api) — the sixteen the threat model was written against, plus the
payment preview added after it, which writes nothing and is covered by the same route sweeps —
plus the four new fields on `GET /api/periods/{period}/summary`. Every one is authenticated and
household-scoped by default;
public routes remain the explicit, reviewed exception they are everywhere else.

### Attacks considered

Written as sentences, as the threat-model skill requires. An attack that cannot be finished as a
sentence is not real and is listed under *ruled out*.

**Live, and controlled:**

1. *An attacker sends `POST /api/debts` with an `accountId` belonging to another household and
   gets* a debt in their own household bound to a foreign account, which then leaks that account's
   currency and existence through their own debt screen.
   **Control:** `accountId` is resolved through the membership-scoped query before anything is
   written, and the composite foreign key `(id, household_id)` makes the row physically
   unwritable otherwise (ADR-0017). Two layers, and the second cannot be forgotten by a future
   caller.
2. *An attacker sends `POST /api/debts/{id}/payments` with a `transactionId` belonging to another
   household and gets* a payment row that discloses that transaction's amount and date.
   **Control:** same resolution path a plain transaction read uses — never taken on trust because
   the debt happens to reference the account. Identical shape for `billId` and
   `billOccurrenceId`. A `billOccurrenceId` of the household's own that is a date of **another
   debt's** bill is `400 validation-failed`, `field: billOccurrenceId`, `reason:
   not-this-debts-bill` (the security review of de30c0e5): accepted, it would spend that debt's
   held date and silence its question while paying this debt down for a bill it does not pay.
3. *A `VIEWER` sends `PUT /api/debt-plan` and gets* every projection the household acts on
   changed, having been granted read-only access.
   **Control:** `requireWriteAccess` on the service, as everywhere. Setting a strategy is a write
   even though it stores two values.
4. *An attacker sends `POST /api/debt-terms/solve` repeatedly with values chosen to maximise
   bisection depth and gets* sustained CPU burn from `BigDecimal` arithmetic.
   **Control:** hard caps — 600 months of iteration, 64 bisection steps — so one call is bounded
   at ~38,400 arithmetic steps, `terms-unsolvable` when a cap is hit, plus rate limiting. It is
   called out because it is the first endpoint whose cost depends on the numbers in the request
   rather than on how much the household has stored.

   **This threat model was wrong about which endpoint is the expensive one, and the security
   review that followed implementation said so.** `GET /api/debt-plan/projection` also takes
   `extraAmount` from the request, and that parameter drives the iteration count from one month
   to the full cap — so it is strictly more expensive than the endpoint this control protects: the
   plan runs the ladder up to four times (avalanche, snowball, the selection when it is `CUSTOM`,
   and the minimums-only line when there is an extra), and the ladder **retains** a `ProjectionMonth` per rung per month. At the 50-debt
   cap that is 50 × 600 × 3 retained rows, against the solver's 38,400 allocation-free steps.
   What was done about it, and what was not, is in **Known gaps** below.

**Found by this threat model and not previously specified** — the feature doc had the solver
bounded and these unbounded:

5. *An attacker creates ten thousand debts and then calls `GET /api/debt-plan`, and gets* a
   projection over both strategies — the plan computes both so it can show the comparison — at
   O(debts × months) each, from a single cheap request.
   **Control:** a per-household cap on debts, enforced the way `CategoryService` enforces its 200
   (`countByHouseholdId` before insert, `409 debt-limit-reached`). The number belongs in the
   implementation; what matters here is that an unbounded one is a remote amplification of a
   `POST` into an expensive `GET`.
6. *A household with years of history calls `GET /api/debts/{id}/payments` and gets* every payment
   ever recorded in one response.
   **Control:** the page envelope `api-style.md` requires of every collection. Noted because the
   admin console already has the one unpaginated collection in the API and it should stay the
   only one.
7. *A caller requests `GET /api/debt-plan` (or the what-if, with any `extraAmount`) and gets* a
   response carrying two strategies × every debt × up to 600 months of series data.
   **Control:** the series returned is bounded independently of the iteration bound — the
   projection may iterate 600 months internally while the response carries a capped series. A
   number a human reads off a chart does not need monthly resolution to year 50.

### Ruled out, with reasons

- **Reading another household's debt by id.** `GET /api/debts/{id}` answers `404` for both a
  missing row and one belonging to somebody else, as everywhere since ADR-0008. There is no
  oracle to build.
- **Information disclosure through the solver.** `POST /api/debt-terms/solve` reads no stored
  data at all — it is arithmetic over the request body. It discloses nothing because it knows
  nothing. It is still authenticated and rate-limited, for the cost reason above rather than a
  confidentiality one.
- **A background job to roll balances forward.** There is none: `ESTIMATED` is computed on read
  and capped at twelve months. No scheduled task means no scheduled task to attack, and no
  balance that moves while nobody is looking.
- **Tampering with the interest/principal split to misstate history.** The split is stored rather
  than derived precisely so a later APR change cannot rewrite it, and `interest + principal =
  amount` holds by construction. A household editing their own payment record is not an attack;
  it is the feature.
- **Cross-currency confusion as an attack.** `CHECK (currency = account.currency)` cannot be
  expressed in SQL, so the service enforces it — but a household mis-stating its own currency
  harms only itself, and `account_currency_immutable` (slice 3) stops the account moving
  underneath it afterwards.

### Controls, and where each is enforced

| Control | Layer |
|---|---|
| Household scoping on every read and write | Service (`requireWriteAccess` / membership query) **and** composite FKs in the schema |
| `VIEWER` may read everything, write nothing | Service |
| Degrees-of-freedom rule (at most two of `apr`, `payment`, horizon) | **Service** and a `CHECK` constraint. Not Bean Validation, which this table used to claim: validation can only answer `400`, the contract here is `422 terms-over-determined`, and a `PATCH` is over-determined only once the three-way changes are merged into the stored row. Shape constraints stay at the edge |
| Solver iteration and bisection caps | Service, with `terms-unsolvable` as the refusal |
| Solver rate limiting | The existing `RateLimitedException` path |
| Per-household debt cap | Service, `409 debt-limit-reached` |
| Paginated payment history | Controller, page envelope |
| Bounded chart series | Service, independent of the iteration bound |
| No amounts, names or servicers in logs | Redacted `toString` on every DTO and entity; audit lines carry ids only |
| Amounts as strings, scale within the currency's | Bean Validation, `NUMERIC(19,4)`, ADR-0006 |
| A blank `name` is refused, not a `500` | `@Pattern(NOT_BLANK)` at the edge, Unicode-aware. Added after review: `@Size(max)` alone passes `"   "`, which reached the entity and threw `IllegalArgumentException` — a `500` with a stack trace at `ERROR`, loopable by any authenticated caller. Slice 3 found this on `/api/accounts`; this DTO reintroduced it |
| The payment cap binds **every** writer of a payment row | One shared `requireRoomForAPayment`, called by `log` and by `confirmBalance`. Added after review: the cap lived in `log` alone while `POST /{id}/balance` also inserts a `STATEMENT_CORRECTION` row, so the documented bound could be walked past one request at a time |
| `customOrder` is bounded | `@Size(max = 50)` at the edge — the only collection-valued field in the API, and there is no server-wide body limit |
| A horizon outside what a projection covers is refused in **both** directions | `Horizon.isSolvableSpan`, shared by the two callers that build one from a request. Added after review: `monthsLeft` was bounded both ways and `payoffMonth` only from below, so a wide enough year overflowed the month arithmetic |

### Accepted risks

- **Rate limiting is in-memory and per-instance**, as `AuthRateLimiter` already documents. Adequate
  for one household on one box; it would not survive a multi-instance deployment, which this
  product does not have (ADR-0026).
- **A household can tell itself a comfortable lie.** Nothing stops somebody entering a balance
  lower than reality, and the app will faithfully project a payoff date from it. `balanceSource`
  and the confirm/correct flow exist to make the provenance visible, not to police it. The
  operator owns their data (ADR-0026) and this is their plan, not ours.

## Edge cases

- **A minimum that never clears the balance** — accepted, projection `null` with `never-clears`, the
  plan still renders. The common real case, not an exotic one.
- **0% APR** — a real promotional and car-loan rate. Interest is zero, the recurrence still
  terminates, and nothing divides by a rate.
- **A payment larger than the balance** — clears the debt and shows the overpayment. Not clamped.
- **A debt reaching zero** — `paid_off_at` is set once (confirming $0 again keeps it), it leaves
  the ladder, the debt-free month becomes the latest of the *remaining* debts, and it is listed
  under paid-off with its full history intact. Writes to it are `409 debt-paid-off` until it is
  reopened by a correction.
- **Deleting the bill that a debt is linked to** — the link is nulled, so that minimum starts
  counting into the Bills & Income committed figure. **The committed total therefore rises when a
  bill is deleted**, which is correct and surprising; the page says why.
- **A debt with no payments at all** — projects from its anchor. Nothing about the chart or the
  history requires a payment to exist, only to render differently.
- **Month-end** — a payment anchored on the 31st clamps in February, the same way a bill schedule
  does.
- **Two members editing terms at once** — `409 stale-version`. The plan has its own version, so two
  members changing strategy collide too.
- **Mixed currencies** — grouped per currency with no combined total. Never a converted sum.
- **An estimate that has run for a year** — reported as stale rather than estimated; the screen asks
  for a figure instead of extrapolating further.
- **A linked account that is archived** — the debt is untouched. An archived account is a retired
  container, not a settled debt.

## Upgrade

- `V24` adds `debts.type` and fills it from `kind`: every credit card becomes **Credit card** and
  every installment loan **Other loan**, because nothing stored says which loan it is. Balances,
  rates, the plan and every date read as before. A household re-types a loan from **Edit terms**.
- `type` is optional on `POST` and `PATCH`, and responses keep `kind` beside it, so a phone a
  release behind adds and edits debts as it did. The server upgrades first: a phone that sends
  `type` needs a server that knows it, because unknown fields are refused.
- `V26`–`V28` add only nullable columns and two flags that default to false, so every existing debt
  has no escrow, no own extra, no original term and takes roll-over, as before.
- **No "Gone by" moves because a bill is above its minimum.** An existing debt's split is
  unconfirmed, so a bill above the minimum per payment is projected at the minimum per payment until
  the household answers the page's question. The owner's mortgage ($1,346.68 minimum, $2,100.00
  bill) keeps its date; after confirming $600.00 escrow its extra is exactly $153.32 and the date
  moves (`DebtBillCadenceIT`; the columns themselves, `DebtPaymentSplitUpgradeIT`).
- **What does move: a debt linked to a fortnightly or weekly bill.** It is paid on the bill's dates,
  so its payments arrive 26 or 52 times a year instead of 12 at the same yearly total until the
  split is confirmed, and its *Gone by* can move by a month. A debt linked to a monthly bill at its
  minimum, which is every demo debt with a bill, does not move.
- The plan's dotted line keeps its data and is renamed *No extra*; its sentence names its baseline.
- The server upgrades first. A phone a release behind reads every new field as absent and shows
  what it showed; a new phone sends the new fields only to a server that has them.

## Out of scope

- **A type's own rules**: a student loan's deferment, a car loan's balloon payment. The type is a
  label; every debt has one rate and one recurrence. Escrow, insurance and fees are recorded per
  payment on any debt, not by type.
- **Adjustable rates, mortgage insurance dropping off, and the escrow account's balance.** A part is
  a fixed amount per payment for the life of the projection.
- **Auto-matched payments and the "and always" standing rule** — needs a connected account
  (slice 16). The `AUTO_MATCHED` provenance and the `transaction_id` column exist from day one so
  that nothing has to be backfilled; the matching, the confirm sheet and the rule do not.
- **The by-hand transaction picker.** `transactionId` is accepted by the API and uniqueness is
  enforced; the UI for choosing a transaction from the ledger arrives with import or matching,
  exactly as it does for bill occurrences.
- **Promotional and variable APR windows.** The canvas's own instance-console changelog lists
  *"Debt payoff projections account for promotional APR windows"* as a **future** item, which is as
  clear a scope signal as it gets. A debt has one rate in slice 10.
- **Percentage-based minimums.** A card's real minimum is a percentage of the balance; slice 10
  stores the flat figure the statement printed. The consequence is stated under Known gaps.
- **Onboarding step 2 (*What you owe*).** Onboarding is not a roadmap slice; the three fields it
  captures — balance, APR and minimum — are exactly the required fields of `POST /api/debts`, so
  building it later needs no new API.
- **The weekly check-in's surplus allocation** (*"You came in $63 under → Visa payoff · Pulls Apr
  2027 in by 4 days"*) — slice 14. Slice 10 provides the projection it will call; it does not build
  the step.
- **The home screen's debt-free widget and its *"4 months earlier than last month's plan"* delta.**
  Slice 10 writes the snapshot that makes the comparison possible and renders no delta beyond the
  plan page's own live what-if.
- **Owl's *"snowball vs avalanche"* suggestion chip** — slice 17, and optional (ADR-0027).
- **Refinancing, consolidation, extra one-off lump sums as a plan input, and "what if I stopped
  paying".** None are designed.

## Known gaps

- **No split to answer for a yearly or every-few-months bill (#210).** A debt paid by such a bill
  always counts its split as confirmed: what the bill pays goes to the loan, less any parts, and the
  household cannot say part of it is escrow, insurance or fees, because the debt's response leaves
  the bill payment out for these kinds and no client asks. Building it needs words for these
  schedules on both clients first.
- **An extra alone counts as the month's payment in the estimate (#176).** The estimate assumes
  the minimum in every month with no payment, but a month whose only payment is an extra (*Pay
  extra*, a planned extra) counts as paid, so its minimum is not assumed. Telling an extra from
  the scheduled payment needs the month-interest rule (ADR-0043) worked through, not a guess.
- **A loan with no bill has no statement name yet (#176, AG3).** Its payments are matched by hand
  (*Match to a bill or debt*); a statement name on the debt, with *Count the extra?* for any other
  amount, is planned.
- **Card debts kept by hand (#176 phase 2, #172).** *Log a payment*, *Pay extra* and a bill's
  *Paid from* on a manual debt held at a card take the money out of checking without paying the
  card; *Move money* into a card settles nothing. `MoneyMovementMatrixIT` states them as they are.

- **Small rough edges from the slice-10 user-guide pass (2026-11-25), none blocking:**
  - **Viewer wording:** a `VIEWER`'s *Order of attack* card still says *"so you can compare before
    you choose"*, though a Viewer can't choose.
  - **Lost arrangement:** switching from *Your own order* to Avalanche and back starts again from
    the on-screen avalanche order, so the household's earlier arrangement is lost. Read from the
    code, not confirmed on screen.
  - **No visible confirmation after a move:** a move only redraws the table. The *"X is now rung 2
    of 3"* announcement is a screen-reader live region.
  - **Guide capture helper:** `tools/ui/helpers/doc-capture.ts` draws the highlight ring in the
    wrong place when a capture is both cropped and highlighted.
  - **Unreproducible guide captures:** they don't run on a fixed clock, so date fields show
    today's date.
  - **Recorded banner is hand-built:** the user-guide spec answers **Record it** with a response
    built from the generated preview. `DemoFixtureIT` should generate a real logged-payment
    response instead.

- **A plan read retains a row per rung per month, and is not rate-limited.** `PayoffLadder.run`
  keeps a `ProjectionMonth` for every rung in every month, so a plan read at the 50-debt cap over
  a ladder that never clears retains 50 × 600 × 4 rows — roughly 25 MB, transient, from an
  unmetered `GET` that any member or `VIEWER` can loop. Two things were done and one was not:

  - **Done.** A plan that allocates nothing is no plan. With no minimums and no extra every rung
    would be paid nothing, every balance would grow and all 600 months would be iterated for all
    50 rungs, so `PayoffLadder.project` answers `never-clears` for a total of zero without
    iterating.
  - **Done.** The 50-debt cap bounds the rest, and the response series is bounded independently
    (60 points per line).
  - **Not done, deliberately.** The obvious structural fix — accumulate the series as the ladder
    runs and stop retaining the rows — was rejected because those rows are **load-bearing for the
    property tests**: the invariants in `PayoffLadderTest` that "the monthly amount is spent
    exactly every month but the last" and that avalanche never costs more interest than snowball
    beyond rounding (ADR-0036, found by a counterexample search) are asserted *from* the per-rung per-month
    allocations. Trading a proven property for a memory bound is the wrong trade. The remaining
    cost is proportional to real data under a cap, so it is recorded rather than metered: the
    alternative was rate-limiting the household's own plan page, which for a two-person
    self-hosted instance costs more than it buys.
- **The debt figures on the period summary are not period-scoped.** `GET
  /api/periods/{period}/summary` passes the period to income, bills and envelopes, and asks the
  debt service for *today's* figures. For `debtMinimums` that is consistent with how income
  already works — today's recurring commitments applied to the month asked for — but `owed` and
  `debtCount` are point-in-time facts about now, and a historical month's heading over today's
  balance is the wrong one. There is no fix available in this slice: a balance as at a past month
  needs a per-day ledger the schema does not keep (see the back-dated payment gap below). **The
  Owed card must therefore label itself as of today rather than appearing to belong to the
  month**, and a past period is where that matters.
- **`debtCount` and the two totals beside it do not describe the same debts.** On both `GET
  /api/debts` and `GET /api/periods/{period}/summary`, the count spans **every** currency while
  `owed`, `debtMinimums` and `debtMinimumsNotInBills` are the household's base currency only
  (ADR-0022) — a combined figure would need a rate the instance may not have. A household with one
  foreign-currency debt therefore sees "3 debts" over a total covering two of them. Not in the doc
  before the Angular work; found while reading the backend.
  **How it is handled rather than hidden:** the **Owed** card states it in words — *"The count
  covers debts in every currency; the two totals are &lt;base&gt; only. They do not describe the same
  set of debts…"* — and `/debt-plan` groups per currency, naming each group, with no combined
  debt-free date or interest total. The alternatives were both worse: dropping the count loses the
  only figure that *is* complete, and scoping the count to the base currency hides that the other
  debts exist. A real fix needs per-currency totals on the summary, which is a wire change.
- **An absurd magnitude is accepted and then fails as a `409`.** `AMOUNT` allows 15 integer
  digits, the entire width of `NUMERIC(19,4)`, leaving no headroom for the interest computed on
  it. A balance of `999999999999999.9999` at 999.999% overflows the column on the next payment and
  surfaces as the handler's generic conflict, which is both wrong and unexplainable; the estimator
  reports balances around 10^173 in the meantime. This matches every other slice's pattern, so it
  is a house-wide note rather than a slice-10 regression — but this is the first slice that
  multiplies a balance by a rate six hundred times, so it is the first where it shows.
- **`POST /api/debt-terms/solve` has a typed service and a test and no caller.** The solver panel
  renders what `GET /api/debts/{id}` already solved; a terms editor that re-solves as you type is
  what the endpoint is for, and that is the field-level editor the detail page does not yet have.
- **The *"buying you"* sentence names months and no money.** The designs also claim a saving
  (*"27 months and $2,890"*), which is the difference between two interest totals; the API carries
  the total for the payment being made and not for the minimum, and subtracting two figures in the
  browser is arithmetic on money whichever two they are.
- **The what-if adds its £50 in the browser.** `GET /api/debt-plan/projection` takes an absolute
  `extraAmount`, so *"what would £50 more do"* can only be asked by computing `extraAmount + 50`
  client-side. It is done through `core/money.ts`'s exact `bigint` path and sent to a read-only
  endpoint that writes nothing, and every figure in the answer comes back from the server — but it
  is still the client doing arithmetic on money, which the style guide otherwise forbids. A
  `step=` parameter on that endpoint would remove it.
- **The chart headline names the debt-free month, not a count of months.** The designs say
  *"$26,480 → $0 · 31 months on the current plan"*; no response field carries a month count, and
  deriving one from the series length is wrong once the line is thinned (`seriesMonthStride`). The
  page says *"£26,480.00 to clear · debt-free June 2029 on this plan"* instead, which is the same
  fact at the precision the arithmetic supports.
- **The comparison sentence states no difference figure.** *"Avalanche costs $780 less"* is a
  subtraction of two amounts, which the browser may not do; the page says which order costs less
  and which clears the first debt sooner, with both totals on the cards beside it. The delta it
  *does* give is in **months**, which is date arithmetic rather than money arithmetic.
- **A flat minimum makes the "at minimum" line optimistic.** A real card minimum falls as the
  balance falls, which stretches the payoff far beyond what a flat figure projects. The comparison
  line is therefore kinder to the minimum than reality is, in the one direction that matters.
- **The debt balance and the account balance can disagree.** Logging a debt payment without
  recording the transaction leaves the account too high. Bills have the same gap for the same
  reason; both are visible rather than hidden.
- **A `CREDIT_CARD` debt linked to a `CREDIT_CARD` account has two balances** — the account's,
  derived from transactions, and the debt's, derived from the anchor and its payments. They are
  deliberately not reconciled: the debt's is what the lender says and the account's is what the
  household recorded. The detail page shows the comparison (*"matches my math to the cent"*) and
  nothing automatically adjusts either. A card added with **Add to debt plan** has one balance, its
  ledger's, and is paid from the card (money-flow.md, "Cards and the debt plan").
- **Nothing records who logged a payment or changed the strategy.** The same gap bills, transfers
  and occurrences have.
- **Three bounds came from the threat model, not the designs**, and are recorded there rather than
  here because they are controls: a per-household debt cap, a paginated payment history, and a
  chart series bounded independently of the solver's iteration limit. Without them a cheap `POST`
  loop amplifies into an expensive `GET`.
- **A rate that can be neither entered nor derived is ranked as 0%.** A debt with an entered
  payment and horizon and no rate implies one — until its balance falls far enough that the payment
  clears it before the horizon at *every* rate under 1000%, at which point no rate follows from the
  three figures. The debt still gets its minimum and its place in the ladder, with
  `aprDerivable: false` and `apr: null` on the wire, and the detail page says the rate is not
  available rather than showing a figure nobody can check. Ranking it at 0% puts it last under
  avalanche, which is the wrong end for a card: the alternative — dropping it from the plan — would
  understate the household's commitments, which is worse. Fixed by the household entering the rate.
  Its interest saved is `rate-unknown`, never a figure worked out at 0%, and totals leave it out
  and say so ([Interest saved](#interest-saved-and-the-two-baselines)).
- **The plan's month 1 pays a debt whose payment day has already passed this month** when nothing
  was recorded, while its own projection starts next month. So *in your plan* can be a month before
  *Gone by* for a debt with no extra, and its saving read *a month sooner* at $0.
- **A back-dated payment's split is taken against today's balance.** The interest on a payment the
  household forgot last month is `round(balance_now × apr ÷ 1200)`, not the balance as it stood on
  that date: reconstructing a balance as at an arbitrary past day needs a per-day ledger this slice
  does not keep. The stored split is still what it always is — what was true when it was recorded —
  and `interest + principal = amount` holds. *Whether* it carries interest is decided for its own
  month (ADR-0043), so a payment back-dated into a month with no payment yet carries that month's
  interest, taken against today's balance.
- **The projection is monthly and nominal.** It will differ from a lender's daily-accrual figure,
  typically by a few pounds a month and occasionally by a whole month of payoff date.
- **The projection's month 1 is the server's UTC month.** A payment's own month follows the date
  the household gave it (The split, rule 8), but which month a projection starts in, and so which
  payments count as this month's (decision 10), comes from the application `Clock`. Near a month
  boundary, a household well east or west of UTC will disagree with the server for up to about
  fourteen hours about which month is current. For those hours the plan may count a payment dated
  the 1st as next month's, or plan a month the household has already left. That is an accepted
  risk and a house-wide fact (`reporting.md`, decision 10), and it moves a projection, never a
  stored split.
- **A payment back-dated before the anchor can say it carries interest that moves nothing.** The
  balance is the anchor plus the payments dated on or after it (_The anchor is the figure as at
  the start of its date_). A payment dated earlier is in the history but not in the balance, and
  if its month has no other carrier its split takes that month's interest (`CARRIED` in the
  preview). Both the interest and the principal are then outside the balance, so the balance is
  unchanged either way; only the split on that history row reads as charged. Not changed, because
  the alternative is a second rule for whether a month can be charged, keyed on the anchor, for a
  row that affects no figure. A statement confirmation is the real answer to an old payment.

## Decisions

These were open forks the designs do not settle. The repository owner ruled on all seven on
2026-11-23, before any code was written, which is the point of writing this doc first. Each one
below is settled; the reasoning that was weighed is kept so it is not re-argued from scratch.

**An eighth, decided during implementation rather than before it, and flagged for reversal.**
Building the page surfaced a gap this doc had: its UI section gives **no control that sets
the plan's amount**. Every date on `/debt-plan` — the debt-free month, each rung's clear date, the
whole chart — derives from that one figure, and there was nowhere in the application to enter it.
The three options were a field on `/debt-plan` beside the header strip that already displays the
figure; a field in the Add-a-debt dialog, which is wrong because it is plan-level rather than
per-debt; and deferring to slice 11, since this doc says the extra *"comes from what's left after
your goals"* and goals may want to compute it.

It is built as a plain editable amount on `/debt-plan` — the extra on top of the minimums, since
nobody should have to subtract their minimums to set it — because the alternative ships a page whose
every number comes from a value the household can neither see the source of nor change. **If
slice 11 computes it from goals, this becomes the manual override rather than dead work** — which
is the reason this was a safe call to make without waiting: the shapes do not conflict.

1. **A debt payment does not write a transaction.** It is a plan record with a nullable
   `transactionId`, so a household can attach the ledger row they already recorded. Deleting that
   transaction leaves the payment standing and **does not move the debt balance** — the link is
   evidence, not the source of truth. Recorded as **ADR-0035**, because this sits precisely between
   ADR-0025 (envelopes never auto-file a transaction) and ADR-0033 (a transfer *is* two linked
   rows), and without an ADR it will be reopened. The rejected alternative is an opt-in "also record
   this in my ledger" checkbox, which is defensible today and double-counts the moment file import
   (12) or bank connections (16) arrive.
2. **Bills & Income's "what's left" subtracts debt minimums.** The page gains an **Owed** card as a
   fourth block, and `left` loses `debtMinimumsNotInBills` — only the minimums not already carried
   by a bill row, so nothing is counted twice. The fourth term is shown beside the other three so
   the subtraction is visible rather than mysterious.
   **This changes a figure that has already shipped**, so it is not a quiet edit:
   `docs/features/bills-and-income.md`, the glossary's **Left over** entry, and the user guide's
   "See what's left this month" all move in the same change, and the user guide says what changed
   and why.
3. **Marking a linked bill's occurrence paid prompts once.** *"Also record this against Car loan?"*
   — and on acceptance writes a `USER_LOGGED` payment carrying the occurrence's actual amount and
   its `bill_occurrence_id`. Never silently: a balance that moves on its own cannot be audited, and
   this app's whole claim is that every number traces to something a person recorded.
4. **Balance estimation ships, capped at twelve months.** `ESTIMATED` is the one place the app puts
   a number it invented in the headline position, so it is marked as an estimate on screen wherever
   it appears, and the confirm/correct actions ship with it. The cap is a refusal to extrapolate
   indefinitely: past twelve months with no confirmation the debt shows its last confirmed balance
   and that date instead.
5. **The mobile plan is the ladder**, not a condensed table — stacked cards in payoff order, each
   carrying its amount and projected payoff month. It states the allocation rule in words, which a
   table conveys only through two numbers in a cell, and it is how envelopes and bills already
   reflow.
6. **`originalBalance` is an optional progress baseline**, defaulting to the balance at creation,
   with progress simply absent when it is absent. It is **not** labelled "original balance" on a
   revolving card, where the phrase means nothing.
7. **One `PayoffPlan` per household** (ADR-0026). The consequence is recorded rather than hidden: a
   household with debts in two currencies gets one strategy and two ungrouped projections, which is
   the mixed-currency gap in *Known gaps* seen from another angle.

Decided on 2026-11-25, during implementation, and numbered after the eighth above:

9. **Interest is rounded to the currency's minor unit, not to four places.** `interestFor` rounds
   `balance × apr ÷ 1200` half-even to `Currency.getDefaultFractionDigits()` — cents for USD, whole
   yen for JPY, four places for a currency that defines no minor unit — and the figure is stored at
   `NUMERIC(19,4)` as before. Four places made a split impossible to show honestly: the designs'
   Visa at $6,180.00 and 22.9% accrues $117.935, and a $495 payment read *"$117.94 interest ·
   $377.07 principal"*, which is $495.01, while displayed balances in the history drifted by a cent
   from row to row. Rounded to the cent, a payment in cents splits into two cent figures that add up
   exactly, and every balance stays on the cent grid, as on a lender's statement. Reconciling on
   display instead was rejected because it fixes the split and not the balance column. **This
   replaced scale-4 rounding before slice 10 ever merged to main**, so no stored row predates it
   and there is nothing to migrate. One consequence: avalanche never costing more than snowball now
   holds to within rounding rather than exactly (*Testing notes*, `PayoffLadderTest`).

10. **A projection counts this month's payments as paid** (owner, 2026-11-27, with ADR-0043). A
    projection made mid-month plans only what is still to come. Month 1 is the current month, and:
    - its interest is not charged when a payment recorded this month already carried it;
    - **the month's amount loses everything already paid** towards the debts this month, and each
      debt's minimum loses what was paid towards that debt. Minimums are still met (they are owed
      whatever was paid elsewhere), only the extra goes, nothing is ever planned negative, and an
      overpayment is not carried into later months: the balance already reflects it;
    - statement corrections are not payments and do not count; **neither does a check-in's
      surplus**, which the household pays *on top of* the plan (`weekly-check-in.md`, decision 5).
      Counting it would take it off the plan's own payment, so paying the surplus could never move
      a payoff date, and the check-in's debt choice would always say *"Doesn't move the month"*;
    - both strategies get the **same** month-1 cash, because the month's amount is netted rather
      than each debt's allocation. Netting each debt's own share would hand an order more to spend
      this month whenever the paid debt sat lower in it, and the comparison would stop being like
      for like (`PayoffLadderTest.bothStrategiesPutTheSameCashIntoAPartlyPaidMonth`);
    - the **standing allocation** the page shows (*"$185 minimum + $260 extra"*) is unchanged: it
      is read off month 1 before anything paid is counted.

    It applies wherever month 1 is projected: the ladder, the +$50 what-if (the same ladder), a
    debt's own projection and the solver's payment and rate searches (`FirstMonth`, carried on
    `LadderDebt` and `DebtTerms`), and the check-in's what-if (`DebtFacts.afterCheckInPayment`).
    The demo Visa ($6,180.00 at 22.9%, its $445 for August logged on Aug 20, read on Aug 20):

    | | Before ADR-0043 | ADR-0043, month 1 still planned | Counted as paid (now) |
    |---|---|---|---|
    | Months left | 17 | 16 | 18 (August included, with nothing left to pay) |
    | Gone by | Dec 2027 | Nov 2027 | **Jan 2028** |
    | Interest still to come | $1,069.36 | $910.35 | **$1,069.36** |
    | Plan interest, avalanche / snowball | $2,847.88 / $2,896.49 | $2,677.02 / $2,727.28 | **$2,880.41 / $2,923.93** |
    | First debt gone | Dec 2027 | Nov 2027 | **Jan 2028** |
    | Debt-free | Apr 2029 | Apr 2029 | Apr 2029 |

    The "now" column is the true one. August is paid; from September the Visa takes 17 more
    payments and $1,069.36 of interest, exactly the old figures a month later. The old column was a
    month early because it planned a second August payment and charged August's interest again,
    and the middle column was two months early because it kept the payment and dropped only the
    interest. The plan's total rises, because August's $260 of extra was already spent on the Visa
    and nothing more reaches the other debts this month.

    **A debt paid off this month still counts.** It leaves the ladder's rungs, but what was paid to
    it this month was spent from this month's amount. `PayoffPlanService.paidOutsideTheLadder`
    sums it (unarchived, same currency, not in the plan) and the ladder takes it off month 1 apart
    from the rungs (`PayoffLadder.project(…, paidOutsideTheRungs)`). Forgetting it handed the other
    debts the whole month again (`MonthInterestIT.paying_a_debt_off_to_the_cent_still_counts…`,
    `PayoffLadderTest.whatWasPaidToADebtThatLeftTheLadder…`). The check-in's what-if adds the
    surplus's own debt to it when the surplus would clear that debt. That only moves the
    debt-free month, which no screen shows yet, so it is covered by the same code path and not by
    a test of its own.

    **The consequence the owner accepted: an extra paid to the wrong debt makes the plan worse.**
    Counted as paid, an extra logged to a debt below rung 1 is money the plan would have sent to
    rung 1 this month, so the dearest debt gets less. Two debts on $500 a month, avalanche:

    | $500/mo, 25% $5,000 (min $100) and 3% $5,000 (min $100) | 25% debt clears | Debt-free | Plan interest |
    |---|---|---|---|
    | Nothing extra this month | Oct 2027 | Jun 2028 | $1,053.16 |
    | $300 extra logged to the 3% debt | **Nov 2027** | Jun 2028 | **$1,136.26** |
    | $300 extra logged to the 25% debt | Oct 2027 | May 2028 | $911.56 |

    That is true arithmetic about where the money went, so the plan says it rather than hiding it.
    The opposite holds for the debt the plan would pay anyway: **an extra logged to rung 1 never
    makes the plan later or dearer** (`PayoffLadderTest.anExtraLoggedToTheFirstRungNeverMakesThePlanLaterOrDearer`,
    over random ladders and extras). So **the payment form's _"+$50 more"_ shortcut is offered on
    rung 1 only**, on the web and the phone (`debt-detail.page.spec.ts`: "offers fifty more only on
    the plan's first rung…", `debt_screens_test.dart`: "fifty more is offered on the plan's first
    rung only"). Offering it on a lower rung would be the app suggesting a move that can make the
    plan worse. Any amount can still be typed for any debt.

Decided by the owner on 2026-11-29, on the debt types:

11. **A line of credit is its own type, and revolves.** `LINE_OF_CREDIT`, *Line of credit /
    overdraft*, maps to the revolving kind (`CREDIT_CARD`) as a card does, so a phone a release
    behind reads it as a card. Unreleased when decided, so `V24` itself carries it.
12. **`MEDICAL` stays.** It is never logged, like the servicer (see Types).
13. **A row shows the name and the type even when they read the same** (*Car loan* above *Car
    loan · Ally*). People name debts however they like, and the type line is the one place the
    label is always the app's own.

## Where the designs and the docs disagree

Recorded rather than smoothed over, as the designs are the source of visual intent and these are
places where it cannot be taken literally.

- **The canvas's plan figures do not agree with each other, and the demo fixtures follow the ones
  that do.** The artboard carries four numbers for one plan: *"$645/mo committed · $560 of it
  strategic"*, *"Both lines assume $560/mo"*, *"$185 minimum + $260 extra"* on rung 1, and
  *"31 months"*. A surplus of $560 and a rung-1 extra of $260 cannot both be true with one debt
  taking the whole surplus. Running the real solver over the designs' own three balances settles
  which set is coherent:

  | Monthly amount | Surplus | Rung 1 pays | Debt-free |
  | -------------- | ------- | ----------- | --------- |
  | $1,205 (645 + 560) | $560 | $745 | 24 months |
  | **$905 (645 + 260)** | **$260** | **$445** | **33 months** |

  The second row makes *"$185 minimum + $260 extra"* exactly right, and $445 is the figure this
  document's own worked example uses. Neither row gives 31 months. So the fixtures use **$905**,
  and *"$560 of it strategic"* and *"31 months"* are the canvas's errors — the second one in the
  same family as the $118.35-versus-$117.94 discrepancy already recorded below.

- **Avalanche and snowball barely differ for the designs' own debts**, which the comparison
  artboard does not prepare you for. Over $6,180 at 22.9%, $10,650 at 6.4% and $9,650 at 4.5%, the
  two orders clear in the **same month** and differ by **$48.61** of interest in total. The screen
  is honest about it — *"Avalanche costs less in interest, and both clear your first debt in the
  same month. Either is a good answer."* — but it means the strategy picker's own demo data makes
  the weakest possible case for it, and the balance-to-zero chart draws two lines that coincide.
  That is a true fact about three debts of these sizes rather than a defect, and the page says so
  rather than choosing flattering numbers.

- **"Give me any four and I'll solve the rest" overstates the arithmetic.** The canvas's panel
  shows eight cells and `../domain/model.md` reads it as *seven mutually constrained fields*. There
  is one equation among **four** quantities, and `originalBalance`, `minimumPayment` and
  `totalInterestLeft` are not in it. The panel's own *"4 entered · 3 solved"* count does close —
  but only under the reading above, where the eighth cell comes from the plan rather than from the
  solver. The honest copy is *"any three of these four"*; worth a change in the design project
  rather than a local fudge.
- **The canvas's figures do not reconcile, and are not test fixtures.** At 22.9% on $6,180 the
  monthly interest is $117.94, not the $118.35 the payment table shows — and the page claims it
  *"matches my math to the cent"*. The estimate screen is clearer still: $9,254 less three $118
  payments is exactly $8,900, which is the figure shown, so the estimate ignored three months of
  interest (the correct figure is about $9,003). The numbers are an invented persona
  (`design/README.md`); take fixtures from `tools/ui/fixtures/demo-data.ts` and compute them.
  **Implementation follows the arithmetic, and the estimate's copy should say it assumes the
  payments *and the interest in between*.**
- **The plan header's totals do not add up either.** *"$645/mo committed · $560 of it strategic"*
  sits above a ladder paying $445 + $342 + $118 = $905/mo, and $645 is the sum of the three
  minimums. The API defines the terms — `minimums`, `extraAmount` and their sum `monthlyAmount` —
  and the screen does not copy the figures.
- **The check-in implies day-precision payoff dates** — *"Pulls Apr 2027 in by 4 days"*, *"Apr 2027
  comes in 4 days"*. Monthly compounding cannot produce that. Express what-if deltas in **months**
  (*"moves the date up 3 months"*, which the debt plan artboards themselves use) and flag the
  check-in copy for slice 14.
- **The canvas's Bills & Income page is not the page slice 7 shipped.** The canvas shows three
  summary cards — *Income · monthly*, *Committed out · monthly*, *Owed · lives on the debt plan* —
  where the shipped page leads with **What's left** and its three terms. Slice 10 should add the
  **Owed** card without rebuilding the headline; open question 2 is the part that needs deciding.
- **`servicer` is a field the domain model does not have.** The designs show *Credit card · Northbank*,
  *Installment · Alpine Auto Finance* and *Installment · Nelnet · manual entry*; neither `Debt` nor
  `Account` carries an institution name today. Added above as nullable text.

## What slice 10 has built

The API, the services, the entities and the repositories, plus the four new fields on the Bills &
Income summary. **Not** the two Angular routes, the user-guide page or the debt fixtures in
`tools/ui/fixtures/demo-data.ts` — those are the rest of the slice, and non-negotiables #8 and #11
still apply to them.

**A `security-auditor` pass ran against the finished backend** (CLAUDE.md requires one on anything
touching money movement or a data boundary, including our own work). It could not construct a
cross-household read or write, a `VIEWER` write, or a `403`-versus-`404` existence oracle anywhere
in the slice — the authorization surface, the composite foreign keys and the role matrix all held.
Everything it did find was input validation, a resource bound, or a comment asserting a rule
nothing enforced. Six things changed as a result, each with a test that was proved to fail first:

| Found | Now |
|---|---|
| A blank `name` on `PATCH /api/debts/{id}` was a `500` with a stack trace, loopable — slice 3's audit finding, reintroduced on a new DTO | `@Pattern(NOT_BLANK)`, Unicode-aware, `400` |
| `POST /{id}/balance` wrote payment rows without consulting the payment cap, so the documented bound could be walked past | One shared `requireRoomForAPayment`, called by both writers |
| `customOrder` was an unbounded collection with no server body limit | `@Size(max = 50)` |
| `payoffMonth` was bounded only from below, so a wide enough year overflowed the month arithmetic into a `500` | `Horizon.isSolvableSpan`, both directions, one definition, plus a window on `firstPaymentMonth` |
| Five projection and plan records had no redacted `toString`, against the control this doc asserts | All five redacted |
| An unpaged `findAllForDebt` with a javadoc inviting the next author to call it, and two comments describing code that did something else | Deleted; the other two corrected, and the "before anything is committed" one made true by construction |

It also found the counted-once rule was **still** wrong after the first fix — see the three-case
table above — and that this doc's own threat model named the wrong endpoint as the expensive one.
Both are recorded where they were wrong rather than only where they were fixed.

**The numbers the threat model left to the implementation**, each a constant with its reasoning
beside it in code:

| Bound | Value | Where |
|---|---|---|
| Debts per household | 50 | `DebtService.MAXIMUM_PER_HOUSEHOLD`, `409 debt-limit-reached` |
| Payments per debt | 2,000, not counting a bank loan's corrections (one a day at most, rule 32b of bank-connections.md) | `DebtService.MAXIMUM_PAYMENTS_PER_DEBT`, `409 conflict` |
| Points in one chart line | 60 | `PayoffPlanService.MAXIMUM_SERIES_POINTS` |
| Estimated months | 12 | `DebtBalanceService.MAXIMUM_ESTIMATED_MONTHS`, then **stale** |
| Solves per caller per minute | 60 | `TermsSolveRateLimiter`, `429` with `Retry-After` |

Past the series bound the line is **thinned, not truncated** — every *n*th month, with the first
and last points always kept — and `seriesMonthStride` travels with it, because a truncated line
would show a fifty-year plan clearing in five years and a client that assumed one point per month
would mislabel the axis of exactly the long plan the cap exists for.

**The rate limiter is new rather than reused.** `AuthRateLimiter` counts *failures* and backs off
exponentially from the fifth, which is right for a login and wrong for a terms editor where a run
of successful calls is the normal case. `TermsSolveRateLimiter` is a fixed window per caller, with
the same refusal (`RateLimitedException` → `429`, finite `Retry-After`) and the same accepted risk:
in memory, per instance (ADR-0026).

**Two rules the doc above could not state precisely enough to implement**, recorded here because
they decide what a balance reads as:

1. **The anchor is the figure as at the *start* of its date.** The balance is the anchor minus the
   principal of every payment dated **on or after** `anchorDate` — not strictly after. Strictly
   after means a household that records a debt from today's statement and then logs the payment it
   made today watches nothing happen, which is the first thing anybody does. The exception is a
   `STATEMENT_CORRECTION` dated exactly on `anchorDate`: that is the row which *explains* where the
   anchor came from, so applying it again would count the statement's disagreement twice. It still
   stands in the history, which is the point of recording it rather than adjusting silently.
2. **Confirming a balance writes an anchor that absorbs that date's payments.** `anchorBalance`
   becomes the confirmed figure *plus* the principal already recorded on or after that date, so the
   derivation above returns the statement figure exactly. In the ordinary case — a statement dated
   after the last payment — that sum is zero and the anchor is the statement figure unchanged.

**A rate is solved against the anchored balance**, before estimation: estimating needs a rate and
solving a rate needs a balance, and taking the pre-estimate figure is the one order that
terminates.

**Decision 3, built as an explicit checkbox (#127).** The Mark paid sheet of a debt's bill carries
*Also record this against {debtName}*, **ticked by default**; a person who paid some other way
unticks it. It sends `recordDebtPayment: true` with the occurrence `PUT`
(`PUT /api/bills/{id}/occurrences/{date}`). The server resolves the debt from the bill (never the
request) and logs the payment through the same `DebtPaymentService.logForPlanLink` the attach and the
check-in use, linked to the occurrence (`bill_occurrence_id`), for the occurrence's paid amount less
escrow, insurance and fees (ADR-0047), dated the day it was paid (never later than today). It records
no transaction of its own: the mark already recorded the spending, so the account is debited once.
One payment per occurrence holds, so a repeat is a success that writes no second. Un-paying
(`DUE`, `SKIPPED`, `DELETE` of the occurrence, or detaching its transaction) takes back the payment
the occurrence logged, whether the mark, an attach or a check-in wrote it (#113, ADR-0045). A
payment added on the debt itself (the log sheet) answers no occurrence and is never touched. The
full contract, the refusals and the lock order are in `bills-and-income.md`.

**Deviation from the controls table:** the degrees-of-freedom rule is enforced in the **service**
(`422 terms-over-determined`, naming the fields) and by `ck_debts_degrees_of_freedom`, rather than
by Bean Validation at the edge. Bean Validation can only answer `400 validation-failed`, and the
API table above names a `422` with its own code — and a `PATCH` is only over-determined once the
three-way changes have been merged into the stored row, which is a judgement the edge cannot make.
The request DTOs still carry the shape constraints (`@Pattern` on every amount and the rate), which
is what keeps a malformed figure a `400` naming its field.

## Testing notes

Beyond `../guides/testing-style.md`. The solver is the part that will be wrong silently, so most of
this is about it.

- **Interest once per debt per month (ADR-0043).** `MonthInterestTest` is the rule as a unit:
  first, second, back-dated, another month, another debt, a month whose rows carry no interest,
  the payment being corrected, a zero rate, nothing owed, a payment smaller than the interest.
  `DebtLockingIT` covers the locks on the other writers, the order a completion and your own order
  take debts in, the fresh read under the lock and the bounded wait. Its waits are scoped to the
  test's own connections (`pg_blocking_pids` of the holder's `pg_backend_pid`), so another test's
  backend cannot satisfy them. `MonthInterestIT` takes it through the API on a stopped clock: a
  second hand-logged payment, a back-dated one, the next month, another debt, the preview (both
  answers, `paidDate`, a future date refused), the 1st of a month dated east of UTC, a date before
  1900, a debt paid off this month, delete and re-book, a `PATCH` into a booked month, the check-in's bill prompt
  after a hand-logged payment, the surplus after and before the regular payment (with "never
  later" and "no more interest in total"), and six concurrent writers. `PayoffLadderTest` and
  `DebtTermsSolverTest` cover a booked month 1, including the never-later property over random
  surpluses and the same property for an extra logged to rung 1. Every rule-carrying line was broken and seen to fail a named test, then restored from
  git:

  | Broken | Failed |
  | ------ | ------ |
  | `isBooked` ignored (always charge interest) | `MonthInterestTest` (2), `MonthInterestIT` (8) |
  | Booking judged by date order, not stored rows (the latest takes it) | `MonthInterestTest`, `MonthInterestIT.a_payment_back_dated…` |
  | Debt id not checked | `MonthInterestTest.another_debts_interest…` |
  | Month not checked | `MonthInterestTest.a_payment_in_another_month…` |
  | A zero-interest row books the month | `MonthInterestTest.a_month_whose_only_rows…`, `MonthInterestIT.deleting_…` |
  | The corrected payment books its own month | `MonthInterestTest.the_payment_being_corrected…` |
  | The debt row lock dropped | `MonthInterestIT.payments_logged_at_the_same_moment…`: 3 and 4 carriers on two runs |
  | `CHECK_IN` special case restored | `CheckInIT.a_surplus_that_is_the_months_first_payment…`, `MonthInterestIT.a_surplus_that_is…` |
  | A move into a booked month keeps its interest | `MonthInterestIT.moving_…` |
  | The preview ignores `paidDate` | `MonthInterestIT.the_preview_says…`, `…a_preview_dated_in_the_future…` |
  | The ladder charges a booked month 1 | three `PayoffLadderTest` tests, `CheckInIT.the_canvas_week_reconciles…` ("never later"), `MonthInterestIT.a_surplus_that_is…` |
  | The check-in's what-if not told the surplus books the month | `CheckInIT.the_canvas_week_reconciles…`, `MonthInterestIT.a_surplus_that_is…` |
  | The solver charges a booked month 1 | two `DebtTermsSolverTest` tests |
  | `DebtFacts` never sees a booked month · a debt's own projection ignores it | `DemoFixtureIT.the_committed_debt_fixtures…` (the generated figures move) |
  | Month 1 plans the whole month's amount despite what was paid | three `PayoffLadderTest` tests (already paid, overpaid, both strategies the same cash) |
  | The page's standing allocation read off the netted month 1 | `PayoffLadderTest.aMonthAlreadyPaidPlansOnlyWhatIsStillToCome` |
  | Minimums rationed by what is left of the month | `PayoffLadderTest.overpayingTheMonth…` |
  | The solver plans the whole payment in month 1 | two `DebtTermsSolverTest` tests |
  | A check-in surplus, or a statement correction, counted as paid | `MonthInterestTest.a_statement_correction_and_a_check_in_surplus…` |
  | A completion locks in item order, not the global order | `DebtLockingIT.a_completion_locks…`: the completion was the deadlock victim (`409 check-in-stale`) |
  | `correct` without the lock | `DebtLockingIT.corrections_moving…`: six carriers, not one |
  | `delete` without the lock | `DebtLockingIT.a_delete_and_a_payment…`: a debt settled at $30.00 owed |
  | `confirmBalance` without the lock | `DebtLockingIT.a_statement_and_a_payment…`: payment 1000→980 and correction 1000→950 |
  | The web form does not re-ask when the date changes | `debt-detail.page.spec.ts`: "asks again for the date chosen…" |
  | The phone sheet does not re-ask when a date is picked | `debt_screens_test.dart`: "a back-dated payment is previewed for its own month" |
  | The latest date bounded at UTC, not UTC+14 | `MonthInterestIT.a_payment_dated_the_first_by_a_household_east_of_utc…`: `400` for Sept 1 at 23:00 UTC on Aug 31 |
  | No earliest date | `MonthInterestIT.a_date_before_1900_is_refused…`: `500` for `-5000-01-01` |
  | A debt paid off this month forgotten by month 1 | `MonthInterestIT.paying_a_debt_off_to_the_cent…` |
  | The ladder ignores what was paid outside its rungs | `PayoffLadderTest.whatWasPaidToADebtThatLeftTheLadder…` |
  | The lock taken by a `FOR UPDATE` query, without a fresh read | `DebtLockingIT.a_completion_decides_against_the_debt_as_it_is_once_locked…`: the completion answered `200` against a paid-off flag from before the wait |
  | Your own order written in name order | `DebtLockingIT.setting_your_own_order_writes_the_debts_in_the_global_lock_order`: one side lost a deadlock (`409 record-busy`) |
  | No lock timeout (`lock_timeout = 0`) | `DebtLockingIT.a_debt_held_too_long…`: still waiting after 15s |
  | The lock-failure handler removed | `DebtLockingIT.a_debt_held_too_long…`: `500`, not `409` |
  | _"+$50 more"_ on every rung, web · phone | `debt-detail.page.spec.ts`: "offers fifty more only on the plan's first rung…" · `debt_screens_test.dart`: "fifty more is offered on the plan's first rung only" |
  | The web date picker not capped at today | `debt-detail.page.spec.ts`: "…and no date after today" |
  | A bill marked paid in a check-in dated by the server (occurrence, or its debt payment) | `MonthInterestIT.a_bill_marked_paid_on_the_first_east_of_utc…`: `2026-08-31 0.0000 25.0000` |
  | A check-in's charge payment capped at the server's day | the same test (the cap applies to every bill prompt) |
  | The completion's `today` not range-checked | `HouseholdDayTest`, `MonthInterestIT.a_completion_dated_where_nobody_is_living…` |
  | Without `today`, the cap at the server's day | `HouseholdDayTest.without_a_date…` |
  | The completion sends no `today`, web · phone | `check-in.service.spec.ts` · `requests_test.dart`, and `check_in_test.dart` (the fixture no longer matches) |
  | Round 3's lock (find, then refresh `FOR UPDATE`) | `DebtLockingIT.a_debt_deleted_while_a_payment_waits…` and `…_a_completion_waits…`: both `500` |
  | The lock without the refresh after it | `DebtLockingIT.a_completion_decides_against_the_debt…` |
  | Your own order, or a debt's delete, with no lock timeout | `DebtLockingIT.your_own_order_and_a_delete_on_a_held_debt…`: still waiting after 15s |

- **`DebtTermsSolverTest`** — the arithmetic as a unit, with no database:
  - **Round-trip identity, stated exactly:** a *solved* field is a **fixed point** of the round
    trip. Solve the payment for a horizon, read the horizon its projection reaches, solve the
    payment again, and get the same payment to the currency's scale; likewise for `apr` to
    `0.001`pp. A solver that is not self-consistent will produce a plan that changes every time it
    is read.
    The stronger-sounding version — solve `monthsLeft` from an *entered* payment, solve the payment
    back, get the entered payment — **is not achievable and is not required**: many payments clear
    a balance in the same number of months, and the solver returns the smallest of them (the
    required payment). What is asserted for an entered payment is that the round trip lands on the
    same horizon and never asks for more than the household already pays.
  - **The iteration and the ledger agree:** the months the recurrence takes equals the number of
    rows a simulated payment history produces, for a spread of balances, rates and payments.
  - `payment ≤ interest(1)` yields `never-clears`, never a loop and never a huge number.
  - Solving for `apr` recovers a known rate from a balance, a payment and a term: exactly, to
    `0.001`pp, for a well-posed installment loan (20,000 over 60 months at 404.58 recovers 7.900).
    `0.001`pp is the **tolerance of the search**, not a guaranteed accuracy — a solved `apr` is the
    highest rate that still reaches the horizon, so it is an upper bound on the household's real
    rate and can sit a step or two above it when the payment was rounded up. What is exact, and
    asserted, is the boundary: one `0.001`pp step higher misses the horizon.
  - 0% APR terminates, with `monthsLeft = ceil(balance ÷ payment)` and zero total interest.
  - Bisection **terminates** at the bounds: 600 months and 64 steps, asserted, not assumed, with a
    timing assertion so that removing a cap fails rather than merely getting slower. The month cap
    is the one that fires on plausible input; the step cap is a backstop, and reaching it needs a
    balance far larger than `NUMERIC(19,4)` can hold — which is still worth a test, because the
    solve endpoint is arithmetic over a request body and reads nothing.
  - Rounding: `interest + principal = amount` for every row, and the chain of `balanceAfter` equals
    the anchor minus the sum of principals, exactly, over a hundred-month simulation.
- **`PayoffLadderTest`** — the ladder: the extra goes to rung 1 only; a cleared debt's minimum
  *and* the extra roll down, to a debt with no minimum as well; the monthly total is spent exactly
  in every month but the last and no
  rung is ever paid more than it owes; `AVALANCHE` and `SNOWBALL` differ **only** in order (proved
  by replaying the snowball order as a `CUSTOM` one); ties break deterministically (two debts with
  the same APR, then the same balance, then the same name, then the id); avalanche's total interest
  is never greater than snowball's for the same monthly amount, to within rounding (below); a
  total below the minimums is refused as a programming error, and a total of zero (no minimums,
  no extra) is `never-clears` without iterating.
  **Avalanche-never-worse holds because a plan never projects an overpayment** (see Strategies).
  Under a literal reading of the recurrence — where a clearing rung is paid its whole allocation
  and the excess is lost — it is false, and counterexamples are easy to find: a snowball that
  clears a small debt in one month stops that debt's interest a month earlier and comes out ahead.
  **It holds to within rounding, not exactly.** Interest is rounded to the cent once per debt per
  month, and the two orders round different balances, so where two rates are almost equal the
  rounding can outweigh the difference between them: £110.00 at 20.3% and £100.00 at 20.1%, at
  £97 a month, cost 5.87 under avalanche and 5.86 under snowball. The property therefore allows
  half a minor unit per rung-month of the two plans together, which an independent search over
  about 37,000 ladders never came within 85% of, and ADR-0036's own counterexample is pinned
  exactly, so the failure that ADR exists for still fails a test. It was never exact at four
  places either — the same search found inversions there at a hundredth of a cent. The page names
  whichever order costs less, so a near-tie reads truthfully either way.
- **`DebtIT`** — over-determined terms are `422` and store nothing; a released field becomes `NULL`
  and comes back `SOLVED`; the `CHECK` refuses a third entered solver field at the database level
  too; amounts and `apr` keep every digit across the wire and a JSON number is a `400`; a payment
  moves the derived balance and a `STATEMENT_CORRECTION` reconciles it; **deleting the linked
  transaction leaves the payment and does not move the balance**; a transaction cannot settle two
  debt payments; deleting a debt takes its payments and no transactions.
- **`DebtPeriodSummaryIT`** — the counted-once arithmetic, with the designs' own shape: three
  minimums of 185, 342 and 118 where the 342 is a linked bill, giving `debtMinimums = 645` and
  `debtMinimumsNotInBills = 303`. Then **four** ways the 342 stops being a bill row — delete the
  bill, retire it, make it yearly and ask for a month it is not due in, or skip the occurrence —
  and the second figure must become 645 in all four, with `left` unmoved at 1,755 rather than
  2,097. The yearly case is asked in both directions, because a rule that only works when the
  figure leaves the bills term is half a rule. It also asserts the subtraction itself — `left` is
  1,755 and **not** 1,413 — because the figure it guards had already shipped, and a quiet switch
  to `debtMinimums` would understate what is left by a figure nobody could tell apart from the
  right one.
- **`MoneyCrossHouseholdIT`** — another household's debt, payment, account, bill and transaction are
  all `404` on every route, as for transfers.
- **`DebtLimitsIT`** — the three controls the threat model added, each proved by removing it:
  - Past the per-household cap, `POST /api/debts` is `409 debt-limit-reached` and writes nothing.
    Without the cap, the same test creates the debts and the subsequent `GET /api/debt-plan` is
    the amplification the control exists to stop.
  - `GET /api/debts/{id}/payments` returns the page envelope and honours its bounds with more
    payments than one page holds — it does not return everything and call it a page.
  - `GET /api/debt-plan` on a never-clearing debt returns a **bounded** series. Asserted against
    the bound, not against "it came back", because an unbounded series also comes back.
  - `POST /api/debt-terms/solve` with values chosen to drive the search to a cap answers
    `terms-unsolvable` rather than running on. Timed, so a regression that removes a cap fails
    rather than merely getting slower. **The cap that fires is the 600-month one**: the bisection
    step cap needs a balance larger than `NUMERIC(19,4)` can hold, so it is unreachable through
    the edge's own `@Pattern` and is asserted in `DebtTermsSolverTest` instead.
  - A loop of solves past `TermsSolveRateLimiter.PERMITTED_PER_WINDOW` is `429` with a finite
    `Retry-After`, and `TermsSolveRateLimiterTest` proves the window rolls, that one caller's loop
    does not throttle another's editor, and that the refusal is never permanent.
  - **A rung that cannot clear on its own minimum still clears once the roll-down reaches it**,
    which is why the never-clears plan case is asserted on a ladder of **one** debt. With a second
    debt below it the plan clears both, and a test written the obvious way would prove the
    opposite of what it claims.
- **`DebtTest`, `DebtPaymentTest`, `PayoffPlanTest`** — the entities validating themselves with no
  database: releasing a field leaves `NULL` rather than a zero, entering one face of the horizon
  clears the other, the split reconciles by construction and a correction keeps the interest that
  was true on the day, an overpayment is not clamped, any extra from zero up is accepted and a
  negative one is not, and no `toString` prints a name, a servicer, a balance or a rate.
- **`debt-data.spec.ts`** — the request builders: the entered set is sent explicitly, a release is
  sent as a release and not as an omission, amounts and `apr` leave as strings, the what-if is a
  `GET` that writes nothing, and a payment's split is displayed from the response rather than
  recomputed in the client.
- **`debt-plan.page.spec.ts`, `debt-detail.page.spec.ts`** — what a person sees: both strategies
  rendered whichever is selected; the never-clears debt showing a reason and not a blank; `Solved`
  on every derived cell and on no entered one; the plan-assigned payment labelled as coming from
  the plan; the released field named in the sheet; progress
  absent when there is no original balance; the empty state offering **Add a debt** and no $0
  debt-free date; a paid-off debt out of the ladder and in the history; and a `VIEWER` with every
  figure and not one control.
- **`tools/ui-check.sh`** — both screens, both viewports, light and dark, with axe, read as
  screenshots and not merely as a green run (non-negotiable #8). The chart needs an accessible
  text equivalent: a line a screen reader can use carrying the same two dates and two totals.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 5 of `../plans/redesign-a.md` (0.9.x), as the second tab of the
**Plans** place (*Goals · Debt plan · What if…*). Mockups: `../plans/redesign-a/debt-*.png`. Tokens
from `design/tokens/warm.css`. **No rule above changes**; every figure is the plan's own.

### Layout

Desktop: header (**Pay a card**, **Add a debt**), the **plan card** full width, then the **chart**,
**Your debts, in order**, **Planned extras** and **Interest**. Phone: the same, one column.

**0.9.1 (owner request #3).** *Planned extras* and *Interest* sit beside the chart only; *Your
debts, in order* spans both columns under them, so no empty column runs down beside the list. The
markup and reading order are unchanged (the main column is `display: contents` from 64 rem).

### The plan card

From `GET /api/debt-plan`, the plan currency's group, the selected strategy:

- *"On this plan"* (`--text-small`), then *"Debt-free by April 2029."* (`debtFreeMonth`,
  `--font-display`, `--text-display`). Below minimums (no `debtFreeMonth`): *"Below the minimums.
  This plan doesn't clear your debts."* in `--negative`, with **Change the plan**.
- *"$26,480.00 to go across 3 debts."* (`owed`, `debtCount`) and *"That's 18 months sooner than
  minimums only."* (`interestSaved.monthsSooner`; left out at zero or null).
- Four figures: *Each month* `monthlyAmount`, *Minimums* `minimums`, *Your extra* `extraAmount`,
  *Interest saved* `interestSaved.saved` with the **Estimate** chip (`--warning-soft`) and **How is
  this worked out?** (the safety-disclosure rule: the page never reads as the lender's figure).
- `mixedCurrency`: *"and debts in 1 other currency"* under the figures, as today.

### Balance to zero

The existing line chart, restyled: the plan's `series` in `--chart-1` (2 px), minimums only in
`--chart-3` dashed, each debt cleared as a small `--surface` circle with a `--chart-1` ring. Range
**1 year** / **All** (`seriesMonthStride` as today). Legend as text: *Your plan · Minimums only · A
debt cleared*. Axis labels `--text-micro` `--ink-3`; grid `--chart-grid`. The chart is `aria-hidden`
with the existing table behind **Show as a table**.

### Your debts, in order

Strategy as a segmented control: **Highest rate first** (`AVALANCHE`), **Smallest first**
(`SNOWBALL`), **My order** (`CUSTOM`), a `PUT /api/debt-plan` as today (not for a `VIEWER`). Under it
the existing comparison line. A row per `rungs` entry: the rung number in a `--brand-soft` circle,
`name`, the source chip (*By hand · {balanceAsOf}* or *Bank*; *Estimate* when `ESTIMATED`), one meta
line *"22.9% · $185.00 + $260.00 extra a month"* (`apr`, `minimum`, `extra`), a second *"42% paid ·
gone January 2028"* (`progressPercent` from `GET /api/debts`, the rung's `payoffMonth`), the
`balance`, a thin bar of `progressPercent` (`aria-hidden`), and **Pay extra**. A rung that inherits a
roll-over adds *"$787.00 once Visa is gone"* (`rollOver.amount`, `afterName`).

### Planned extras

`plannedExtras` (`GET /api/debt-plan/planned-extras`): each *"$1,400.00 to Visa"*, *"Planned for
August · waiting for the payment"* (`month`, not `paid`), and the note *"When a $1,400.00 payment
reaches Visa, Nightjar Budget asks if it's this one."* (#170), with **I've paid it** (logs the payment
against it) and **Change**. The plan's monthly extra as its own row, *"$260.00 every month"* ·
*"Goes to the debt at the top of the order."* · **Change**. **Plan one** adds a row. The mockup's
nightjar note *"A payment every month since January"* is cut: no field carries a payment streak.

### Interest

*Minimums only* `baselineInterest`, *Your plan* `planInterest`, *You save* `saved`, each with
**Estimate**, and **How is this worked out?**

### States, phone, tests

No debts: *"No debts. Nothing to plan."* and **Add a debt**. `VIEWER`: no strategy control, Pay,
Add, Change or Plan one. `debt_plan_screen.dart` matches. Tests: the sentence's three cases, Estimate
chips never missing, roll-over line, `VIEWER`. Goldens light and dark. User guide:
*choose-how-to-clear-your-debts*, *plan-an-extra-payment*, *log-a-debt-payment*, *pay-a-card*.

### As built (web and phone, 0.9.0)

Both clients follow the layout above. What differs from the plan, and where the old page went:

- **Header.** **Pay a card** shows only to a member with an open card (`CREDIT_CARD`, not archived),
  and opens the same Pay a card sheet as Transactions. **Add a debt** opens the existing debt sheet.
- **The plan card** is the shared `app-hero` / `HeroCard`. The *Estimate* chip on *Interest saved*
  is the shared `app-chip` / `StatusChip` (`warning`), with `debt.plan.help` behind the ⓘ.
  *Change the plan* (below minimums only) opens the monthly-extra field.
- **Balance to zero** draws two projections: the plan in force (*Your plan*) and `minimumsOnly`
  (*Minimums only*), plus the Actual line and Today (#73). The compared strategy lines are gone
  from the chart; both named orders live under *More about this plan*. **Show as a table** lists
  every month either line names. The chart's own colours are the shared chart's, unchanged.
- **Your debts, in order.** The segmented control is the only strategy control (plan currency
  only); *My order* keeps **Move up** / **Move down**. Each row: rung number, name (a link to the
  debt), the source chip, `debt.rung.meta`, `debt.rung.line` (`debt.progressShort` · clears),
  the roll-over (`debt.rollOver.once`), the progress bar, the balance, **Pay extra** and **Edit
  terms**. The balance note shows only for an estimate or a stale balance. The type · servicer
  naming moved to the debt's own page. The counted-once rule is the card's last line. Debts with no
  rung stay in their own card under it (*Not in the ladder*).
- **Planned extras** lists every row the plan returns. **I've paid it** shows only on a row for this
  month, not paid, not *Not needed*, with a debt to pay (`debtId`, else `target.debtId`); it opens
  that debt's **Pay extra** (web: `/debt-plan/{id}?payExtra={extraId}`; phone: the same Log payment
  sheet), counting toward **that row** while it is still open, else the month's first (#186: with
  two extras for one debt in one month, it used to take the first whichever was tapped). The
  payment is recorded and linked exactly as before (#68, #170). **Change** (not for a past
  month) and **Delete** are the existing sheet and confirm. **Plan one** opens the planned-extra
  sheet for this month with *Let the plan decide* (`POST /api/debt-plan/planned-extras`, unchanged).
  The monthly row's **Change** is the existing `PUT /api/debt-plan` extra amount.
- **Interest** shows the three figures, each with *Estimate*, or the reason there is no saving.
- **More about this plan** (closed by default) holds what the old page showed inline: the committed
  · strategic line, the mixed-currency note, *By type*, *Highest rate first or smallest first* (both
  cards, the comparison, the what-if, *Use highest rate first*, the extra's saving, what returns),
  the interest before/after sentences and charts, and *Paid each month*.
- **No request changed.** Every control calls the endpoint it called before.

## On the Accounts list (0.9.1)

The Accounts list's **Loans** tab lists every open installment debt (`CAR_LOAN`, `STUDENT_LOAN`,
`MORTGAGE`, `PERSONAL_LOAN`, `MEDICAL`, `OTHER`) with its balance, payment, rate, the rung line's
*"41% paid · Gone March 2029"* and a progress bar, and links here. A revolving debt (`CREDIT_CARD`,
`LINE_OF_CREDIT`) with no card account behind it is on the **Credit cards** tab. Nothing on this
page changed; see `accounts.md`, *Tabs by type (0.9.1)*.

## Follow the linked card, Remove from plan and Put back (0.10.1)

A household's Accounts could show one card twice (example figures): the bank-linked card (*−$4,812.40, Matches your bank*)
and a credit-card debt typed in by hand earlier (*$4,790.00, 24.99%, $96.00 a month*). A card is
shown and counted once only when its debt reads the card (`balanceFromAccount`, set by **Add to debt
plan**). Add to debt plan refused the card (`409 card-has-debt`) while a hand-kept debt was held at
it, and neither client could archive a debt, so there was no way out. ADR-0092 records the design.

### Follow the linked card

`POST /api/debts/{id}/follow-card` `{accountId, version}` — household-scoped; `OWNER`/`MEMBER`; a
`VIEWER` is `403`; another household's debt or card `404`. In one transaction it **archives the
hand-kept debt** and **creates a card-backed debt** exactly as Add to debt plan does (held at the
card, balance from its ledger, `CONFIRMED` today), with the old debt's name, type, servicer, pay
address, custom place, roll-over choice, and the minimum, APR and extra per month in force this month
(the card's APR when the debt has none). The new debt names the old in `debts.replaces_debt_id` (V101,
composite FK, unique, `ON DELETE SET NULL`); `replacesDebtId` is a new optional field on every debt.
`balance_from_account` stays `updatable = false`: the hand-kept row is never reinterpreted.

What happens to each thing on the old debt:

| On the hand-kept debt | After following |
| --- | --- |
| Logged payments, kept balances, statement corrections, terms rows | Stay on it, unchanged and readable on its page; archived, so counted nowhere. Nothing is copied: the card's ledger already holds the money that reached the card |
| Planned extras this month or later with nothing paid | Move to the new debt |
| A planned extra with a payment linked (this month's, part paid) | Stays with the old debt with its payment, as `PlannedExtraService` holds such a row to its debt; archived, it counts for nothing, so the payment and the plan never count it twice (ADR-0058). Its unpaid rest is no longer planned |
| Past planned extras | Stay, as history |
| The bill link (`minimumPaidBy`) | **Moves** to the new debt (a card-backed debt may name a bill, ADR-0058) and is cleared on the old one |
| Its own credit limit | Not carried: a debt held at a card uses the card's |
| Terms changes scheduled for a later month | Not carried; the new debt starts from this month's terms |
| The bill's split (escrow, insurance, fees) | The bill link moves, unconfirmed: the split is confirmed again |

Refused: a debt that already reads a card (`409 card-in-debt-plan`), is archived (`409
debt-archived`) or paid off; a debt not of the revolving kind (`400 validation-failed`, `reason:
not-a-card-debt`); an account that is not the household's card (`404`), is archived, or is in another
currency; a card that already has a card-backed debt, archived or not (`409 card-in-debt-plan`); a
card another hand-kept debt is held at (`409 card-has-debt`); a stale version.

After a follow, a payment into the card writes no debt payment on the archived debt
(`CardDebtLinks.manualDebt` skips archived debts and any card in the plan), and the card-backed debt
moves with the card's ledger.

### Remove from plan and Put back

Any debt, any kind. **Remove from plan** is a quiet item in the debt's **More** — on its page and on
each row of the plan, web and phone — with a plain confirm: *"It leaves the plan and net worth. Its
history is kept, and you can put it back."* The plan lists archived debts behind **Show N archived**
(also under the empty state when every debt is archived), each with **Put back**; an archived debt's
page says *"Out of the plan and net worth. Its history is kept."* with **Put back**. A `VIEWER` sees
the list and no button. Hard delete stays off both clients.

**Put back is refused when it would count a card twice:** while the other half of a follow is in the
plan (`409 debt-follows-card`), or for a hand-kept debt held at a card whose card-backed debt is in
the plan, or the reverse (`409 card-has-debt`). Unarchiving had no such check before.

### Where Follow is offered

- **The debt's page:** for a hand-kept card debt (`CREDIT_CARD` kind, not reading a card, not
  archived or paid off) when a candidate card exists: the household's open cards in its currency that
  no card-backed debt reads (archived or not) and no other debt in the plan is held at. When exactly
  one candidate looks like the debt — the card it is held at, the same name ignoring case, punctuation
  and the words *credit* and *card*, or its last four digits in the debt's name — the page says
  *"{card} is linked to your bank. The plan can use its balance."* (or *"is in your accounts"*) with
  **Follow the linked card**; otherwise it is in **More**. One confirm names the card and both
  balances: *"The plan will use the bank's $4,812.40 instead of $4,790.00."* The look-alike is a
  suggestion the person confirms, never a link (*The minimum is counted once*).
  Under it, *Not carried over:* terms changes set for later months, the unpaid rest of a part-paid
  planned extra, and the bill's split, which is confirmed again.
- **Accounts, Credit cards tab:** a card a hand-kept debt looks like says *"{name} in your debt plan
  is kept by hand."* with **Follow this card**, opening the debt's page with the dialog on that card
  (`?follow={accountId}`).
- **The card's page:** where Add to debt plan would refuse (a hand-kept debt is held at the card,
  `paysDebtId`), the button is **Follow this card** instead.

The rules are `data/follow-card.ts` (web) and `domain/follow_card.dart` (phone), the same cases.

### Net worth, checked

`NetWorthRules` leaves a debt out only when a counted card carries it: held at the card, or reading
it. A hand-kept debt **not** held at the card is counted beside the card's balance, so such a household's
net worth counted Store Card twice (−$4,812.40 and −$4,790.00); `NetWorthHistoryEngine` applies the
same rule to every past day. Nothing on such a debt says it is that card, and the plan never links by
name, so the rule is not changed: following the card is the fix. After it the card counts once
today. In the histories the archived debt is counted on the days before the card's ledger starts
(or before it was archived, whichever is sooner) and the card from then, so no day counts both and
no earlier day loses the debt (`CountedDays` on the sweeps' debts, ADR-0092).

A follower takes the debt over only while it is counted: from the card's first known day until the
day it was removed from the plan, or for good while it is still in it. So a household that follows,
then removes the card-backed debt and puts the old one back sees the old debt in both histories
again from the day the card-backed debt left, as today's net worth and the plan count it. Before
the 0.10.1 review the takeover ran from the card's first day whatever became of the follower, and
both histories left the put-back debt out of every day from then.

### Removing a debt keeps its past (V101 `archived_at`)

Archiving sets `debts.archived_at`; putting back clears it. Net worth's history and the plan's
history count an archived debt on the days before that moment, so *Remove from plan* never rewrites
the past and the confirm's *"Its history is kept"* is true of the charts too. A debt archived before
V101 has no date and keeps the behaviour it had (net worth's history counted it; the plan's did not).

### Putting back a followed debt (M1)

Putting back either half of a follow, when it names no bill, takes the bill link from the other half
if that one is out of the plan and holds it, in the same transaction. Both ways: the old debt takes
it back from its card-backed follower, and a card-backed debt put back after the old one takes it
back from the old debt (follow, remove the card's debt, put back the old one, remove it, put back
the card's debt). The bill then pays the minimum of the debt in the plan: the month's
`debtMinimumsNotInBills` and `left` read as before the follow, and a payment marks the bill, logged
on the old debt or paid into the card (`DebtFollowsCardIT`). Before the 0.10.1 review only the first
way moved it, and the second left the bill on the archived debt: the card's minimum counted beside
the bill and card payments no longer marked it.

### Locks and races

Add to debt plan, Follow the linked card and Remove from plan / Put back of a debt at a card hold the
card account `FOR UPDATE` before the debt (cards, then debts, as every card path). **Put back also
holds the other half of its follow:** that debt's card as well as its own (accounts in UUID order),
then both debt rows in the one debt order. Two members putting back the old debt and its card-backed
debt at once then queue at the card, even when the old debt is held at no card, and the second reads
the first in the plan and is `409 debt-follows-card`: one comes back, never both
(`DebtFollowsCardIT`, both put back behind a held card). Before the 0.10.1 review a hand-kept debt at
no card took no card lock, so both could pass and the card was counted twice.

Two follows of one debt at once queue on the debt's row lock, whichever cards they name. The second
then reads the debt as the first left it: it sent the version it read before, so it is `409
stale-version` (`DebtFollowsCardIT`, two requests behind a held row); a client that reads the debt
again is told `409 debt-archived`. `ux_debts_replaces_debt`, unique among debts in the plan, is the
backstop under the lock, for a writer that skips it: a follow that meets it is `409
debt-follows-card` and changes nothing. An archived follower does not hold the place, so a debt put
back can follow another card (its old card's debt is archived, not deleted, so following *that* card
is `409 card-in-debt-plan`: put its debt back instead).

### The histories are marked stale from the right day

The histories store a point per day, rebuilt from the earliest day a write marks
(`NetWorthHistoryWatch`). A follow moves where the old debt stops being counted back to the card's
first known day, weeks or years before either debt's anchor, so a debt that reads its balance from
an account (Add to debt plan as well as a follow) marks from that account's first known day: the
earlier of the day it was created and its first transaction, or everything when the account cannot
be read; deleting such a debt marks from the same day. Removing a debt from the plan or putting it back marks from the earlier of the old and the
new day it left (and its anchor), and for a card-backed half of a follow from its card's first known
day too. Before the 0.10.1 review both marked from the debt's anchor only, so the stored points
counted the card twice until the nightly rebuild.

### Upgrade

V101 is additive: every existing debt reads `replaces_debt_id` and `archived_at` NULL, and no balance, payment, plan or
net-worth figure moves. A debt archived before V101 has no day it left and reads as it did: net
worth's history counts it on every day it is known, the plan's history does not hold it, and today's
net worth leaves it out (`DebtFollowsCardUpgradeIT`). An older phone ignores `replacesDebtId` and has
no Follow or Remove from plan; the server needs nothing from it. Unarchiving gained the two refusals
above.

### Tests

`DebtFollowsCardIT` (both shapes of the duplicated card with net worth, card and plan figures before
and after; a card payment counted once afterwards; the bill link, and its return on put back both
ways with the month's figures, the bill marked by a payment and the accounts' balances; the
histories' reading of today after follow, remove and put back; two follows at once, and the unique
index's answer; both halves put back at once; planned extras; put-back refusals; archive out of and back into net worth; refusals;
cross-household `404`; `VIEWER` `403`), `DebtHistoryCountedDaysIT` (a removed debt counted before it
left and not after, a followed debt until the card's first day with no day counting both or
neither, a follower removed weeks later handing the days from then back to the debt put back, and
the stale marks of a follow, a put back and deleting a card-backed debt), `DebtFollowsCardUpgradeIT`, `DebtIT`'s
route sweeps, `DebtTest`, `CountedDaysTest`, `DebtPlanSweepTest`, `NetWorthSweepTest`. Web: `follow-card.spec.ts`, the detail, plan and accounts page specs, and
`tools/ui/specs/app/follow-card.spec.ts` in both viewports and dark. Phone: `follow_card_test.dart`
and `follow_card_golden_test.dart`.

