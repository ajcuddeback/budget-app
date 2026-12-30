# Link a transaction to a bill or paycheck

Tell Nightjar Budget that a payment you made was one of your bills, or that a deposit was a paycheck you
were expecting. The bill is marked paid, or the paycheck marked received, **using the transaction**.
Nothing is recorded a second time, so your account balance changes once and only once.

You can do it while you record the transaction, or later from the row in your list.

## Before you start

- You need a bill or an income source to link to. See [Add a bill](add-a-bill.md) and
  [Add your income](add-your-income.md).
- You need to be an **owner** or a **member**. A **viewer** is never offered these buttons.
- This guide has pictures from the web app. The phone app has the same fields and the same buttons,
  in the same words, but isn't pictured here.

## Link a payment to a bill while you record it

1. [Record a transaction](record-a-transaction.md) for money going out. Fill in **How much?**,
   **Where?** and **When**.

   If the payee matches one of your bills, a line under **When** says so, such as **Pays the
   Council tax bill · Suggested**, with **Change** beside it. Nightjar Budget suggests a bill when the
   name matches, or when you linked this payee before.

   ![The Add spending window with 186.00 and Council filled in. A line reads Pays the Council tax bill · Suggested, with Change beside it.](../images/link-a-transaction-to-a-bill-or-paycheck--pays-a-bill.png)

   If nothing matches, there's no line. The bill list, **Pays a bill**, is inside **+ Category,
   note, tags or split**, set to **Not linked**.

   ![The window for a 12.00 payment to Corner Shop: Pays a bill is set to Not linked, with Optional. Marks that bill paid with this payment. under it, and You can also link it later from the transaction.](../images/link-a-transaction-to-a-bill-or-paycheck--no-match.png)

   If no bill is due within a week of the date, the list is dimmed and reads **No bills due within a
   week of this date**. Nothing can be chosen.

   ![The Pays a bill list dimmed and reading No bills due within a week of this date, with You can also link it later from the transaction underneath.](../images/link-a-transaction-to-a-bill-or-paycheck--none-near.png)

2. Check the bill.

   If the suggested bill is right, leave it and go to step 5.

   If it's the wrong bill, or you want either of the boxes in steps 3 and 4, select **Change**.
   The **Pays a bill** list opens under **+ Category, note, tags or split**. It shows each bill
   with its due date and amount. Choose the right one, or **Not linked** if this payment wasn't a
   bill at all.

   ![The same window with Council tax, due Aug 10, 2026, $186.00 in Pays a bill, and a Remember: Council charges of about $186.00 to Everyday Checking pay this bill box under it.](../images/link-a-transaction-to-a-bill-or-paycheck--bill-chosen.png)

3. Tick **Remember**, if you want it. This is optional. The box says what it will do, such as
   **Remember: Council charges of about $186.00 to Everyday Checking pay this bill**.

   Next time that payee charges the same account that amount, the bill is marked paid on its own.
   Any other amount from the same payee is asked about in **Needs you**, and never marked paid on
   its own. So a shop that charges you for different things can be remembered for each of them.

4. If the bill pays a debt, such as a car payment, **Also record this against** the debt is
   already ticked. Leave it ticked. If this payment is already on the debt, the box starts
   unticked and says so, such as **$852.40 is already logged for this debt on Dec 25, 2026.** Tick
   it only if this is a second, separate payment. If Nightjar Budget can't tell, it says **This may
   already be on the loan** and leaves the box ticked: save, and **Needs you** asks you which it
   is, without paying the loan down twice. Skip this step if there's no such box.

   ![The window for a payment to Ally Auto, after selecting Change: Pays a bill is set to Car payment, due Aug 5, 2026, $342.00, and Also record this against Car loan is ticked and circled.](../images/link-a-transaction-to-a-bill-or-paycheck--debt.png)

   The box is in the **Pays a bill** list's section, so if the bill was suggested, select
   **Change** first to see it. Ticked, the payment is logged on the debt as well, once. Untick it
   and only the bill is marked paid.

5. Select **Save**.

   The window closes and you'll see **Transaction recorded and linked.** at the top of
   **Transactions**. The bill is marked paid.

   ![The message Transaction recorded and linked. at the top of Transactions, after the window closes.](../images/link-a-transaction-to-a-bill-or-paycheck--linked.png)

If **Pays a bill** is on **Not linked** when you save, you'll see **Transaction recorded.** and nothing
else happens. You can link it later (see below).

## Link a deposit to a paycheck while you record it

For money coming in, the same field is called **Paycheck**.

