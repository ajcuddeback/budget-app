# Sync your bank and check balances

Get the latest transactions from your bank, and see whether Budget Owl and your bank agree.

## Before you start

- At least one bank account is [linked](link-your-bank-accounts.md).
- To press **Sync now**, you are an **Owner** or a **Member**.

## How often it syncs

Budget Owl syncs on its own every 6 hours, and once right after links are saved. You don't need to
do anything. **Banks** shows when it last checked, like _"Checked with your bank today at 6:00
AM"_, and when it will check next, like _"Next check about 12:00 PM"_. Times are your own.

You can also sync by hand, about once every 15 minutes and 4 times in 24 hours for each
connection. Budget Owl limits how often it asks SimpleFIN, so SimpleFIN never switches your access
off for asking too much. A try that couldn't reach SimpleFIN at all doesn't count, and in the first
day after you connect there's extra room while you set things up.

If you reach the limit, you see **"Budget Owl asks SimpleFIN only so often, to keep your access
safe. Try again at"** and a time. If SimpleFIN itself asks for fewer requests, you see **"SimpleFIN
asked Budget Owl to slow down."** instead.

## Sync now

1. Select **More** in the menu across the top, then **Banks**.

2. Select **Sync now**.

   While it runs, the button reads **Syncing…**. When it finishes you see **Synced.** If something
   went wrong, the connection shows what.

   ![A connection marked Connected, showing when Budget Owl last checked with the bank and when it checks next, two linked accounts with their bank balances, and Sync now ringed.](../images/sync-your-bank-and-check-balances--card.png)

## When Sync now is greyed out

The line under the button says why. For example, **Sync now works up to 4 times a day, 15 minutes
apart. Next:** with a time means you've reached the limit. Wait until then. The automatic syncs
carry on as usual.

![Sync now greyed out, with a line giving the limit and the next time it can run.](../images/sync-your-bank-and-check-balances--held.png)

Other reasons are a connection that is [paused](pause-reconnect-or-disconnect-your-bank.md),
needs reconnecting, is missing its key, has no linked accounts, or is already syncing.

## What comes in

- Only transactions your bank has finished processing. **Pending ones aren't brought in.** They
  arrive at a later sync, once the bank posts them.
- Each one changes the account's balance, like an entry you typed.
- They have no category. [Give them one](give-a-transaction-a-category.md) as usual.
- Money moved between two linked accounts arrives as two rows.
  [Pair them into a transfer](pair-two-rows-into-a-transfer.md).
- A synced transaction you delete doesn't come back. If you want it again, type it in.

Go to **Transactions** to see them. Each one from the bank is marked **Synced**.

![The Transactions list with Synced beside the rows that came from the bank.](../images/sync-your-bank-and-check-balances--ledger.png)

**Recording a payment the bank already brought in?** Budget Owl offers the bank's transaction, so
you don't count it twice. See
[Record a payment your bank has already brought in](use-the-banks-row.md).

## Compare with the bank's balance

