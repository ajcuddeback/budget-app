# Link your bank accounts

Choose what happens to each account at your bank: bring it into an account you already have, make
a new one, track a brokerage as an investment or a loan as a debt, or leave it out.

## Before you start

- You are an **Owner**.
- You have [connected your bank](connect-your-bank.md).

## Steps

1. Select **Settings** in the menu on the left, then **Banks**.

2. Select **Link more accounts** under the accounts on your SimpleFIN Bridge card.

   Right after you connect, you're already there. You see one box for each account SimpleFIN
   found, with its balance at the bank. Each box has one list, **Use it as**, and every one starts
   on **Don't sync**. A line above the boxes
   says what to do about [savings vaults](#checking-savings-and-vaults).

   ![Link accounts showing a checking account with Use it as set to Don't sync. Underneath it says Looks like Everyday Checking.](../images/link-your-bank-accounts--list.png)

3. For each account, choose one of these in **Use it as**. What to fill in appears under it.

### An existing account

Use this for an account you already keep in Nightjar Budget. It stops you ending up with two copies.

4. In **Use it as**, choose **An existing account**.

5. Pick yours in **Account**.

   Only accounts in the same currency are offered. An account can be linked to one bank account
   only, and archived accounts aren't offered.

6. Check the **Sync from** date.

   Anything dated before it is ignored. It starts at the day after your newest entry in that
   account, so what you typed isn't brought in a second time. For an empty account, it starts
   today.

   ![The checking account linked to Everyday Checking, with Sync from set to the day after the newest entry.](../images/link-your-bank-accounts--existing.png)

   You can move the date earlier. Older transactions can then come in, and you're warned that
   **the opening balance may need changing**, because your opening balance may already include
   them. Ones that look like something you typed are [asked about](answer-bank-questions.md)
   first. SimpleFIN only keeps a limited stretch of history, so a very old date may bring in
   nothing more.

   ![Sync from moved to July 1, with the line Older rows can come in. The opening balance may need changing.](../images/link-your-bank-accounts--earlier.png)

### A new account

Use this for a bank account that isn't in Nightjar Budget yet.

7. In **Use it as**, choose **A new account**.

   **Name** and **Opening balance** are filled in from the bank. Pick a **Type** yourself, for
   example Savings. Nightjar Budget doesn't guess whether it is checking or savings.

   The **Opening balance** is the bank's balance on the date shown under it. Only transactions
   after that are brought in, so nothing is counted twice.

   You type the amount without a minus. Beside it, **Money in it** or **Below zero (overdrawn)** is already
   chosen to match the bank. For a **Credit card** the box is called **Owed when you started**,
   and the choice is **I owe this** or **Card owes me**. A card the bank shows as owing starts on
   **I owe this**.

   ![A new account form for Holiday Savings with Name, Type set to Savings, Last four digits, and Opening balance 800.00 with Money in it chosen beside it.](../images/link-your-bank-accounts--create.png)

### An investment

Use this for a brokerage or retirement account. Its transactions don't come in. Instead, each sync
records the bank's balance as what the investment is worth. That's a value, not money moving, so
none of your accounts changes.

1. In **Use it as**, choose **An investment**.

   An **Investment** list appears, with the note _"No transactions sync. Each sync records the
   bank's balance as its value."_

2. In **Investment**, choose the investment you already keep, like **Retirement brokerage**. Or
   choose **A new investment** and type its name in **Investment name**.

   ![Brokerage (2231) with Use it as set to An investment, Retirement brokerage chosen, and the note that no transactions sync.](../images/link-your-bank-accounts--invest.png)

After you save, the connection lists it with its other accounts, as **Retirement brokerage**
with **Linked · value only**: the bank sends its value, and no transactions sync. If your bank also
sent what the account holds, those holdings show on the investment's **Holdings** page. See
[Track your investments](track-your-investments.md).

![Retirement brokerage among the connection's accounts: Linked · value only, a Linked chip, and a Stop tracking button.](../images/link-your-bank-accounts--invested.png)

To stop, select **Stop tracking** beside it. The values already recorded stay, and you can type
the value yourself from then on.

In the app on your phone, the choice is the same.

![A brokerage in the app with Use it as set to An investment, A new investment chosen, and its name.](../images/link-your-bank-accounts--phone-invest.png)

### A loan

Use this for a personal loan, car loan or mortgage at your bank. No transactions come in. Each sync
changes the debt's balance to what the bank says you owe. See
[Track a loan from your bank](track-a-loan-from-your-bank.md).

### Don't sync

Leave **Use it as** on **Don't sync** for anything you don't want here. An account in a currency
Nightjar Budget doesn't hold has no list: it only says so, and is left out.

## Save

8. Select **Save links**.

   Nightjar Budget syncs for the first time, then goes back to **Bank connections** and shows **Saved.**

   ![The end of Link accounts: a points account saying Nightjar Budget doesn't hold this currency, and Save links ringed.](../images/link-your-bank-accounts--nocurrency.png)

## On the phone

Open **More**, then **Banks**, then tap **Link more accounts**. **Use it as** and **Sync
from** are the same, and **Save links** is at the bottom. If a choice stops an account syncing,
the app asks **Don't sync these accounts?** first. Tap **Don't sync** to go ahead.

![Link accounts in the app: Use it as set to An existing account, Everyday Checking with a Sync from date, and another set to A new account.](../images/link-your-bank-accounts--phone.png)

## Checking, savings and vaults

Checking and savings are separate accounts at SimpleFIN, so you link each one on its own.

Some banks let you split savings into "vaults" or "buckets", as Riverbank does. Your bank may report
only one savings account. If the vaults aren't listed, link the savings account **once**, and make
a [goal](save-towards-a-goal.md) for each vault. The goals keep track of what each pot is for.

## Change or remove a link

Go back to **Banks**, then **Link more accounts**. Change **Use it as** and select **Save links**. Only the
boxes you changed are affected.

- To stop syncing an account, set **Use it as** to **Don't sync**. The transactions already brought in stay.
  Unanswered questions for that account are dropped.

  ![A linked account set to Don't sync, saying Synced transactions stay. Open questions are dropped.](../images/link-your-bank-accounts--unlink.png)

- To move a link to a different account you already have, pick it in **Account**. Tick
  **Move rows already synced from this bank account into** (the account you picked) if you want the
  transactions already brought in to move too. This is offered only when moving into an existing
  account, not a new one. Without the tick, they stay where they are, and they aren't fetched
  again.

  ![The link changed to Joint Checking, with Move rows already synced from this bank account into Joint Checking ticked.](../images/link-your-bank-accounts--move.png)

### An account that was opened from the bank

An account made with **A new account** started from the bank's balance on one day. That
balance already includes everything before it. So when you link to such an account:

- you see **Opened with the bank's balance on** that date
- **Sync from** can't be earlier than that date
- you can't move transactions already synced into it

![Holiday Savings linked to Rainy Day Savings, with the note Opened with the bank's balance on Aug 1, 2026, so earlier rows are already counted. There is no tick box for moving rows.](../images/link-your-bank-accounts--opened.png)

### Rows that stayed where they were

Some transactions can't be moved. After saving, you see them listed, each with the reason:

- **Already reconciled**
- **Part of a transfer**
- **Linked to something in your plan**, such as a bill or a goal
- **In a different currency**

The new link is saved. Fix these rows by hand in [Transactions](record-a-transaction.md). Make a
note of them before you leave the screen.

![A list titled Some rows stayed where they were, with a hardware store row marked Already reconciled and a transfer row marked Part of a transfer.](../images/link-your-bank-accounts--notmoved.png)

## Things that can go wrong

**"Finish the highlighted fields."**
A box is missing something, usually **Account** or **Type**.

**"The list of bank accounts is out of date."**
You left the screen open for more than half an hour. Select **Load the list again** and make your
choices again.

**"No free account in this currency."**
Every matching account is already linked or chosen. Choose **A new account** instead.

**An account you expected isn't listed.**
Check that it is added to your SimpleFIN account, then select **Refresh** beside **From SimpleFIN
at** and the time. Opening **Link accounts** again within 15 minutes shows the same list without
asking SimpleFIN. **Refresh** asks again, and these requests
[have a daily limit](sync-your-bank-and-check-balances.md#how-often-it-syncs).

### When SimpleFIN doesn't send your accounts

**"No accounts from SimpleFIN yet."**
Your SimpleFIN account has no bank connected yet, or none it can read right now. Sign in at
SimpleFIN, choose **Financial Institutions**, then **New connection**, and connect your bank there.
Then open **Link accounts** again. If SimpleFIN says something about it, its words show under the
line, starting **SimpleFIN says:**.

![Link accounts saying No accounts from SimpleFIN yet, with SimpleFIN's own message under it.](../images/link-your-bank-accounts--empty.png)

**"Nightjar couldn't read SimpleFIN's answer."**
SimpleFIN answered, but not with your accounts. The most likely reason is the same: no bank is
connected at SimpleFIN yet. Connect one, then select **Try again**. If it keeps happening, whoever
looks after your server can find the reason in the server's log.

![Link accounts saying Nightjar couldn't read SimpleFIN's answer, with a Try again button.](../images/link-your-bank-accounts--unreadable.png)

The other messages say what SimpleFIN did, and what to do:

| It says | What to do |
|---|---|
| **"SimpleFIN refused this connection."** | Make a new setup token at SimpleFIN and [reconnect](pause-reconnect-or-disconnect-your-bank.md#reconnect). |
| **"SimpleFIN says your subscription needs attention."** | Sign in at SimpleFIN and check your subscription. Then select **Try again**. |
| **"SimpleFIN sent Nightjar elsewhere."** | Make a new setup token at beta-bridge.simplefin.org and [reconnect](pause-reconnect-or-disconnect-your-bank.md#reconnect). |
| **"SimpleFIN answered with an error."** | A problem at SimpleFIN. Try again later. |
| **"SimpleFIN could not be reached."** | SimpleFIN didn't answer, or your server can't reach the internet. Try again later. |
| **"Nightjar asks SimpleFIN only so often…"** | Wait until the time it shows. See [how often it syncs](sync-your-bank-and-check-balances.md#how-often-it-syncs). |

## Related

- [Track your investments](track-your-investments.md)
- [Sync your bank and check balances](sync-your-bank-and-check-balances.md)
- [Answer "Same one?" questions from your bank](answer-bank-questions.md)
