# Use Nightjar Budget on your phone

The Nightjar Budget app for Android and iPhone shows the same household and the same figures as the
web. Record a coffee at the till, do Sunday's check-in on the sofa, and read your balances on a
train with no signal. The app talks to your household's own server and to nothing else.

## Before you start

- **Your server's address.** It starts with `https://` — ask the person who runs your household's
  server. If theirs starts with `http://`, the app won't connect to it until they follow
  [Give your server an HTTPS address](../give-your-server-an-https-address.md).
- **An account on that server, or an invitation link** from someone in your household.
- **The app.** Nightjar Budget isn't in the Google Play Store or the App Store. On Android you install
  it with a free app called Obtainium; on iPhone, the person who runs your server puts it on your
  phone. The next section says how.

## Get the app

### On Android

You install Nightjar Budget with **Obtainium**, a free app that installs other apps straight from where
their makers publish them, and keeps them up to date. Each new version of Nightjar is published
on its GitHub page, and Obtainium fetches it from there. Installing an app from outside the Play
Store is called sideloading, and Android lets you do it once you allow it.

#### Install Obtainium

1. On your phone, open `https://obtainium.imranr.dev` in your browser.

   You'll see Obtainium's page, with a link to download it.

2. Download the Android version.

   You get a file whose name ends in `.apk`.

3. Open the file, from the download notice or from **Files** › **Downloads**.

   Android may say your phone isn't allowed to install unknown apps from this source.

4. Select **Settings** in that message.

5. Turn on **Allow from this source**.

6. Go back.

   You'll see Obtainium's install screen.

7. Select **Install**.

   Android may warn you that it doesn't know who made the app. That's expected for an app that
   didn't come from the Play Store. When it finishes, you'll see that the app is installed.

#### Add Nightjar Budget to Obtainium

1. Open Obtainium.

2. Select **Add App**.

   You'll see a box for the app's source address.

3. Enter `https://github.com/ajcuddeback/budget-app` in **App Source URL**.

   **Use exactly this address.** A Nightjar Budget from anywhere else could be anything, and this app
   will hold your household's finances.

4. Select **Add**.

   Obtainium finds the newest version of Nightjar Budget and shows it.

5. Select **Install**.

   The first time, Android asks you to let Obtainium install apps. Select **Settings**, turn on
   **Allow from this source**, and go back. Then select **Install** in Android's window.

6. Open Nightjar.

   You'll see **Connect to your server**.

The exact words differ a little between phone makers and versions of Obtainium. When you're done,
you can turn **Allow from this source** off again for your browser, but leave it on for Obtainium:
it needs it to install updates. Search your phone's **Settings** for **Install unknown apps**.

#### Updates

**At 0.10.0 the app became Nightjar, a new app.** Budget Owl can't update to it: install Nightjar
once, as in [Move to the Nightjar app on your phone](move-to-the-nightjar-app.md). After that,
updates work as below.

Obtainium checks for a new version of Nightjar Budget now and then, and tells you when one is ready.
Open Obtainium and select **Update** beside Nightjar. You stay signed in.

**The server is upgraded before the app.** A new version of the app may need what only the new
server has. If you run the server, upgrade it first, then update the app. If someone else runs it,
wait until they say it's upgraded. If Obtainium is set to install updates on its own, turn that off
for Nightjar Budget, so the order is yours to choose.

To see which version you have, select **More**, then **About**. If you look after the server, it
shows the server's version there too.

#### Moving to Obtainium from an older Nightjar Budget (once)

If Nightjar Budget is already on your phone from a file someone gave you (any version before 0.5.0),
Obtainium can't update it: Android only accepts an update made by the same maker's key, and those
older files were each made with a different one. Move over once:

1. In Nightjar Budget, select **More**, then **Sign out**, and **Sign out** again in the window.

   You'll see the connect screen. This tells your server this phone is signed out.

2. Uninstall Nightjar Budget: touch and hold its icon, then select **Uninstall**.

   Android erases what the app kept on this phone. Your household's data stays on the server, and
   nothing on it changes.

