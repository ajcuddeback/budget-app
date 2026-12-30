# Correct an account balance

When the balance Nightjar Budget shows for an account is not the balance your bank shows, you can make
it match in one step. Nightjar works out the difference and records it, so you can see what
changed and take it back.

## When to use this

Use it when the bank's figure and Nightjar's figure disagree, and you do not want to hunt for the
reason first. A missed entry or a mistyped amount are the usual causes.

If you only mistyped the **Opening balance** when you added the account, you can also fix that
with **Edit**. It changes the starting figure and leaves no record that you did. Correct balance
leaves a visible entry, which is usually what you want when the account has been in use for a while.

## Before you start

- You need to be an **owner** or a **member** of your household. A **viewer** does not see
  **Correct balance**.
- The account must not be archived. An archived account has no **Correct balance** button. Bring
  it back first (see [Archive or delete an account](archive-or-delete-an-account.md)).
- Have your bank's balance in front of you, and know the date it was true for.

## Steps

1. Select **Accounts** in the menu on the left.

2. Find the account, select **More actions**, then **Correct balance**. A savings or cash account
   kept by hand also has **Update the balance** on its row, which opens the same window.

   ![The Accounts screen with the Everyday Checking row's More actions menu open and Correct balance circled.](../images/correct-an-account-balance--button.png)

   A window opens: **Correct the balance of Everyday Checking**.

   ![The Correct the balance of Everyday Checking window with empty Balance at the bank, On this date set to today, and an empty Note box.](../images/correct-an-account-balance--sheet.png)

3. Type the balance your bank shows in **Balance at the bank**.

   The box is in the account's own currency. Type the amount with no minus sign. If the account
   is overdrawn, choose **Below zero (overdrawn)** beside it.

   ![The window for Everyday Checking with 45.10 in Balance at the bank and Below zero (overdrawn) chosen beside it.](../images/correct-an-account-balance--overdrawn.png)

   On a **credit card** the box is called **Owed at the bank**. Type what your bank says you owe,
   such as **350.00**, with **I owe this** chosen. Choose **Card owes me** only if you have paid more than
   you owed.

4. Check **On this date**.

   It starts as today. Change it if the figure you typed was the bank's balance on an earlier day,
   such as a statement date.

5. If you like, type a **Note (optional)**, such as *Matches the August statement*.

6. Read the figures that appear under the boxes.

   - **Nightjar Budget has** is what Nightjar thought the balance was at the end of that day.
   - **Correction** is the difference that will be added.
   - If you have entries dated after that day, a line says they still count and shows what
     **today's balance will be**.

   Nothing has been saved yet.

7. Select **Correct balance**.

   ![The window filled in with 2500, August 10, and a note. Nightjar Budget has $3,305.35, Correction -$805.35, and Today's balance will be $1,674.80. Correct balance is circled.](../images/correct-an-account-balance--figures.png)

   The window closes and you'll see **Balance corrected.** The account shows its new balance, and
   the **Accounts in USD** figure changes with it.

   ![The Accounts screen after the correction: Everyday Checking shows $1,674.80.](../images/correct-an-account-balance--saved.png)

In the example, the bank said 2,500.00 on August 10. Nightjar Budget had 3,305.35 for that day, so the
correction is -805.35. Entries after August 10 still count, so today's balance is 1,674.80.

### On a credit card

The figures read the way your bank puts it. In the example the bank says 350.00 is owed on the
Travel Card: **Nightjar Budget has $318.44 owed**, and the correction is **$31.56 more owed**. A
correction that brings what you owe down says **less owed**.

![The window for the Travel Card with 350.00 in Owed at the bank and I owe this chosen. Nightjar Budget has $318.44 owed, Correction $31.56 more owed.](../images/correct-an-account-balance--card.png)

### On the phone

Open **Accounts**, open the menu on the account's row, and choose **Correct balance**. The same
three boxes and the same figures appear, and you select **Correct balance** to record it. The
choice beside the amount is a pair of buttons: **Money in it** and **Below zero (overdrawn)**, or on a card
**I owe this** and **Card owes me**. You never need the keyboard's minus key.

![The phone's Correct the balance of Everyday Checking sheet with 1250.50 typed in, Money in it chosen, Nightjar Budget has $1,200.00, Correction $50.50, and a Correct balance button.](../images/correct-an-account-balance--phone-sheet.png)

![The phone's Correct the balance of Travel Card sheet with 280.00 in Owed at the bank, I owe this chosen, Nightjar Budget has $256.44 owed and Correction $23.56 more owed.](../images/correct-an-account-balance--phone-card.png)

## What a correction is

A correction is one entry in **Transactions**, labelled **Balance correction** where a payee name
would be. It is dated the day you chose, and it carries your note.

![The Transactions list with a Balance correction row for -$805.35 circled, dated Aug 10, 2026, saying it made the balance match the bank and is not income or spending, with the note underneath.](../images/correct-an-account-balance--ledger.png)

![The phone's Transactions list with a Balance correction row for -$35.20 at the top of Thursday, August 20.](../images/correct-an-account-balance--phone-ledger.png)

It is not income and it is not spending. It has no category and never asks for one, so it does
not appear under **Needs a category**. It changes the account's balance and your net worth, and
nothing else: it does not appear in **Insights**, the weekly check-in, **What's left**, or the
items to pay on a credit card, and it cannot be linked to a bill, paycheck or envelope.

## Undo a correction

Select **Delete** on the **Balance correction** row in **Transactions**. The account goes back to
the balance it had before, and nothing else changes.

The only thing you can edit on the row is its note. To change the amount or date, delete it and
correct the balance again.

## When there is nothing to correct

If what you type is the balance Nightjar Budget already has, the window says **Already matches. Nothing
to correct.** and **Correct balance** stays greyed out. Nothing is recorded.

![The window with 2480.15 typed in, the message Already matches. Nothing to correct., and Correct balance greyed out.](../images/correct-an-account-balance--matches.png)

## Things that can go wrong

**I do not see Correct balance.**
Either your role is **Viewer**, or the account is archived. See
[See who is in your household](manage-members.md) for roles.

**The window says it could not be found, or the correction fails.**
Your server may be on an older version of Nightjar Budget that does not have this feature yet. Ask
whoever looks after it to upgrade.

**Today's balance is not the figure I typed.**
You chose an earlier date, and you have entries after it. Those still count, so today's balance is
your figure plus them. Choose today's date if you want today's balance to equal the bank's.

**My phone's keyboard has no minus key.**
You don't need one. Choose **Below zero (overdrawn)**, or on a card **Card owes me**, beside the amount.
If your keyboard has one and you type it, Nightjar Budget takes it off the amount and chooses
**Below zero (overdrawn)**, or on a card **I owe this**, just as the accounts list shows money you owe.

**I corrected the wrong account or the wrong amount.**
Delete the **Balance correction** row, as above, and start again.

## Related

- [Sync your bank and check balances](sync-your-bank-and-check-balances.md) — start from the
  bank's own figure
- [Add an account](add-an-account.md) — the opening balance
- [Archive or delete an account](archive-or-delete-an-account.md) — bringing an archived account back
- [Record a transaction](record-a-transaction.md) — adding the entry you missed instead
- [Move money between your own accounts](move-money-between-accounts.md)
