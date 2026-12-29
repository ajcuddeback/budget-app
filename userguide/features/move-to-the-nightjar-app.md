# Move to the Nightjar app on your phone

Budget Owl is now called **Nightjar Budget**, and on your phone it is a new app, called
**Nightjar** under its icon. Version 0.10.0 can't update the Budget Owl app you have: you install
Nightjar once, sign in, and then remove Budget Owl. Your household's money stays on your server,
and nothing on it changes.

## Before you start

- **Your server is upgraded to 0.10.0 or later.** If you run the server, upgrade it first. If
  someone else runs it, wait until they say it's done.
- You know your server's address and your password. Nightjar asks for them, as Budget Owl did the
  first time.

## Steps

### On Android

1. Open Obtainium.

   Obtainium may say an update is ready for Budget Owl. Leave it: it can't update Budget Owl, and
   if you try, Obtainium says *"Downloaded package ID does not match existing app ID"*. That is
   expected: Obtainium won't let one app turn into another.

2. Select **Add App**.

   You'll see a box for the app's source address.

3. Enter `https://github.com/ajcuddeback/budget-app` in **App Source URL**.

   **Use exactly this address**, the same one you used for Budget Owl. Take it from this page or
   from the person who runs your server, never from a message or a link someone sends you: an app
   from anywhere else could ask for your password.

4. Select **Add**.

   Obtainium finds the newest version and adds it beside Budget Owl, as a separate app.

5. Select **Install**.

   Android's install window opens. Select **Install** in it.

6. Open **Nightjar**.

   You'll see **Connect to your server**.

7. Connect to your server and sign in, as in
   [Connect to your server](use-nightjar-on-your-phone.md#connect-to-your-server).

   You'll see your household, as it is on the web.

8. Open **Budget Owl**.

9. Select **More**, then **Sign out**, and **Sign out** again in the window.

   You'll see the connect screen. This tells your server that Budget Owl on this phone is signed
   out, and stops its card reminders.

10. Uninstall Budget Owl: touch and hold its icon, then select **Uninstall**.

    Only the Nightjar icon is left.

11. In Obtainium, remove Budget Owl from the list.

    From now on, Obtainium updates Nightjar as it did Budget Owl.

The exact words differ a little between phone makers and versions of Obtainium.

### On iPhone

1. Ask the person who runs your server to put Nightjar on your phone.

   It arrives as a new app, beside Budget Owl.

2. Open **Nightjar**, connect to your server and sign in.

3. Open **Budget Owl**, select **More**, then **Sign out**, and **Sign out** again in the window.

4. Delete Budget Owl: touch and hold its icon, then select **Remove App**.

## What you'll see

Nightjar shows the same household, accounts, bills and budget as Budget Owl did, because they come
from your server. A few things were kept only on the phone, so they start fresh in Nightjar:

- Light or dark, under **Preferences**.
- The **Card reminders** switch under **Preferences**. Turn it on again if you want them.
- Notes you answered with **Leave it**, and bills you hid with **Not yet**, show again once.
- The account each kind of payment last came from.

## Things that can go wrong

**Obtainium says "Downloaded package ID does not match existing app ID".**
You selected **Update** beside Budget Owl. Nothing was installed. Add Nightjar as a new app, from
step 2.

**Obtainium says "App already added".**
Nightjar is already in Obtainium's list. Open it there and select **Install**.

**Card reminders arrive twice.**
Budget Owl is still signed in on this phone. Sign out of it, as in step 9, or uninstall it.

**You uninstalled Budget Owl before signing out.**
Your server still lists it as signed in. On the web, sign the old entry out from **Devices** (see
[See where you are signed in, and sign a device out](your-devices.md)). Both apps may show the
same name there, such as *Phone · Android*: the Budget Owl one is the entry with the earlier
sign-in date.

**Nightjar says "Update the older one" when you connect.**
Your server hasn't been upgraded yet. Keep using Budget Owl until it is, then start again from
step 6 on Android, or step 2 on iPhone.

## Related

- [Use the app on your phone](use-nightjar-on-your-phone.md)
- [See where you are signed in, and sign a device out](your-devices.md)
