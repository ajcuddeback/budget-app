# ADR-0050: Live metal prices are an opt-in, server-side call that carries only a symbol

- **Status:** Accepted
- **Date:** 2026-11-30
- **Deciders:** Repository owner

## Context

The owner holds gold and silver and asked for their value to follow the market (#36). Every other
figure in Budget Owl is something the household typed or something computed from it. A spot price
is neither: it has to come from somewhere else. This is **the first outbound call the core makes**,
and ADR-0016 says nothing in the core may need a service we operate, an internet connection or a
third-party SaaS; the people who run Budget Owl are unforgiving about anything that phones home.

What a price lookup must not do is the important part. A request that carried a quantity, a
household name, or even the set of metals held would tell a third party what is in somebody's house.
The call also has to be safe against the usual server-side request problems: a configurable URL that
a request could redirect (SSRF), a hostile or broken response, and a slow provider.

gold-api.com offers a free, keyless spot price for XAU, XAG, XPT and XPD at
`https://api.gold-api.com/price/{symbol}`, answering a small JSON object with `price`, `symbol`,
`currency` (USD) and `updatedAt`. It could not be reached from the build environment, so its shape
is taken from its documentation and the parser accepts only what it needs.

## Decision

- **Off by default**, switched on by the instance administrator in Admin → This instance
  (`instance_settings.metal_prices_enabled`, V40). The switch states the host, the symbols, the
  interval, that nothing about the household is sent, and that the provider sees the server's IP.
  With it off the server makes no outbound request at all, and every asset can still be valued by
  hand.
- **The server makes the call**; the browser and the phone never contact the provider.
- **One `GET` per metal symbol, carrying only the symbol in the path.** No query, body, cookie or
  credential. All four symbols are fetched whether or not they are held, so the request pattern
  reveals nothing about holdings.
- **At most every 4 hours per symbol**, from a background check every 5 minutes, never inside a
  user's request or a database transaction. Every try counts, whatever came of it: a failure,
  a refused price or an unforeseen error waits the same 4 hours, so the statement holds while the
  provider is down too.
  Prices are stored, one row per metal per day (V42), and a holding is valued from the stored
  price and shows when it was taken.
- **The provider sits behind a small interface** (`MetalPriceSource`), with gold-api.com as the
  one implementation. Its base URL comes from `BUDGETOWL_METAL_PRICES_BASE_URL` only, validated at
  start-up (`https`, a host, no user info, query or fragment). Redirects are not followed.
- **The response is distrusted**: a 5 s connect timeout and one 10 s deadline over the whole
  exchange, body included (cancelled on expiry); a 16 KB cap; streaming JSON parsing. The price
  must be a JSON number written as plain decimal text — at most 7 whole digits and 8 decimals, no
  sign, no exponent — checked before any `BigDecimal` exists, so a short `1e600000000` cannot cost
  minutes and gigabytes to scale. It is then refused unless it is in (0, 1,000,000), within a
  factor of two of the last stored price from the past week, for the symbol asked and in USD. The
  provider's timestamp is held to [received − 7 days, received + 5 minutes]. A refusal keeps the
  last good price.
- **Prices are USD.** A live-priced holding is a USD asset; in a household whose base currency is
  not USD it is shown in USD and left out of base-currency totals, as ADR-0022 requires.
- **Tests stub the provider** (a local HTTP server and a fake source); the gate never needs the
  network.

## Alternatives considered

| Option | Why not |
|---|---|
| No live prices; type every value | Works, and stays the fallback, but the owner asked for prices and a metal's value moves daily. Typing it is the chore this removes |
| Fetch from the browser or the phone | Every client would contact a third party from the user's own address, the request would be visible to (and changeable by) page scripts, and the phone would need the network policy loosened. The server is one place to configure, cache and audit |
| Fetch only the symbols held | One request fewer per unheld metal, at the cost of telling the provider which metals this instance's household owns |
| A provider that needs an API key | Introduces a secret to store and keep out of logs, and an account with a third party, for no gain over a keyless one. Kept possible by the interface |
| Base URL set in the admin console | A form field that decides where the server connects is the SSRF this ADR exists to avoid; an environment variable is set by whoever controls the host |
| Fetch on read, when a page asks | Ties a page's latency to a third party, and puts an outbound call inside a request |

## Consequences

**Good:** metal holdings follow the market with no account anywhere. The privacy cost is stated
at the switch and is the minimum one: an IP address and four symbols. An instance with the switch
off behaves exactly as before.

**Bad / costs:** a third party's availability and honesty now affect a figure on screen, mitigated
but not removed by the checks and by showing each price's age. The product now has a background
job, and an outbound network path that operators may have to allow. Prices exist only in USD until
exchange rates exist.

**Follow-ups:** a second provider behind the interface if gold-api.com changes its terms; prices in
other currencies with exchange rates (ADR-0039's slice).
