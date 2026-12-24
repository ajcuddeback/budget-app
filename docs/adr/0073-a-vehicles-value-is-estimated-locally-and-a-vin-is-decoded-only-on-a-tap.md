# ADR-0073: A vehicle's value is estimated locally from a published curve, and a VIN is decoded through NHTSA only on a member's tap

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (#63 *Optional daily value refresh for homes and vehicles*; #151)

## Context

A car's value on Assets is typed by hand, and goes stale: nobody revalues a car every month, so net
worth overstates what the household owns, more each year. #63 asks for an optional refresh, per asset,
with four rules: it is **opt-in per asset**; it keeps **history like a manual change**; a failed or
missing value **never sets it to zero**; and **typing a value turns it off** until it is turned back on.
It also says a valuation lookup has to send the VIN or make/model/year/mileage to a third party, and
asks which provider.

The providers of a car's *market* value (MarketCheck, VinAudit, Edmunds' and KBB's partner APIs) all
need a paid key and receive the VIN and usually the mileage: a commercial service learning which car a
household owns. That is the opposite of privacy by architecture (ADR-0016), and it would make the most
useful version of the feature depend on an account with somebody.

But most of what such a value tells a household is the shape every car follows: it loses value fast,
then slower. That shape is published, and needs nothing sent anywhere.

Separately, the details of a car (year, make, model, trim) are tedious to type and are exactly what a
VIN encodes. The US government's NHTSA runs **vPIC**, a free, keyless decoder
(`https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/{VIN}?format=json`).

## Decision

**1. The value is estimated on the server from a documented depreciation curve, and nothing is sent.**

- A declining balance, **15 % a year** by default; a car **bought new** loses **20 %** in its first year
  (or the yearly rate, if more); between year ends it falls in **twelve equal monthly steps**; it never
  falls below **10 %** of where it started. Exact `BigDecimal` arithmetic — integer powers and a linear
  step, no roots and no `double` — **rounded half-even to the minor unit once** (ADR-0006).
- **Why these numbers.** The sources disagree, and more so since used-car prices rose in 2021–2023:
  - Kelley Blue Book (*kbb.com/car-depreciation*): many vehicles lose "about 20 % or more" in year one.
  - Experian, quoting KBB data (*experian.com/blogs/ask-experian/how-much-do-cars-depreciate-per-year*):
    16 %, then 12, 11, 9 and 7 % in years two to five.
  - CARFAX (*carfax.com/buying/car-depreciation*): the long-quoted rule of thumb of about 20 % in the first
    year and roughly 60 % within five years; its 2026 figures are lower (about 12.5 % in year one, then
    about 5 % a year).
  - Experian and State Farm repeat the 20 % first-year figure.

  We take **20 % for a new car's first year** (the most widely quoted figure) and **15 % a year** after
  (the owner's brief, #151). Five years then lose about 58 %, close to the long-standing "60 % in five
  years". It is **on the conservative side** of current data, which errs toward *under*stating net worth —
  the safer mistake for a budgeting app. The household can set **5 %–40 %** per car, with one decimal;
  outside that range a curve is not a car's. The **10 % floor** stands for scrap and resale value: an old
  car is rarely worth nothing, and the curve should never write zero (#63's rule).
- **Inference.** A household need not say whether it bought new: a model year equal to or later than the
  purchase year means new. Saying wins.
- **Where it starts.** The purchase (price and day), or the latest **typed value** as a new start — how "a
  typed value can become the new starting point" — with no first-year drop then.

**2. The curve is written as ordinary value entries of a new source, `ESTIMATE`.** One per asset per day,
on the start and each monthly anniversary, up to today, where the rounded value changes. So every reader
— the value, its history, the assets trend, net worth and its history, equity against a car loan — needs
no change, and a phone a release behind sees a plain dated value. The curve is **reconciled, not
rewritten**: only the points that differ are deleted or written, so a save of the same settings or a job
run with nothing due changes nothing and marks no history. A day holding a typed value gets no point. A
scheduled job (every 6 hours, no outbound call, off in tests) adds each new monthly point on its day.

**3. One estimate concept shared with the home index.** `assets.estimate` (V77, the home value index
#150) gains `DEPRECIATION`; the valuation stays `MANUAL`. The API field is three-way, like `debtId`:
absent leaves it (every older client), `null` turns it off, a value turns it on. **A typed value that
differs from the current one also turns it off**, and deletes the points dated after it so the typed value
holds from its day; an unchanged value sent back with another edit (as an older client does) is not a
typed value. Both features behave alike.

We do **not** add a vehicle *valuation*: today's clients force a non-metal asset's valuation to `MANUAL` on
every edit, so a new valuation would be switched off, with a typed value recorded, by a mere rename on a
phone a release behind.

**4. A VIN is decoded through NHTSA vPIC, opt-in and only on a tap.**

- **Off by default**; the instance administrator switches it on in Admin → This instance, beside a sentence
  saying exactly what is sent (the VIN, only) and to whom.
- A decode happens **only when a member taps Look up**: never when a VIN is typed or saved, never by a job.
  It sends **only the VIN**, in the path, with a fixed query; nothing else about the car, its value or the
  household. The result fills the form; nothing is stored unless the member saves it.
- The same outbound rules as metal prices (ADR-0050): the base URL from the environment only, `https`,
  checked at start-up; no redirects; one deadline (10 s); a 64 KB cap; a streaming parser with small
  limits; only four string fields read, cleaned and bounded. 20 lookups a member an hour.
- **The VIN is household data**: stored only when saved, never logged, and returned only as its last six
  characters.

## Alternatives considered

| Option | Why not |
|---|---|
| A keyed market-value provider (MarketCheck, VinAudit) | Paid, needs an account, and sends the VIN and mileage to a commercial service. Out of scope here; a follow-up can add one behind the same `estimate` column, opt-in, with the key from the environment |
| Compute the estimate on read, store nothing | Every reader (history, net worth history, the trend, equity) would need to know about curves; the net worth history engine would need a second valuation path. Entries make the curve an ordinary history, as #63 asks ("history the same way a manual change does") |
| A point every day | Simpler to describe, but 365 rows a year per car hits the 1,000-value cap in under three years, and the monthly steps already move the value by the day's worth |
| An exponential curve by the day (`(1 − r)^(days/365)`) | Needs a fractional power, which `BigDecimal` cannot do exactly; a `double` would break ADR-0006, and an approximated root makes results depend on precision choices. Monthly steps between exact year ends are exact and easy to check by hand |
| A per-asset boolean `estimate_on` | Two flags for one idea once homes have an index; one three-way `estimate` keeps both features behaving alike |
| A new valuation `DEPRECIATION` | An older client's rename would switch it off and record a typed value (see Decision 3) |
| Decode the VIN on save, or as it is typed | Sends a VIN the member did not ask to send. A tap is a clear, informed act |
| Decode in the browser or the phone, straight to NHTSA | Each device would reveal its own IP address and need its own network access; the server is the one place the switch, the limits and the parsing rules can hold |

## Consequences

**Good:** a car's value stays plausible with no service involved, no key and no data leaving the house; the
history, net worth and equity follow without new readers; an older phone keeps working; the VIN lookup
saves typing for those who want it and costs nothing for those who do not.

**Bad / costs:** an average curve can be far from one car's market value (a rare car, a high-mileage one, a
used-car price spike); the screen says *Estimated* and *about 15% a year*, and a typed value always wins.
The curve adds up to about 540 rows per car over its life. vPIC knows vehicles sold in the US; elsewhere a
lookup may decode nothing. NHTSA learns the server's IP address and the VIN asked about.

**Follow-ups:** an opt-in keyed market-value provider (MarketCheck, VinAudit), behind the same
`estimate` column, with its key from the environment; mileage-aware curves. The curve job is the
System health job `VEHICLE_ESTIMATES` (ADR-0070).
