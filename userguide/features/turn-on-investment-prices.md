# Turn on investment prices

Funds and shares in an investment valued from what it holds need a price. With investment prices
on, your server looks up each one's latest closing price twice a day, so those investments keep
their value without anyone typing prices in. It's off on every new server, and stays off until you
turn it on.

## Before you start

This is for whoever runs your Budget Owl server: you need to be its **administrator**, the one
account that sees **Admin** in the menu. See
[See who can sign in to your server](see-who-can-sign-in.md).

Prices come from **Tiingo**, which asks you for your own free API key. Sign up for a Tiingo account
for personal use, copy your API key, and put it in your server's settings as
`BUDGETOWL_SECURITY_PRICES_API_KEY` in the `.env` file beside `docker-compose.yml`. Then restart
Budget Owl. Until the key is there, **Admin** says
_"Needs your own free Tiingo API key in BUDGETOWL_SECURITY_PRICES_API_KEY."_ and offers no switch.

Your server needs to be able to reach the internet. Nothing else does: the web page and the phone
app never contact the price service.

## What your server sends

Read this before you turn it on. The **Investment prices** section in **Admin** says it in full:

- Your server asks **api.tiingo.com** for the latest closing price of each ticker held in a US
  dollar investment valued from what it holds.
- It makes one request per ticker, and the request carries only the ticker, like **VTI**.
- It asks for each ticker at most every 12 hours.
- That tells Tiingo which tickers are held on your server, but not how many shares, by whom, or
  anything else about your household. Your API key tells Tiingo it's your account asking, and
  Tiingo sees your server's internet address, as any website you visit sees yours.

Investments your bank values, or that you type the value of, are never asked about.

## Steps

1. Select **Admin** in the menu across the top.

   The **Administration** screen opens.

2. Find **Investment prices**, inside **This instance**.

   It reads _"Off. This server looks nothing up."_

   ![The Investment prices part of Admin, switched off, saying exactly what the server would send and to which address.](../images/turn-on-investment-prices--off.png)

3. Select **Turn on investment prices**.

   You'll see _"Investment prices are on. The first prices arrive within the hour."_ and the
   section now reads _"On. This server looks up closing prices."_

   ![Investment prices switched on, with the confirmation and a button to turn them off again.](../images/turn-on-investment-prices--on.png)

## What you'll see

Within the hour, holdings show a price with the words **closing price** and its date on their
investment's **Holdings** page. See [Track your investments](track-your-investments.md). A
closing price is the price when the market last closed, so on a weekend it's Friday's.

## Turn it off

Select **Turn off investment prices** in the same place. Your server stops asking straight away.
Prices already stored stay, with their dates, and anyone can still type a price.

## Things that can go wrong

**Holdings still say "No price yet" after an hour.**
Your server couldn't reach Tiingo, the key is wrong, or Tiingo doesn't know that ticker. Check the
ticker is the one your broker shows. You can type a price in the meantime.

**A price hasn't changed after a split.**
If a closing price is more than ten times higher or lower than the last one within a week, your
server keeps the last good price rather than show a wrong one. Type the new price, or update the
shares, and it takes the closing prices again after a week.

**Prices only arrive for US dollar investments.**
Tiingo's prices are in US dollars, so investments in another currency need prices typed in.

## Related

- [Track your investments](track-your-investments.md)
- [Turn on live metal prices](turn-on-live-metal-prices.md)
