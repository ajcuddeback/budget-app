# Import a bank statement

Instead of typing in every transaction, you can export a statement from your bank's website and
bring it into Nightjar Budget. You see exactly what will be added, and what will be left out, before
anything is.

**The file is read by your own Nightjar Budget server and isn't kept.** Once the import is done, the
transactions are in your ledger and the file itself is gone. Its name isn't kept either.

## Before you start

- You need the account the statement belongs to — see [Add an account](add-an-account.md). An
  account you've archived can't take an import.
- You need to be an **owner** or a **member**. A **viewer** can't import — see
  [What the roles mean](manage-members.md#what-the-three-roles-mean).
- You need the statement as a file. Nightjar Budget reads **OFX**, **QFX**, **QIF** and **CSV**, up to
  5 MB and 10,000 transactions.

### Getting the file from your bank

Sign in to your bank's website, open the account, and look for **Download**, **Export** or
**Download transactions**. Choose a date range, then a format:

- **OFX** or **QFX** (sometimes called "Quicken", "Microsoft Money" or "Web Connect") is the best
  choice when it's offered. It carries the bank's own reference for each transaction and the
  balance the bank has on record, so Nightjar Budget can check its figures against the bank's.
- **QIF** is an older Quicken format. It works, but has no references and no balance.
- **CSV** ("spreadsheet", "Excel" or "comma-separated") works from almost any bank. Every bank lays
  it out differently, so you'll be asked which column is which the first time.

A PDF statement can't be imported. Nor can a file that's zipped or password-protected: unzip it
first, or download it again without a password.

## Steps

1. Select **Import a file** at the top of **Transactions**.

   ![The Transactions screen with the Import a file button, between Pay a card and Add spending, circled.](../images/import-a-bank-statement--ledger-button.png)

   You can also select **More actions**, then **Import**, on an account's row on the **Accounts** screen, which starts the
   import with that account already chosen.

2. Choose the account the statement belongs to, in **Account**.

   ![The Import a statement screen: Account set to Everyday Checking •4417 and circled, then Statement file inside a dashed box, then Format.](../images/import-a-bank-statement--account.png)

   Accounts show their last four digits, like **Everyday Checking •4417**, so you can tell two
   cards at one bank apart.

3. Select **Choose File** under **Statement file**, and pick the file you downloaded. You can also
   drop the file onto the dashed box.

   ![Statement file holding checking-august.qfx, circled. Underneath: OFX, QFX, QIF or CSV, up to 5 MB, and Selected: 1 kB.](../images/import-a-bank-statement--file.png)

   **Format** fills itself in from the file's name. If it guessed wrong, change it.

4. Select **Preview the import**.

   Nothing is added yet. Nightjar Budget reads the file and shows you what _would_ be added, in a new
   section called **What will be added**. If it's a CSV file, you'll be asked how to read it first
   — see [A CSV file](#a-csv-file) below.

5. Read the **Summary**.

   ![The summary: 6 new, 2 already in your ledger, 1 looks like one you typed, 1 could not be read; statement dates Aug 18 to Aug 31, 2026; money in $2,150.00 and out -$181.05; $2,480.15 in Nightjar Budget now and $4,449.10 after this import; and "Your bank says the balance is $4,449.10. After this import, Nightjar Budget will say $4,449.10. They match."](../images/import-a-bank-statement--summary.png)

   - **New** is how many transactions will be added.
   - **Already in your ledger** were brought in by an earlier import, so they're skipped. You can
     import overlapping statements without getting anything twice.
   - **Look like ones you typed** might be something you, or someone in your household, already
     recorded by hand. They're left out unless you tick them (see the next step).
   - **Couldn't be read** are lines in the file Nightjar Budget couldn't make sense of.
   - **Balance in Nightjar Budget now** and **After this import** are this account's balance before and
     after.

   For an OFX or QFX file, a box underneath compares the balance **your bank** has on record with
   the one Nightjar Budget will have after the import. If they match, you're in step with your bank. If
   they don't, see [The balances don't match](#the-balances-dont-match).

6. Look through **Needs a look**.

   ![Needs a look: an unticked box reading "Include Aug 20, 2026, Greenfield Market, -$92.15" with "Looks like the one already in your ledger on Aug 20, 2026" beneath, Include all and Leave all out buttons, two rows already in your ledger, and Line 10, "The date can't be read", saying 20260231.](../images/import-a-bank-statement--needs-a-look.png)

   - Under **Look like ones you typed**, each row says which transaction it looks like. If it's
     the same purchase, leave it unticked and it isn't added twice. If it really is a second,
     separate purchase, tick it. **Include all** and **Leave all out** do every row at once.
   - If a row asks **Same one?**, or a payment asks **which card?**, see
     [Answer the questions an import asks](import-card-payments.md).
   - Under **Couldn't be read**, each line is listed by its line number in the file, with what's
     wrong and what the file actually says there. These aren't imported. If you need one, add it by
     hand — see [Record a transaction](record-a-transaction.md).

7. Check **The first rows to be added**.

   ![The first rows to be added, laid out like the Transactions list: Greenfield Market -$54.30, City Transit -$2.75, Northwind Systems $2,150.00 and more, each marked Needs a category.](../images/import-a-bank-statement--sample.png)

   They look the way they'll look in your ledger. Money going out has a minus sign; if everything
   looks the wrong way round, see [The amounts are the wrong way round](#the-amounts-are-the-wrong-way-round).

8. Select the button at the bottom, which says how many transactions go into which account —
   here, **Import 6 transactions into Everyday Checking •4417**.

   ![The button at the bottom of the preview, circled: Import 6 transactions into Everyday Checking •4417, beside Start over.](../images/import-a-bank-statement--confirm.png)

   If you tick a row in step 6, the number on the button goes up by one.

## Send a file from your bank app

**This works on your phone only.** If your bank's app lets you export or share a statement, you can
send the file straight to Nightjar Budget instead of saving it and hunting for it later. On the web, you
choose the file in **Import**, as in the steps above.

1. In your bank's app, open the statement or the list of transactions.

2. Select **Share** or **Export**, depending on the app.
   - On Android, choose **Nightjar Budget** from the list.
   - On an iPhone, choose **Nightjar Budget** from the share sheet. If you don't see it, swipe to the
     end of the row of apps and select **More**.

   Nightjar Budget opens. If you aren't signed in on this phone, sign in first; the file waits for you.

3. Choose the account in **Account**.

   ![The Import a statement screen on the phone: Statement file shows Selected: 1 kB, and a note says Received from another app. Choose the account, then preview before anything is imported.](../images/import-a-bank-statement--phone-shared.png)

   The file is already loaded, so you don't need **Choose a file**. **Format** is filled in from the
   file.

4. Select **Preview the import**, check what you see, and import as in steps 4 to 8 above.

Nothing is imported until you confirm at the end. Sharing a file only loads it.

Nightjar Budget only appears in the list for statement files: **CSV**, **OFX**, **QFX** and **QIF**.
Files over 5 MB are refused:

![The Import a statement screen on the phone: That file is larger than 5 MB, the most Nightjar Budget reads at once. Export a shorter date range from your bank and import it in parts.](../images/import-a-bank-statement--phone-shared-too-large.png)

Export a shorter date range from your bank and share each part. If the message says Nightjar Budget
couldn't use what was shared, share a CSV, OFX, QFX or QIF statement file.

## What you'll see

![Imported 6 transactions into Everyday Checking •4417. They're in Needs a category, ready for you to sort. Below: See them in the ledger, Import another file and Undo this import.](../images/import-a-bank-statement--done.png)

**Imported 6 transactions into Everyday Checking •4417.** Imported transactions have no category
yet, so they're all in **Needs a category** — see
[Give a transaction a category](give-a-transaction-a-category.md). **See them in the ledger**
opens **Transactions** showing that account.

## Undo an import

If you imported into the wrong account, or the amounts came in the wrong way round, you can take
the whole import back out.

1. Select **Undo this import**, straight after importing, or **Undo** beside it under **Recent
   imports** at the bottom of the import screen.

   ![The Undo this import? window: it removes the 6 transactions this import added to Everyday Checking, links to a bill, a debt payment or an envelope go with them, and rows paired into a transfer stay. Cancel and Undo this import buttons.](../images/import-a-bank-statement--undo-confirm.png)

2. Select **Undo this import** in the window.

   **Import undone. 6 transactions removed.** appears. The import stays listed under **Recent
   imports**, with **Nothing left to undo** beside it.

   ![Recent imports, listing Everyday Checking · OFX or QFX with Nothing left to undo, and an earlier Travel Card · QIF import with an Undo button.](../images/import-a-bank-statement--history.png)

If you'd since marked a bill paid, logged a debt payment or an envelope entry with one of those
transactions, that link goes with it. A row you'd paired into a transfer stays — see
[Pair two rows into a transfer](pair-two-rows-into-a-transfer.md).

## A CSV file

A CSV file is a table, and every bank lays it out differently. So the first time, Nightjar Budget shows
you **How to read it** before the preview.

![How to read it, for a CSV file: Nightjar's guesses for date format (Month/day/year), separators, and Money out appears as A separate column; then each column with what it holds — Posted is Date, Description is Payee, Debit is Money out, Credit is Money in, Balance is Not used — above the first five rows of the file, and an Update preview button.](../images/import-a-bank-statement--csv-mapping.png)

Nightjar Budget has guessed every setting from the file. Check them against the table of the first
rows underneath:

- **Date format** — how your bank writes dates. `08/03/2026` is 3 August in the US and 8 March
  almost everywhere else, so if the dates could be read either way, you're asked to choose.
- **Columns** — what each column holds. Every transaction needs a **Date** and an amount: either
  one **Amount** column, or **Money out** and **Money in** columns. A column you don't need, like
  the running balance, is **Not used**.
- **Money out appears as** — whether money leaving the account is a negative number, a positive
  one, or in a separate column.

Then select **Update preview**. Nothing changes until you do. Once the preview looks right, tick
**Remember these settings for this account** before importing, and the next CSV from that bank
won't need setting up. If your bank later changes its layout, Nightjar Budget tells you the columns
aren't the same as last time.

**"Does this text look right?"** Some files don't say how their letters are stored. If names with
accents come out garbled, Nightjar Budget shows the text read a few different ways under **Character
set**. Choose the one where the names look right, and select **Update preview**.

## Things that can go wrong

**"This file looks like it belongs to a different account from Everyday Checking •4417."**

![A warning at the top of the preview: This file looks like it belongs to a different account from Everyday Checking •4417. Check you chose the right one before importing.](../images/import-a-bank-statement--other-account.png)

The account number inside the file doesn't end in the four digits you gave this account. Check
**Account** before importing. If you're sure it's right, the import still works.

<a id="the-balances-dont-match"></a>
**The balances don't match.**
The box under the summary says _Those two differ_. Usually the opening balance you gave this
account, or something you recorded by hand, doesn't agree with the bank. The import is still
correct; the difference was there before it. Check the account's opening balance on the
**Accounts** screen, and look for a transaction recorded twice or missing.

<a id="the-amounts-are-the-wrong-way-round"></a>
**The amounts are the wrong way round** — spending shows as money in.
Some banks, especially for credit cards, write money you spent as a positive number. For a CSV,
set **Money out appears as** to **A positive amount (flip the signs)** and select **Update
preview**. If you've already imported it, undo the import and import it again.

**"Your ledger changed since this preview, so nothing was imported."**
Somebody else in your household imported or recorded something in this account between your
preview and your import. Nothing was added. Nightjar Budget shows the preview again with what's there
now — check it, then import.

**"That file is larger than 5 MB…" or "That file has more than 10,000 transactions…"**
Download a shorter date range from your bank — a few months at a time — and import each file. The
overlap between them is skipped as **Already in your ledger**.

**"That file is larger than Nightjar Budget reads at once (5 MB)…" for a file smaller than that.**
The message comes from whatever sits in front of Nightjar on your network — usually a reverse
proxy such as nginx, Caddy or Traefik — which has its own, lower upload limit. Whoever runs your
Nightjar server needs to raise it to at least 7 MB for imports. Until then, import shorter date
ranges.

**"That file isn't in the format you chose."**
The **Format** setting doesn't match the file. A `.csv` file that is really a spreadsheet, or an
`.ofx` file that is really something else, is refused. Choose the right format, or download the
file again.

**"That file is password-protected" or "That file is compressed."**
Download it again without a password, or unzip it and choose the statement inside.

**"That file holds statements for more than one account."**
Some banks put every account in one file. Download one account at a time.

**"That statement is in a different currency from the account you chose."**
The file is for an account in another currency. Choose the matching account.

**A transaction I deleted came back.**
Importing an overlapping statement adds back a transaction you'd deleted, because Nightjar Budget
doesn't keep a list of things you removed. It shows under **New** in the preview; delete it again
after importing.

**There's no Import a statement button.**
You're a **viewer**, or the household has no accounts yet. Going to the import screen directly as a
viewer says _Viewers can't import statements_.

## Related

- [Give a transaction a category](give-a-transaction-a-category.md) — sort what you imported
- [Answer the questions an import asks](import-card-payments.md) — Same one, New one or Skip, and
  payments to a card
- [Pair two rows into a transfer](pair-two-rows-into-a-transfer.md) — when money moved between two
  of your own accounts
- [Record a transaction](record-a-transaction.md)
- [Add an account](add-an-account.md)
