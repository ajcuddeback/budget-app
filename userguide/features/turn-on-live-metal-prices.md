# Turn on live metal prices

Gold, silver, platinum and palladium held at **the live spot price** need someone to look that
price up. With live metal prices on, your server does it every few hours, so those holdings keep
their value without anyone typing it in. It's off on every new server, and stays off until you
turn it on.

## Before you start

This is for whoever runs your Nightjar Budget server: you need to be its **administrator**, the one
account that sees **Admin** in **Settings**. See
[See who can sign in to your server](see-who-can-sign-in.md).

Your server needs to be able to reach the internet. Nothing else does: the web page and the phone
app never contact the price service.

## What your server sends

Read this before you turn it on. The **Live metal prices** section in **Admin** says it in full:

- Your server asks **api.gold-api.com** for the spot price of gold, silver, platinum and
  palladium.
- It makes one request per metal, and the request carries only the metal's symbol: **XAU**,
  **XAG**, **XPT** or **XPD**. It's the same request whatever you own, or whether you own any
  metal at all.
- It asks at most every 4 hours, including after a failed try.
- Nothing about your holdings, accounts or household is sent. The price service sees your server's
  internet address, as any website you visit sees yours.

## Steps

1. Select **Settings** in the menu on the left, then select the **Admin** tab.

   Admin opens.

2. Select **Optional features**.

   The list opens. Its heading says how many optional features are on, for example
   **Optional features (all off)**.

3. Find **Live metal prices**.

   It reads _"Off. This server looks nothing up."_

   ![The Live metal prices part of Admin, switched off, saying exactly what the server would send and to which address.](../images/turn-on-live-metal-prices--off.png)

4. Select **Turn on live metal prices**.

   You'll see _"Live metal prices are on. The first prices arrive within a few minutes."_ and the
   section now reads _"On. This server looks up metal prices."_

   ![Live metal prices switched on, with the confirmation and a button to turn them off again.](../images/turn-on-live-metal-prices--on.png)

## What you'll see

Within a few minutes, metal holdings that follow the live price show a value and a line like
_"Live price · 9:12 AM"_ on their cards on **Things you own**. Prices are in US dollars per troy
ounce.

## Turn it off

Select **Turn off live metal prices** in the same place. Your server stops asking straight away.
Holdings that followed the price keep the last one stored, with its date, and anyone can still
give an asset a value by hand.

## Things that can go wrong

**Holdings still say "No value yet" after a few minutes.**
Your server couldn't reach the price service, or it's blocked by a firewall. Your server tries
again 4 hours later: it never asks more often than that, even after a failure. Everything else in
Nightjar Budget works as before in the meantime, and you can give the holding a value by hand.

**A price hasn't changed for days.**
If the price service sends something that isn't a sensible price, such as zero or more than double
the last one, your server keeps the last good price rather than show a wrong one.

## Related

- [Track what you own](track-what-you-own.md)
- [See who can sign in to your server](see-who-can-sign-in.md)
