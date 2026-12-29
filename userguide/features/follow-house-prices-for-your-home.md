# Follow house prices for your home

You don't have to keep typing in what your home is worth. Your home can follow house prices in your
state or city, starting from a value you know, such as what you paid. Each time the figures come
out, your home's value moves the way house prices there moved.

## Before you start

- Whoever runs your server needs to turn on the house price index first. See
  [Turn on the house price index](turn-on-the-house-price-index.md). If they haven't, your home's
  form doesn't offer it.
- You need a home on **Things you own**. See [Track what you own](track-what-you-own.md).
- You need to be an owner or a member of your household. Viewers can see the value but can't
  change it.

## How the estimate works

Your home starts from the value you know and the date it was true. Nightjar Budget looks at how house
prices in your state or city moved since that date, and moves your home's value the same way. If
prices there went up by a tenth, your home's value goes up by a tenth.

The figures come from the **FHFA house price index**, published every three months for each state
and for most cities and the areas around them. It describes your area, not your house, so it's an
estimate. It's labelled as one everywhere it shows.

## Steps

1. Select **Accounts** in the menu on the left, then **Things you own**.

   **Things you own** opens. Your home has its own card under **Home and vehicles**, with its value
   and _"Your value"_ and the day it's from. Under it is **Follow house prices**.

   ![The Maple Street house's card on Things you own at $372,000.00, Your value · Jun 1, 2025, with Follow house prices among its actions.](../images/follow-house-prices-for-your-home--before.png)

2. Select **Follow house prices**.

   The **Edit asset** form opens with **Follow house prices in your area** already ticked, and
   **Area** and **Place** under it. The note beside it says what leaves your server: _"Downloads a
   public price index. Sends nothing about your home."_ Nightjar Budget uses prices for your state or
   city, and your address is never asked for.

3. Check **Value** and **Value as of**.

   This is where the estimate starts. Type what you paid and the day you bought it, or the value
   from a recent appraisal and its date.

4. Check the box is still ticked. Typing a new value clears it, so tick it again if you did.

5. Under **Area**, choose **State** or **Metro area**.

   A metro area is a city and the towns around it, such as _Columbus, OH_. Choose it if your home
   is in one: it follows your local prices more closely.

6. Under **Place**, choose your state or metro area.

   ![Edit asset with Follow house prices in your area ticked, the note that it downloads a public price index and sends nothing about your home, Area set to State and Place set to Ohio.](../images/follow-house-prices-for-your-home--form.png)

7. Select **Save**.

   Your home's card changes to the estimate, with an **Estimate** label and _"Estimate"_ and the
   day of the figure. Its **Value history** page says which area's figures it follows, and how
   recent they are.

   ![The Maple Street house's card now at $388,686.18, with the Estimate chip and Estimate · and the day of the figure.](../images/follow-house-prices-for-your-home--following.png)

## What you'll see

- Your home's value goes up or down when new figures come out, about every three months.
- **Value history** shows one estimate for each three months since your starting value, so **What
  your assets were worth** and your net worth over time follow it too. See
  [Keep the value of your home or car over time](keep-the-value-of-your-home-or-car-over-time.md).
- If your home secures a mortgage, its equity uses the estimate.

## Type a value instead

A value you type always wins. Type a new **Value** in the **Edit asset** form, or add a value on
the **Value history** page. Your home then stops following house prices: the box clears as you
type. Estimates already recorded stay in its history.

To follow house prices again from the value you just typed, tick **Follow house prices in your
area** again before you select **Save**.

To stop without typing a value, untick the box and select **Save**.

## On your phone

In **More**, open **Things you own**. Tap **Follow house prices** under your home's card: the form opens with the box ticked, and **Area** and **Place** under it.

![Edit asset in the mobile app: the value $372,000 on Jun 1, 2025, Follow house prices in your area ticked, State and Ohio chosen.](../images/follow-house-prices-for-your-home--phone-form.png)

![Things you own in the mobile app: the Maple Street house's card at $388,686.18, with the Estimate label.](../images/follow-house-prices-for-your-home--phone-following.png)

## Things that can go wrong

**There's no Follow house prices button or box.**
Whoever runs your server hasn't turned on the house price index yet, or your server hasn't
downloaded it, or hasn't been updated. Ask them. It's only offered for a home you've already added,
and only to owners and members.

**It says "Your server hasn't downloaded the index yet."**
The house price index was only just turned on. Try again in a few minutes.

**It says "Follows house prices in Ohio. No newer figures yet."**
Your starting value is from the last few months, and the figures for the months after it aren't
out yet. Your home keeps its value until they are.

**It says "The index has no figures for this area that far back."**
Your starting value is older than the figures for that place. Try the state instead of the metro
area, or start from a more recent value.

**It says "A newer value is already recorded."**
You typed a value older than one your home already has. The newest value you typed is where the
estimate starts. Start from that one, or delete the newer value on the **Value history** page first.

**It says "The latest figures moved this estimate more than expected, so the last one is kept."**
New figures would have moved your home's value by more than a quarter at once, which is unusual, so
Nightjar Budget kept the last estimate. Check the value. Type one if you know it, or untick the box,
save, then tick it again to start afresh.

## Related

- [Turn on the house price index](turn-on-the-house-price-index.md)
- [Keep the value of your home or car over time](keep-the-value-of-your-home-or-car-over-time.md)
- [Track what you own](track-what-you-own.md)
- [See your net worth](see-your-net-worth.md)
