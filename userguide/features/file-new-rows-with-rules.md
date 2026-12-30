# File new rows with rules

A rule files rows from your bank or an imported statement as they come in. For example, *"anything
from GREENFIELD goes under Groceries, and call it Greenfield Market"*. You set it up once, and new
rows that match arrive in the right category with a cleaner name. You sort fewer rows by hand.

**A rule only labels a row.** It sets the category and the payee's name. It never adds or removes
a transaction, never moves money, and never changes a row you've already given a category.

Rules act on new rows from **a bank connection** and **an imported statement**. They don't act on
transactions you record by hand.

## Before you start

- You need to be an **owner** or a **member** to add or change rules. A **viewer** can see them.
- If you turned on **Remember these shops next time** in a weekly check-in, those shops already
  have rules.

## See your rules

1. Select **Rules** in the menu on the left. If it isn't there, select **Settings**, then
   **Household**, then **Categories**, scroll to **Rules**, and select **Manage rules**.

   ![The Rules box at the foot of the Categories page, with its Manage rules button circled.](../images/file-new-rows-with-rules--categories-link.png)

   Under **Give it a category**, you'll see your rules in the order they're tried. Each says
   which rows it matches, what it does, and what it matched in the last 90 days. The page also
   lists your other kinds of rule: see [See and change your rules](see-and-change-your-rules.md).

   ![The Rules page: Payee contains GREENFIELD files under Groceries and renames it to Greenfield Market; Payee starts with METRO POWER files under Utilities, only in Everyday Checking; Payee is exactly SQ *BLUE BOTTLE files under Eating Out, for amounts up to $20.00. Each has Move up, Move down, Edit, Apply to past rows and Delete.](../images/file-new-rows-with-rules--list.png)

**Order matters.** Nightjar Budget tries the rules from the top, and the first rule that matches a row is
the one used. Select **More actions** on a rule, then **Move up** or **Move down**, to change the order.

## Add a rule

1. On **Rules**, select **Add a rule**.

2. Under **Which rows**, choose how to match the payee: **Payee contains**, **Payee starts with**,
   or **Payee is exactly**. Capital letters don't matter.

3. Type the **Payee text**, as your bank writes it.

4. Choose what the rule does. Choose one or both:

   - **File under**: the category for matching rows.
   - **Rename the payee to**: a cleaner name, such as *City Transit* for *CITY TRANSIT 0412*.

5. If you need to, narrow it down:

   - **Only in this account**: the rule only matches rows in that account.
   - **Amount from** and **Amount to**: the rule only matches amounts in that range. A charge and a
     refund of the same size both count.

   ![The Add a rule window: Payee is exactly chosen, CITY TRANSIT as the payee text, File under Transport, and Rename the payee to City Transit, with Only in this account and the amount range left empty.](../images/file-new-rows-with-rules--form.png)

6. Select **Save**.

   You'll see *"Rule added. It's tried first."* A new rule goes to the top of the list.

## Make a rule from a transaction

1. Go to **Transactions**, select a row from the payee you want a rule for, then select **Split,
   tags or a note**.

2. Select **Create a rule**.

   ![Editing the Greenfield Market transaction, with the Create a rule button circled beside Save and Cancel.](../images/file-new-rows-with-rules--from-transaction.png)

   The **Rules** page opens with **Add a rule** filled in: **Payee is exactly** that payee, and the
   row's category under **File under** if it has one.

   ![The Add a rule window filled in from the transaction: Payee is exactly Greenfield Market. This row has no category, so File under says Don't change the category.](../images/file-new-rows-with-rules--from-transaction-form.png)

3. Choose a category or a new name if it doesn't have one, and select **Save**. The transaction
   itself isn't changed.

## File rows you already have

A new rule only acts on rows that arrive after you save it. To file older rows too:

1. On **Rules**, select **More actions** on the rule, then **Apply to past rows**.

   You'll see how many rows it would file, and the first few of them. It only counts rows that
   still need a category, and only where this rule is the first one that matches.

   ![The Apply to past rows? window: 3 rows still need a category and match this rule, listed with their dates, payees and amounts, and a note that rows you already filed are never changed.](../images/file-new-rows-with-rules--apply.png)

2. Select **File them**.

   You'll see *"Past rows filed: 3."* with an **Undo** button.

   ![Past rows filed: 3., with an Undo button beside it.](../images/file-new-rows-with-rules--applied.png)

To take it back, select **Undo**. It puts each row back the way it was. A row someone has changed
since is left as they changed it. The rule keeps an **Undo** beside it until you use it.

Up to 2,000 rows are filed at a time. If there are more, select **Apply to past rows** again.

## What rules do in an import

When you import a statement, the preview has a **Filed by your rules** section. It lists each row a
rule will file or rename, and what it will do.

![Filed by your rules in the import preview: Greenfield Market on Aug 21, 2026 goes to Groceries, renamed Greenfield Market, and Metro Power on Aug 27, 2026 goes to Utilities, each with a ticked box to keep it.](../images/file-new-rows-with-rules--import.png)

To save a row as the file has it, untick it. It's imported with no category, ready for you to file.
See [Import a bank statement](import-a-bank-statement.md).

Rows from a bank connection have no preview. They arrive already filed, and you can change any of
them on **Transactions**.

## On your phone

In the mobile app, go to **More**, then **Rules**. If it isn't listed, go to **Categories** and
select **Manage rules**. Tap a rule to
**Move up**, **Move down**, **Edit**, **Apply to past rows** or **Delete** it. **Create a rule** is
at the foot of a transaction's edit screen.

![The Rules screen in the mobile app: Payee contains KROGER files under Groceries, renames it to Kroger, for amounts of $10.00 or more; and Payee starts with SQ *BLUE files under Groceries.](../images/file-new-rows-with-rules--phone.png)

## Things that can go wrong

- **"Choose a category, a new payee name, or both."** A rule has to do something. Choose a
  category, type a new name, or both.
- **A row went to the wrong category.** An earlier rule matched it first. Move the rule you want
  above it, or make the earlier rule narrower. Change the row itself on **Transactions**.
- **"Its category is archived, so it files nothing until you restore it."** The rule still
  matches and renames. Restore the category on **Categories**, or edit the rule to use another.
- **"This record changed while you were editing it."** Someone else changed your rules at the same
  time. The list is reloaded. Make your change again.
- **Deleting a category** deletes the rules that file under it. Archive the category instead if
  you want to keep them.
