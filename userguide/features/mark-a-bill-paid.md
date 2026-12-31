# Mark a bill paid

Every date a bill falls on this month is its own row under **Still to pay**, and you tick each one
off as you pay it. One button does the ordinary case, and if it didn't go the way you planned,
there's a way to say that too.

**Marking a bill paid always records a payment.** Either Nightjar Budget records it in the account you
say it was paid from, or it uses a transaction you've already recorded. It never marks a bill paid
without one, because that would say money moved when nothing shows it.

You do this on **Budget**. For a bill your bank can't settle for you, Nightjar Budget also asks on
**Needs you**: see [From Needs you](#from-needs-you).

## Before you start

- You need a bill. If you haven't added one, start with [Add a bill](add-a-bill.md).
- You need to be an **owner** or a **member**. A **viewer** sees every row and every amount, and
  can't tick anything off.

## Steps

1. Select **Budget** in the menu on the left, then **Bills & income**.

2. Find the bill under **Still to pay**.

   ![The Cleaner bill circled: Every Friday, $40.00 budgeted, with a row for each of the four Fridays in the month.](../images/mark-a-bill-paid--weekly.png)

   Each row is **one date**: the day and month on the left, then the bill's name, how often it's
   due and when, and the amount. Overdue rows come first, then the rest by date. A weekly bill has
   four or five dates in a month, and each is its own row with its own **Mark paid**.

   A date you've paid moves down to **Paid**, under the rows still to pay. **Paid** shows the
   latest three. Select **Show all** to see every date paid this month, and **Show fewer** to fold
   them away again.

3. Select **Mark paid** on the row you've paid.

   ![The Cleaner bill with the Mark paid button on the Dec 18, 2026 row circled.](../images/mark-a-bill-paid--mark-paid.png)

   **Mark paid** means the amount you budgeted, paid today. If you've already recorded a payment
   that matches, it asks about that first. See
   [If the payment is already in Transactions](#if-the-payment-is-already-in-transactions).
   Otherwise, what happens next depends on whether the bill has its own account:

   - **It has its own account, and doesn't pay a debt.** That's the account you chose in **Paid from** when you
     [added the bill](add-a-bill.md). The payment is recorded in that account at once, with no
     window. This is the one-tap case.
   - **It pays a debt**, such as a car payment that pays down your car loan. A window opens
     even when the bill has its own account, so you can see the box described in
     [If the bill pays a debt](#if-the-bill-pays-a-debt).
   - **It has no account of its own.** A window titled with the bill's name, such as **Mark Cleaner paid**, asks
     where the money came from. See [If Mark paid asks how it was paid](#if-mark-paid-asks-how-it-was-paid).

   If the bill's account has since been archived, **Mark paid** opens the **What did you pay for**
   window instead and asks which account you paid from this time.

4. Find the row under **Paid**.

   ![The Dec 18 row circled, now tagged Paid and You recorded this, showing $40.00, Paid on Dec 18, 2026 and a Paid from Everyday Checking link.](../images/mark-a-bill-paid--marked.png)

   The row has moved from **Still to pay** to **Paid**. It's tagged **Paid**, says **You recorded
   this** and the date, and shows what was paid. It has no **Mark paid** button. Select **More** on
   it to see the date it was **Paid on** and the account in **Paid from**. Every other row is
   untouched.

   ![A banner at the top of the page reading Marked paid.](../images/mark-a-bill-paid--banner.png)

   For a bill with its own account, the whole thing is one tap:

   ![The Cleaner bill after one tap on Mark paid: the Dec 18 row is tagged Paid, with a Paid from Everyday Checking link under the bill's name.](../images/mark-a-bill-paid--one-tap.png)

### If the payment is already in Transactions

If you've already entered or imported a payment that looks like this bill, **Mark paid** always
opens a window, even for a one-tap bill. Under **Already recorded?** it offers that payment, such as
**$40.00 to Cleaner on Dec 17, 2026, already recorded**, and it's already chosen.

1. Leave the payment chosen.

2. Select **Mark bill paid**.

   The bill is marked paid using that payment. Nothing new is recorded, so the money is counted once.

If it isn't the same payment, choose **Record a new one** instead. **Paid from** appears, and you
carry on as in [If Mark paid asks how it was paid](#if-mark-paid-asks-how-it-was-paid).

On the phone, the sheet is titled **How was** and the bill's name **paid?**, and the button is
**Mark paid**.

![The phone sheet How was Electricity paid? with $92.15 to Metro Power on Aug 19, 2026, already recorded chosen, Suggested: you linked this payee before under it, then Record a new one, and the buttons Mark paid and Use a transaction already recorded.](../images/mark-a-bill-paid--phone-recorded.png)

### If Mark paid asks how it was paid

When there's no account to pay from yet, a window opens with the bill's amount and due date and the
line **Pick where it came from.**

![The Mark Cleaner paid window: $40.00, due Dec 18, 2026, a Paid from list showing Choose an account, and the buttons Record it, Use a transaction already recorded and Cancel.](../images/mark-a-bill-paid--ask-how.png)

The first time, **Paid from** says **Choose an account**. After that it starts on the account you
last paid a bill from, and **Record it** confirms it.

![The window opened for the next Friday, with Everyday Checking already chosen in Paid from, and Record it, Use a transaction already recorded and Cancel below.](../images/mark-a-bill-paid--ask-how-remembered.png)

You have two ways to answer.

**You paid it from one of your accounts.**

1. Choose the account in **Paid from**.

   ![The same window with Everyday Checking chosen in Paid from.](../images/mark-a-bill-paid--ask-how-chosen.png)

2. Select **Record it**.

   The window closes and you'll see **Marked paid.** Nightjar Budget records the payment in that account
   and remembers it, so next time the window opens with that account already chosen.

**You already recorded the payment in Transactions.**

Select **Use a transaction already recorded** and pick the payment from the list. The bill is
marked paid using that transaction, and no second payment is recorded. See
[Link a transaction to a bill or paycheck](link-a-transaction-to-a-bill-or-paycheck.md).

**You have no accounts yet.** The window says **Add an account to record this payment.** with an
**Add an account** link, and has no **Record it** button. You can still use a transaction you've
already recorded, or select **Cancel**.

![The Mark Cleaner paid window with no accounts: Add an account to record this payment with an Add an account link, then Use a transaction already recorded and Cancel.](../images/mark-a-bill-paid--no-account.png)

## From Needs you

Your bank can't mark some bills paid for you: a bill paid from an account that isn't linked to a
bank, a bill with no account of its own, or a loan your bank can't see. When one of those is
overdue or due in the next week, Nightjar Budget asks about it on the **Needs you** page, and on the
**Needs you** card on **Home**. Select **Needs you** in the menu. On a narrow screen, it's under
**More** in the bar.

The question is tagged **Kept by hand** and the bill's name, such as
**Kept by hand · Cleaner**, and asks **Record this month's $40.00 payment?** Under it you see when
it's due, such as **Due Aug 21, 2026.**, and sometimes why your bank can't settle it, such as
**Your bank can't see this loan.**

1. Read the line under the buttons.

   It says exactly what **It's paid** will record, such as
   **'It's paid' takes $40.00 from Everyday Checking.** For a bill that pays a debt, it also says
   which debt the payment is logged on. If the bill has no account of its own, the line says
   **You'll choose the account it came from.**

2. Select **It's paid** if you've paid it.

   When the line named an account, the payment is recorded from that account straight away. You
   see the bill's name and **marked paid.**, such as **Cleaner marked paid.**, with **Undo** if
   you tapped it by mistake.

   When the line said **You'll choose the account it came from.**, the same window as **Mark paid**
   opens. Choose the account in **Paid from**, then select **Record it**, as in
   [If Mark paid asks how it was paid](#if-mark-paid-asks-how-it-was-paid).

3. Select **Not yet** instead if you haven't paid it.

   The question goes away until tomorrow, when it's asked again. Nothing is recorded.

## If the bill pays a debt

When a bill is set up to pay a debt, such as **Car payment** paying **Car loan**, **Mark paid**
never ticks it off in one tap. The window opens so you can see one more choice.

![The Mark Car payment paid window with Everyday Checking chosen in Paid from, and the box Also record this against Car loan ticked.](../images/mark-a-bill-paid--debt-box.png)

On the phone, the same choice is on the sheet that opens, titled **How was Car payment paid?**

![The phone sheet How was Car payment paid? with Everyday Checking chosen, the box Also record this against Car loan ticked, and the buttons Record it and Use a transaction already recorded.](../images/mark-a-bill-paid--phone-debt-box.png)

The box says **Also record this against Car loan**, with the note **Logs the payment on Car loan,
so its balance and history move too.** It is ticked for you.

- **Leave it ticked** and select **Record it.** The payment comes out of the account you chose, and
  it also shows on the debt, so the debt's balance and payment history move too.
- **Untick it** if you don't want the debt to change. The bill is still marked paid and the money
  still leaves your account.

The box is greyed out until you choose an account in **Paid from**, and a bill that doesn't pay a
debt doesn't show it. You'll see the same box under **More** on the row, whether you choose
**Paid a different amount**, **Paid from another account** or **Use a transaction already recorded**.

**A bill that pays a credit card.** When the bill's debt is held at a card, **Mark paid** doesn't
offer **Paid from**. It says which card the bill pays, with a **Pay a card** button:

![The Mark Travel Card payment paid window: $200.00, due Aug 18, 2026, then This bill pays Travel Card. Use Pay a card, so its purchases are settled., and the buttons Pay a card, Use a transaction already recorded and Cancel.](../images/mark-a-bill-paid--pays-a-card.png)

Select **Pay a card** to open [Pay a card](pay-a-card.md) for that card. It pays the card, its
purchases and its debt, and marks this bill paid in one step. If you've already recorded the
payment, select **Use a transaction already recorded** instead.

**Marking it unpaid takes the debt payment back.** If you use **Mark as due**, **Skip** or **Forget**
under **More** on that row, the debt payment recorded for that bill date is removed too, including one from a
linked transaction or the weekly check-in. So the debt's balance goes back up. Deleting a
transaction that **Paid from** recorded removes it as well. Payments you added on the debt's own
page stay where they are.

**Payments from before this change aren't updated.** A bill you marked paid earlier didn't touch
the debt. To fix one, select **More** on its row under **Paid**, select **Mark as due**, then select
**Mark paid** again with the box ticked. Or open the debt, go to its **Payments** tab, and select **Add a past
payment**.

## What you'll see

![The Rent row tagged Paid, with Paid from Everyday Checking beside the date it was paid.](../images/mark-a-bill-paid--paid-from-row.png)

Select **More** on a row paid from an account, and it says **Paid from** and the account. Select
that to see the transaction. It keeps the account it was really paid from, even if you change the
bill's account later.

A row under **Still to pay** for a bill with a web address says **Pay at** and the site, so you can
go and pay it from here. It opens in a new tab.

![The Car payment bill with Pay at ally.com under its name.](../images/mark-a-bill-paid--pay-at.png)

To see only the bills one account pays, choose it in **Show bills paid from**, at the top of
**Still to pay**. A line under it says what they come to this month: _On Travel Card: Phone · $163.10 this month_.

![Show bills paid from set to Travel Card, with On Travel Card: Phone · $163.10 this month underneath.](../images/mark-a-bill-paid--by-account.png)

**You recorded this** on a row means exactly that: somebody in your household said so. A row your
bank matched says **Matched from your bank** instead, with the date and the account. Nightjar Budget
never marks a row paid on a guess, so you can always tell a figure a person entered from
one that is only the plan.

The **Still to pay** figure at the top of the page drops by what you ticked off, and **Bills this
month** beside it counts one more paid, such as **5 of 9 paid**. **What's left this month**, further
down under **How the month adds up**, doesn't move — bills count whether or not they're paid, and
[there's a reason for that](see-whats-left-this-month.md#why-paying-a-bill-doesnt-make-the-figure-go-up).

## When it wasn't that simple

Everything else lives under **More**, on the row it applies to.

5. Select **More** on the row.

   ![The first Cleaner row with Correct this circled.](../images/mark-a-bill-paid--correct-this.png)

   It opens under the row. It starts with the bill's details, such as its schedule and the account
   it's paid from, then the buttons for that date, then **Edit**, **Retire** and **Delete** for
   the whole bill.

6. Pick what happened.

   ![Correct this opened under the Dec 4 row, which is already paid, showing Paid a different amount, Skip, Mark as due and Forget.](../images/mark-a-bill-paid--correct-open.png)

   - **Paid a different amount…** — it went out, but not for what you budgeted.
   - **Paid from another account…** — it's still to pay, and you want to say which account it came
     from this time. Only on a row under **Still to pay**. It opens the same window as **Mark paid**
     does when it asks how it was paid.
   - **Use a transaction already recorded** — you've already entered the payment in Transactions.
     Only on a row under **Still to pay**.
   - **Skip** — it doesn't apply this month, and isn't going to be paid.
   - **Mark as due** — you ticked it off and it hadn't gone after all. This is you saying it's
     unpaid.
   - **Forget** — remove what was recorded for that date entirely. Only offered on a row somebody
     has recorded something against.

   ![Correct this opened under a row that is still to pay, showing Paid a different amount, Paid from another account, Use a transaction already recorded and Skip.](../images/mark-a-bill-paid--correct-due.png)

   If the payment was **Paid from** an account, **Skip**, **Mark as due** and **Forget** all
   delete the transaction it recorded, and the account gets the money back.

   **If your bank has matched the payment, it can't be undone.** Once an imported bank row has been
   matched to the transaction, **Skip**, **Mark as due** and **Forget** are refused. You'll see
   _"This payment is matched to your bank, so it can't be undone here."_ at the top of the page, and
   nothing changes.

   ![The message after trying to forget a payment your bank has matched: This payment is matched to your bank, so it can't be undone here.](../images/mark-a-bill-paid--forget-refused.png)

## When the payment is already in your transactions

If you've already recorded the payment, don't pay it from an account again; that would record the
money a second time. Under **More** on the row, select **Use a transaction already recorded** and pick
the payment from the list. The date is marked paid and no new transaction is made. The same button
is in the window that **Mark paid** opens when it asks how the bill was paid. See
[Link a transaction to a bill or paycheck](link-a-transaction-to-a-bill-or-paycheck.md).

## Paid, no transaction

Older bills may show a **Paid, no transaction** tag. Before this version, you could tick a bill off
without saying where the money came from, so nothing recorded the payment. Those rows stay as they
were, with the tag, and **Link a transaction** under **More** on the row.

![The first Cleaner row tagged Paid, Paid, no transaction and You recorded this, with a Link a transaction button circled beside it.](../images/mark-a-bill-paid--paid-no-transaction.png)

1. Select **More** on the row.

2. Select **Link a transaction**.

   The **Use a transaction already recorded** window opens, listing recent money out that isn't
   counted against anything yet.

   ![The Use a transaction already recorded window, listing Greenfield Market for $186.00 and Corner Kitchen for $41.20, each with a Use this one button.](../images/mark-a-bill-paid--link-a-transaction.png)

3. Select **Use this one** beside the payment.

   The tag **Paid, no transaction** goes, and the **Link a transaction** button with it. The
   payment is now backed by a real transaction.

If you can't find the payment in the list, it may not be in Transactions yet. Record it there first,
then come back.

## Paying a different amount

7. Enter what really left the account in **Amount paid**.

   ![The What did you pay for Cleaner? window, with 45.00 in Amount paid and the date paid below it.](../images/mark-a-bill-paid--other-amount.png)

   The budgeted figure is filled in for you, so change it to the real one. For a bill with no
   budgeted figure — an irregular one — the box starts empty.

8. Change **Date paid** if it wasn't the day it was due.

9. Choose the account it was **Paid from**.

   ![The Paid from list in the same window, set to Everyday Checking.](../images/mark-a-bill-paid--paid-from.png)

   It starts on **Choose an account**, and **Record it** needs one. On a bill that's already paid
   from an account, choosing another one moves the payment there.

   With no accounts at all, the window says **Add an account to record this payment.** and
   **Record it** stays dimmed.

   ![The What did you pay for Cleaner? window with no accounts: Add an account to record this payment with an Add an account link, and Record it dimmed.](../images/mark-a-bill-paid--different-no-account.png)

10. Select **Record it**.

    The row, under **Paid**, now shows what you paid, with **Budgeted** and the planned figure
    under it, because the difference is the useful part.

![The Phone bill row: tagged Paid, Not what was budgeted and You recorded this, showing Budgeted $120.00 and Paid $163.10.](../images/mark-a-bill-paid--surprising.png)

A payment further from the plan than the bill allows is also tagged **Not what was budgeted**. For
a bill you've told Nightjar Budget can vary, "further" means outside the **Give or take** figure —
here, $163.10 against a $120.00 plan that allows $22.00 either way. For every other bill, anything
other than the budgeted amount is flagged.

## Skipping a month

A bill you're not going to pay this month — a cleaner who's away, a subscription you've paused —
gets **Skip**, under **More** on that row.

![The Dec 25 row of the Cleaner bill circled, tagged Skipped and You recorded this, with $40.00 struck through and labelled not counted this month.](../images/mark-a-bill-paid--skipped.png)

The row moves to **Not due this month** and is tagged **Skipped**. The dates either side are
unaffected. The amount stays on the row with a line through it and the words **not counted this
month**, so you can still see what it would have been.

If it turns out you did pay after all, **Mark paid** is still there — under **More** on the skipped
row, along with the rest.

To undo a skip, open **More** on the skipped row and select **Mark as due**, or **Forget**.

## Forget is not the same as Mark as due

![The Forget what was recorded? window, explaining that it is not the same as marking it due.](../images/mark-a-bill-paid--forget-confirm.png)

- **Mark as due** says something: _this bill is unpaid._
- **Forget** says nothing at all. It removes what was recorded, and the date goes back to reading
  as planned — exactly as if nobody had ever touched it.

Use **Forget** when the record itself was a mistake. Use **Mark as due** when you know it's still
to pay.

## A bill that's late

![The Council tax bill with its Dec 10, 2026 row tagged Due and Overdue, and marked down the side.](../images/mark-a-bill-paid--overdue.png)

A date that's gone by with nothing recorded against it is tagged **Overdue** and says how late it
is, such as **3 days late**. Overdue rows come first under **Still to pay**. What they add up to is
shown under the **Still to pay** figure at the top of the page, such as **$186.00 overdue**.

![The three totals above the bills list: Bills this month $2,301.10, Still to pay $608.00, Overdue $186.00.](../images/mark-a-bill-paid--totals.png)

Nothing happens to an overdue bill on its own — Nightjar Budget doesn't chase it, and doesn't assume
you paid it.

## A bill with no set date

An irregular bill — the vet, the dentist — has no dates of its own. It's listed under **Still to
pay** with your other bills, saying **No set date · Not counted until paid**. It isn't in your bills
total or in what's left until you pay it. You mark it paid when it happens, and that's what brings
the date into being.

11. Select **Mark paid** on the bill's row.

    ![The Vet bill under Still to pay, No set date · Not counted until paid, with its Mark paid button circled.](../images/mark-a-bill-paid--irregular.png)

12. Set **Date it was due**.

    ![The Record a payment for Vet window, with Date it was due, Amount paid and Date paid.](../images/mark-a-bill-paid--irregular-form.png)

    It starts on today. This is the date the payment is recorded against, and it decides which
    month the payment belongs to.

13. Enter the **Amount paid**, and choose what it was **Paid from**.

14. Select **Record it**.

    A row for that date appears under **Paid**, and the amount now counts in your bills and in
    what's left. The money leaves the account you chose. To record another payment the same month,
    select **More** on that row, then **Record a payment**.

## Things that can go wrong

**The row went back to Due after I marked it paid.**
Somebody used **Mark as due** on it, or **Forget**. A row tagged **You recorded this** is a person
speaking; if the household disagrees about a bill, that's the conversation to have rather than a
button to find.

**I can't find Forget.**
It's only on rows that have something recorded against them. There's nothing to forget about a
date nobody has touched.

**I marked the wrong week paid.**
Select **More** on that row, then **Forget**, then tick off the right one. Each date is
separate, so nothing else is affected.

**"That account is in a different currency."**
A bill is in your household's currency, so it can only be paid from an account in the same one.
Choose another account in the same currency.

**I deleted the transaction and the bill still says Paid.**
That's on purpose: you still paid it. The row no longer says which account it came from.

**Mark paid opened a window instead of ticking the bill off.**
The bill either pays a debt, so the window shows the box described above, or it has no account of its own. Check the account in **Paid from** and select **Record it**. To
make it one tap, set **Paid from** on the bill when you [add or edit it](add-a-bill.md).

**The window says Add an account.**
A payment has to come from somewhere, and you have no accounts yet. Select **Add an account**, or if
you've already recorded the payment, select **Use a transaction already recorded**.

**There's no Mark paid button anywhere.**
Your role is **Viewer**. You can read every figure, and **More** shows a bill's details and
**Amount history**, but an owner or member records the payments.

## Related

- [Record a payment your bank has already brought in](use-the-banks-row.md), if your bank is
  connected
- [Add a bill](add-a-bill.md)
- [Match bills to your bank statement](match-bills-to-your-bank-statement.md) — let your bank mark
  bills paid for you
- [Pay a card](pay-a-card.md) — a card payment marks the bill that pays the card as paid
- [See what's left this month](see-whats-left-this-month.md)
- [Record a transaction](record-a-transaction.md) — the money that actually moved
- [Link a transaction to a bill or paycheck](link-a-transaction-to-a-bill-or-paycheck.md) — use a payment you already recorded
