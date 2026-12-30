# Move money to and from an investment

When you send money from checking or savings into a brokerage, retirement or robo account, or take
some back out, tell Nightjar Budget it was money moved. It is then not spending and not income, it
needs no category, and it stays out of every spending and income total.

You can do it two ways:

- **File a row you already have.** Your bank sent a row like "RIVERBANK INVEST −500.00". Mark it as
  money moved to (or from) the investment.
- **Add or take out money on the investment.** Nightjar Budget records the row in your account for
  you. When your bank later sends the same row, Nightjar knows it is the same one.

These steps are for the web app. The app on your phone has the same screens,
[below](#on-your-phone).

## Before you start

- You need to be an **Owner** or a **Member**. A **Viewer** can see money moved, but can't move
  any.
- The investment needs to be in Nightjar Budget, under **Investments** on **Things you own**. See
  [Track your investments](track-your-investments.md), or link it from your bank as **An
  investment** in [Link your bank accounts](link-your-bank-accounts.md).
- The account and the investment need to be in the same currency.

## File a row as money moved

1. Go to **Transactions**, select the row, then select **What was it?** in its details.

   ![RIVERBANK INVEST, −$500.00 from Everyday Checking, open beside the list, with What was it? circled.](../images/move-money-to-and-from-an-investment--row.png)

   The edit window opens.

2. Open **Category** and choose the investment, under **Moved to an investment**.

   On a row where money came in, the group is called **Came from an investment**.

   ![The edit window with Retirement brokerage chosen in Category.](../images/move-money-to-and-from-an-investment--category.png)

3. Select **Save**.

   You'll see _"Saved. It's money moved, not spending or income."_ The row now says **Moved to
   Retirement brokerage** where the category was, and it is no longer waiting for a category.

To undo it, open the row again and choose a category instead.

To file every row like it, make a rule and choose the investment in its **File under** box, under
**Money moved to or from an investment**. See [File new rows with rules](file-new-rows-with-rules.md).

## Add money or take money out on the investment

1. Go to **Things you own**, and select the investment's name on its card under **Investments**.

   Its **Holdings** page opens. It shows the investment's value, a sentence about the money you moved, and an **Add or
   take out money** button.

   ![The Retirement brokerage page: its value, the sentence about money put in and taken out and how much it grew, and the Add or take out money button.](../images/move-money-to-and-from-an-investment--investment.png)

2. Select **Add or take out money**.

   The **Move money** window opens with **Add money** chosen.

3. Choose **Add money** or **Take money out**, then choose the account in **From** (or **Into**).

4. Enter the amount and check the **Date**.

   The note under the date says what happens to the investment's value:

   - _"Value comes from your bank. This only files the money."_ The investment is linked to your
     bank, so its value updates on the next sync.
   - _"Its cash goes up or down by this."_ The investment is valued from what it holds, so its
     cash line changes.
   - _"Value updated by this."_ You type the investment's value, so Nightjar Budget adds a new value
     that is up or down by the amount.

   ![The Move money window with Add money chosen, From Everyday Checking, 250.00 typed, and the note Its cash goes up or down by this.](../images/move-money-to-and-from-an-investment--sheet.png)

5. Select **Add money** (or **Take money out**).

   You'll see _"Added $250.00 from Everyday Checking."_ The account's balance goes down by
   250.00, and the money appears in the list under the sentence.

   ![The page after saving: the sentence now says $750.00 put in, and the list of money moved starts with the new $250.00 from Everyday Checking, each with Undo.](../images/move-money-to-and-from-an-investment--moves.png)

If your bank already sent that row, Nightjar Budget offers it in the window. Choose it, and Nightjar
files that row instead of adding a second one.

## What you'll see

The sentence on the investment's page reads like _"Since Jul 20, 2026 you put in $500.00, took out
$100.00, and it grew $212.01 (worked out)."_ It is worked out from the value and the money you
moved: how much the value changed, less what you put in, plus what you took out. Select it to see
each amount, with **Undo**.

On the **Budget** page, **Moved to investments** shows under **Committed this month**, so
**What's left this month** stays honest.

## On your phone

In the app, open **More**, then **Things you own**, and tap the investment's name under **Investments**.
The sentence and the **Add or take out money** button are in the value card.

![The Holdings screen in the app: the value, the sentence about money put in and taken out and how much it grew, and the Add or take out money button.](../images/move-money-to-and-from-an-investment--phone.png)

![The Move money screen in the app with Add money chosen, From Emergency Fund, 250.00 typed and the note Its cash goes up or down by this.](../images/move-money-to-and-from-an-investment--phone-sheet.png)

Tap the sentence to see each amount, with **Undo**.

![The sentence opened in the app: Taken out to Everyday Checking and Added from Everyday Checking, each with Undo.](../images/move-money-to-and-from-an-investment--phone-list.png)

To file a row, tap it in **Transactions** and choose **Moved to an investment** (or **Came from an
investment**). To undo, tap it again and choose **Not an investment move**.

## Things that can go wrong

**The investment isn't in the list.**
Only investments in the same currency as the row are offered. A row that is already part of a
transfer, a card payment or a debt payment can't be filed. Unpair it first.

**It says "This is matched to your bank, so undo isn't possible here."**
Your bank has sent the row and it has been matched. Delete the row in **Transactions** instead,
or choose a category for it.

**It says "Your bank's row from" a date "is already filed here."**
That money is already filed to this investment. You don't need to add it again.

**Take money out says "You'd hold less than zero on" a date.**
For an investment valued from what it holds, you can't take out more than its cash on that date.
Record the sale of a holding first, then take the money out.
