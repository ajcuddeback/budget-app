# ADR-0082: Synced transfers and card payments pair themselves when the match is unambiguous, and ask otherwise

- **Status:** Accepted
- **Date:** 2026-12-25
- **Deciders:** Repository owner
- **Supersedes:** the part of [file-import.md rule 12](../features/file-import.md#12-pairing-two-rows-into-a-transfer)
  that says "Matching stays manual. Nothing suggests", **for rows a bank sync wrote**, and
  [bank-connections.md rule 28](../features/bank-connections.md)'s "Never creates a transfer"
- **Related:** ADR-0033 (a transfer is a linked pair), ADR-0045 (money that moves moves an account),
  ADR-0066 (bank connections), ADR-0076 (rules label synced rows), #162

## Context

The owner pays a credit card from a bank account. With a bank connection, the card's side (money
in) and the bank's side (money out) arrive as two separate synced rows, often a day or two apart:
the card posts the payment first and the bank a business day or two later. Rule 28 made sync never
pair anything, so both rows sat in the ledger as an uncategorised deposit and an uncategorised
outflow, looked like income and spending, and waited for somebody to pair them by hand. In the
owner's words: *"with auto mode it could take a day or two for the payment to hit my bank... So how
does it know where it got paid from?"*

Rule 12 said nothing suggests a partner because a wrong guess silently changes what a household's
reports say. That worry is real for typed and file-imported rows, which carry no trustworthy date
and are often entered twice. Synced rows are different: each is the bank's own record, once
(rules 20–21), with the bank's date and amount, and both accounts are ones the household linked.

## Decision

**After every sync, two synced rows in two different bank-linked accounts of the household are
paired into a transfer when the match is mutual and unique; when it is not, the person is asked
with one tap; nothing is ever guessed.**

1. **Who may take part.** Rows a sync wrote (`sfin1:` identity), in a currently linked, unarchived
   account, dated within the last 30 days, that nothing else uses: not a transfer leg, not a
   balance correction, not reconciled, linked by no plan item, not a card item a payment has paid,
   not in an open *Same one?* question, and not answered about (below).
2. **Partners.** Different accounts, one currency, equal and opposite amounts (`compareTo`), dates
   **at most 5 days apart either way**. Five, because a bank's side of a card payment usually posts
   one to three business days after the card's, a weekend and a holiday stretch that to five
   calendar days, and SimpleFIN itself advises about five days of overlap between fetches. Rule 22's
   three days is for one row seen twice in one account, which is a different question. A wider
   window would pair unrelated rows of a common amount.
