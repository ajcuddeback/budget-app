# Turn on the house price index

A home's value can follow house prices in its state or city. To do that, your server needs the
house price index, a free public file from the Federal Housing Finance Agency (FHFA). With the
house price index on, your server downloads that file once a month. It's off on every new server,
and stays off until you turn it on.

## Before you start

This is for whoever runs your Nightjar Budget server: you need to be its **administrator**, the one
account with an **Admin** tab in **Settings**. See
[See who can sign in to your server](see-who-can-sign-in.md).

Your server needs to be able to reach **www.fhfa.gov**. Nothing else does: the web page and the
phone app never contact FHFA.

## What your server sends

Read this before you turn it on. The **House price index** section in **Admin** says it in full:

- Once a month, your server downloads FHFA's House Price Index from **www.fhfa.gov**.
- It's one free public file, and every server that asks gets the same file.
- Nothing about your household or your homes is sent: not where you live, not what your home is
  worth, and not whether you have a home at all.
- FHFA sees your server's internet address, as any website you visit sees yours.

## Steps

1. Select **Settings** in the menu on the left, then select the **Admin** tab.

   Admin opens.

2. Select **Optional features**.

   The list opens. Its heading says how many optional features are on, for example
   **Optional features (all off)**.

3. Find **House price index**.

   It reads _"Off. This server downloads nothing."_

   ![The House price index part of Admin, switched off, saying what the server would download, from where, and that nothing is sent.](../images/turn-on-the-house-price-index--off.png)

4. Select **Turn on the house price index**.

   You'll see _"The house price index is on. The first download starts within a few minutes."_
   The section now reads _"On. This server downloads the house price index once a month."_ and
   _"Not downloaded yet."_

   ![The House price index switched on, with the confirmation, "Not downloaded yet." and a button to turn it off again.](../images/turn-on-the-house-price-index--on.png)

## What you'll see

Within a few minutes, **Not downloaded yet** changes to _"Last downloaded"_ and the date. Anyone in
your household can then choose to have a home follow house prices. See
[Follow house prices for your home](follow-house-prices-for-your-home.md).

**System health** lists the download as **House price index**. It reads **Off** while the switch
is off. See [Check your server's health](check-your-servers-health.md).

## Turn it off

Select **Turn off the house price index** in the same place. Your server stops downloading straight
away. Homes keep their last estimate, with its date, and anyone can still type a value.

## Things that can go wrong

**It still says "Not downloaded yet" after a few minutes.**
Your server couldn't reach www.fhfa.gov, or a firewall blocks it. Your server tries again the next
day. Everything else in Nightjar Budget works as before in the meantime.

**FHFA moved the file.**
If downloads keep failing, FHFA may have moved its file. Set the new address in your server's
`.env` file as `BUDGETOWL_HOUSE_PRICE_INDEX_URL`, then restart Nightjar Budget. The address must start
with `https://`.

## Related

- [Follow house prices for your home](follow-house-prices-for-your-home.md)
- [Turn on live metal prices](turn-on-live-metal-prices.md)
- [Check your server's health](check-your-servers-health.md)
