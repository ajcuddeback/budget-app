# ADR-0071: Investments are valued from their holdings or from the bank, and prices are an opt-in, keyed feed carrying only tickers

- **Status:** Accepted
- **Date:** 2026-12-23
- **Deciders:** Repository owner (decision on #99: "SimpleFIN plus price feed")

## Context

Brokerage and retirement accounts are usually the largest line in a household's net worth, and
until now their value was typed by hand: as an `OTHER` asset, or as an `INVESTMENT` account whose
balance is a sum of ledger rows (`accounts.md`, open question 2: a holding changes value without a
transaction). #99 asks for positions by ticker and quantity, with dated Bought and Sold entries as
metals have (#80), a value of quantity × price, an allocation by type, and net worth history that
reads what was held each day. The owner chose two sources of value: **SimpleFIN** (bank connections,
ADR-0066), which reports each brokerage account's balance and, through SimpleFIN Bridge, possibly
its holdings; and **an opt-in price feed**, following live metal prices (ADR-0050).

Three questions had to be settled.

1. **Where do holdings live: on an account, or on an asset?** An account's balance is
   `openingBalance + Σ transactions`, and every money feature reads it (What's left, goals, the
   check-in, Correct balance, the bank's balance comparison). A market value is not that number.
2. **How does a bank's balance for a brokerage reach Budget Owl?** The bank spec says "nothing is
   ever corrected automatically" (rule 32): a difference between the bank's balance and the ledger
   is shown and the household decides. For a brokerage, the difference is the market moving, and a
   ledger row for it would be a fake transaction (CLAUDE.md #13 says money that moves records a
   transaction; a price change moves no money).
3. **Which price provider?** Unlike metals, whose four symbols can all be asked for to hide what is
   held, tickers are tens of thousands: asking only for what is held tells the provider which
   tickers this server's household holds. No free, keyless, documented stock price API with terms
   that allow this use was found. A provider that needs a key means a secret.

## Decision

**An investment is an asset of a new kind, `INVESTMENT`.** It is valued in one of two ways:

- `MANUAL` — its latest value entry (`asset_values`), as a home is. An entry is typed by a member
  (`source = MANUAL`) or **recorded by a bank sync** (`source = BANK`, new).
- `HOLDINGS` (new) — Σ over its positions of quantity on the day × price on the day, each rounded
  half-even to the currency's minor unit, plus its cash line. On a day before its first Bought or
  Sold entry it is still worth its value entry in effect then, so an investment **keeps its manual
  value until positions are added**, and its history before them is not rewritten.

Positions, their dated entries and their typed prices are household data in new tables (V74). The
ledger is never touched: an `INVESTMENT` **account** stays a ledger account exactly as before.

**A brokerage linked through a bank connection is linked to an investment asset, not to an
account** (a fourth choice on *Link accounts*, *Track as an investment*, in its own table, V75).
Each sync records the bank's balance as that investment's value for the balance's day, a `BANK`
value entry. Rule 32 is unchanged for accounts and does not apply here, because nothing in the
ledger is corrected: the bank's figure **is** the market value, it is recorded as a valuation and
labelled as one on screen (*From your bank. This is what it's worth; no money moved*). No
transaction is ever written for an investment link. If the bank also sends a `holdings` list, the
positions are filled in from it, marked as from the bank, with Bought and Sold entries for the
differences and the bank's price per share; anything in it that cannot be read is ignored, and a
bad list never fails a sync. A bank-linked investment is valued by the bank (`MANUAL`), its
positions then say what it is made of.

**Prices come from Tiingo's end-of-day API, opt-in and off by default**, switched on by the instance
administrator in Admin → This instance, and **only when the self-hoster has set their own Tiingo API
key** in `BUDGETOWL_SECURITY_PRICES_API_KEY`. The key is never in the repository, never in the
database, never in a response or a log; it is sent only as the `Authorization` header to the
configured host. The rest is ADR-0050's pattern: the server calls, never a client; the base URL is
an environment variable (`BUDGETOWL_SECURITY_PRICES_BASE_URL`, default `https://api.tiingo.com`)
checked at start-up; no redirects; one deadline; a body cap; streaming JSON; the price read from its
text, plain decimal only; plausibility checks; the last good price kept; a background job that calls
nothing while the switch is off. **Only tickers are sent**: one `GET` per ticker, carrying the
ticker in the path and nothing else, for tickers held in a USD investment valued from its holdings,
at most every 12 hours each. The switch says, before it is turned on, that each request carries the
key as well as the ticker, so **the key ties every ticker to this instance** and the provider learns
which tickers are held on it; that it can see **roughly when a ticker starts and stops being held**
(when requests for it begin and end); and that it sees the server's IP address. Quantities, values
and names are never sent.

**Plausibility.** A closing price must lie within ×10 of the lowest and of the highest stored for
that ticker with a day in the past 7 days, so steps each under ×10 cannot walk past ×10 within a
week; after a gap, the latest stored price is the reference. A ticker's first closing price, with
none stored, is judged against the latest typed or bank price for it (USD, dated in the past 30
days) when there is one. That anchor can be wrong, and so can the latest stored price after a gap
(a reverse split during an outage, or one bad price kept), so either may refuse but not block:
refused prices are kept, and three that agree (within ×1.5) on three days of a fortnight override
it.

**The sync and the investment's rows.** A sync records each tracked investment in its own
transaction so one cannot fail the rest, and does so before it locks any account, with lock waits
bounded at 2 s: a member's sale holds the investment while it waits for the account it pays into, so
a sync holding that account while waiting on the investment from a second connection would hang
both, unseen by Postgres. A record that cannot get its rows is skipped, flagged and tried next sync.

Without a feed and without a bank, a member types a price for a position, or keeps the manual value.

## Alternatives considered

| Option | Why not |
|---|---|
| Holdings on the `INVESTMENT` account | Its balance would have to mean two things. Either the ledger grows market-movement rows (fake transactions, CLAUDE.md #13) or every money feature learns that one account type's balance is not its balance. An asset already has valuations, value history, net worth and its history |
| Link the brokerage to an `INVESTMENT` account and correct its balance on each sync | A balance correction is a ledger row (ADR-0065) and would say money arrived when a price moved. It is exactly what rule 32 forbids, for the reason it forbids it |
| Link to an account, and value an asset from the account's bank balance | Net worth would count the account and the asset; one of them would have to be hidden, and the brokerage's buy and sell rows would arrive in the ledger as spending |
| Yahoo Finance, Google Finance | No public API; scraping is against their terms |
| Alpha Vantage | 25 requests a day on the free tier, and the key travels in the query string, where proxies log it |
| Finnhub, Twelve Data, Polygon | Usable free tiers, but mutual funds are missing or paid, or the key is a query parameter. Kept possible by the interface |
| Stooq (keyless CSV) | No API terms; a keyless scrape of a site is not something to ship as a product feature |
| Ask for every ticker, to hide which are held | There are tens of thousands; impossible within any free limit |
| Fetch prices in the browser or phone | As ADR-0050: every client would contact a third party, from the user's address, with the key |

## Consequences

**Good:** the largest line in net worth can follow the market with no account anywhere (by typing a
price), with the self-hoster's own key (the feed), or with the brokerage itself (SimpleFIN). The
ledger and every money feature are untouched. An instance with no key, the switch off and no bank
link behaves exactly as before, and existing assets and accounts are unchanged.

**Bad / costs:** a second outbound path, and the first one that discloses something about holdings
(the tickers). It is opt-in, stated at the switch, and needs the self-hoster's own key. Stock splits
and other corporate actions are not modelled: after a split the household records the new shares,
and a price outside ×10 of the week's lowest or highest is refused as implausible until the week
has passed, or a member types the new price. Feed prices are USD only, so they apply to USD investments only (ADR-0022). The SimpleFIN
`holdings` shape is not verified against real data (the documentation host could not be reached), so
it is parsed defensively and anything unexpected is ignored.

**Follow-ups:** confirm the `holdings` shape with the owner's first real brokerage sync; a second
provider behind `SecurityPriceSource`; cost basis, dividends and performance (#99 out of scope);
the system health page's jobs list (#70) should list the price job.
