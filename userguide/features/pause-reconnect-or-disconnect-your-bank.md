# Pause, reconnect or disconnect your bank

Get a paused connection working again, swap in a new setup token, or remove your bank altogether.

## Before you start

- You are an **Owner**.

## When a connection says Paused

A paused connection doesn't sync. There are two reasons, and the line under its name says which.

### After your server was restored from a backup

Every connection pauses, so an old one doesn't start fetching again without you knowing.

1. Select **Settings** in the menu on the left, then **Banks**.

2. Select **Resume**.

   ![A connection marked Paused after a restore, with Resume ringed and Check now greyed out.](../images/pause-reconnect-or-disconnect-your-bank--restored.png)

3. Read the warning.

   Transactions you deleted or skipped after that backup was made **can come back**. A bank you
   disconnected after the backup is back too.

4. Select **Resume** again.

   You see **Resumed.** and **Check now** works again.

   ![A window asking Resume syncing?, warning that deleted or skipped rows can come back and removed connections return too.](../images/pause-reconnect-or-disconnect-your-bank--resume.png)

If a connection came back that you don't want, [disconnect it](#disconnect) instead.

### The person who connected it is no longer an owner

A connection belongs to the owner who made it. If that person leaves the household, stops being an
owner or has their account switched off, it pauses. Giving them the role back doesn't unpause it.
Another owner can reconnect it with their own SimpleFIN account, or disconnect it.

![A connection marked Paused, saying its owner is no longer an owner, with Reconnect and Disconnect and no Resume.](../images/pause-reconnect-or-disconnect-your-bank--owner-gone.png)

## Reconnect

Do this when the connection says **Needs reconnect**, or when you want to take over someone's
connection.

1. Select **Settings** in the menu on the left, then **Banks**.

2. Select **Reconnect**.

3. If someone else made the connection, read **Replace their connection?**, then select
   **Reconnect**.

   Their SimpleFIN connection is replaced with yours.

   ![A window asking Replace their connection?, saying this replaces their SimpleFIN connection with yours.](../images/pause-reconnect-or-disconnect-your-bank--takeover.png)

4. Paste a new setup token from SimpleFIN into **SimpleFIN setup token**.

5. Select **Reconnect** under the field.

   You see **Reconnected.** Links to accounts the new token also has are kept. A link to an account
   it doesn't have says **SimpleFIN no longer returns this account.**

   ![The setup token field open under the connection, filled with dots, with Reconnect and Cancel.](../images/pause-reconnect-or-disconnect-your-bank--reconnect.png)

The first time you connect or reconnect, you're asked to read the notice and tick
**I understand**. Until you have, **Reconnect** is greyed out.

## Disconnect

1. Select **Settings** in the menu on the left, then **Banks**.

2. Select **Disconnect**.

3. Read the window.

4. Select **Disconnect**.

   You see **Disconnected.** Your transactions stay. The links and any unanswered questions are
   removed.

   ![A window asking Disconnect this bank?, saying transactions stay, links and questions go, and to disable the token at SimpleFIN.](../images/pause-reconnect-or-disconnect-your-bank--disconnect.png)

5. On SimpleFIN's website, disable the token too.

   That is the sure way to end Budget Owl's access. An old backup restored later could otherwise
   bring the connection back, paused.

## Deleting a linked account

You can't delete an account while it's linked to the bank. You see
**Unlink it from the bank first, in Bank connections.** with a link to get there. Choose
[Don't sync](link-your-bank-accounts.md#change-or-remove-a-link) for it, select **Save links**,
then [delete the account](archive-or-delete-an-account.md).

## If you think your setup token or server has been exposed

Disable the token at SimpleFIN first. Then reconnect with a new one, and ask whoever looks after
the server to [change the connections key](../installing.md#change-the-bank-connections-key).

## Related

- [Sync your bank and check balances](sync-your-bank-and-check-balances.md)
- [Connect your bank](connect-your-bank.md)
