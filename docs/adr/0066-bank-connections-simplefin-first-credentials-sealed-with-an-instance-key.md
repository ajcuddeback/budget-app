# ADR-0066: Bank connections: SimpleFIN first, credentials sealed with an instance key

- **Status:** Accepted
- **Date:** 2026-12-23
- **Deciders:** Repository owner
- **Amended by:** [ADR-0077](0077-the-server-keeps-the-connections-key-in-its-own-key-file.md) —
  the key now comes from the environment or a key file the server makes itself, and an Admin switch,
  not the key, turns the feature on (decision 2); and by
  [ADR-0087](0087-pending-bank-rows-are-shown-outside-the-ledger-and-never-counted.md) — pending rows
  are fetched and shown outside the ledger, never written to it (decision 4)

## Context

[ADR-0020](0020-bank-connections-use-user-credentials.md) fixes the model: the user's own
aggregator credentials, read-only, opt-in, pluggable providers. Building it needs a first provider,
a way to keep its long-lived secret, a guard on outbound requests made to user-supplied URLs, and
rules for what a feed may write. The behavior is in
[bank-connections.md](../features/bank-connections.md).

## Decision

1. **SimpleFIN is the first provider**, behind a `BankDataProvider` interface. A person can get it
   for personal use with no company, it is read-only, and it covers US and Canadian banks.
2. **The access URL is sealed with AES-256-GCM** under `BUDGETOWL_CONNECTIONS_KEY`, held in the
   environment, with a random nonce, AAD binding connection and household, and a previous key for
   rotation. No key, no feature; a wrong key destroys nothing.
3. **Outbound requests go only to allowlisted HTTPS hosts on port 443**, directly (no proxy), with
   no redirects, only public addresses, a total deadline and size caps.
4. **Pending transactions are not synced.** Only posted ones.
5. **Posted rows are written straight in, except likely matches**, which are held until a person
   answers "Same one?" (as [ADR-0059](0059-an-import-acts-on-a-recorded-row-only-on-a-per-row-answer.md)
   requires for imports).
6. **A credential stops being used when its standing is in doubt:** its owner loses the `OWNER`
   role, or the database is restored.

## Alternatives considered

| Option | Why not |
|---|---|
| Plaid first | Requires a company and production approval (ADR-0020) |
| GoCardless Bank Account Data first | Covers the EU and UK, not the US or Canada. Possible later provider |
| Encrypt in the database (`pgcrypto`) | The key passes through SQL, so it is within the database's reach (server, statement logs) |
| OS keyring | Not available in containers |
| Store the access URL in plaintext | A database dump would grant read access to the user's bank data |
| Let any HTTPS host be claimed | The token is user input; the server could be pointed at internal services |
| Honour the system HTTP proxy | The proxy resolves the name, so the address check no longer controls where the request goes |
| Keep syncing when the connecting owner leaves | It is that person's bank access, under their SimpleFIN account |
| Sync pending transactions | They change amount, date, text or vanish, so rows would need rewriting after people had worked with them |
| Hold every synced row for review | Keeps the manual step the feature exists to remove |
| Write likely matches too | Double counts what was already typed, moving balances wrongly until someone notices |

## Consequences

**Good:** no transaction typing for linked accounts. A database backup alone does not expose the
credential. A fresh instance makes no outbound call.

**Bad / costs:** one more secret the operator must keep outside the backup, and losing it means
reconnecting. Banks outside SimpleFIN's coverage still use file import. Purchases appear only once
posted. A held row leaves the balance short of the bank until answered. A self-hosted bridge on a
private address cannot be used, and neither can a server that can only reach the internet through a
proxy. SimpleFIN's limits and availability are outside our control.

**Follow-ups:** the threat model is in the feature doc (ADR-0020); confirm the open questions in the
feature doc at the first real connection; other providers as separate slices.
