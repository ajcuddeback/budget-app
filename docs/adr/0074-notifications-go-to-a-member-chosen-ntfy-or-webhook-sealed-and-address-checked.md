# ADR-0074: Notifications go to a member-chosen ntfy topic or webhook, sealed, address-checked at every send, and claimed before they are sent

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (#152)
- **Amended by:** [ADR-0077](0077-the-server-keeps-the-connections-key-in-its-own-key-file.md) —
  the instance key is the server's own unless `BUDGETOWL_CONNECTIONS_KEY` is set, so "no key" is now
  rare (decision 2)

## Context

#152 asks for reminders (a bill due soon, a debt payment, bank sync needing attention, a System
health failure) pushed to something a household already runs. A self-hosted server has no email
(conventions: "there is no SMTP server") and must not depend on a service we operate (ADR-0016), so
the push goes to a destination the member names: an **ntfy** topic (a small push server people host
themselves, with phone apps) or a **generic webhook** (home automation, chat bridges).

That makes this the first feature in which **a member, not the administrator's environment, chooses
where the server sends a request**. Metal and investment prices (ADR-0050, ADR-0071) call one host
fixed at start-up; bank connections (ADR-0066) call allowlisted hosts. Here the URL is input, so the
server could be pointed at its own loopback API, the router, the database or a cloud metadata
service. The URL, the topic and the token are also credentials in their own right: anyone holding a
topic on a public ntfy server can read it. And a reminder must arrive once: twice is noise, and a
restart must not repeat yesterday's.

## Decision

1. **Off twice by default.** The administrator switches notifications on in Admin → This instance
   (V79), and each member sets up their own destination in Settings. With either missing nothing is
   sent and the job does nothing.
2. **Destinations are sealed with the instance key** (`BUDGETOWL_CONNECTIONS_KEY`, ADR-0066), so no
   key, no feature. `SecretSealer` gains a purpose-bound form: the AAD is a length-prefixed purpose
   (`budgetowl:notification-destination`), a version, the member and the household. The bank
   credential's AAD is unchanged, and the two cannot open each other's ciphertexts. The URL and the
   token are sealed separately; only the kind and the host leave the server. A saved token may be kept
   across an edit only while the scheme, host and port are unchanged.
3. **Every outbound request is address-checked at connection time**, on exactly the addresses the
   socket uses (one lookup, no second chance for a rebinding answer), and the client is ADR-0066's:
   direct (no proxy), no redirects, no retries, cookies or compression, one 5-second deadline, at
   most the status line, 32 headers of at most 1 KB each and 4 KB of the body read, and the
   connection then dropped unread. Loopback, link-local, unspecified, multicast, reserved,
   documentation, 6to4, known metadata addresses (AWS, Azure, Alibaba, Google Cloud), the Docker
   bridge gateway `172.17.0.1`, the server's real default gateways (read from the kernel's routing
   tables, failing closed when they cannot be read), the first host of each of its subnets and its
   own interface addresses are always refused. **The home
   network is an allowlist, not a switch:** the administrator types up to 10 exact `host` or
   `host:port` entries, and only a destination whose host and port are an entry may resolve to a
   private address (RFC 1918, `100.64/10`, `fc00::/7`; every address it resolves to must then be
   private), use `http://`, or be a single-label name. A name entry trusts that name's DNS for any
   private address on that port, so an IP-literal entry is the one to use where the administrator
   does not control the DNS. The list is shown to the administrator only. The answer is never
   shown to the member: only delivered, or a coarse reason and an HTTP status; a refusal for being
   private and unlisted reads as unreachable, and an unreachable or refused test always takes the
   full deadline, so a test cannot map the network's names.
4. **A message says nothing identifying unless the member asks.** By default no names and no amounts;
   with *Include names and amounts* on, bill names, expected amounts, the Budget Owl names of a
   connection's accounts, a job's name. Never a balance, an account number, a payee or a bank's own
   account name.
5. **Alerts are computed as the member**, through the same household-scoped, membership-checked
   services their screens read. A `VIEWER` may set up their own notifications: it is their own
   setting, and an alert reads only what they can read.
6. **A send is claimed before it is made.** Each alert has a key; a row in `notification_deliveries`
   with a unique `(user_id, alert_key)` is committed, then the request goes out, then the row says
   how it went. A claim left `SENDING` by a crash is never retried. **At most once** is chosen over
   at least once: a lost reminder costs less than a doubled one, and the window is a few seconds.
   Failure backs off per destination (15 minutes doubling to 12 hours). Only a send that failed
   before its connection was made (address refused, connection refused, TLS failed) is retried,
   while its alert still stands, up to five attempts: once connected the request may have been
   written, so a late answer, no answer or an error status is final.

## Alternatives considered

| Option | Why not |
|---|---|
| Email | No SMTP on most self-hosted installs; a mail relay is a third-party service for most people |
| Apple or Google push to the Budget Owl phone app | Needs a push relay we operate, holding a device token for every install (ADR-0016) |
| A default ntfy server (ntfy.sh) | The public server can read every message on a topic; nothing should go anywhere until the member chooses where |
| Store the URL and token in plaintext, like the host | A database backup would then let anyone read or post to the household's topic |
| Check the address once, when the URL is saved | DNS changes; a host public at save can be private at send |
| Allow any address and trust members | Members are household members, not server administrators; the server's network position (router, database, metadata) is the administrator's to share |
| A switch that allows the whole home network | Any member, a viewer included, could then `POST` to any private address and port: container names such as `db`, the Docker gateway's API, the router's admin page. Exact entries the administrator types name only what was meant |
| Follow redirects to public hosts only | Each hop would need the same checks; no real ntfy server or webhook needs one |
| At-least-once delivery (send, then record) | A crash or restart after the send and before the record repeats the reminder; the duplicate is the visible failure |
| A separate key for notifications | One more secret for the operator to keep outside the backup, for the same protection |

## Consequences

**Good:** reminders reach a phone with no service of ours and no account anywhere, through a server
the household may already run. A database backup alone does not reveal where they go. A fresh or
upgraded instance sends nothing.

**Bad / costs:** a member can make the server `POST` Budget Owl's own text to any public HTTPS
address, at most once per 10 seconds for a test; that is the feature. A self-hosted ntfy on the LAN
needs the administrator to list it, and one behind a self-signed certificate needs `http://`
or a certificate the JVM trusts. Notifications need the bank connections key even on an instance with
no bank. Messages are in English. A crash mid-send can lose one reminder.

**Follow-ups:** card payment due dates (#64) as an alert; quiet hours if asked for; translated
messages if the server ever gains translations.
