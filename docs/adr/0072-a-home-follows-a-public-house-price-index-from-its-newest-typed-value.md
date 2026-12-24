# ADR-0072: A home follows a public house price index from its newest typed value, and the estimates are value entries

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (decision on #150: _FHFA, opt-in, a typed value always wins_;
  rules from #63)
- **Builds on:** [ADR-0016](0016-self-hosted-open-source-product.md), [ADR-0050](0050-live-metal-prices-are-an-opt-in-server-side-call-carrying-only-a-symbol.md),
  [ADR-0071](0071-investments-are-valued-from-holdings-or-the-bank-and-prices-are-an-opt-in-keyed-feed.md)

## Context

A home is usually a household's largest asset, and its value was only ever typed by hand. The
owner asked for homes and cars to update themselves (#63), with these rules: opt in per asset; keep
history as a manual change does; a failed lookup keeps the last value and never sets it to zero;
editing the value by hand turns the refresh off; and a sanity bound on each change. #63 left the
provider open. Free valuation APIs for a house are scarce, keyed and rate-limited, and every one of
them needs the home's address.

The FHFA House Price Index is a free, keyless, public dataset. FHFA publishes it monthly as one CSV
(`hpi_master.csv`) holding every series. The ones a home can follow are quarterly, purchase-only
for every state and the 100 largest metro areas, and all-transactions for every metro area. The
monthly purchase-only series covers only the nation and its nine census divisions. Because the file
is whole and public, downloading it says nothing about any household. It describes an area, not a
house. The FHFA host could not be reached from the build environment, so the layout is taken from
FHFA's documentation, and the parser finds columns by name and refuses anything unexpected.

Four questions had to be settled. Where does the estimate start from? Where do the estimates live?
How does a typed value win? And what does a client a release behind do with a home that follows
the index?

## Decision

- **Off by default.** The administrator switches the house price index on in Admin → This instance
  (`instance_settings.house_price_index_enabled`, V77). The switch says the host, that the file is
  downloaded once a month, that nothing about the household is sent, and that FHFA sees the
  server's IP address. With it off, the server makes no request.
- **The server downloads the whole file**, one `GET` with no argument at all
  (`HousePriceIndexSource.download()`), from `BUDGETOWL_HOUSE_PRICE_INDEX_URL`, which is checked at
  start-up as ADR-0050's URLs are. No redirects are followed. A 120 s deadline covers the whole
  exchange, and the read stops at 64 MB. The body is parsed as it arrives and is never held whole.
- **Only what a home can follow is stored**, in household-independent tables. That is the
  traditional quarterly purchase-only and all-transactions series for states and metro areas, not
  seasonally adjusted. A file that is not the shape it must be is refused whole. A file covering
  fewer than 50 state or 100 metro series is refused whole. A series that moves more than ×1.5 in
  a quarter, or revises a stored quarter by more than ×1.25, keeps the stored one. A series the
  file lacks is kept. So a failed or strange download never takes away the index a home follows.
- **Each home opts in on its own** with an area: a state or a metro area. Purchase-only is used
  when it reaches back to the starting quarter, and all-transactions otherwise. The chosen series
  is recorded on the home.
- **The start (the anchor) is the home's newest typed value.** For every stored quarter after the
  anchor's quarter, the home is worth `anchor × index(Q) ÷ index(anchor quarter)`, rounded
  half-even once.
- **The estimates are value entries with a new source, `INDEX`**, dated the last day of their
  quarter. The home stays valued `MANUAL`, because its value is its latest entry. Value history,
  equity, net worth and net worth history therefore read the estimate unchanged: history is kept
  as a manual change keeps it (#63). A new nullable column, `assets.estimate`, says that an
  automatic estimate adds entries to the home; another kind of asset can use it later.
- **The estimate owns its entries after the anchor.** Each refresh rewrites them to match the
  index as FHFA now publishes it, because FHFA revises past quarters. It touches nothing else.
- **A typed value always wins.** A value typed as the home's newest typed value removes the
  estimates from its day on and stops the estimate. Starting again starts from it. A value typed
  for an earlier day is history. A start from a value older than one already typed is refused. An
  estimate cannot be deleted while it is followed. Deleting the anchor stops the estimate and takes
  the estimates made from it.
- **A refresh is bounded.** A refresh that would move a home's newest estimate by more than ×1.25
  from the one recorded is held back. The recorded estimates are kept, and the home says so.
- **Older clients keep working.** `estimate` on `PATCH` is three-way, as `debtId` is, so a client
  that never sends it changes nothing. A `PATCH` that echoes the home's current value and its day
  is not a typed value.
- The refresh is a background job: a check every 10 minutes, a download every 30 days, a retry
  after a day, and a download at the next check after the switch is turned on. Each home is
  re-estimated in its own transaction under its row lock. The job is registered with System health
  (ADR-0070).

### Amended 2026-12-24, after the security review

- **The bound cannot be skipped.** A refresh is bounded against the starting value when no
  estimate is recorded yet, so a first estimate after a gap is held to ×1.25 too. A refresh never
  removes an estimate: an index that no longer reaches the starting quarter changes nothing, and
  one that would drop a recorded quarter is held back.
- **A series may not drop a quarter already stored**, and a step across a gap of n quarters is held
  to ×1.5ⁿ. A file is also refused past 60 states, 1,000 metro areas, 400 quarters a series, or an
  index that rounds to 100,000.
- **An echo is judged by the current entry's source**: an `INDEX` value repeated on the same day is
  not a typed value, whether or not the home still follows the index.
- A download that stores no series renames no place and is not recorded as stored. The refresh
  runs on a thread of its own.

## Alternatives considered

| Option | Why not |
|---|---|
| A property valuation API (RentCast, Zillow, ATTOM) | Each needs the home's address sent to a third party, an account and a key. Most limit use, and Zillow has no public API. Left as an opt-in follow-up with its own disclosure |
| Valued `HOUSE_PRICE_INDEX` instead of `MANUAL` | Today's clients send `valuation: MANUAL` with the value when the stored valuation differs, so a 0.6.x phone renaming a home would switch the index off and record a typed value |
| Compute the estimate on read, as a metal's value is | Value history, the trend and net worth history read entries. A second path through every one of them would be needed, and turning the estimate off would erase the history the household saw, against #63 |
| An explicit anchor stored on the home, any date | A value typed after it would interleave with the estimates and win between quarters, so the current value and today's history would disagree. Starting from the newest typed value keeps one rule: the newest typed value is where the estimate starts |
| Monthly purchase-only | It covers only the nation and the census divisions, not states or metro areas |
| Seasonally adjusted | Purchase-only has it and all-transactions does not, so one home could follow a different kind of series than another. A value as of a day is a not-seasonally-adjusted fact |
| Follow redirects to the same host | Consistency with ADR-0050. An administrator whose download fails because FHFA moved the file sets the environment variable |
| Download only the area followed | The file is published whole. Asking for one area, were it possible, would tell FHFA where the household lives |

## Consequences

**Good:** a home's value can follow its market with no account, no key and nothing about the
household leaving the server. An instance with the switch off behaves exactly as before, and every
existing asset and entry is unchanged. Equity, net worth and every history read the estimate with no
change of their own.

**Bad / costs:** an estimate describes an area, not a house. It is labelled as one with its area and
quarter, and the household can type a value at any time. A second background job, and an outbound
path to FHFA that operators may have to allow. Revisions rewrite the estimates after the anchor, so
the history of the last few quarters can shift slightly from one month to the next. A legitimate
move past ×1.25 between two downloads is held back until the household starts again. The layout of
the file is from documentation and not yet checked against the live file. A change in it refuses the
file and keeps the stored index rather than guessing.

**Follow-ups:** confirm the column layout and the URL against the live file on the owner's
instance; an opt-in property-specific estimate (RentCast), keyed by the self-hoster; ZIP-code
indexes, which FHFA publishes as a separate file.
