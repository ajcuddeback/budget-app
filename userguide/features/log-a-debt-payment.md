# Log a payment against a debt

When you've paid a lender, write it down here. Nightjar Budget works out how much of it went on interest
and how much actually came off the balance, and shows you that before you record it. It keeps a row
for every payment, so the balance has a history rather than being a figure somebody typed.

**You choose whether it touches your accounts.** If you say which account the money left, Nightjar
Budget can take the payment out of that account for you, so you don't enter it twice. If you leave
that out, the payment is only written down against the debt and no account changes.

A debt your bank doesn't keep for you says so under its balance: _"Kept by you, not your bank.
Log each payment, or mark its bill paid."_, with **Log a payment** beside it. Logging each payment,
or marking its [bill paid](mark-a-bill-paid.md), is what keeps its balance right. A debt your bank
keeps says when Nightjar Budget last checked with your bank instead; see
[Track a loan from your bank](track-a-loan-from-your-bank.md).

## Before you start

- You need a debt. If you haven't added one, start with [Add a debt](add-a-debt.md).
- You need to be an **owner** or a **member**. A **viewer** sees every payment ever recorded, and
  can't add one.

## Steps

1. Select **Plans** in the menu on the left, then **Debt plan**, then **Open** on the debt you've paid.

2. Select **Log a payment**.

   ![The debt's page with Log a payment circled, beside Edit terms, under the debt's name.](../images/log-a-debt-payment--log-button.png)

3. Check **Amount paid**.

   ![The Log a payment to Visa window: Amount paid filled in with 445, the buttons $445.00 — what is scheduled and $495.00 beneath it, then Date paid and Paid from.](../images/log-a-debt-payment--sheet.png)

   It's filled in with what your plan puts against this debt. Change it if you paid something else.
   The two buttons underneath fill the box for you: **$445.00 — what is scheduled**, and **$495.00**
   — fifty more, for a month you can put a bit extra at it.

   The fifty-more button is there only for the debt your plan is paying off first. Extra money does
   the most good there. Put it on a debt further down the order and the plan has that much less
   for the first one this month, so it can end up later. You can still type any amount for any
   debt.

