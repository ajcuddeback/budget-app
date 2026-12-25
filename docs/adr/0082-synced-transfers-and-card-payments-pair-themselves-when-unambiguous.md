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