3. Install it with Obtainium, as in [Add Nightjar Budget to Obtainium](#add-budget-owl-to-obtainium).

4. Connect to your server and sign in again, as in [Connect to your server](#connect-to-your-server).

If you uninstalled before signing out, sign the old entry out from **Devices** on the web (see
[See where you are signed in, and sign a device out](your-devices.md)). You only do this once:
every version from 0.5.0 on updates the one before it.

### On iPhone

You can't install it yourself yet. The person who runs your server has to build it on a Mac and put
it on your iPhone with a cable, using
[the steps for them at the end of this page](#for-the-person-who-runs-the-server-build-the-app).
**If nobody in your household has a Mac, Nightjar Budget isn't available on iPhone for now.** Use the web
app in Safari instead: open your server's address, and it fits a phone screen.

Two things to know about an iPhone app built this way:

- **The first time you open it**, your iPhone may say the developer isn't trusted. Go to
  **Settings › General › VPN & Device Management**, select the Apple ID listed under **Developer
  App**, and select **Trust**.
- **It stops opening after seven days** when it was built with a free Apple account. That's Apple's
  limit, not Nightjar's. Ask the person who runs your server to install it again from their Mac.
  What the app keeps on your phone is still there when it does.

## Connect to your server

1. Open Nightjar.

   You'll see **Connect to your server**.

   ![The Connect to your server screen, with an empty Server address box and a Connect button.](../images/use-nightjar-on-your-phone--connect.png)

2. Enter your server's address in **Server address**.

   It's the address you open Nightjar Budget at in a browser, like `https://owl.example.test`. If you
   leave out `https://`, the app adds it. Type only the server's name: nothing after it, such as
   `/api`.

3. Select **Connect**.

   Before it sends anything, the app checks that the address answers over HTTPS with a certificate
   your phone trusts, and that it's a Nightjar Budget server this app can work with. If all of that is
   right, you'll see **Connected to** and your server's name.

   ![Connected to owl.example.test, offering Sign in with my account, I have an invitation link and Use a different server.](../images/use-nightjar-on-your-phone--choices.png)

4. Choose what you're here to do:

   - **Sign in with my account** if you already have an account on this server.
   - **I have an invitation link** if someone in your household sent you one.
   - **Use a different server** if you typed the wrong address.

   On a brand-new server where nobody has an account yet, you'll see **Set up a new server**
   instead of **Sign in with my account**. That's for the person who runs the server: the first
   account made becomes its owner.

### Sign in

1. Select **Sign in with my account**.

   You'll see **Sign in**, with **Signing in to** and your server's name under it.

   ![The Sign in screen for owl.example.test, with Email address, Password and Name for this phone, set to Phone · Android.](../images/use-nightjar-on-your-phone--sign-in.png)

2. Enter your email address in **Email address**.

3. Enter your password in **Password**.

4. Check **Name for this phone**.

   It starts as **Phone · Android** on Android. It's how this phone appears on your list of
   devices, so give it a name you'll recognise, like `Sam's phone`.

5. Select **Sign in**.

   You'll see **Home**, with a bar of five along the bottom.

The app signs in with an email address and a password only. If your server has turned that off in
favour of its own login provider, the app says so, and you sign in on the web instead.

### Join with an invitation link

1. Select **I have an invitation link**.

   You'll see **Join a household**, with a box for the link.

2. Paste the link into **Invitation link**.

3. Select **Connect**.

   You'll see **Before you join: who can see your finances**. Read it: the person who runs the
   server can see everything you record, and so can everyone else in the household.

   ![Join a household: who can see your finances, then Your name, Choose a password and Accept and join.](../images/use-nightjar-on-your-phone--join.png)

4. If you're new, enter **Your name** and a password in **Choose a password**.

   If you already have an account on this server, leave both empty, and you'll be added with that
   account.

5. Select **Accept and join**.

   You'll see **You have joined** and **Welcome to** with your household's name.

6. Select **Sign in**, and sign in as above.

## "Trusted through a certificate authority installed on this phone"

You'll see this on Android, and only if your server uses its own certificate authority: a
certificate maker the person who runs it set up themselves, and installed on your phone. It appears
on the connect screen and under **Server** in **More**, with the authority's name and the
start of its fingerprint.

![Connected to owl.example.test, trusted through a certificate authority installed on this phone: Rivera Household CA, C1:C1:C1:C1.](../images/use-nightjar-on-your-phone--trusted-through.png)

**The app remembers that one authority for this server.** From then on, it trusts your server
through it and through no other authority installed on your phone. If an employer's or a school's
authority is also on your phone, the app won't let it vouch for your household's server.

**On iPhone you won't see this note.** The app trusts your server whenever your iPhone does, through
any authority you've turned on full trust for, and it doesn't remember one in particular. If your
iPhone is managed by an employer or a school, ask the person who runs your server before you sign
in on it.

**Check the name is one you expect.** Ask the person who runs your server what theirs is called. If
you don't recognise it, don't sign in: something between your phone and your server may be able to
read the connection. Select **Use a different server**, which makes the app forget it, and talk to
the person who runs your server before you connect again.

If your server has a certificate every phone already trusts, you won't see this note at all. That's
normal.

### "…no longer installed on this phone"

On Android, this means the authority your server was trusted through has been removed from your
phone's settings. Until
it's back, the app can't reach your server, and the note says so.

![The certificate authority this server was trusted through is no longer installed on this phone, and connections will fail until it is.](../images/use-nightjar-on-your-phone--authority-missing.png)

- **If it was removed by mistake**, install it again:
  [Use your own certificate authority](../give-your-server-an-https-address.md#3-use-your-own-certificate-authority)
  has the steps for each phone. Then switch back to Nightjar Budget.
- **If your server now has a different kind of certificate**, select **Use a different server**
  (or **Change server** in **More**) and connect again. This signs you out and erases what
  the app keeps on this phone. Your household's data stays on the server.

## Use it without a signal

**You can still read what the app last fetched.** Open it with no signal, and your transactions,
accounts and bills are there as they were the last time the app reached your server. When that copy
is out of date, the screen says how old it is.

![Transactions with the note Last updated 2 hours ago — you're offline, above the list.](../images/use-nightjar-on-your-phone--offline-stale.png)

You'll see **— you're offline** when your phone has no connection, or **— the server didn't
answer** when it has one but your server isn't responding. If the app has never fetched a screen
before, it says **You're offline, and this phone has no saved copy of this yet.**

**Changes need a connection.** Without one, buttons that would change something are greyed out, and
the screen says **You're offline — this needs a connection**. Nothing is saved up to send later, so
a change can never land on top of something your partner changed in the meantime.

![Your preferences with Save greyed out and the note You're offline — this needs a connection.](../images/use-nightjar-on-your-phone--offline-write.png)

When you have a signal again, pull the screen down to refresh it.

Now and then you might see **Changes are off until the server confirms a compatible version. Refresh to check.** The app reached your server but hasn't yet confirmed it can
work with it, so it shows you your figures but changes nothing. Pull the screen down to refresh.
If the message stays, tell the person who runs your server.

## Sign out, and sign out a lost phone

**Signing out erases everything Nightjar Budget keeps on this phone.** Your household's data stays on
the server. The app remembers only your server's address, so signing back in is quick.

1. Select **More** in the bar along the bottom.

2. Scroll to the bottom.

   You'll see **Server**, with your server's name and **Change server**, then **Sign out**.

   ![The bottom of More: the server, the certificate authority it is trusted through, Change server, and Sign out.](../images/use-nightjar-on-your-phone--more-server.png)

3. Select **Sign out**.

   A window asks **Sign out?** and says that everything Nightjar Budget keeps on this phone is erased.

4. Select **Sign out** in the window.

   You'll see the connect screen, with your server's name already there.

**Change server** does the same and also forgets the server's address. Use it when your household's
server moves to a new address.

### See where you are signed in

Select **More**, then **Devices** under **Settings**. Every browser and phone where you're signed in is listed, and
this one is marked **This phone**.

![The Devices screen, with the row Phone · Android marked This phone and a Sign out here button.](../images/use-nightjar-on-your-phone--devices.png)

**Sign out here** signs this phone out and erases what the app keeps on it. **Sign out** on any
other row signs that device out straight away.

If you are an **Owner** of the household, scroll down to **Household devices**. Everyone else in
the household is listed by name, with their role and the devices they are signed in on. **Sign out**
on one of their rows signs that device out straight away, without asking first. They can still sign
in again with their password.

![Household devices, as an owner sees them: Alan, a Viewer, with a phone and a browser, each with a Sign out button.](../images/use-nightjar-on-your-phone--household-devices.png)

### If you lose your phone

1. Sign in to Nightjar Budget on the web, from any browser.

2. Select your name at the bottom of the menu on the left, then **Devices**. In a narrow window,
   select **More** in the bar along the bottom, then **Devices**.

3. Find your phone by its name: the **Name for this phone** you gave it when you signed in.

4. Select **Sign out** on its row.

   It stops working straight away. The next time it reaches your server, the app erases everything
   it keeps on the phone and goes back to the sign-in screen.

**If the lost phone is offline, the copy on it stays until it next connects.** That copy is
encrypted, and nobody can read it without unlocking the phone. Someone who can unlock it can
read it, as they could read an open browser.

If you can't get to a browser, ask an owner of your household: they can sign your phone out from
**Household devices**.

Full steps for the web: [See where you are signed in, and sign a device out](your-devices.md).

## What stays private

- **The app talks only to your household's server.** You don't need an account with us, and it sends
  nothing anywhere else: no usage tracking, no crash reports.
- **Obtainium talks to GitHub, not to your server.** To find new versions it asks GitHub, which
  sees your phone's internet address and nothing about your household.
- **What it keeps on your phone is encrypted, and isn't copied into your phone's backups.**
- **It hides your figures in the app switcher.** When you leave the app, it covers its screen with a
  plain page that says **Nightjar Budget**, so the list of open apps doesn't show your balances. Your own
  screenshots still work.
- **Lock your phone.** The app has no lock of its own yet, so anyone holding your unlocked phone can
  open it.

## Where the phone differs from the web

Most of Nightjar Budget works the same way on your phone, and the other guides apply as written. These
are the differences.

**A bar of five along the bottom: Home, Transactions, Budget, Accounts and More.** At the top, the
name of the place you're in, the **Needs you** inbox with a count of what's waiting, and your
initials, which open **Preferences**.

- **Budget** has three tabs under the top bar: **This month** (your envelopes), **Bills & income**
  and **Insights**. **Accounts** has **Accounts**, **Things you own** and **Net worth**.
- **More** holds the rest, in groups: **Every week** (**Check-in** and **Needs you**), **Plans**
  (**Goals**, **Debt plan** and **What if…**), **Your money** (**Net worth**, **Things you own**
  and **Insights**) and **Settings** (**Preferences**, **Household**, **Categories** and
  **Devices**, plus **Banks** once bank connections are turned on, and **Admin** for the person who
  runs the server). **Import**, **What's new** and **About** come after them.
- **The inbox** at the top opens **Needs you**: the questions Nightjar Budget couldn't settle on its own.
  Its count is how many are waiting, and it's gone when nothing is.

**Home is where the app opens.** The top says what's left this month, such as
**$857.10 left for August**, with what's **Coming in**, what's **Planned out** and the
**Bills to pay**, over a bar showing where the month's money is planned to go. Under it come the
weekly check-in, **Needs you**, **Goals and debt**, the bills and paychecks **Coming up** in the
next two weeks (overdue ones first), the **Envelopes** with least left, **Spending by category**
and your **Accounts**, with **Net worth** as their last line once you have an asset. Select a card to open its screen. You change things on
each card's own screen; Home only answers the questions under **Needs you**. While a weekly
check-in is waiting, select **Start now** or **Continue** to do it. See
[See how your month is going](see-how-your-month-is-going.md).

![Home: $857.10 left for August, Coming in, Planned out and Bills to pay, the month bar split into Bills, Debt payments and Goals, then Set-up: 2 of 3 done.](../images/use-nightjar-on-your-phone--home.png)

![Transactions, with the round + button above the bar along the bottom.](../images/use-nightjar-on-your-phone--transactions.png)

![More, in groups: Every week, Plans, Your money and Settings.](../images/use-nightjar-on-your-phone--more.png)

- **Add spending** is the round **+** button at the bottom right, on **Home**,
  **Transactions** and **Budget**. It opens **Transactions** with the form ready. **Move money** is
  at the top of **Transactions**.
- **To edit, retire or delete a bill, income source or envelope, select its name.** A list opens
  with **Edit**, **Delete** and the rest. The **⋮** beside a bill (**⋯** under an envelope) opens
  the same list.
- **Put in an envelope is in a transaction's details.** Select the transaction, then
  **Put in an envelope**, choose the envelope, and select **Put in envelope**. The row then wears
  the envelope's chip, such as **Groceries envelope**.
- **"Groceries envelope" and "Paid Rent bill" on a transaction are labels.** To see the envelope
  or the bill, go to **Budget**: **This month** for the envelope, **Bills & income** for the bill.
- **"Paid from Everyday Checking"** under an envelope entry or a paid bill opens **Transactions**,
  showing that account on the day the payment was made.
- **Paid with**, **Paid from** and **Envelope** work as they do on the web (see
  [Log spend in an envelope](log-spend-in-an-envelope.md), [Mark a bill paid](mark-a-bill-paid.md)
  and [Record a transaction](record-a-transaction.md)). The account each one remembers is kept on
  this phone for you, and forgotten when you sign out.

![Transactions, with a row marked Groceries envelope and Corner Kitchen marked Needs a category.](../images/use-nightjar-on-your-phone--envelope-labels.png)

- **Screens under More have no back arrow.** Select **More** again, or use your phone's back gesture.
  A screen with tabs, such as **Goals**, shows its place's other tabs under the top bar.
- **Accounts are grouped by currency, with no currency subtotal.** On the web each currency group
  has a **Subtotal**; the app shows each account's balance, and a **Total** on a type that holds
  more than one account, as the web does.
- **Language and number format** is saved for you, but the app shows English, with English dates and
  numbers, for now.
- **Appearance** — **Automatic**, **Light** or **Dark** — is under **Preferences**, and is kept on
  this phone only.
- **Import** opens your phone's own file picker when you select **Choose a file**.
- **Sign-in is by email and password only** (see [Sign in](#sign-in)).

## Things that can go wrong

**"App not installed" when you install or update Nightjar Budget on Android**
The Nightjar app already on your phone was made with a different key from the new one, so Android
refuses to put one over the other. Usually it's an older Nightjar from a file: follow
[Moving to Obtainium from an older Nightjar Budget](#moving-to-obtainium-from-an-older-budget-owl-once).

**"That address starts with http://…"**
The app connects only over HTTPS, because over plain `http://` your password and balances would
cross the network where anyone on it could read them. There's no way round this in the app. The
person who runs your server can fix it by following
[Give your server an HTTPS address](../give-your-server-an-https-address.md) — the page the message
names.

![An http:// address refused, saying Nightjar Budget connects only over HTTPS and naming the page Give your server an HTTPS address.](../images/use-nightjar-on-your-phone--http-refused.png)

**"This phone doesn't trust the server's certificate…"**
Your server uses its own certificate authority, and it isn't installed on this phone yet. Install it
using
[Use your own certificate authority](../give-your-server-an-https-address.md#3-use-your-own-certificate-authority),
then select **Connect** again. There's no "connect anyway" button, on purpose: on a café's Wi-Fi, an
attacker's server would show you the same message, and a button would be the attacker's button.

![The Connect screen saying this phone doesn't trust the server's certificate, so Nightjar Budget sends nothing to it.](../images/use-nightjar-on-your-phone--certificate-untrusted.png)

**Other messages on the connect screen**

| What you see | What to do |
| --- | --- |
| **No server answers to that name.** | Check the spelling, and that your phone is on a network that can reach your server. If your server is on Tailscale, turn Tailscale on. |
| **The server didn't answer.** | Your server may be switched off, or not reachable from where you are. Try again at home, or ask the person who runs it. |
| **The certificate is for a different name. Use that name, or fix the certificate.** | Type the address exactly as the person who runs your server gave it to you. |
| **Something answered at that address, but it isn't a Nightjar Budget server.** | Check the address with the person who runs your server. |
| **Server API is version …; this app needs …. Update the older one.** | The app and your server are out of step. Ask the person who runs your server to update whichever is older. |
| **The server is busy. Try again in a minute.** | Wait a minute, then select **Connect** again. |

**"That invitation is for … not your server."**
The link you pasted belongs to a different server from the one you connected to. If it names
`localhost`, the link was made on the server itself: ask the person who invited you for a new one,
made from the server's `https://` address. Otherwise, select **Cancel**, then **Use a different
server**, and enter the address at the start of the link.

**"Your session ended. Sign in again to continue."**
You were signed out, perhaps from the **Devices** screen on the web, and the app has erased what it
kept on this phone. Sign in again. Nothing your household recorded is lost.

## For the person who runs the server: build the app

This part is for you if you run your household's Nightjar Budget server. On Android there's nothing to
build. For iPhone, or to build Android yourself, you'll need the Nightjar source code (the same
download you installed the server from) and Flutter, the toolkit the app is written in. Follow
Flutter's own install guide for your computer, then run `flutter doctor`, which lists anything
still missing. Every command below runs in the `mobile` folder of the source code.

Before anyone can use the app, your server needs an HTTPS address:
[Give your server an HTTPS address](../give-your-server-an-https-address.md).

### Android: nothing to build

You don't need to build the Android app. Every Nightjar Budget release on GitHub comes with a signed
APK, and everyone in your household installs and updates it with Obtainium, as in
[On Android](#on-android). Upgrade your server before you accept each app update.

**To check the file Obtainium installs**, download `nightjar-<version>.apk` and
`nightjar-<version>.apk.sha256` from the release on GitHub, then run
`sha256sum --check nightjar-<version>.apk.sha256` (it says `OK`) and, with the Android SDK,
`apksigner verify --print-certs nightjar-<version>.apk`. The `SHA-256 digest` it prints must match
the release certificate in the source code's `docs/guides/android-release-signing.md`.

**If you'd rather build it yourself**, you need Flutter and the Android SDK, which `flutter doctor`
helps you install. Then, in the `mobile` folder:

```bash
flutter build apk --release
```

The build prints a `WARNING` that it's signed with your computer's own key, and the app is
`build/app/outputs/flutter-apk/app-release.apk`. Send that file to each person directly, not
through a public link. **A build of your own and the GitHub one can't update each other**, and
neither can builds from two different computers: Android only accepts an update signed with the
same key. Switching from one to the other means uninstalling Nightjar Budget first, as in
[Moving to Obtainium from an older Nightjar Budget](#moving-to-obtainium-from-an-older-budget-owl-once).

### iPhone: build it on a Mac

An iPhone app can only be built on a Mac, with Apple's Xcode. Without a Mac, there's no way to put
Nightjar Budget on an iPhone yet.

1. Install **Xcode** from the Mac App Store.

2. Open Xcode once.

   It finishes setting itself up, and may ask to install more components. Let it.

3. Install Flutter, and run `flutter doctor`.

   Fix anything it lists under **Xcode** before you go on.

4. In the `mobile` folder, run `flutter pub get`.

5. Connect the iPhone to the Mac with a cable, and unlock the iPhone.

6. On the iPhone, select **Trust** when it asks whether to trust this computer.

7. Open `mobile/ios/Runner.xcworkspace` in Xcode.

8. Select **Runner** in the list on the left, then the **Signing & Capabilities** tab.

9. Under **Team**, add your Apple ID and choose its **(Personal Team)**.

   A free Apple ID is enough. If Xcode says the bundle identifier is not available, change
   **Bundle Identifier** to something of your own, such as `app.nightjar.yourname`.

10. On the iPhone, turn on **Developer Mode** if it isn't on already: **Settings › Privacy &
    Security › Developer Mode**.

    The phone restarts, then asks you to confirm.

11. Back on the Mac, in the `mobile` folder, run:

    ```bash
    flutter run --release
    ```

    Flutter builds the app, signs it with your Apple ID, puts it on the iPhone and opens it.
    (`flutter build ios` only builds the app, without putting it on a phone.)

12. When the app has opened, press `q` in the terminal.

    The app stays on the iPhone.

13. If the iPhone says the developer isn't trusted, go to **Settings › General › VPN & Device
    Management**, select your Apple ID, and select **Trust**.

**With a free Apple ID, the app stops opening after seven days.** Apple limits apps signed this way
to seven days. Connect the iPhone and run step 11 again to renew it; whatever the app keeps on the
phone is kept. A paid Apple Developer membership makes each install last a year instead.

For each other iPhone in your household, repeat steps 5, 6 and 10 to 13.

## Related

- [Give your server an HTTPS address](../give-your-server-an-https-address.md)
- [Join a household](join-a-household.md)
- [See where you are signed in, and sign a device out](your-devices.md)
- [Record a transaction](record-a-transaction.md)
- [Do your weekly check-in](do-your-weekly-check-in.md)
