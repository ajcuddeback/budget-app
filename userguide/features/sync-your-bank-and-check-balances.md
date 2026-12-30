# Sync your bank and check balances

Get the latest transactions from your bank, and see whether Nightjar Budget and your bank agree.

## Before you start

- At least one bank account is [linked](link-your-bank-accounts.md).
- To press **Check now**, you are an **Owner** or a **Member**.

## How often it syncs

Nightjar Budget checks with your bank on its own every 6 hours, and once right after links are saved.
You don't need to do anything. On **Banks**, the **SimpleFIN Bridge** card shows **Last checked**,
like _"Today, 6:00 AM"_, and **Next check**, like _"Around 12:00 PM"_. Times are your own.

**Your bank's own data** says which day your bank's figures are from, like _"As of Aug 20"_. Banks
often lag a day, so this can be yesterday even when Nightjar Budget checked this morning.

You can also check by hand, about once every 15 minutes and 4 times in 24 hours for each
connection. Nightjar Budget limits how often it asks SimpleFIN, so SimpleFIN never switches your access
off for asking too much. A try that couldn't reach SimpleFIN at all doesn't count, and in the first
day after you connect there's extra room while you set things up.

If you reach the limit, you see **"Nightjar asks SimpleFIN only so often, to keep your access
safe. Try again at"** and a time. If SimpleFIN itself asks for fewer requests, you see **"SimpleFIN
asked Nightjar Budget to slow down."** instead.

## Check now

1. Select **Settings** in the menu on the left, then **Banks**.

2. Select **Check now** on the **SimpleFIN Bridge** card.

   While it runs, the button reads **Checking…**. When it finishes you see **Synced.** If something
   went wrong, the card shows what.

   ![The SimpleFIN Bridge card showing Working, when it was last checked, when it is checked next, how old the bank’s own data is, Check now, and the accounts from this bank.](../images/sync-your-bank-and-check-balances--card.png)

Under **Accounts from this bank**, each linked account says what the link brings:
**Linked · new transactions come in** for an account whose transactions arrive, **Linked · value
only** for an investment, and **Linked · balance only** for a loan. To link another of the bank's
accounts, select **Link more accounts**.

## When Check now is greyed out

The line under the button says why. For example, **Check now works up to 4 times a day, 15
minutes apart. Next:** with a time means you've reached the limit. Wait until then. The automatic syncs
carry on as usual.

![Check now greyed out, with a line giving the limit and the next time it can run.](../images/sync-your-bank-and-check-balances--held.png)

Other reasons are a connection that is [paused](pause-reconnect-or-disconnect-your-bank.md),
needs reconnecting, is missing its key, has no linked accounts, or is already checking.

## What comes in

