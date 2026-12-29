# Split a transaction across categories

One receipt can pay for two different things: a supermarket trip that's mostly groceries with a
bit of eating out, or an electricity bill that also charges the car. Splitting it files each part
under its own category, so your reports show where every part of it went.

**Splitting moves no money.** The transaction keeps its one amount, in its one account, and the
account's balance is the same before and after. You're only saying what the money was for.

## Before you start

- You need to be an **owner** or a **member** of your household. A **viewer** can see split
  transactions but not change them — see
  [What the roles mean](manage-members.md#what-the-three-roles-mean).
- These steps are for the web app. If you use the phone app, update it first — see
  [Things that can go wrong](#things-that-can-go-wrong) below.

## Steps

1. Go to **Transactions**.

2. Select **Add spending**.

   A window called **Add spending** opens. To split one you've already recorded, select it in the
   list, then select **Split, tags or a note** in its details. The **Edit transaction** window
   opens, and the steps are the same from step 5.

3. Enter the amount in **How much?**, who it was with, and anything else, as you normally would.

   See [Record a transaction](record-a-transaction.md) if you haven't done this before. Don't
   choose an envelope under **Which envelope?** — spending in an envelope can't be split (see
   below).

4. Select **+ Category, note, tags or split**.

   More choices open under the date, starting with **Category**.

5. Select **Split** beside **Category**.

   ![The Add spending window with 42.50 entered, and the Split button beside Category circled.](../images/split-a-transaction-across-categories--split-button.png)

   The **Category** list is replaced by a box called **Split across categories**, with two lines
   in it.

   ![Split across categories: two empty lines, each with an amount and a category, and Left to split showing the whole $42.50.](../images/split-a-transaction-across-categories--lines.png)

   Each line has an amount and a category. Under them, **Left to split** shows how much of the
   total you haven't given a category yet — at first, all of it.

6. Enter the first part in **Amount 1**.

   Type it without a minus sign, even for money out. **Left to split** goes down as you type.

7. Choose its category in **Category 1**.

   ![The first line filled in as 30 for Groceries, Left to split showing $12.50, and Save greyed out.](../images/split-a-transaction-across-categories--left-to-split.png)

   Here, $30.00 of $42.50 is filed, so **Left to split** reads **$12.50**. **Save** stays greyed
   out until the lines add up.

8. Enter the rest in **Amount 2**.

9. Choose its category in **Category 2**.

   ![Both lines filled in, 30 for Groceries and 12.50 for Eating Out, the figure now reading Adds up, and Save ready to select.](../images/split-a-transaction-across-categories--adds-up.png)

   When the lines come to the whole amount, **Left to split** turns into a tick and **Adds up**,
   and **Save** can be selected.

   Need more than two parts? Select **Add a line**. You can have up to 20.

10. Select **Save**.

    The window closes, and the transaction appears in the list with its one amount.

## What you'll see

In the list, a split transaction shows **Split:** followed by the categories its parts went to,
such as **Split: Utilities, Transport**. When you open it, **Split, tags or a note** says how many
parts it has.

![The Metro Power transaction in the list, -$128.30 on Aug 15, 2026, marked Split: Utilities, Transport.](../images/split-a-transaction-across-categories--ledger-row.png)

The account's balance hasn't changed: the transaction is the same amount it always was. Each part
counts towards its own category in **Insights** and on **Home**.

## Change a split, or undo it

1. Select the split transaction in the list.

   Its details open.

2. Select **Split, tags or a note**.

   ![Editing Metro Power: its two lines, 98.3 for Bills → Utilities and 30 for Transport, adding up, with Add a line and Don't split below them.](../images/split-a-transaction-across-categories--edit.png)

   The **Edit transaction** window opens with its lines filled in, already adding up. Change any
   amount or category; **Save** waits until it says **Adds up** again.

3. To go back to one category, select **Don't split**.

   The lines go away and the **Category** list comes back, set to the first line's category.
   Select **Save** to keep it that way.

## What can't be split

- **Spending in an envelope.** Choose an envelope under **Which envelope?** and the **Split**
  button disappears, because an envelope counts the whole amount. To split it, take it out of the
  envelope first.

  ![The Category list with no Split button beside it, because Groceries is chosen under Which envelope?.](../images/split-a-transaction-across-categories--envelope.png)

- **A transfer** between two of your own accounts. It isn't spending, so it has no category to
  split. (The **Split into two rows** button in a transfer's details is something different: it
  turns the transfer back into two separate transactions — see
  [Pair two rows into a transfer](pair-two-rows-into-a-transfer.md).)
- **A balance correction** — see [Correct an account balance](correct-an-account-balance.md).
- **Cash back** from a credit card — see [Record cash back](record-cash-back.md).

## Things that can go wrong

**Save is greyed out.**
The lines don't add up to the amount yet. Look at **Left to split**: it says how much is still
missing. Fix the line that's wrong, or select **Add a line** for the part you haven't entered.
Amounts take digits and at most one decimal point: `12.50`, not `12,50` or `$12.50`.

**An older phone app says a split transaction needs a category.**
A phone app from before splits came in doesn't know about them: it shows a split transaction with
its whole amount under **Needs a category**, and can't give it one. Update the app — see
[Updates](use-budget-owl-on-your-phone.md#updates). The server is updated first, so if someone
else runs it, check with them.

## Related

- [Record a transaction](record-a-transaction.md)
- [Tag your transactions](tag-your-transactions.md) — a label that goes across categories
- [See where your money went](see-where-your-money-went.md)