1. [Record a transaction](record-a-transaction.md), choose **Money in**, and fill in **How much?**
   and **From?**

   If the payee matches one of your paychecks, a line under **When** says so, such as **Salary
   paycheck · Suggested**, with **Change** beside it. If nothing matches, the **Paycheck** list is
   inside **+ Category, note, tags or split**. If no paycheck is expected within a week of the date,
   it's dimmed and reads **No paychecks expected within a week of this date**.

   ![The Add spending window with Money in chosen and Northwind Systems typed in From?. A line reads Salary paycheck · Suggested, with Change beside it.](../images/link-a-transaction-to-a-bill-or-paycheck--paycheck-field.png)

2. Check the paycheck. If it's the wrong one, select **Change** and choose another from the
   **Paycheck** list, or **Not linked** if this deposit wasn't a paycheck.

3. Select **Save**.

   You'll see **Transaction recorded and linked.** The paycheck is marked received, for the amount of
   the deposit. There's no **Remember this** box for a paycheck.

## If it says "Already recorded?"

Before saving a new transaction, Nightjar Budget checks whether you've already got one that looks the
same: the same account, amount and payee, within a few days. If it finds one, a window stops you
first.

![The Already recorded? window: These look like the same payment, one row for Aug 20, 2026, Greenfield Market, -$92.15, and the buttons Save anyway and Cancel.](../images/link-a-transaction-to-a-bill-or-paycheck--already-recorded.png)

- Select **Save anyway** if it really is a second one. It's recorded as you entered it.
- Select **Cancel** to go back to the form, where nothing you typed has been lost. If the first one
  was the real one, close the form.

It only asks about a new transaction, and it only warns. It never blocks you.

## Link a transaction you recorded earlier

Any transaction on **Transactions** can be linked from its details. For money out the row is
called **Match to a bill or debt**. For money in it's **Match to a paycheck**.

1. Go to **Transactions**.

2. Select the deposit in the list.

   Its details open. **Match to a paycheck** shows what Nightjar Budget thinks it is, such as
   **Looks like Salary, expected** and a date, or the nearest paycheck, such as **Could be
   Paycheck, expected** and a date. It reads **No paychecks expected near this date** only when
   none is.

3. Select **Match to a paycheck**.

   ![The details of a Northwind Systems deposit of $3,200.00, with Match to a paycheck circled.](../images/link-a-transaction-to-a-bill-or-paycheck--paycheck-button.png)

   **Is this a paycheck you expected?** opens in the details. For money out, it's **Is this a
   bill?** instead. Select **Back** to return to the transaction.

4. Check the paycheck under **Which paycheck?**

   ![The Is this a paycheck you expected? card with the Salary paycheck picked and Mark paycheck received below it.](../images/link-a-transaction-to-a-bill-or-paycheck--paycheck-question.png)

   Nightjar Budget picks the likely one for you and says why, such as **Suggested: the name matches**.
   If nothing is picked, choose the paycheck yourself. For a bill, you can also tick **Remember**
   here.

   A deposit that's more or less than the paycheck planned is still listed. The paycheck says by
   how much, such as **$150.00 more than planned**, and once you pick it the card says **Counts
   $2,150.00 as received this month, not the $2,000.00 planned.** The extra counts as money this
   month. The paycheck's plan for later dates stays as it is.

   If the paycheck you want isn't in the list, select **Show every paycheck**. The list then covers
   every paycheck from your income for several months either side.

   Each bill is listed once, on its due date nearest the payment, even if that date is already
   overdue. A payment made a day late goes on the date it was late for. To pick a later date,
   select **Another date**. If the payment is more or less than the bill, the card says what will
   be recorded, such as **This records $852.40 paid, not the $418.20 budgeted. The bill stays as
   it is.**

5. Select **Mark paycheck received**. For a bill, it's **Mark bill paid**.

   You'll see a message that the paycheck is marked received. The amount that arrived is the
   amount of the deposit. Select **Not now** instead to leave the transaction as it is.

### A paycheck you already marked received

If you marked a paycheck received without adding or choosing its deposit, its row under **Coming
in** on **Budget** says **No deposit**. You can still link the deposit when it shows up in **Transactions**.
In the steps above, that paycheck is in the list with the tag **Received, no deposit**. Pick it and
select **Mark paycheck received**. The paycheck is counted once, at the amount of the deposit, and
the **No deposit** tag goes.

### A paycheck you marked received, and the bank's deposit arrived too

If you marked a paycheck received and let Nightjar Budget add the deposit, then your bank's own
deposit arrived as well, the money is counted twice. In the steps above, that paycheck is under
**Already marked received**, with **Use this bank deposit instead**.

1. Pick the paycheck under **Already marked received**. The note under it says which deposit goes,
   such as **Removes the $2,000.00 deposit recorded on Dec 1, 2026 in Riverbank Checking. Counted
   once.**
2. Select **Use this bank deposit instead**.

   You'll see **Linked. The paycheck uses this bank deposit now, counted once.** Only the deposit
   Nightjar Budget added when you marked it received is removed. Your bank's deposit stays, and the
   paycheck is received at its amount.

