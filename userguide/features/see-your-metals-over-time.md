# See your metals over time, and record what you bought and sold

See what your gold, silver and other metals have been worth, one chart for each. Then record what
you bought and sold, and when, so the charts show what you actually held on each date.

These steps are for the web app.

## Before you start

You need at least one metal holding. See [Track what you own](track-what-you-own.md).

To add or delete a Bought or Sold entry, your role needs to be **Owner** or **Member**. A
**Viewer** can see the charts and the entries, but can't change them.

## See your metals over time

1. Select **Assets** in the menu across the top.

2. Scroll down to **Metals over time**.

   It sits below your lists of assets. You'll see a chart for each metal you hold.

   ![The Metals over time card: a range switch, a chart each for gold and silver with what each is worth now, and a table with a total.](../images/see-your-metals-over-time--history.png)

   Above each chart is the metal, what it's worth now, and how much that changed over the range.

3. Choose how far back to look: **1 week**, **1 month**, **3 months**, **1 year** or **All**.

   The chosen button turns dark. The charts redraw. **1 month** is chosen when you arrive.

   ![The range switch with 1 year chosen.](../images/see-your-metals-over-time--range.png)

   A line under the charts says how detailed they are, like _"One point a day"_ or _"Every price
   update"_. A short range shows more points than a long one.

4. Read the table under the charts.

   ![The table under the charts: each metal, what it is worth now, and the change over the range, with a total.](../images/see-your-metals-over-time--table.png)

   **Now** is what that metal is worth today. **Over this range** is how much that changed. With
   more than one metal, the last row is the **Total**.

## What each chart shows

Each point is what you held on that date, multiplied by the price on that date. Gold you bought
last month isn't in last year's chart. Coins you sold in March stop counting from March.

That means a chart can go up or down for two reasons: the price moved, or you bought or sold some.

Values are in US dollars.

## If live prices are off

Your server needs live prices turned on to look up prices through the day. If they're off, you'll
see _"Live prices are off, so this uses the daily prices stored."_

![The note under the charts saying live prices are off, so the charts use the daily prices stored.](../images/see-your-metals-over-time--live-off.png)

The charts still work. They show one point a day, even on **1 week** and **1 month**. To turn live
prices on, see [Turn on live metal prices](turn-on-live-metal-prices.md).

## Add a Bought or Sold entry

An entry says that you bought or sold some metal, how much, and on what date. It doesn't record
what you paid.

1. Select **Assets** in the menu across the top.

2. Select **Bought and sold** beside the holding.

   ![The Bought and sold button beside the gold sovereigns.](../images/see-your-metals-over-time--entries-link.png)

   The **Bought and sold** page opens, headed with the holding's name.

3. Read what's at the top.

   **You hold** shows how much you have now, like _"79.88 g"_. Under **Entries** is every Bought
   and Sold entry, newest first.

   ![The Bought and sold page for the gold sovereigns: 79.88 g held, a form to add an entry, and the list of entries, a sale of 3 g and a purchase of 82.88 g.](../images/see-your-metals-over-time--entries.png)

4. Under **What happened**, choose **Bought** or **Sold**.

5. In **Date**, choose the day it happened.

   It starts as today. You can't pick a date after tomorrow.

6. Enter the amount in the box under **Weight**, like **5**.

   The box is named for the unit of your holding, like **Weight (grams)** or **Weight (troy oz)**.
   Enter just the amount of this one purchase or sale, not your new total.

   ![The Add an entry form with Bought chosen and a weight of 5 g typed in.](../images/see-your-metals-over-time--entries-form.png)

7. Select **Add entry**.

   You'll see _"Added. You now hold 84.88 g."_ and the entry joins the list. The weight box
   empties, ready for the next one.

   ![The confirmation "Added. You now hold 84.88 g." with the new entry at the top of the list.](../images/see-your-metals-over-time--entries-added.png)

## Delete an entry

You can't change an entry. If one is wrong, delete it and add it again.

1. Select **Delete** beside the entry.

   A window asks **Delete this entry?** and names the entry.

   ![The Delete this entry window asking you to confirm.](../images/see-your-metals-over-time--entries-delete.png)

2. Select **Delete** in the window.

   You'll see _"Deleted. You now hold"_ and your new total. The entry leaves the list.

To leave without deleting, select **Cancel**.

## Holdings from before this update

A metal holding you added before this update starts with one **Bought** entry. It's for the
amount you hold now, and it's dated the day you added the holding.

![The Entries list for the silver bars: a single Bought entry.](../images/see-your-metals-over-time--entries-single.png)

That's a guess about when you bought it. Your charts only count that metal from that day on.

To correct the history, add your real buys and sells with their real dates:

1. Add each real **Bought** and **Sold** entry, using the steps above.

   Add the oldest first. While you do, **You hold** will read higher than what you really have.

2. Delete the first entry, the one dated the day you added the holding.

   **You hold** now matches what you really have, and the charts follow your real dates.

If **You hold** is wrong after that, the entries don't add up to what you have. Check the weights.

## Things that can go wrong

**It says "You'd hold less than zero on" a date, and nothing was added.**
Your entries would leave you holding a negative amount on that date. You can't sell what you didn't
yet have. The message names the first date it goes wrong.

![The message after a sale that is too large: you would hold less than zero on a date, which it names.](../images/see-your-metals-over-time--entries-refused.png)

Check the date and the weight. If you bought it earlier, add that **Bought** entry first, with its
real date. Then add the sale again.

**I can't delete a Bought entry.**
A later sale relies on it. Deleting it would leave you holding less than zero on the date of that
sale. You'll see the same _"You'd hold less than zero"_ message. Delete the sale first, or add
another Bought entry that covers it.

**It says "This value was not accepted."**
The weight needs to be more than zero. Enter a number like **5**.

**I sold everything.**
That's allowed. The holding stays at zero, with its history, so you can buy more later.

**The charts don't show a metal I own.**
A metal with no price stored yet shows **No price yet** in the table and has no chart. It appears
once a price is stored.

**There's no chart on the Assets page.**
If no price has been stored yet, you'll see _"No price history yet. It builds as prices come in."_
Charts appear as prices come in. If the whole card is missing, your server may not have been
upgraded yet. Ask whoever runs it.

## Related

- [Track what you own](track-what-you-own.md)
- [Turn on live metal prices](turn-on-live-metal-prices.md)
- [See your net worth](see-your-net-worth.md)
