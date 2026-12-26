# Keep a loan your bank can't sync

Not every account works with a bank connection. Many mortgages, and some car and student loans,
never show up in SimpleFIN. **That's fine.** The loan, its bill and its payments all work fully by
hand. You record each payment once, and Budget Owl moves everything that payment touches.

This page uses the **Car loan** and its **Car payment** bill, paid from **Everyday Checking**. A
mortgage works the same way.

## Before you start

- The loan is a debt in Budget Owl. See [Add a debt](add-a-debt.md). Leave **Held at** on
  **Not tracked here**: that box is only for a debt on a credit card.
- It helps if the debt has a bill, chosen in **The bill that pays its minimum**. Then paying the
  loan marks the bill paid too.
- You are an **owner** or a **member**.

## Which way you pay it

Pick the one that matches your accounts. Do one of them for each payment, never both.

| Your checking account | Your loan | Do this |
|---|---|---|
| Not synced | Not synced | [Log the payment from checking](#log-the-payment-from-checking) |
| Synced | Not synced | [Let the bank's payment do it](#when-checking-is-synced-but-the-loan-isnt) |

## Log the payment from checking

Use this when nothing comes in from your bank, so you type every payment yourself.

1. Select **More** in the menu across the top, then **Debt plan**, then **Open** on the loan.

2. Select **Log a payment**.

   The **Log a payment to Car loan** window opens, with **Amount paid** filled in from your plan.

3. Change **Amount paid** if you paid something else.

4. Change **Date paid** if it wasn't today.

5. In **Paid from**, choose the account the money left, such as **Everyday Checking**.

   A box appears under it, **Take it out of Everyday Checking**, already ticked. Under that, the
   window says which bill date this pays: **This also marks its bill paid for Aug 5, 2026.**

   ![The Log a payment to Car loan window: Paid from set to Everyday Checking, Take it out of Everyday Checking ticked, and under it the line This also marks its bill paid for Aug 5, 2026, circled.](../images/keep-a-loan-your-bank-cant-sync--log-from-checking.png)

6. Leave **Take it out of Everyday Checking** ticked.

7. Select **Record it**.

   A banner says **Payment recorded**, with the split and the loan's new balance.

That one step did three things:

- the loan's balance went down, and the payment is in its **Payments** tab;
- **Everyday Checking** went down by the same amount, with the payment in its transactions;
- the **Car payment** bill shows **Paid** on **Budget**.

### Mark the bill paid

You don't need to: step 7 did it. If you'd rather start from the bill, that works too. On
**Budget**, select **Mark paid** on the bill, choose **Everyday Checking** in **Paid from**, leave
**Also record this against Car loan** ticked, and select **Record it**. See
[Mark a bill paid](mark-a-bill-paid.md#if-the-bill-pays-a-debt).

![The Mark Car payment paid window with Everyday Checking chosen in Paid from, and the box Also record this against Car loan ticked.](../images/mark-a-bill-paid--debt-box.png)

Either way, the loan, the account and the bill all move together. Start from one place only.

## When checking is synced but the loan isn't

Your payment to the lender comes in from your bank as a row in **Everyday Checking**. That row
**is** the payment. Don't type it again on the loan.

**Best: tell the bill how it shows on your statement.** On **Budget**, select **Edit** on the
bill and fill in **How it shows on your statement**. From then on, each time your bank syncs,
Budget Owl marks the bill paid and pays the loan down by itself. You see it on **Home**: *"Budget Owl matched 2 things
from your bank"*, with **Review** and **Undo**. See
[Match bills to your bank statement](match-bills-to-your-bank-statement.md).

**Without a statement name**, mark the bill paid with the bank's row: select **Mark paid**, then
**Use a transaction already recorded**, pick the row, and leave **Also record this against Car
loan** ticked. See [Record a payment your bank has already brought in](use-the-banks-row.md).

### If you try to record it twice

If the bank already paid the loan down for that bill date and you then log the same payment on the
loan, the **Log a payment** window stops you. Above **Record it** it says what was already recorded:

![Budget Owl already recorded $342.00 for the Aug 5, 2026 payment, on Aug 5, 2026, when its bill was paid. Record this only if you made another payment. Under it, an unticked box, This is another payment.](../images/log-a-debt-payment--already-recorded.png)

- If it's the same payment, select **Cancel**. Nothing is recorded.
- If you really paid twice, tick **This is another payment**, then select **Record it**.

If you select **Record it** without ticking the box, nothing is recorded, and the window says
**Tick this to record a second payment this month.**

## What Needs you will and won't ask

**Needs you** is on **Banks** and in step 1 of your
[weekly check-in](do-your-weekly-check-in.md). See
[Answer "Same one?" questions from your bank](answer-bank-questions.md) for how to get there.

**It asks** when you logged a payment more than a few days early, and then your bank's payment
for that bill came in:

![Needs you asking Was your $342.00 payment on Jul 28, 2026 the Aug 5, 2026 payment for Car loan?, about Car payment, $342.00 from your bank on Aug 5, 2026, with Yes, that was it and No, this is another one.](../images/keep-a-loan-your-bank-cant-sync--needs-you-early.png)

Budget Owl marked the bill paid, but didn't pay the loan down a second time while it waits for you.

- **Yes, that was it** — the two are the same payment. Nothing more is recorded, and the loan is
  paid down once.
- **No, this is another one** — the bank's payment is logged on the loan too.

You can avoid this question. When you log a payment early, the window asks
**Is this the Sep 5, 2026 payment?** under **Date paid**. Select **Yes**. See
[Log a payment against a debt](log-a-debt-payment.md).

**It also asks** when you delete or change a payment you logged by hand, and Budget Owl can't tell
by itself whether the bank's payment for that bill belongs on the loan:

![Needs you asking Your bank paid Car payment $342.00 on Aug 5, 2026. Record it on Car loan?, saying Recording it pays Car loan down. Your accounts don't change., with Yes, record it and No, leave the debt as is.](../images/keep-a-loan-your-bank-cant-sync--needs-you-held.png)

- **Yes, record it** — the bank's payment is logged on the loan, and the loan is paid down. Your
  accounts don't change, because the bank's row already took the money out. You see
  **Recorded on Car loan.** at the top, with **Undo**.
- **No, leave the debt as is** — nothing is recorded, and you aren't asked about it again. You see
  **Left as it is.**

![Recorded on Car loan., with an Undo button, at the top of Needs you.](../images/keep-a-loan-your-bank-cant-sync--needs-you-held-recorded.png)

To take back **Yes, record it**, select **Undo** in that message, or delete that payment on the
loan's page later. Either way you aren't asked again: after **Undo** you see **Undone. Budget Owl
won't ask about this payment again.**

**It doesn't ask:**

- about a payment you logged with **Take it out of** ticked. It's already in both places.
- about a bank payment that matched the bill's statement name and its usual amount. That's marked
  paid by itself, and listed on **Home** with **Undo**.
- about the loan's own account. Nothing comes in from a loan your bank can't sync, so there's
  nothing to match.

If the bank's amount is outside the bill's usual range, it asks whether it's that bill. See
[Match bills to your bank statement](match-bills-to-your-bank-statement.md).

## A credit card your bank can't sync

A card works the same way, with one difference: you pay a card with [Pay a card](pay-a-card.md),
on **Transactions**. That pays the card's purchases and logs the payment on the debt you keep for
it. A card's bill has no **Also record this against** box.

If checking is synced and a payment to the card comes in from your bank, Needs you asks:

![Needs you asking Was this a payment to Travel Card?, about TRAVEL CARD ONLINE PMT, $150.00 from Everyday Checking on Aug 14, 2026, with Yes, it paid Travel Card and No.](../images/pay-a-card--was-this-a-payment.png)

- **Yes, it paid Travel Card** records it as a card payment. Checking doesn't move again; the card
  does. No message appears: the question leaves the list. To take it back, open the card from
  **Accounts** and select **Undo** on that payment.
- **No** leaves the row as it was, and you aren't asked about it again.

## Things that can go wrong

**"The loan went down twice for one payment."**
Open the loan's **Payments** tab and delete the one you typed yourself. Then use one way only for
each payment, as in [Which way you pay it](#which-way-you-pay-it).

**"My checking balance didn't change when I logged the payment."**
**Take it out of** wasn't ticked, or **Paid from** was **Not tracked here**. Delete the payment and
log it again with the box ticked.

**"I don't see Also record this against on my bill."**
Check that the debt has this bill in **The bill that pays its minimum**. A bill for a credit card
never shows the box: use [Pay a card](pay-a-card.md).

## Related

- [Log a payment against a debt](log-a-debt-payment.md)
- [Mark a bill paid](mark-a-bill-paid.md)
- [Match bills to your bank statement](match-bills-to-your-bank-statement.md)
- [Track a loan from your bank](track-a-loan-from-your-bank.md), for a loan your bank does sync
- [Pay a card](pay-a-card.md)
