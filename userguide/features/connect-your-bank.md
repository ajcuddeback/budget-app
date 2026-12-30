# Connect your bank

Connect your bank once, and your bank transactions arrive in Nightjar Budget without you typing them.
Nightjar can only read. It can't move money.

The steps below are for the web app. [On the phone](#on-the-phone) says what differs.

## What SimpleFIN is

Nightjar Budget doesn't talk to your bank itself. It uses **SimpleFIN Bridge**, a separate service run
by another company, at [bridge.simplefin.org](https://bridge.simplefin.org).

- **It costs money.** You sign up for it and pay SimpleFIN yourself. Check their site for the price
  and whether your bank is supported before you start.
- **It is your own account.** You sign in to your bank through SimpleFIN, under SimpleFIN's terms.
  Your Nightjar Budget server then fetches your transactions from SimpleFIN directly.
- **It is optional.** Without it, you can still [type transactions](record-a-transaction.md) or
  [import a statement](import-a-bank-statement.md).

## Before you start

- You are an **Owner** of your household. See [who is in your household](manage-members.md).
- Your server has bank connections turned on. If it doesn't, you'll see
  [Bank connections are off](#bank-connections-are-off).
- You have a SimpleFIN Bridge account with your bank added to it.

## Steps

1. Select **Settings** in the menu on the left, then **Banks**.

   You see **Bank connections**. The first time, there is a notice called **Before you connect**.

   ![Bank connections with the Before you connect notice. Banks is ringed in the menu.](../images/connect-your-bank--notice.png)

2. Read the notice, then tick **I understand**.

   Note the last line: everyone in your household sees everything that is synced.

3. Select **Continue**.

   You see **Connect your bank**. Each owner reads this notice once.

   ![The notice with I understand ticked and Continue ringed.](../images/connect-your-bank--continue.png)

4. On SimpleFIN's own website, make a new **setup token** and copy it.

   A setup token is a long code that lets Nightjar Budget connect to your SimpleFIN account. It works
   once. Treat it like a password.

5. Paste the token into **SimpleFIN setup token**.

   It shows as dots.

6. Select **Connect**.

   ![The SimpleFIN setup token field filled with dots, and the Connect button ringed.](../images/connect-your-bank--token.png)

## On the phone

Open **More**, then **Banks**. It works the same, with two differences: there is no
tick box, so you read the notice and tap **I understand**; then you tap **Connect your bank** to
reach the token field.

![Bank connections in the app: the Before you connect notice with an I understand button.](../images/connect-your-bank--phone-notice.png)

![The app's Connect your bank screen, with the setup token shown as dots and a Connect button.](../images/connect-your-bank--phone-token.png)

If you don't see **Banks** under **More**, your server may need
[upgrading](../installing.md#upgrade).

## What you'll see

**Link accounts** opens, listing the accounts at your bank. Connecting on its own brings nothing
in and changes nothing. Carry on with [Link your bank accounts](link-your-bank-accounts.md).

## Bank connections are off

If you see this, bank connections haven't been turned on for your server yet. Only its
administrator can turn them on, in **Admin**.

If that's not you, you see _"Bank connections are off until whoever runs your server turns them
on."_

![Bank connections saying they are off until whoever runs your server turns them on.](../images/connect-your-bank--off-member.png)

The administrator sees _"Bank connections are off until you turn them on in Admin."_ If that's
you, see [Turn on bank connections](turn-on-bank-connections.md).

![Bank connections saying they are off until you turn them on in Admin.](../images/connect-your-bank--off.png)

Any connection made before stays listed, with **Disconnect**, and what it brought in stays. The
mobile app says the same:

![Bank connections in the app saying they are off until you turn them on in Admin, with the connection still listed and Disconnect.](../images/connect-your-bank--phone-off.png)

## Accounts your bank can't sync

Not every account works with SimpleFIN. A mortgage, a loan or a card that isn't offered still
works fully by hand, next to the accounts that do sync. See
[Keep a loan your bank can't sync](keep-a-loan-your-bank-cant-sync.md).

## Things that can go wrong

**"That setup token was not accepted. Make a new one at SimpleFIN."**
A token works once, so one that was already used is refused. Make a new one at SimpleFIN and paste
that. Disable the old one at SimpleFIN too, especially if it wasn't you who used it.

**"SimpleFIN could not be reached. Try again later."**
Your server couldn't get to SimpleFIN. Wait and try again. If it keeps happening, ask whoever
looks after the server to check that it can reach the internet. It connects to SimpleFIN
directly, not through a proxy.

**It says there were too many attempts.**
A household can try about five setup tokens an hour. Wait for the time the message gives.

**You see "Update your Nightjar Budget server to use bank connections."**
Your server is older than this feature. Ask whoever looks after it to
[upgrade](../installing.md#upgrade).

**You see "No bank is connected. An owner can connect one."**
Your role is **Member** or **Viewer**. Ask an owner.

## Related

- [Link your bank accounts](link-your-bank-accounts.md)
- [Pause, reconnect or disconnect your bank](pause-reconnect-or-disconnect-your-bank.md)
