# Estimate your car's value

A car loses value every year, and a value you typed once soon goes out of date. Tell Nightjar Budget
what you paid and when, and it estimates what the car is worth now, and keeps the estimate up to
date month by month. Your [net worth](see-your-net-worth.md), the car's
[value history](keep-the-value-of-your-home-or-car-over-time.md) and the equity against a car loan
all follow it.

The estimate is worked out on your own server. Nothing about your car is sent anywhere to do it.

## Before you start

- The car needs to be in Nightjar Budget already, as a **Vehicle**. See
  [Track what you own](track-what-you-own.md).
- You need to be an **Owner** or a **Member** to change a car's details. A **Viewer** sees them
  and the estimate, and can't change anything.

## Fill in your car's details

1. Select **Accounts** in the menu on the left, then **Things you own**.

   **Things you own** opens. Your car has its own card under **Home and vehicles**, with
   **Estimate the value** under it.

   ![The Subaru Outback's card on Things you own, with Estimate the value among its actions.](../images/estimate-your-cars-value--prompt.png)

2. Select **Estimate the value**.

   The car's page opens with **About this car** ready to fill in, and **Estimate its value for
   me** already ticked. You can also get here with **Update the value** on the car, then **Edit car
   details: VIN, price paid, estimate**, or with **Edit details** on the car's **Value history**
   page.

3. The form has boxes for the VIN, model year, make, model and trim.

4. If **Fill in from the VIN** is under the **VIN** box, type the car's VIN and select **Fill in
   from the VIN**.

   The model year, make and model fill in from the VIN. Check them: you can change anything that
   came back. The note beside the button says what leaves your server: _"Sends only the VIN, to the
   US government's free decoder."_ It's sent only when you select the button. Nothing is saved
   until you select **Save details**.

   ![The details form after Fill in from the VIN: the VIN typed in, the note that it sends only the VIN, to the US government's free decoder, and the year, make and model filled in.](../images/estimate-your-cars-value--lookup.png)

   No **Fill in from the VIN** button? Whoever runs your server hasn't turned it on. Type the
   details in yourself instead.

5. Type what you paid in **Price paid**, and pick the day in **Date bought**.

6. Choose **New** or **Used** in **Bought new or used?**, or leave it on **Not sure**.

   A new car loses more in its first year. With **Not sure**, a model year the same as the year
   you bought it counts as new.

## Turn on the estimate

1. Check that **Estimate its value for me** is ticked.

   Under it are **Yearly drop (%)**, which starts at 15, and **Start from**.

   ![Estimate its value for me ticked: a note that it is worked out on your server, Yearly drop 15, and Start from What I paid.](../images/estimate-your-cars-value--estimate.png)

2. Leave **Yearly drop (%)** at 15, or change it to anything from 5 to 40.

   Cars lose about 15% a year on average, and a new one about 20% in its first year. A car that
   holds its value well might be nearer 10.

3. Choose where the estimate starts:
   - **What I paid** starts from the price and the day you bought it.
   - **My latest value** starts from the last value you entered, if you'd rather begin from a
     recent figure.

4. Select **Save details**.

   You'll see _"Details saved."_ and **About this car** now says what it's estimated from, like
   _"Estimated: bought for $32,000.00 in March 2023, about 15% a year."_ The value at the top of
   the page is the estimate.

   If you entered a value after the car's last monthly estimate, for example on the day you added
   the car, that value still shows for up to a month. **About this car** says when the estimate
   takes over: _"Showing the value you entered until the estimate takes over on Sep 15, 2026."_

   ![About this car after saving: 2021 SUBARU Outback, bought for $32,000.00, and the estimate line.](../images/estimate-your-cars-value--saved.png)

## What you'll see

On **Things you own**, the car's card shows its estimated value with an **Estimate** label and
_"Estimate · Aug 15"_, the day of the latest figure.

![The Subaru Outback's card with its estimated value: the Estimate chip and Estimate · Aug 15.](../images/estimate-your-cars-value--list.png)

The estimate moves once a month, on the day of the month you bought the car. Each new figure is
added to the car's **Value history** as _"Estimated"_, so the chart and your net worth history
follow the curve. It never goes below a tenth of where it started.

A sold car isn't estimated. A car can keep up to 1,000 values; if the next estimate would go past
that, the estimate turns off and the values so far stay.

## Turn the estimate off

- **Enter a value yourself**, on the car's page or with **Update the value** on **Things you
  own**. A value you type
  always wins: the estimate turns off, and the value you entered holds from its date. Turn the
  estimate back on whenever you like, and choose **My latest value** to start from what you typed.
- Or select **Edit details**, untick **Estimate its value for me**, and select **Save details**.
  The estimated values already in the history stay.

## On the phone

On your phone, open **More**, then **Things you own**. Tap **Estimate the value** under the car's card:
the details sheet opens with **Estimate its value for me** ticked. **Update the value** on the car
offers **Edit car details: VIN, price paid, estimate** too, and the car's **Value history** has
**About this car** with **Edit details**. It works the same way as on
the web.

![About this car in the app: 2021 Subaru Outback Premium, the end of its VIN, what was paid, the estimate, and Edit details.](../images/estimate-your-cars-value--phone.png)

![The details sheet in the app, scrolled to the estimate: Estimate its value for me ticked, Yearly drop 15, Start from What I paid, and Save details.](../images/estimate-your-cars-value--phone-estimate.png)

## Turn on VIN lookup

This is for whoever runs your Nightjar Budget server: you need to be its **administrator**, the one
account with an **Admin** tab in **Settings**. It's off on every new server.

1. Select **Settings** in the menu on the left, then select the **Admin** tab.

2. Select **Optional features**.

   The list opens. Its heading says how many optional features are on, for example
   **Optional features (all off)**.

3. Find **VIN lookup**.

   It says exactly what your server would send, and to whom: only the VIN, to
   **vpic.nhtsa.dot.gov**, the US government's free vehicle decoder, and only when a member taps
   **Fill in from the VIN**. NHTSA sees your server's internet address, as any website you visit
   sees yours.

   ![The VIN lookup part of Admin, switched off, saying it sends only the VIN, and only when a member taps Fill in from the VIN.](../images/estimate-your-cars-value--admin.png)

4. Select **Turn on VIN lookup**.

   You'll see _"VIN lookup is on. Members see Fill in from the VIN in a car's details."_

The estimate itself never needs VIN lookup: it works the same with it off.

## Things that can go wrong

**"Nothing is known about that VIN."**
The decoder didn't recognise it. Check each character: a VIN never has the letters I, O or Q. The
decoder knows cars sold in the US; for other cars, type the details in yourself.

**"The VIN lookup didn't answer."**
Your server couldn't reach the decoder just then. Try again later, or type the details in.

**"Add the price paid and the date bought to estimate its value."**
The estimate starts from what you paid, so it needs both. Fill them in and save again.

**The estimate looks too high or too low for your car.**
It's an average, not a market price. Change **Yearly drop (%)**, or enter the value you know: a
typed value always wins.

## Related

- [Keep the value of your home or car over time](keep-the-value-of-your-home-or-car-over-time.md)
- [Track what you own](track-what-you-own.md)
- [See your net worth](see-your-net-worth.md)
