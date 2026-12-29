# Get reminders on your phone

Get a nudge on your phone before a bill or a debt payment is due, or when your bank connection
stops syncing. Nightjar Budget sends it to a place you choose: an **ntfy** server (a small app that
pushes messages to your phone, and that you can run yourself) or a **webhook** (an address your
home automation or chat tool gives you). Nothing is sent until you set this up.

Reminders about unpaid card purchases are different: the mobile app shows those itself, with
nothing to set up. See [Pay a credit card](pay-a-credit-card.md).

## Before you start

- Whoever runs your Nightjar Budget server has to turn notifications on first. If they haven't, the
  **Notifications** card says _"Your administrator has not turned notifications on."_
- For ntfy: the address of your ntfy server, a topic name, and the ntfy app on your phone
  subscribed to that topic. Your own ntfy server is best. The public one at ntfy.sh works, but
  anyone running it can read what is sent to it.
- For a webhook: the address your other tool gave you. It starts with `https://`.

## Turn notifications on (for the administrator)

1. Select **Settings** in the menu on the left, then select the **Admin** tab. In the mobile app,
   it's under **More** too.

   Under **Optional features**, select the heading to open the list, and find **Notifications**.
   It says what is sent and to whom.

   ![Notifications under This instance on the Admin screen: off, what is sent and to whom, a Turn on notifications button, and the switch for servers on this network.](../images/get-reminders-on-your-phone--admin.png)

2. Select **Turn on notifications**.

   It now says _"On. Members can send alerts to their own ntfy server or webhook."_

3. If your ntfy server is on your home network, add it under **Servers on your own network**:
   type its name or address in **Address on your network**, with `:port` if it isn't the usual
   one (for example `ntfy.lan` or `192.168.1.20:8080`), and select **Add**.

   It appears in the list with a **Remove** button. Only the addresses on this list can receive
   notifications on your network, and only they may use `http://`. Your Nightjar Budget server itself,
   your router and cloud metadata addresses are always refused, even if listed.

   A name such as `ntfy.lan` trusts whatever your DNS says it is. If you don't control your DNS,
   add the IP address instead. Members don't see this list.

## Set up where your reminders go

1. Select **Settings** in the menu on the left, then under **Reminders and calendars** select
   **Notifications**. In the mobile app, go to **More**, then **Preferences**, and under **Reminders
   and calendars** select **Notifications**.

2. Under **Send to**, choose **An ntfy server** or **A webhook**.

3. Fill in the details.
   - For ntfy, type your **ntfy server** address and a **Topic**. Pick a topic that is hard to
     guess. Add an **Access token** only if your ntfy server asks for one.
   - For a webhook, type the **Webhook URL**.

4. Select **Save where to send**.

   ![The Notifications card in Preferences with An ntfy server chosen, the server and topic filled in, the token left blank, and Save where to send.](../images/get-reminders-on-your-phone--form.png)

   The card now says _"Sending to ntfy at ntfy.example.org."_ It shows only the server's name.
   Your topic and token are stored encrypted and are never shown again, not even to you.

5. Select **Send a test**.

   _"Test sent. Check your phone or your webhook."_ appears, and a test message arrives on your
   phone.

   ![The saved destination shown by its host only, a Test sent note, the Send a test, Change and Remove buttons, and the alerts to choose.](../images/get-reminders-on-your-phone--saved.png)

## Choose what you hear about

Under **Tell me when**, tick what you want, then select **Save alerts**:

- **A bill is due soon** and **A debt payment is due**, **1 day before** or **3 days before**
  (choose under **How far ahead**). You hear about each one once, even if Nightjar Budget restarts.
- **Bank sync needs attention**: a bank connection needs re-linking or hasn't synced for a day.
- **A System health job failed**: only the administrator sees this one.

**Include names and amounts** is off at first. Off, a message says only _"A bill is due tomorrow.
Open Nightjar to see it."_ On, it names the bill and its amount, like _"Rent is due tomorrow:
1200.00 USD."_ Turn it on only if you trust the server the messages go through. Balances and
account numbers are never sent.

## Things that can go wrong

- **"The server said no (HTTP 401)."** Your ntfy server wants an access token, or the one you
  saved is wrong. Select **Change**, type the details again with the right token, and save.

  ![A note saying the last try did not arrive because the server said no (HTTP 401), and when it is tried again.](../images/get-reminders-on-your-phone--failing.png)

- **"That address isn't allowed. Ask your administrator to allow this address."** The address
  points at something Nightjar Budget never sends to, or at a home-network server that isn't on the
  administrator's list. Ask them to add its exact name or address, and port, under **Servers on
  your own network**.
- **"Couldn't reach that server. If it's on your network, ask your administrator."** Check the
  address, and that the server is running. If it's on your home network, it may need to be on the
  administrator's list.
  If it never answered at all, Nightjar tries that reminder again after a while, and the card
  says when. If the server answered too late, the reminder may already have arrived, so it isn't
  sent again.
- **"A saved token is kept only for the same server. Type it again."** You changed the server
  address, so type the token again.

## Related

- [See who can sign in to your server](see-who-can-sign-in.md)
- [Check your server's health](check-your-servers-health.md)
- [Connect your bank](connect-your-bank.md)
