# Match bills to your bank statement

Tell a bill how it shows on your bank statement, such as *METRO MOBILE* for your phone bill. When
your bank brings in a payment with that name, and the amount is what the bill usually costs,
Nightjar Budget marks the bill paid with that payment. If the amount looks off, it asks you instead.

**It never guesses.** A bill is never matched on its amount alone, and a payment that could be
two bills is always asked about.

**Nothing is added twice.** The payment from your bank becomes the bill's payment. No second
transaction is recorded, and your balance doesn't change.

## Before you start

- You need to be an **owner** or a **member** to change a bill. A **viewer** can see what was
  matched and what's waiting, but can't answer.
- It works best with [a linked bank](connect-your-bank.md). It also works for transactions you
  type in or import.

## Tell a bill how it shows on your statement

1. Go to **Budget**, select **More** on the bill's row, then select **Edit**.

2. Under **How it shows on your statement**, type the name your bank uses for it, or part of it.

   ![Editing the Phone bill: How it shows on your statement says METRO MOBILE, and under it, Matches 3 recent rows, like METRO MOBILE 0715, $121.30, Jul 15, 2026.](../images/match-bills-to-your-bank-statement--form.png)

   Under the box you'll see which recent transactions have that name, so you can check it's
   right. Capital letters don't matter.

3. If you need to, select **More options**:

   - **Match when the name**: **Contains this** (the usual choice), **Starts with this** or **Is
     exactly this**.
   - **Only in this account**: only payments from that account count.
   - **Add another name**: for a bill that shows up under more than one name.

   ![More options opened under the statement name: Match when the name Contains this, Only in this account Any account, and Add another name.](../images/match-bills-to-your-bank-statement--more.png)

4. Select **Save**.

You can also start from a transaction: go to **Transactions**, select **Edit** on a payment, then
**Match to a bill or debt**, then select the bill under **Bills**. That payment is matched straight
away. To make it a debt payment instead, choose the debt under **Debts**; see
[Plan an extra payment](plan-an-extra-payment.md).

## When a bill is marked paid for you

Nightjar Budget marks a bill paid only when all of these are true:

- the name matches one bill, and only one;
- the bill has one unpaid date near the payment: from 5 days before it is due to 10 days after;
- the amount is the bill's amount, or within its **give or take** if the amount varies;
- the money left the account the bill is paid from, if the bill names one.

When that happens, it's counted in one line on **Home**, with anything your bank matched on its
own: *"Nightjar Budget matched 2 things from your bank"*. Under it, the bills are named, such as
*"Rent and Cleaner are marked paid."*