3. **Automatic only when mutual, unique and clearly one movement.** Each row has exactly one
   partner, and it is the other; and into a card, the card's line reads as a card payment and the
   bank's row is uncategorised or reads as a card payment itself, while between two bank accounts
   neither row has a category (a person or a rule already
   filed it). Otherwise it is asked, with the one candidate shown. Money arriving on a card that
   names a refund, a reward, cash back or interest is never paired, offered or asked about. Then the two are paired **through the same code as the hand pairing** (rule 12:
   `TransferService.pair`), so every guard and the `V15` trigger apply, each row keeps its own date,
   amount and bank identity, and a bank row's payee and category are kept aside (`V69`). A pair on
   a card from a non-card account then **settles the card through the one settlement path every
   card payment made by pairing takes** (`CardPaymentSettlement`): the card leg pays the unpaid
   items oldest first, and the card's debt payment and bill follow through `CardPaymentEffects`,
   dated on the card leg. The hand pairing from the ledger, the matcher, an answered question and an
   import's pair all call it; what it allocated is recorded against the pair
   (`card_settlement_allocations`), and splitting or undoing the pair takes back that and only
   that (else `409 card-payment-allocated`, reason `paid-since`: *"Undo the later card payment
   first, then split this one."*). Another payment paying other items on the same card never
   blocks it. **Hand pairs made before 0.8.0 settled nothing and stay as they are**: there is no
   backfill, and they split exactly as before. Across two currencies the pair stands and settles
   nothing, as Pay a card refuses a source in another currency. **An import's pair split by hand**
   now releases its items (the database used to refuse that split); undoing the import afterwards
   skips the split pair and still succeeds.
4. **Otherwise asked, never guessed.** A row with two or more partners is *"Which account paid
   this?"* in the one *Needs you* list, with each candidate; choosing one pairs them as in 3;
   *None of these* is remembered and the row is never asked about or paired automatically again.
   The question is asked about the money that arrived; the leaving side asks only when the doubt is
   its own.
5. **A card payment with nothing to match** (money arriving on a card whose text reads as a payment)
   is labelled *Waiting for the payment from your bank* until the window has passed, then becomes
   *"Paid from an account Budget Owl doesn't track?"* in *Needs you*. *Yes* marks it: it stays out
   of *Needs a category* and is never matched; it is not a transfer and moves no other account.
   **The owner's decision (2026-12-25): it settles nothing.** The card's charges stay unpaid, no
   debt payment is logged and every balance stays as it is, so the card reminders (#23) keep coming
   for those charges. The screen says so: *"Marked as paid from outside. Card charges stay unpaid."*
6. **Quiet, and undoable.** Automatic pairs are reported as one line on Home, *"Budget Owl matched
   N things from your bank · Review"*. Review lists them with **Undo**, which takes back the card
   settlement the pair made (and only that), splits the pair so both rows are exactly as before,
   payee and category included, and remembers the two rows: they are never paired automatically,
   or offered as a choice, again. A pair somebody splits or deletes by hand is remembered the same
   way, because the record of the pair outlives it.
7. **Typed and file-imported rows keep rule 12.** They are never candidates, so typing or importing
   a row starts nothing; the hand pairing is unchanged.
8. **Who acts.** A sync someone started pairs as that person. A scheduled sync pairs as the member
   who connected the bank, only while that person is still a member of the household who may
   write; otherwise nothing is paired. A `VIEWER` never writes anything here (`403`).
9. **No setting.** A household that does not want a pair undoes it; the owner asked for this to be
   the default, and the brief's simplicity rule is defaults over settings.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep matching manual (rule 12 as it was) | The owner's problem: synced card payments look like income and spending until someone finds and pairs them |
| Pair the closest candidate when there are several | A guess. Two equal transfers a day apart are common (rent split, a savings sweep), and the wrong pair silently misstates two accounts' history |
| Ask about every match, even unique ones | Every card payment becomes a chore; the owner asked for auto-pairing when it is unambiguous |
| Include typed and file-imported rows | A typed row is often the same money the bank will send later (rule 28a's "Same one?"), so pairing it first would leave a duplicate to be found; an import has its own review that asks |
| A household setting to turn it off | Not asked for; Undo covers a household that disagrees with a pair, and a setting is a screen nobody reads |
| Store the refusals in their own table | The pair record already names both rows and outlives the transfer; one table is the notice, the undo and the memory |
| Lock only the two accounts of each pair | Two syncs could each decide a different pair for one row before either wrote; locking every linked account first (in UUID order, as the sync writer does) makes the second decide on what the first did |

## Consequences

**Good:** a card payment or a transfer between linked accounts is right in the ledger the moment
both sides have arrived, with no step. A wrong-looking pair is one Undo away and never comes back.

**Bad / costs:** another automatic writer touches the ledger; it shares the hand pairing's code so
there is one set of rules, but it needs the account locks every time. A match token offered in an
open sheet is not stored (rule 30), so the matcher cannot see it: if it pairs that row first, the
sheet's save is `409 bank-match-stale` and asks again, and the row is never used twice. The
30-day look-back means an older pair still needs the hand pairing. Splits (#96) are not on `main`
yet; `BankPairRowRepository.NOT_IN_A_SPLIT` is where a split row is excluded when they land.

**Follow-ups:** Flyway runs without
`outOfOrder`, so V90 must merge after V84–V89 or those will be refused on an upgraded instance.

## Amendment (2026-12-30): a line that names the other account, always asking, and the hand path's suggestion

**Context.** The owner's savings and checking sides of an overdraft transfer (values invented:
−$612.40 on Joint Savings, "Overdraft: To Joint Checking 4412"; +$612.40 on Joint Checking the same
day) were never paired, while plain transfers between the same two accounts were. The cause, from
the code: decision 3 pairs two bank accounts' rows on its own only when **neither row has a
category**, and a rule scoped to checking that files "overdraft" lines (written for the bank's
overdraft fees) also filed the checking side of the transfer. The match was then asked about the
**checking** row (*"Which account paid this?"*), so the savings row, the one that read as spending,
stayed in *Needs a category* and counted against the budget with nothing on it. Every other cause
was checked and ruled out or kept: the matcher reads every candidate of the household's linked
accounts over its 30-day look-back whichever sync wrote it (`theOtherSideWrittenByAnEarlierSync…`);
savings accounts are not treated differently (only `isCard` is read); a scheduled sync pairs as
decision 8 says; two equal partners are asked (`twoEqualDepositsAreAskedAbout…`); a partner used by
something else, a different amount or a date more than 5 days off is not a partner, as before.

A card payment had the same shape from the bank's side: a bank's own line for it often names only
the card (`ACH: NORTHBANK CREDIT CRD`), with none of the payment words, so it neither waited for
the card's side nor was asked about for a card kept by hand (#176, G11).

**Decision.**

1. **A line that names the other account is clearly one movement.** Between two bank accounts
   (neither a card), a mutual, unique pair is made automatically even when a rule, a person or the
   bank filed a row under a category, when all of these hold (`PairMatcher.namesTheOther`):
   - the **leaving** line says money moved: `TRANSFER`, `TRANSFERS`, `XFER`, `XFR` or
     `OVERDRAFT` as a whole word, or `TO` / `FROM` straight before an account word (`ACCOUNT`,
     `ACCT`, `CHECKING`, `CHK`, `CHQ`, `SAVINGS`, `SAVING`, `SAV`, `SAVER`, `CURRENT`) or a
     masked account number. Bare `TO` and `FROM` are on nearly every merchant line;
   - either line names the other row's account by its **last four digits** as a whitespace-separated
     token that is exactly those four digits, optionally after a mask (`x…`, `*…`, `•…`, `…` or two
     or more dots), with at most an opening bracket before it and a closing bracket, comma,
     semicolon or full stop ending the token after it, and not straight after a token that is all
     digits (`To Joint Checking 4412`, `x4412`, `•4412`, `acct ending 4412`). Never inside a longer
     token (`IB0A4412CD`, `4412.00`, `12/28/2026`, `800-555-4412`, `94103-4412`, `REF:4412`), never a
     store or check number (`#4412`), never the last group of `800 555 4412`. `CHECK 4412` is refused
     by the transfer-word rule;
   - **no other account of the household** has the same last four: every account counts, archived,
     unlinked and kept by hand included, so a hand-kept card ending in the same four makes the digits
     no evidence;
   - neither line names a refund, a reward or interest.

   The category and payee are kept aside exactly as before (`V69`), so **Undo** puts them back on
   both rows and remembers the two rows.
2. **Always asked, never silent, about the row that reads as spending.** A mutual, unique pair
   between two bank accounts that is not clearly one movement is asked about the **leaving** row:
   *"Transfer to {account}?"*, with **Yes** (the one candidate, through the
   answer endpoint and `TransferService.pair`) and **No** (*None of these*, remembered).
   `GET /api/bank-pairs` adds `questions[].kind`: `IS_TRANSFER` for this, `WHICH_ACCOUNT` for every
   other question; absent from an older server, which reads as `WHICH_ACCOUNT`. Into a card the
   question is unchanged.
3. **A bank's own card-payment line is read on the leaving side** for pairing and asking. A row leaving a bank account
   reads as a card payment with the payment words, or with `CREDIT CARD`, `CREDIT CRD`,
   `CRCARDPMT`, `CARDPMT` or `CC PYMT` (`PairMatcher.looksLikeCardPaymentLeaving`), never with a
   refund, reward or interest word. That reading pairs a filed bank row into a card (decision 3),
   asks *"Was this a payment to {card}?"* for a card kept by hand, and lets the row wait (4). Money
   arriving on a card still needs a payment word.
4. **The bank's side waits for a linked card's, and is not spending meanwhile.** An uncategorised
   row leaving a bank account, with no partner, waits for a linked card's side only when it
   **plainly pays one of the household's open linked cards in its currency**
   (`PairMatcher.paysALinkedCard`): a card phrase (`CREDIT CARD`, `CREDIT CRD`, `CRCARDPMT`,
   `CARDPMT`, `CC PYMT`), or a payment word **and** the line naming a linked card: the card's
   account name or the bank's name for that account, each only when it has at least two words (a
   one-word name such as "Tesco" is also a shop's) and a word beyond generic
   card vocabulary (`CARD`, `CREDIT`, `DEBIT`, `VISA`, `MASTERCARD`, `AMEX`, `BANK`, `ACCOUNT`,
   `CHECKING`, `SAVINGS`, the payment words, …), or the card's last four as a token (decision 1's
   token rule, unique across the household). The card's **bank's** name is never evidence ("CAPITAL
   ONE AUTO PMT" names the bank, not the card). A payment word alone never waits: a utility, the
   rent or a loan says *payment* too, and a line with `LOAN`, `MORTGAGE`, `MTG`, `AUTO`, `STUDENT`,
   `LEASE` or `RENT` never waits at all ("AUTO PAY", "AUTO PMT" and "AUTO PYMT" read as `AUTOPAY`,
   a payment word, not a loan). Over by's split by account leaves out the same held rows, so it
   agrees with *Not in plan*. It shows as *Waiting for the card's side* for the 5 days of the window (`waiting[].side:
   BANK`, only ever `WAITING`; absent reads as `CARD`). It is never asked about and never answered
   *paid from outside* or *None of these* (`409 bank-pair-stale`), because remembering it would
   leave the card's side to be asked *paid from outside* later.

   **The owner's decision (2026-12-30): while it waits, it is held out of the month's figures**:
   out of *Not in plan* and so out of *Left*, in What's left, Home and the check-in, the way a
   paired transfer is (`HeldOutOfSpending`, read by `UnplannedSpendingService`, implemented by
   `WaitingCardPaymentHold`). Past the window it is an ordinary row again and counts as before;
   once paired it is a transfer and counts as one. Reports' income and spending are not changed:
   they read history, where five days of waiting have passed. **The weekly check-in does not hold
   it out**: its `weekSpending` counts the row, so the surplus the check-in can move into a goal is
   only ever under-stated, never over-stated (`UnplannedSpendingService.groups` and `counted` hold
   nothing out).
5. **The hand path suggests, and only for a synced row.** `GET /api/bank-pairs/rows/{id}/suggestions`
   lists, for a row a sync wrote, the synced rows the pair would take that are equal and opposite
   in another open account of the same currency, dated within 31 days either way (bounded in the
   query), nearest date first, never a pair
   somebody undid or split, at most 10. *This is a transfer…* lists them first, tagged *Same
   amount*, then the ledger's rows in ledger order, on the web and the phone. **Nothing is
   preselected or applied**; the person still taps a row and *Pair these two rows*. The list on
   both clients shows only rows the pair would take (another account, the other way round, not a
   leg, not a balance correction); a row in another currency stays listed, because a transfer may
   cross currencies (ADR-0033). **A typed or imported row keeps rule 12**: nothing is suggested or
   ranked for it, and a typed row is never suggested.
6. **A pair of two synced rows split by hand is remembered**, like an undone match: the split
   publishes `SyncedTransferSplit` in its own transaction, and `SplitPairMemory` writes a
   `bank_auto_pairs` record, chosen and undone at once, unless one already names the two rows. The
   matcher never pairs them on its own again and the hand path never suggests them. No migration;
   the record shows no notice.
7. **Existing rows: no migration.** The matcher already re-decides every candidate in its 30-day
   look-back on every sync, so the first sync after the upgrade pairs what (1) now makes clear, and
   the questions of (2) show at once, because `GET /api/bank-pairs` is derived when read. Nothing is
   paired by the upgrade itself; rows older than 30 days are left to the hand path, which now
   suggests their partner.

**Consequences.** One more way to pair without asking, bounded by the same mutual-and-unique rule
and refused when the last four are shared. A rule's category on one side no longer stops an
obvious pair; Undo remains one tap and permanent. Hand-kept card *debts* without a card account are
not yet suggested from *Match to a bill or debt*; that is a follow-up.
