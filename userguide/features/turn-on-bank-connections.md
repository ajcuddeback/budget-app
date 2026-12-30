# Turn on bank connections

Bank connections let a household owner link their bank through SimpleFIN, so transactions arrive
without anyone typing them. They're off on every new server, and stay off until you turn them on
in **Admin**. Nothing needs adding to your server's settings file: the server makes and keeps the
key that locks each bank connection away.

The steps below are for the web app. In the mobile app, open **More**, then **Admin**, and tap
**Optional features** to open the list: the **Bank connections** section is the same.

![The Bank connections section of Admin in the app, switched off, with what the server would ask and a Turn on bank connections button.](../images/turn-on-bank-connections--phone.png)

## Before you start

This is for whoever runs your Nightjar Budget server: you need to be its **administrator**, the one
account with an **Admin** tab in **Settings**. See
[See who can sign in to your server](see-who-can-sign-in.md).

Your server needs to be able to reach SimpleFIN on its own, without a proxy. Nothing else does:
the web page and the phone app never contact SimpleFIN.

## What your server does

Read this before you turn it on. The **Bank connections** section in **Admin** says it in full:

- Each household owner links their own SimpleFIN account, on the **Banks** page.
- Your server then asks SimpleFIN for balances and transactions every six hours, and when
  someone selects **Check now**.
- Access is read-only. SimpleFIN sees your server's internet address; your budget stays on your
  server.

The key that locks each bank connection away is kept by your server, and no backup includes it.
**System health** says where it comes from.

## Steps

1. Select **Settings** in the menu on the left, then select the **Admin** tab.

   Admin opens.

2. Select **Optional features**.

   The list opens. Its heading says how many optional features are on, for example
   **Optional features (all off)**.

3. Find **Bank connections**.

   It reads _"Off. This server asks no bank for anything."_

   ![The Bank connections part of Admin, switched off, saying who links a bank and what the server then asks SimpleFIN.](../images/turn-on-bank-connections--off.png)

4. Select **Turn on bank connections**.

   You'll see _"Bank connections are on. Owners link banks on the Banks page."_ The section now
   reads _"On. Owners can link their household's bank accounts."_

   ![Bank connections switched on, with the confirmation and a button to turn them off again.](../images/turn-on-bank-connections--on.png)

## What you'll see

Owners can now [connect your bank](connect-your-bank.md) on the **Banks** tab of **Settings**.
**Banks** is listed there only once bank connections are on, or after your household has used
them. If it is reached while they're off, it says _"Bank connections are off until you turn them
on in Admin."_

**System health** lists the sync as **Bank sync**. It reads **Off** while bank connections are
off. Under **Server**, **Connections key** says where the key comes from: **Kept by this server**,
or **From the server's settings file** if your server had one there before. See
[Check your server's health](check-your-servers-health.md).

## Turn them off

Select **Turn off bank connections** in the same place. Your server stops asking SimpleFIN
straight away: no linking, no **Check now**, and no check every six hours. Connections, links and
the transactions already brought in stay. When you turn bank connections on again, they carry on
without anyone reconnecting.

## Things that can go wrong

**There's no button, and it says "Can't be turned on: this server couldn't make its key."**
Your server couldn't make or read its key. Its log says why, in a line that starts _"Bank
connections and notifications are unavailable"_. Read it with:

```bash
docker compose logs api | grep "are unavailable"
```

Usually the folder the key lives in can be changed by other users, or isn't there. Fix what the
line says, then run `docker compose up -d`. Reminders on your phone need the same key, so they
can't be turned on either until this is fixed.

![Bank connections in Admin with no button, saying the server couldn't make its key and that its log says why.](../images/turn-on-bank-connections--no-key.png)

**You moved Nightjar Budget to a new machine, and every connection says the key is missing.**
The key isn't in your backups, on purpose, so a restored server makes a new one. Either
[reconnect each bank](pause-reconnect-or-disconnect-your-bank.md#reconnect), or put the old key in
the new machine's settings file. See
[Keep a copy of the key](../installing.md#keep-a-copy-of-the-bank-connections-key).

## Related

- [Connect your bank](connect-your-bank.md)
- [Get reminders on your phone](get-reminders-on-your-phone.md)
- [Check your server's health](check-your-servers-health.md)