If the bill pays a loan, such as your mortgage or car loan, the loan's balance goes down by that
payment too, just as if you had marked the bill paid with **Also record this against** ticked. If
you already logged a payment on the loan for that bill date, the loan isn't paid down a second
time. A loan your bank can't sync works this way too: see
[Keep a loan your bank can't sync](keep-a-loan-your-bank-cant-sync.md).

![Home, with one line under the check-in: Nightjar Budget matched 2 things from your bank, and Review.](../images/match-bills-to-your-bank-statement--home-line.png)

1. Select **Review**. **Needs you** opens, with what was matched under **Done for you**:
   *"Matched from your bank. Undo if anything's wrong."*

   ![Done for you on Needs you: Rent, $1,450.00 from Everyday Checking on Aug 3, and Cleaner, $40.00 on Aug 18, each with Undo.](../images/match-bills-to-your-bank-statement--review.png)

2. If one is wrong, select **Undo** beside it. The bill goes back to unpaid, any loan payment it
   logged is taken back, the transaction stays where it is, and that payment is never matched
   again.

3. To clear the line from Home, select **Hide** on it. **Hide all** under **Done for you** does
   the same.

## When Nightjar Budget asks you

If the name matches but something isn't certain, the payment waits on the **Needs you** page.
You can answer it there, on the **Needs you** card on **Home**, or in your weekly check-in.

If the question is about a bill you still have to pay this month, it's also on **Bills & income**,
just under **Still to pay**. The buttons are the same, and so is what they do.

![Under Needs you in the check-in: Phone, $184.60 on Aug 19, 2026. Usually $98.00 to $142.00. Is it this bill? With Mark paid and Not this bill.](../images/match-bills-to-your-bank-statement--needs-you.png)

You'll be asked when:

- the amount is more or less than the bill usually costs;
- the bill has two unpaid dates near the payment, or none;
- the name matches two of your bills.

Answer with one tap:

- **Mark paid** makes this payment the bill's payment.
- **Not this bill** stops asking about this payment.

A line under the buttons says what **Mark paid** does, such as *"Marks Phone paid with this
charge. No new money is recorded."*

If a bill really costs more now, change its amount, or its **give or take**, in the bill itself.

If the bill pays a debt and that month has a planned extra, a payment above the usual amount is
asked differently: *"Count the extra $108.00 toward August 2026's planned extra?"* A line under
it says *"Only the plan changes. No money moves either way."* See
[Plan an extra payment](plan-an-extra-payment.md).

If you logged a payment on the loan more than a few days before the due date, Nightjar Budget can't
be sure it's the same payment as the bank's. It marks the bill paid, doesn't pay the loan down
again, and asks:

![Needs you asking Was your $342.00 payment on Jul 28, 2026 the Aug 5, 2026 payment for Car loan?, about Car payment, $342.00 from your bank on Aug 5, 2026, with Yes, that was it and No, this is another one.](../images/keep-a-loan-your-bank-cant-sync--needs-you-early.png)

- **Yes, that was it** — they're the same payment. Nothing more is recorded. You see
  **Counted as the Aug 5, 2026 payment.** at the top, with **Undo** if you tapped it by mistake.
- **No, this is another one** — the bank's payment is logged on the loan too.

A line under the buttons says the same: *"'Yes' logs nothing new. 'No' logs the bank's payment on
Car loan."*

![Counted as the Aug 5, 2026 payment., with an Undo button, at the top of Needs you.](../images/keep-a-loan-your-bank-cant-sync--needs-you-counted.png)

## On your phone

It works the same way in the mobile app. **Needs you** opens from the inbox button in the app bar,
and is also in **More**. On **Budget**, open the bill's actions and select
**Edit** to find **How it shows on your statement**. On a transaction, **Match to a bill or debt**
is under **Create a rule**.

![Editing a bill in the app: How it shows on your statement says METRO POWER, with the rows it matches under it and More options opened.](../images/match-bills-to-your-bank-statement--phone-form.png)

![The app's Home: the weekly check-in, then one line, Nightjar Budget matched 1 thing from your bank, with Review.](../images/match-bills-to-your-bank-statement--phone-home.png)

![A bill question in the app's check-in: Metro Power, $142.10 on Aug 3, 2026, usually $60.00 to $80.00, with Mark paid and Not this bill.](../images/match-bills-to-your-bank-statement--phone-needs-you.png)

## Things that can go wrong

**A bill I already linked to my bank's payee now has a statement name I didn't type.**
That's the link you made before: from *Looks like a bill*, from **Remember this** on a link, or
from the check-in. It's kept as a statement name, *Is exactly* that payee, in that account.

**A bill wasn't marked paid.**
Check that the payment is in range, that its date is near the bill's due date, and that no other
bill has the same name. If it was asked about, it's under **Needs you**.

**The wrong bill was marked paid.**
Select **Review** on Home and **Undo** it under **Done for you**. Then make the statement name more exact, for example
with **Is exactly this** or **Only in this account**.

## Related

- [Connect your bank](connect-your-bank.md)
- [Mark a bill paid](mark-a-bill-paid.md)
- [Turn regular charges into bills](turn-regular-charges-into-bills.md)
- [Do your weekly check-in](do-your-weekly-check-in.md)