4. Read the split, the line just under the two buttons.

   ![The Log a payment window with 445 in Amount paid, and the line $0.00 interest · $445.00 principal · balance after $5,735.00 circled, just under the two buttons, with the note underneath that August 2026's interest was charged on an earlier payment.](../images/log-a-debt-payment--preview.png)

   Before you record anything, Nightjar Budget shows what this amount would do: how much goes on
   interest, how much comes off the balance, and what the balance will be afterwards. Interest and
   principal always add up to exactly the amount in the box.

   **Interest is charged once a month, on the first payment dated in that month.** This card
   already has a payment on August 20, and that one carried August's interest. So for $445.00 the
   line reads **$0.00 interest · $445.00 principal · balance after $5,735.00**, and the note under
   it says why: _"No interest: August 2026's was charged on an earlier payment."_

   For the first payment in a month, the note says how much of it is that month's interest
   instead: _"Includes September 2026's interest of …"_. If that first payment is smaller than
   the month's interest, the balance after it is higher than before. That's expected: the
   month's interest is charged once, and everything else you pay that month comes off the balance
   in full.

   The split follows the amount. If you type a different figure, it updates once you stop typing.
   If you select one of the buttons, it updates straight away:

   ![The same window after selecting $495.00: Amount paid now 495, and the line underneath reading $0.00 interest · $495.00 principal · balance after $5,685.00, with the same note about August's interest.](../images/log-a-debt-payment--preview-extra.png)

   The interest doesn't change with the amount. It's one month's interest on the balance you owe
   now, or nothing if the month's interest is already charged. All of the extra $50.00 comes off
   the balance.

5. Change **Date paid** if it wasn't today.

   If the debt has a bill that's due more than once near this date, such as a weekly bill when
   last week's is still unpaid, the window asks **Which bill date is this for?** Choose the date
   this payment was for. Nightjar Budget keeps your answer and doesn't change it later. If you leave it
   on **None of them**, Needs you may ask about it when the bank's payment for one of those dates
   comes in.

   If the debt has a bill and none of its due dates near this date is still unpaid, such as a
   payment made early, the window asks which payment it is, under **Date paid**:

   ![Date paid set to 08/20/2026 in the Log a payment to Car loan window, and under it: Is this the Sep 5, 2026 payment?, with the buttons Yes and No, it's extra.](../images/log-a-debt-payment--is-this-the-payment.png)

   - **Yes** — this is that date's payment. When your bank's payment for that bill comes in, the
     debt isn't paid down a second time, and you aren't asked about it.
   - **No, it's extra** — this is money on top of the regular payment. When your bank's payment for
     that date comes in, it pays the debt down as well, and you aren't asked about it.
   - If you leave both unselected, Needs you may ask about it when the bank's payment for that date
     comes in: *"Was your payment on … the … payment?"*

   A payment made more than about two months before a due date is never taken for that date's
   payment. It counts as money on top.

6. Choose the account the money left, in **Paid from**.

   ![The Paid from box circled, set to Not tracked here, with the note that nothing is recorded against that account.](../images/log-a-debt-payment--paid-from.png)

   **Not tracked here** is a perfectly good answer. With it, nothing is written to any account: no
   balance moves, and no transaction appears in your ledger.

7. Leave **Take it out of** ticked if the payment should come out of that account.

   ![The Log a payment window with Everyday Checking chosen in Paid from, and the Take it out of Everyday Checking box under it, ticked.](../images/log-a-debt-payment--take-it-out.png)

   The box appears once you choose an account, and it starts ticked. It's named for the account,
   here **Take it out of Everyday Checking**. With it ticked, the payment is also entered as a
   transaction in that account, so the account's balance goes down by the amount paid. Untick it
   to record the payment against the debt alone. The account is then only remembered, so that a
   real charge can be matched to this payment later.

   If the debt has a bill, a payment taken out of an account also marks that bill paid for the
   month, so you don't pay it twice from **Bills**. The window says which date: *This also marks
   its bill paid for Aug 5, 2026.* When the bill is due more than once that month, such as a
   weekly bill, choose the date this payment was for in **Which bill date did this pay?**, or leave
   it on **None of them**.

8. Add a **Note** if you want one.

   ![The Note box circled, with the split line underneath it and Record it and Cancel at the foot of the window.](../images/log-a-debt-payment--note.png)

9. Select **Record it**.

   ![A banner reading Payment recorded: $0.00 interest · $445.00 principal. Balance now $5,735.00.](../images/log-a-debt-payment--recorded.png)

   The banner gives you the same split you saw in step 4, and the balance now. The payment appears
   at the top of **Payment history**, on the **Payments** tab, and the balance on the page has
   already changed to match. If you took the payment out of an account, that account's balance
   has gone down too. If you remove the payment later, its bill goes back to unpaid.

## What you'll see

**The split you see before recording is the split that gets recorded.** Both come from the same sum,
worked out by Nightjar Budget on your server, so the figures in the window and in the banner afterwards
are always the same.

**If the split can't be shown, you can still record the payment.** Sometimes Nightjar Budget can't work
the split out in time — for example, if the connection to your server drops for a moment. The
window then says so in place of the figures:

![The Log a payment window with the note Couldn't work out the split. You can still record the payment., circled, and Record it below it.](../images/log-a-debt-payment--preview-unavailable.png)

Select **Record it** as usual. The split is worked out when the payment is recorded, and you'll see
it in the banner and in **Payment history**.

![The Payment history table: date, paid, interest, principal, balance after, and how each row got here — six You logged it rows and one Statement correction.](../images/log-a-debt-payment--history.png)

Open the **Payments** tab to see it. A payment you took out of an account says so under its row:

![The Payment history table with one August payment marked Taken out of Everyday Checking.](../images/log-a-debt-payment--history-taken-out.png)

Every row says **how it got here**, so a figure a person entered is never mixed up with one Nightjar
Budget worked out:

- **You logged it** — somebody in your household recorded this.
- **Statement correction** — the balance was put right from a statement, and the difference was
  written down rather than tidied away. See [Confirm what you owe](confirm-what-you-owe.md).

**Balance after** reads down the column to the figure at the top of the page, so you can follow the
balance back through every payment.

The line under the table is the rule the splits come from: _"Interest is the balance times the annual
rate, divided by twelve, until a statement says otherwise — then the statement wins and the gap is
recorded as a correction. It is a simplification you can check with a calculator, and it is not what
your lender will charge to the penny."_

## Recording a payment you made a while ago

Open the **Payments** tab. **Add a past payment**, at the top of **Payment history**, opens the same window. Set **Date paid**
to the day it went, and Nightjar Budget works the split out against the balance as it stood then.

Below **Payment history** is **Kept balances**, the balances your history is built from. See
[Add an old statement](add-an-old-statement.md).

## What the rest of the page tells you

![The page for one debt: the name and lender, a line reading $6,180.00 owed · Gone by January 2028, the links between debts, Log a payment and Edit terms, then four tabs — Overview, Payments, Schedule and Terms — with Overview open.](../images/log-a-debt-payment--page.png)

The top of the page stays put whichever tab you're on: the debt's name, how much is owed and when
it's gone, and the buttons, which work on the debt you're looking at. The row of links —
**1 Visa**, **2 Car loan**, **3 Student loan** — steps between your debts in the order your plan is
paying them, and keeps the tab you're on. Under it, four tabs: **Overview**, **Payments**,
**Schedule** and **Terms**. **Overview** opens first.

Open the **Terms** tab for **Loan terms**.

![The Loan terms card: what it started at, the balance now, the annual rate, the minimum payment, what you are paying, months left and the interest still to come.](../images/log-a-debt-payment--terms.png)

**Loan terms** is the whole debt in seven figures, and it labels each one so you always know who
said it:

- **No tag** — you entered it. The balance, the rate and the minimum are yours.
- **Estimated** — Nightjar Budget worked it out. **Months left** and **Interest still to come** are
  arithmetic, not promises. The month it's gone is in the line at the top of the page.
- **From your plan** — **What you are paying** is what the ladder on the
  [debt plan](choose-how-to-clear-your-debts.md) allocates to this debt.

What you've already paid this month counts as paid. This card's August payment is recorded, so
the figures plan nothing more for August and start again in September: **Months left** reads 18
because it counts August, which has nothing left to pay.

The card says it in its own words at the top: _"Enter any three of rate, payment and horizon; the
fourth is estimated."_ **The balance is never one of them** — it's the one number
you can read off a statement, so it only changes when you say so.

On **Overview**, **Balance now** comes first.

![The Balance now card: $6,180.00 owed now, and $4,470.00 paid off, 42% of $10,650.00.](../images/log-a-debt-payment--balance.png)

**Balance now** leads with what you owe and, underneath, how far you've come. That second line only
appears if you told Nightjar Budget what the debt started at.

![The Balance over time card: a solid line for what you are paying and a dashed one for the minimum, with the sentence that paying $260.00 extra is buying you 37 months.](../images/log-a-debt-payment--over-time.png)

**Balance over time** draws what you're paying against what the minimum alone would do, and says
what the difference buys: _"Paying $260.00 extra is buying you 37 months: gone by January 2028
instead of February 2031."_ The dashed line is kinder than reality, and the card says so — a real
card minimum falls as the balance falls, which stretches it out further still.

Open the **Schedule** tab for the schedule and **Interest: before and after**.

![The Schedule card with 2026 open: August with nothing left to pay, then September to December at $445.00 each, with the interest, principal and what is owed after each one; 2027 and 2028 folded under their totals.](../images/log-a-debt-payment--schedule.png)

**Schedule** is every month of the plan for this debt, one year at a time. Each year's line gives
what is paid, how much of it is interest, and what is owed at the end; select it to see the months.
The last month ends at $0.00, in the month the plan says the debt clears.

![The Interest: before and after card for the Visa: $3,750.71 of interest at its own minimum, gone by February 2031; $1,069.36 in your plan, gone by January 2028; and the chart of interest paid so far.](../images/log-a-debt-payment--saved.png)

**Interest: before and after** puts the same comparison in interest, with the subtraction written
out: _"You save $3,750.71 − $1,069.36 = $2,681.35, and finish 37 months sooner."_ It's an estimate on
the same rule as everything else here.

## Things that can go wrong

**"I logged a payment and my account balance didn't change."**
Check that **Take it out of** was ticked. It only appears once you've chosen an account in
**Paid from**; with **Not tracked here**, nothing is taken out. A payment recorded without it stays
that way. To put it in your account, [record a transaction](record-a-transaction.md).

**"It says this debt's bill already recorded $342.00."**
The bill was already marked paid for that date, by your bank, on **Budget** or in the check-in,
and that paid the debt down. The message sits above **Record it**:

![This debt's bill already recorded $342.00 for the Aug 5, 2026 payment, paid on Aug 5, 2026. On the next line: Tick “This is another payment” only if you really made a second payment. Under it, an unticked box, This is another payment.](../images/log-a-debt-payment--already-recorded.png)

If it's the same payment, select **Cancel**: there's nothing more to record. If you really made
another payment, tick **This is another payment**, then select **Record it**. Without the tick,
nothing is recorded and the window says **Tick this to record a second payment this month.**

**"I logged a payment on my card's debt and the card was paid too."**
That's right. When a debt is held at a credit card and you take the payment out of an account, the
money went into the card. Nightjar Budget records it as [Pay a card](pay-a-card.md) does: the card's
purchases are paid oldest first, the debt goes down and its bill is marked paid.

**"The balance went down by less than I paid."**
The rest went on interest. The **Interest** and **Principal** columns in the history show the split
for every payment, and the two always add up to exactly what you paid.

**"The balance went up after I paid."**
That payment was the first one dated in its month, so it carried that month's interest, and the
interest was more than the payment. The month's interest is charged only once. Every other payment
you make that month comes off the balance in full, so by the end of the month the balance is lower
by everything you paid in it.

**"My second payment this month shows no interest."**
That's right. Interest is charged once a month, on the first payment dated in that month. If that
first payment is ever taken back, the next payment you record for that month carries the interest
instead.

**"I can't see the split."**
It's the line just under **Amount paid** and its two buttons. If the box is empty or holds something that isn't an amount yet, such as `4.`,
there's no split to show until you finish typing.

**"It says it could not work out the split."**
Record the payment anyway. The split is worked out when it's recorded, and you'll see it in the
banner and in **Payment history**.

**"The interest figure isn't what my lender charged."**
It may be close, but don't expect it to match exactly. Nightjar Budget uses the balance times the annual
rate divided by twelve, rounded to the cent as a statement is. That's simple enough to check with a
calculator; real lenders work it out daily and bill on
statement cycles. When a statement disagrees, the statement wins —
[Confirm what you owe](confirm-what-you-owe.md).

**"There's no Log a payment button."**
Your role is **Viewer**. You can read every payment, and an owner or member records them.

## Related

- [Record a payment your bank has already brought in](use-the-banks-row.md), if your bank is
  connected
- [Keep a loan your bank can't sync](keep-a-loan-your-bank-cant-sync.md) — a mortgage or loan kept
  by hand, end to end
- [Confirm what you owe](confirm-what-you-owe.md)
- [Add an old statement](add-an-old-statement.md) — push your history further back
- [Pay a card](pay-a-card.md) — a card payment logs the debt payment for you
- [Plan an extra payment](plan-an-extra-payment.md) — count a payment toward money you planned, or use Pay extra
- [Choose how to clear your debts](choose-how-to-clear-your-debts.md)
- [Add a debt](add-a-debt.md)
- [Record a transaction](record-a-transaction.md) — the money that actually moved
