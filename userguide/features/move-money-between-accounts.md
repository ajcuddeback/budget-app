# Move money between your own accounts

Money going from your current account into savings, or out of savings to pay off a card, hasn't
been spent and hasn't been earned. It's the same money in a different place. Nightjar Budget calls that
a **transfer**, and writes it into both accounts at once so neither balance ends up wrong.

**Recording a transfer doesn't move any money.** It writes down a move your bank has already made,
the same as every other thing you record here.

## Before you start

- You need **two** accounts that you haven't archived. **Move money** only appears when there are
  two accounts money could go between — see [Add an account](add-an-account.md).
- You need to be an **owner** or a **member**. A **viewer** sees every transfer and every amount
  and can't make or change one — see
  [What the roles mean](manage-members.md#what-the-three-roles-mean).

## Steps

1. Select **Transactions** in the menu on the left.

   You'll see **Your transactions**.

2. Select **Move money**.

   ![The Transactions screen with the Move money button, at the top beside Add spending, circled.](../images/move-money-between-accounts--move-money-button.png)

   On the web it's at the top of the screen, beside **Add spending**. In the mobile app, select
   **⋯** at the top of **Transactions**, then **Move money**.

   A window called **Move money between your accounts** opens, with a line at the top: _Moving
   money between two of your own accounts isn't spending and isn't income, so a transfer has no
   category and nobody to pay._ That's why there's no category and no payee anywhere on it.

   ![The Move money between your accounts window as it opens, with Out of, Into, Amount that left and Date empty.](../images/move-money-between-accounts--sheet.png)

3. Choose the account the money **left**, in **Out of**.

   ![Out of set to Everyday Checking (USD), circled.](../images/move-money-between-accounts--out-of.png)

   Every account is listed with its currency — **Everyday Checking (USD)** — because that's what
   decides the currency of the amount you're about to type.

4. Choose the account the money **arrived in**, in **Into**.

   ![Into set to Emergency Fund (USD), circled, below Out of set to Everyday Checking (USD).](../images/move-money-between-accounts--into.png)

5. Enter the **Amount that left**.

   ![Amount that left holding 250.00, with a hint underneath reading "In USD, the currency of the account it leaves. No minus sign — which way it went is the two accounts above."](../images/move-money-between-accounts--amount.png)

   The number on its own — `250.00`. **No minus sign:** which way the money went is the two
   accounts above. The line under the box names the currency — the currency of the account the
   money left, not your household's.

6. Check the **Date**.

   It starts on today. Change it to the day the money actually moved.

7. Scroll down inside the window to **Note**, and add one if you want.

   ![The lower half of the window, reached by scrolling inside it: Date, then Note, circled, with the hint "Optional. Both halves of the transfer get it.", and Counts toward a goal set to No goal beneath it.](../images/move-money-between-accounts--note.png)

   It's optional, and both halves of the transfer get what you type. It's the one place to say
   _why_ — "to cover the car insurance". You'll see it under each half when you narrow the list
   to one account, and in **Edit**.

   If you're saving for a goal, choose it in **Counts toward a goal**. What arrives is set aside
   for that goal too, and the row it arrives in is marked **Goal:** and the goal's name. Only goals
   in the currency the money arrives in are offered. Delete the transfer and the money comes off
   the goal again.

8. Select **Save**.

   The window closes and **Money moved.** appears above the list.

   ![The Transactions screen with a Money moved. banner above the list.](../images/move-money-between-accounts--moved.png)

## Moving money into a credit card

Moving money into a credit card is paying it. Nightjar Budget treats it exactly like
[Pay a card](pay-a-card.md): the card's oldest unpaid purchases are paid first, a debt you keep by
hand for the card goes down, and the card's bill is marked paid. Delete the transfer and all of that
is undone.

## What you'll see

Your transfer is one row in the list, named for where the money went: **Moved to Emergency Fund**.
Under it, **Everyday Checking → Emergency Fund** shows both accounts, and **Between your accounts**
says it isn't spending or income. The amount has no minus sign, with **moved** under it.

![The list showing one transfer as one row: Moved to Emergency Fund, $500.00 moved, with Everyday Checking → Emergency Fund and Between your accounts under it.](../images/move-money-between-accounts--two-rows.png)

Behind that one row are two halves, one in each account. That isn't a double entry and nothing is
counted twice. An account's balance is worked out from the rows in that account, so money leaving
**Everyday Checking** has to show up in Everyday Checking, and the same money arriving in
**Emergency Fund** has to show up there.

**Choose one account among the filters, and you see only its half.** The row then reads **Transfer
out**, with a minus sign, in the account the money left, or **Transfer in** in the account it
arrived in. It still says **Between your accounts**.

![The list narrowed to Everyday Checking: one row reading Transfer out, -$500.00, with Between your accounts and the note "Transfer to Emergency Fund" under it.](../images/move-money-between-accounts--one-row.png)

Select the row to see its details. The box in them says **Money moved between your own accounts.**,
with **Edit**, **Split into two rows** and **Delete**.

## A transfer never needs a category

A transfer isn't spending, so no category could be right for it. It reads **Between your
accounts** instead of **Needs a category**, and selecting **Needs a category** doesn't bring it
up — there's nothing to file.

![The list narrowed by the Needs a category button to a single shop transaction. The transfer is not in it.](../images/move-money-between-accounts--needs-a-category.png)

It isn't income either. Moving your salary into savings doesn't make it look like you were paid
twice.

## When the two accounts are in different currencies

$200.00 leaving a dollar account doesn't make €200.00 arrive in a euro one, and Nightjar Budget can't
tell you what did arrive. It doesn't know your bank's rate, and a published rate wouldn't be it —
the bank's fee is usually buried inside the rate it used.

So when **Out of** and **Into** are in different currencies, a second box appears under the first:
**Amount that arrived**.

![The window with Into set to Berlin Savings (EUR). A second box, Amount that arrived, has appeared below Amount that left and is circled.](../images/move-money-between-accounts--cross-currency.png)

9. Enter what left the first account in **Amount that left**, in that account's currency.

10. Enter what arrived in the second account in **Amount that arrived**, in _its_ currency.

    ![Amount that left holding 200.00 and Amount that arrived holding 183.40, with the full hint: these two accounts are in different currencies, so what arrived isn't the same number as what left — and only your statement knows it. Copy it from there, in EUR.](../images/move-money-between-accounts--cross-currency-hint.png)

    Both figures come off your statement. The second one is the amount your bank actually put in
    the receiving account, after whatever it charged — so copy it rather than working it out.

The rest is the same: check the date, add a note if you want, then select **Save**.

If you change **Into** back to an account in the same currency, **Amount that arrived** disappears
and one figure is all you're asked for.

## Change a transfer

11. Select the transfer in the list.

    Its details open.

12. Select **Edit** in the details.

    If you've narrowed the list to one account, either half opens the same transfer.

    ![The Edit this transfer window: Accounts reading "Everyday Checking → Emergency Fund" with no lists beside them, then Amount that left holding 500.00 and Date holding 08/16/2026.](../images/move-money-between-accounts--edit.png)

13. Change the amount, the date or the note.

14. Select **Save**.

    Both halves of the transfer change together — there's no way to change one on its own.

**You can't change the accounts here.** They're named at the top — **Everyday Checking → Emergency
Fund** — with no lists to change them, and the window says why: _A transfer stays between the two
accounts you made it with, so there's nothing to change here. To move it to different accounts,
delete it and make it again._

## Remove a transfer

15. Select the transfer in the list, then **Delete** in its details.

    ![The Delete this transfer? window: "Both halves go, and both account balances go back to what they were. This can't be undone.", with Cancel and Delete buttons.](../images/move-money-between-accounts--delete-confirm.png)

16. Select **Delete** in the **Delete this transfer?** window.

    Both halves go, not only the one you were looking at, and both balances go back to what they
    were. You can't undo it, but you can record the transfer again.

## What a viewer sees

![The Transactions screen as a viewer: the transfer with its amount, and no Move money button.](../images/move-money-between-accounts--viewer.png)

A **viewer** sees every transfer and every figure, and has no **Move money** button. A transfer's
details have no **Edit**, **Split into two rows** or **Delete**.

## Things that can go wrong

**"Choose a different account. Money can't move from an account to itself."**
**Out of** and **Into** are set to the same account. The message appears under **Into** as soon as
you move on to the next box.

![Out of and Into both set to Everyday Checking (USD), with the message "Choose a different account. Money can't move from an account to itself." underneath.](../images/move-money-between-accounts--same-account.png)

**There's no Move money button.**
In the mobile app, it's in the **⋯** menu at the top of **Transactions**. Otherwise, either you're
a **viewer**, or you have fewer than two accounts that can take a transaction. Add
the second account, or bring back one you archived — see
[Archive or delete an account](archive-or-delete-an-account.md).

**The account I want isn't in the Out of or Into list.**
Accounts you've archived aren't offered, because nothing new can be recorded in them. Restore it
on the **Accounts** screen and it comes back to both lists. A transfer you made _before_ archiving
an account stays exactly as it is — it already happened.

**I already recorded the two sides by hand, as an expense and some income.**
Select one of them, then **This is a transfer…** at the bottom of its details, and pick the other — see
[Pair two rows into a transfer](pair-two-rows-into-a-transfer.md). The same goes for two rows
imported from two statements. Left as an expense and income, the same money counts as spending in
one place and earnings in another, and every total that uses either is wrong.

**I picked the wrong account.**
Delete the transfer and make it again. The accounts are fixed once a transfer exists, for the same
reason you can't move a transaction between accounts: it would change two balances at once.

## Related

- [Pay a card](pay-a-card.md) — a transfer made for paying a credit card

- [Record a transaction](record-a-transaction.md) — money going to or coming from somebody else
- [Pair two rows into a transfer](pair-two-rows-into-a-transfer.md) — when both halves are already
  in your ledger
- [Add an account](add-an-account.md)
- [Archive or delete an account](archive-or-delete-an-account.md)