- Only transactions your bank has finished processing come in as transactions. Charges still
  pending are shown, but not added. See [Pending at the bank](#pending-at-the-bank).
- Each one changes the account's balance, like an entry you typed.
- They have no category. [Give them one](give-a-transaction-a-category.md) as usual.
- Money moved between two linked accounts arrives as two rows.
  [Pair them into a transfer](pair-two-rows-into-a-transfer.md).
- A synced transaction you delete doesn't come back. If you want it again, type it in.

Go to **Transactions** to see them. Each one from the bank has a small link badge on its picture.

![Transactions, with a link badge on the picture of each row that came from the bank.](../images/sync-your-bank-and-check-balances--ledger.png)

Under the **Transactions** heading, a line says when Nightjar Budget last synced and which banks, for
example **Synced today at 4:01 AM · CITI, Riverbank**. If a bank is behind, the line says which one
instead, such as **Couldn't reach Riverbank since Dec 27, 2026.** Select **See Bank connections** to
fix it. On the phone, the line is under the **Transactions** heading too.

Select a transaction from your bank to see which bank it came from, for example **Synced from CITI
· checked today at 4:01 AM.**

**Recording a payment the bank already brought in?** Nightjar Budget offers the bank's transaction, so
you don't count it twice. See
[Record a payment your bank has already brought in](use-the-banks-row.md).

### See only what's new

Rows a bank sync has newly brought in are marked **New**.

1. Go to **Accounts**.

2. Under the account, select **2 new transactions from your bank** (the number is yours).

   **Transactions** opens with the filter **New from your bank** on. You see only the new rows,
   each marked **New**.

   ![Transactions with the New from your bank filter ringed, and two rows marked New: Greenfield Market and Transfer in.](../images/sync-your-bank-and-check-balances--new.png)

3. Select **New from your bank** again to turn the filter off.

   The whole list comes back.

Once an account is linked, **New from your bank** is also among the filters on **Transactions**.

## Pending at the bank

Charges your bank hasn't finished yet are listed under the account, under **Pending at the
bank**. They're greyed out.

- They never count in any balance. The list ends **Not in your balance until they post.**
- When the bank posts one, it leaves the list and comes in as a transaction.
- On a card, they're also on the card's page.
- A long list shows the first 10, then **And** how many more.

![Everyday Checking with three charges under Pending at the bank: MAPLE GROCER -$12.00, No payee -$8.25 and RIVERSIDE DELI -$4.50, ending Not in your balance until they post.](../images/sync-your-bank-and-check-balances--pending.png)

## The line from your bank

Each linked account on **Accounts** has one line about its bank, under
_"Checked with your bank today at"_. It's the first of these that applies:

| It says | What to do |
|---|---|
| _"Harbor Credit Union hasn't sent anything new since Aug 18, 2026. You may need to sign in again at SimpleFIN Bridge."_ | Sign in again on SimpleFIN Bridge's website. |
| **2 new transactions from your bank** | Select it to see them. [See only what's new](#see-only-whats-new). |
| _"4 bank rows from before Aug 1, 2026 were left out because you'd recorded up to then."_ | Nothing, unless you want those rows. Then select **Change Sync from**. |
| _"3 charges pending at the bank. They'll show up here once they post."_ | Nothing. |

The bank's name, the numbers and the dates are yours.

![Accounts with a line under each linked account: 2 new transactions from your bank under Everyday Checking, Harbor Credit Union hasn't sent anything new since Aug 18, 2026 under Emergency Fund, and 4 bank rows left out with Change Sync from under Travel Card.](../images/sync-your-bank-and-check-balances--status.png)

**"Filed under" a date.** Under the new transactions you may see, for example,
_"Filed under Aug 14, 2026 to Aug 16, 2026, the dates the bank gave them."_ The bank dated them
earlier than today, so in **Transactions** they sit on those days, below newer rows.

**Change Sync from** opens **Banks**. Select **Link accounts** to pick an earlier date. See
[Link your bank accounts](link-your-bank-accounts.md).

![The Travel Card page: 4 bank rows from before Aug 1, 2026 were left out, Change Sync from, and its charges under Pending at the bank.](../images/sync-your-bank-and-check-balances--left-out.png)

The line about the bank going quiet is also under the account on **Banks**.

## Compare with the bank's balance

1. Go to **Accounts**.

   Linked accounts are under **Linked to your bank**. Its heading says when Nightjar Budget last
   checked, and each account shows that time beside its balance. If the bank's balance is from an
   earlier day, a line says _"Your bank's latest figure is from"_ that day. When the two balances
   agree, the account says **Matches your bank**. When they differ, a line says what your bank has,
   like _"Your bank says $2,510.15, which is $30.00 more."_

   To check now, select **Check now** in that heading. When it can't run yet, the reason is under it.

   An account that isn't linked is under **Kept by hand**. Record what happens in it by hand, or
   with **Import a statement**.

   ![Accounts showing Everyday Checking with the line Your bank says $2,510.15, which is $30.00 more. ringed.](../images/sync-your-bank-and-check-balances--difference.png)

2. Select that line, then **Use the bank's balance** under what it lists.

   The list says why the two differ. Read
   [When your bank and Nightjar Budget disagree](#when-your-bank-and-budget-owl-disagree).

   If charges are still pending at the bank, a warning comes first:
   _"3 charges are still pending at the bank. They'll arrive on their own once they post.
   Correcting now would count them twice."_ Select **Cancel** to wait for them, or
   **Correct anyway** to go on.

   ![The warning under the opened line: 3 charges are still pending at the bank, They'll arrive on their own once they post, Correcting now would count them twice, with Cancel and Correct anyway.](../images/sync-your-bank-and-check-balances--pending-warning.png)

3. Check the figures in the window that opens.

   It's the [Correct balance](correct-an-account-balance.md) window, already filled in with the
   bank's balance and date.

4. Select **Correct balance**.

   You see **Balance corrected.** and the difference disappears.

   ![The Correct the balance window filled in with 2510.15, showing a correction of $30.00, with Correct balance ringed.](../images/sync-your-bank-and-check-balances--correct.png)

Nightjar Budget **never** corrects a balance on its own. A difference can have a reason worth finding
first, such as a payment recorded twice or a row you skipped.

If the account has [unanswered questions](answer-bank-questions.md), you're asked to answer those
first, because the answers can change the difference.

## When your bank and Nightjar Budget disagree

The two can differ for a while, and usually for a simple reason: you entered something the bank
hasn't finished processing yet. Nightjar Budget only brings in transactions the bank has finished, so
until a charge posts, it's in your balance but not in the bank's.

1. Go to **Accounts**.

2. Select the line **Your bank says …** under the account.

   It opens a short list. Under a line like _"2 charges you have aren't at the bank yet."_ are the
   entries you made that no transaction from the bank matches yet, each with its amount. Below them you see
   either **That's the whole difference.** or how much of it they don't explain.

   ![The line opened under Everyday Checking: Lantern Cafe -$18.50 and Fuel Stop -$11.50 under 2 charges you have aren't at the bank yet, the words That's the whole difference, and Use the bank's balance.](../images/sync-your-bank-and-check-balances--gap.png)

   If the bank has charges pending, they're listed next, under **Pending at the bank**. A line
   says how much they explain, like **Pending charges explain -$24.75.** Then you see either
   **Together, these are the whole difference.** or how much is still unexplained.

   ![The line opened under Everyday Checking: Lantern Cafe and Fuel Stop not at the bank yet, three charges under Pending at the bank, Pending charges explain -$24.75, and Together, these are the whole difference.](../images/sync-your-bank-and-check-balances--gap-pending.png)

   Entries dated after the bank's balance date are listed under **Entered after** and that date.
   They aren't in either figure yet.

3. Select an entry to open it in **Transactions**, where you can edit or delete it as usual.

   Pending charges don't open. They aren't in Nightjar Budget yet.

What to do next:

- **The bank's pending charges explain it.** Nothing. They come in once the bank posts them.
  Correcting now would count them twice.
- **The whole difference is still pending.** Nothing. When the bank posts each one, Nightjar Budget
  asks whether it's [the same one](answer-bank-questions.md), even if the amount changed, like a
  tip, and the difference goes away.
- **An entry is a mistake or a duplicate.** Open it and delete it.
- **Part of it isn't explained.** Look for something missing, or answer any
  [questions](answer-bank-questions.md) first. If you're sure, use
  [Use the bank's balance](#compare-with-the-banks-balance).

Nothing here changes your balance on its own.

### On the phone

The same figures are under each linked account on **Accounts**, and on a card's page. Tap
**Your bank says …** to open the same list, and tap an entry to open it in
**Transactions**. **Use the bank's balance**, under the list, opens **Correct balance** filled in.
**Check now** is under **More**, then **Banks**, with the reason written below the
buttons when it's greyed out.

**Pending at the bank**, the line from your bank, and the warning before **Use the bank's
balance** are the same in the app. On **Transactions**, **New from your bank** is among the
filters at the top.

![The app's Accounts tab with Your bank says $3,650.00, which is $46.60 more. under Everyday Checking.](../images/sync-your-bank-and-check-balances--phone.png)

![The line opened in the app: Corner Diner not at the bank yet, These don't explain $4.00 of it, and one entry under Entered after Aug 20, 2026.](../images/sync-your-bank-and-check-balances--phone-gap.png)

![The opened line in the app: two charges under Pending at the bank, Pending charges explain $4.00, and the warning 3 charges are still pending at the bank, with Cancel and Correct anyway.](../images/sync-your-bank-and-check-balances--phone-pending-warning.png)

![The app's Transactions tab with a New from your bank filter, and New beside Greenfield Market and a Transfer in.](../images/sync-your-bank-and-check-balances--phone-new.png)

## What the connection tells you

The label at the top of the card says how the connection is doing, and a sentence under it says
why when something is wrong.

| It says | What to do |
|---|---|
| **Working** | Nothing. |
| **Paused** | See [Pause, reconnect or disconnect](pause-reconnect-or-disconnect-your-bank.md). |
| **Can't reach the bank** | Read the sentence under it. |

The sentence under **Can't reach the bank** is one of these:

| It says | What to do |
|---|---|
| **Some accounts or rows could not be synced. The rest came in.** | Read the messages below it. |
| **SimpleFIN could not be reached or read. It will try again.** | Nothing. It tries again by itself. |
| **SimpleFIN asked for fewer requests. Syncing waits a day.** | Nothing. It waits a day. |
| **SimpleFIN refused access. Reconnect with a new setup token.** | [Reconnect](pause-reconnect-or-disconnect-your-bank.md#reconnect). |
| **The server is missing the key this was saved with. Restore that key.** | Ask whoever looks after the server to put the old key back. |

Under **SimpleFIN says:** are messages from SimpleFIN itself. They often ask you to sign in to
your bank again, which you do on SimpleFIN's website.

When the last try failed, a line under the state says why, starting **Last attempt failed:**. For
example, **"Last attempt failed: SimpleFIN says your subscription needs attention."** means you
sign in at SimpleFIN and check your subscription. What each reason means is in
[Link your bank accounts](link-your-bank-accounts.md#when-simplefin-doesnt-send-your-accounts).
The line goes away after the next check that works.

![A connection saying Last attempt failed: SimpleFIN says your subscription needs attention.](../images/sync-your-bank-and-check-balances--last-failure.png)

![The SimpleFIN Bridge card showing Can't reach the bank, a message from SimpleFIN and a row that could not be read.](../images/sync-your-bank-and-check-balances--problems.png)

## Accounts kept by hand

Under the bank's card, **Kept by hand** lists your accounts that no bank is linked to. Bank links
are optional: everything works by hand too.

- A checking account or a card offers **Import**, to bring in a
  [statement file](import-a-bank-statement.md).
- A savings or cash account offers **Update the balance**, which opens
  [Correct balance](correct-an-account-balance.md).

## If you're a Viewer

You can open **Banks** and see each connection, its label, its messages and its accounts, and the
accounts kept by hand. There are no buttons to check, link, import or change anything. On
**Accounts** you can open **Your bank says …** and read the list, but there's no
**Use the bank's balance**.

![Banks as a Viewer sees it, with no buttons.](../images/sync-your-bank-and-check-balances--viewer.png)

## Things that can go wrong

**"Couldn't reach your bank since" a date.**
Nightjar Budget hasn't heard from your bank since then. Go to **Banks**: the connection says what went
wrong, such as needing to reconnect, and you can try **Check now**. Figures from the bank stay as
they were until it's reached again.

**"Harbor Credit Union hasn't sent anything new since" a date.**
Nightjar Budget still checks, but nothing new has come from your bank through SimpleFIN since then.
Sign in at SimpleFIN Bridge, where your bank may ask you to sign in again. Then select
**Check now**.

**No Next check on Banks.**
The connection won't be checked on its own right now: it has no linked accounts, it's paused, it
needs reconnecting, or bank connections are switched off. The card says which.

**"1 bank row couldn't be read. Type it by hand."**
The bank sent something Nightjar Budget couldn't understand. Find the transaction on your bank's
statement, [type it in](record-a-transaction.md), then select **Dismiss**.

**"SimpleFIN no longer returns this account."**
Check the account at SimpleFIN. You may have closed it or removed it there.

**"The currency changed, so nothing from it was added."** or
**"Too many rows at once, so none were added."**
Nothing from that account was saved. Check it at SimpleFIN. If it keeps happening, add those
transactions [from a statement](import-a-bank-statement.md) instead.

**An account you archived has stopped syncing.**
Archived accounts don't sync. Bring it back, or
[unlink it](link-your-bank-accounts.md#change-or-remove-a-link).

## Related

- [Answer "Same one?" questions from your bank](answer-bank-questions.md)
- [Correct an account balance](correct-an-account-balance.md)