If the deposit it added has things you gave it yourself, such as a category, a note or tags, or
it's reconciled, the paycheck says so and can't be picked. Delete that deposit in **Transactions**
first, then link the bank's one.

## If a payment went on the wrong date

Unlink it, then link it again to the right date:

1. On **Transactions**, select the row, then **Match to a bill or debt**, then **Unlink**. The
   date it was on is open again.
2. Select **Match to a bill or debt** again and choose the right date, as in
   [Link a transaction you recorded earlier](#link-a-transaction-you-recorded-earlier).

With **Also record this against** ticked, a loan behind the bill is paid down once. If you
already logged that payment on the loan, the box starts unticked and nothing is recorded twice.

## See what a transaction counts as, and unlink it

A linked row says what it counts as, such as **Paid Rent bill** or **Salary received**.

1. Select the row in the list.

   Its details open. **Match to a bill or debt** says the same thing, such as **Paid Rent bill**.

2. Select **Match to a bill or debt**.

   ![The details of the Rent transaction, with Match to a bill or debt reading Paid Rent bill, circled.](../images/link-a-transaction-to-a-bill-or-paycheck--linked-row.png)

   **Counted in your plan** opens in the details.

   ![The Counted in your plan card saying Counted as the Rent bill due Aug 1, 2026, with Unlink and Close buttons.](../images/link-a-transaction-to-a-bill-or-paycheck--unlink.png)

3. Select **Unlink**.

   You'll see **Unlinked.** The bill goes back to due. The transaction stays in your list and so
   does its money. If the link also logged a debt payment, that payment is removed.

Select **Close** to leave it as it is.

## Use a payment that's already recorded, from Budget

If you're on **Budget** and the bill's payment is already in your transactions, don't mark it
paid from an account. That would record the payment twice. Pick the transaction instead.

When Nightjar Budget can tell which payment it was, **Mark paid** offers it for you, under **Already
recorded?**. See [Mark a bill paid](mark-a-bill-paid.md#if-the-payment-is-already-in-transactions).
Otherwise, pick it yourself:

1. Go to **Budget** and find the bill's date under **Still to pay**.

2. Select **More** on the row.

3. Select **Use a transaction already recorded**.

   ![The Council tax row opened under Correct this, with Use a transaction already recorded circled beside Paid a different amount and Paid from another account.](../images/link-a-transaction-to-a-bill-or-paycheck--bills-button.png)

   The same button appears in the window that **Mark paid** opens when the bill has no account to
   pay from. See [Mark a bill paid](mark-a-bill-paid.md).

   A window lists recent money out that isn't counted against anything yet, with its date and
   account. Change **Account** at the top to narrow it.

   ![The Use a transaction already recorded window listing Greenfield Market for $186.00 and Corner Kitchen for $41.20, each with a Use this one button.](../images/link-a-transaction-to-a-bill-or-paycheck--bills-picker.png)

4. Select **Use this one** beside the payment.

   The window closes and the bill's date moves to **Paid**, marked paid using that transaction.

## Refunds

A refund is money coming in, so it isn't a bill. If you're expecting one and want it in your plan,
add it as a [one-time income](add-a-one-time-income-or-bill.md), then link the deposit to it when it
lands.

## Things that can go wrong

**Pays a bill is dimmed.**
No bill is due within a week of the date you entered, so there's nothing to choose. Check the date.
If it's right, record the transaction and link it afterwards: select it in the list, then **Match
to a bill or debt**. The form says so: **You can also link it later from the transaction.**

**There's no Match to a bill or debt in a transaction's details.**
It's missing on a row already put in an envelope, or counted for a goal or a card payment. A viewer
sees it but can't select it.

**Unlink says a bill payment recorded it.**
The screen reads "A bill payment recorded this. Un-pay the bill on Budget instead." You marked the
bill paid from an account, so the bill made that transaction and owns it. Go to the bill on
**Budget** and undo the payment there, under **More** on its row under **Paid**. A paycheck says the same with "Undo
the paycheck on Budget instead.": select **More** on the paycheck's row under **Coming in**, then
**Undo**. See [Mark a bill paid](mark-a-bill-paid.md).

**The paycheck isn't in the list.**
Select **Show every paycheck**. If it's still not there, the paycheck may already be received with
another deposit, or the income isn't on **Budget** yet. Add it, then link the deposit. An income
you set to **Irregular** is offered on the deposit's own date.

**The bill I paid isn't in the list.**
The list shows only bills that are still to pay near the date of the transaction. Choose the nearest
one, or leave it on **Not linked** and mark the bill paid from **Budget**.

## Related

- [Mark a bill paid](mark-a-bill-paid.md)
- [Add your income](add-your-income.md)
- [Record a transaction](record-a-transaction.md)
- [Do your weekly check-in](do-your-weekly-check-in.md)
- [See what's left this month](see-whats-left-this-month.md)
