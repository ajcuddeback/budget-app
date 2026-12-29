# ADR-0080: Card reminders are local notifications the phone books itself

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (#23, owner decision 3); agent (the details below)

## Context

The owner wants one notification when a card item has been unpaid for more than 5 days, on the
phone, never repeated, and none once the item is paid (#23). Budget Owl may need no service we
operate (ADR-0016), and push through Firebase or APNs would route a household's reminders through
Google or Apple, with a server key the self-hoster would have to hold. The phone already reads
everything it shows from the household's own server; it has never run in the background
(mobile-app.md, Out of scope).

## Decision

The phone books **local notifications** with the operating system and the OS shows them.

- The server lists the household's unpaid card items from the last 7 days, ids and dates only
  (`GET /api/card-reminders`). Any member may read it, as they may read each card's page.
- Each sync books one reminder per item at **9 am, 5 days after its date**, in the phone's time
  zone, and cancels every booked one no longer listed. A reminder whose time has passed is never
  booked, so an item is reminded of once at most, with no record kept of what was shown.
- A sync runs at sign-in, after every write, when the app returns to the front, and when the
  switch moves. Signing out, a `VIEWER` (nobody they could pay), or the switch off cancels all.
- The lock screen shows only *"A card charge has been unpaid for 5 days"*: no amount, payee or
  card. A tap opens the card's page, where the detail is (behind the app's own sign-in).
- Permission is asked for the first time there is a reminder to book. Refusing it turns reminders
  off on this phone (*Preferences → Notifications → Card reminders*), so the person is not asked again unless they
  turn them on, which asks there and then.
- `flutter_local_notifications` books them: an inexact alarm on Android (no exact-alarm
  permission; a reminder may be late, never early), a calendar trigger on iOS.

## Alternatives considered

| Option | Why not |
|---|---|
| Firebase / APNs push from the server | A service between the household and its phone (ADR-0016), and a credential the self-hoster must hold |
| Re-check with the server just before showing (Android WorkManager, the issue's "where the platform allows") | Background work would need the bearer token readable while the app is closed, widening where the token lives (ADR-0018) for one reminder; and iOS cannot do it at all, so the two phones would behave differently. The cost of not re-checking is a reminder for an item paid elsewhere since this phone last synced, which says nothing private |
| Book a reminder for an item whose time has already passed, at once | The first sync after an install, or after a week away, would show a burst of them while the person is looking at those very items in the app |
| Remember which reminders were shown | State to keep and wipe; "never book a past time" gives "once at most" with none |
| A web switch too | The web shows no notifications; a switch there would do nothing. The switch is per phone, as the theme is |

## Consequences

**Good:** no new service and no background work; the server learns nothing new (the read uses
data members can already see); an item paid on any device stops its reminder at this phone's next
sync.

**Bad / costs:** a phone that has not been opened since an item was paid elsewhere can still show
its reminder; one that has not been opened since an item was charged books none for it (the owner
anticipated this, iPhone especially). A new plugin, Android core library desugaring, and about forty
new artifacts in the Gradle verification metadata (the plugin's own build classpath and the
desugaring library, each pinned by checksum). Notification ids are a 31-bit hash of the item
id, so two items could share one; at a household's volume that is negligible, and the worst case
is one reminder instead of two.

**Relation to ADR-0074** (server notifications to ntfy or a webhook, 0.7.0): separate and
complementary. Those cover bills, debt payments, bank sync and System health and need the
administrator and the member to set them up; these cover card charges and need nothing. The phone
shows both in one Notifications card on Preferences, each row named for what it covers.

**Follow-ups:** none required. If the owner wants the pre-fire re-check on Android, it needs its
own threat model for a background token.

**Amended (0.9.1):** one reminder per card per day instead of per item, grouped (Android group with
a summary, iOS thread), and the card is named only when the member's *Include names and amounts*
is on; still no amount or payee. See money-flow.md, "Card reminders".