1. Go to **Accounts**.

   Linked accounts are under **Linked to your bank**. Its heading says when Budget Owl last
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
   [When your bank and Budget Owl disagree](#when-your-bank-and-budget-owl-disagree).

3. Check the figures in the window that opens.

   It's the [Correct balance](correct-an-account-balance.md) window, already filled in with the
   bank's balance and date.

4. Select **Correct balance**.

   You see **Balance corrected.** and the difference disappears.

   ![The Correct the balance window filled in with 2510.15, showing a correction of $30.00, with Correct balance ringed.](../images/sync-your-bank-and-check-balances--correct.png)

Budget Owl **never** corrects a balance on its own. A difference can have a reason worth finding
first, such as a payment recorded twice or a row you skipped.

If the account has [unanswered questions](answer-bank-questions.md), you're asked to answer those
first, because the answers can change the difference.

## When your bank and Budget Owl disagree

The two can differ for a while, and usually for a simple reason: you entered something the bank
hasn't finished processing yet. Budget Owl only brings in transactions the bank has finished, so
until a charge posts, it's in your balance but not in the bank's.

1. Go to **Accounts**.

2. Select the line **Your bank says …** under the account.

   It opens a short list. Under a line like _"2 charges you have aren't at the bank yet."_ are the
   entries you made that no transaction from the bank matches yet, each with its amount. Below them you see
   either **That's the whole difference.** or how much of it they don't explain.

   ![The line opened under Everyday Checking: Lantern Cafe -$18.50 and Fuel Stop -$11.50 under 2 charges you have aren't at the bank yet, the words That's the whole difference, and Use the bank's balance.](../images/sync-your-bank-and-check-balances--gap.png)

   Entries dated after the bank's balance date are listed under **Entered after** and that date.
   They aren't in either figure yet.

3. Select an entry to open it in **Transactions**, where you can edit or delete it as usual.

What to do next:

- **The whole difference is still pending.** Nothing. When the bank posts each one, Budget Owl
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
**Transactions**. **Use the bank's balance**, under the list, opens **Correct balance** filled in. **Sync now** is
under **More**, then **Bank connections**, with its limit written below the buttons.

![The app's Accounts tab with Your bank says $3,650.00, which is $46.60 more. under Everyday Checking.](../images/sync-your-bank-and-check-balances--phone.png)

![The line opened in the app: Corner Diner not at the bank yet, These don't explain $4.00 of it, and one entry under Entered after Aug 20, 2026.](../images/sync-your-bank-and-check-balances--phone-gap.png)

## What the connection tells you

| It says | What to do |
|---|---|
| **Connected** | Nothing. |
| **Some problems** | Some accounts or rows didn't come in. The rest did. Read what it says below. |
| **Bank service down** | SimpleFIN couldn't be reached. It tries again by itself. |
| **Too many requests** | SimpleFIN asked for fewer requests. Syncing waits a day. |
| **Needs reconnect** | [Reconnect](pause-reconnect-or-disconnect-your-bank.md#reconnect) with a new setup token. |
| **Paused** | See [Pause, reconnect or disconnect](pause-reconnect-or-disconnect-your-bank.md). |
| **Key missing** | Ask whoever looks after the server to put the old key back. Syncing then resumes. |

Under **SimpleFIN says:** are messages from SimpleFIN itself. They often ask you to sign in to
your bank again, which you do on SimpleFIN's website.

When the last try failed, a line under the state says why, starting **Last attempt failed:**. For
example, **"Last attempt failed: SimpleFIN says your subscription needs attention."** means you
sign in at SimpleFIN and check your subscription. What each reason means is in
[Link your bank accounts](link-your-bank-accounts.md#when-simplefin-doesnt-send-your-accounts).
The line goes away after the next sync that works.

![A connection saying Last attempt failed: SimpleFIN says your subscription needs attention.](../images/sync-your-bank-and-check-balances--last-failure.png)

![A connection marked Some problems, with a message from SimpleFIN asking to sign in again at the bank, and one bank row that couldn't be read.](../images/sync-your-bank-and-check-balances--problems.png)

## If you're a Viewer

You can open **Banks** and see each connection, its state, its messages and its balances. There
are no buttons to sync or change anything. On **Accounts** you can open
**Bank says … · Budget Owl says …** and read the list, but there's no **Use the bank's balance**.

![Bank connections as a Viewer sees it: the accounts and balances, with no buttons.](../images/sync-your-bank-and-check-balances--viewer.png)

## Things that can go wrong

**"Couldn't reach your bank since" a date.**
Budget Owl hasn't heard from your bank since then. Go to **Banks**: the connection says what went
wrong, such as needing to reconnect, and you can try **Sync now**. Figures from the bank stay as
they were until it's reached again.

**No "Next check about" line on Banks.**
The connection won't sync on its own right now: it has no linked accounts, it's paused, it needs
reconnecting, or bank connections are switched off. The connection says which.

**"1 bank row couldn't be read. Type it by hand."**
The bank sent something Budget Owl couldn't understand. Find the transaction on your bank's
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
