# Feature: Authentication & households

- **Status:** In progress — this is slice 2. Schema, services, endpoints and their tests are
  built, and so is the Angular client (see *What the web client does*). The Flutter client is not,
  and neither is OIDC.
- **Owner:** Repository owner
- **Last updated:** 2026-10-02
- **Related:** ADR-0016 (self-hosted), ADR-0017 (households), ADR-0018 (auth),
  ADR-0026 (one household per instance; owner is operator),
  `../architecture/security-model.md` (**read it before implementing any of this**)

> Renamed from `accounts-and-auth.md`. "Account" in this project means a container where money
> sits (`../memory/glossary.md`), and slice 3 is called Accounts. A login is a **user**.

## Purpose

Someone installs Nightjar Budget on their own server, creates the first account, and that account owns
a new household. They invite their partner. Both sign in — on the web, on their phones — and see
the same money.

Nothing else in the product works until this does, and every authorization decision in every
later slice rests on it.

## Prerequisites

A running instance (slice 1). No email server, no identity provider, and no internet access can
be assumed — see *The self-hosted realities* below, which is where most of the design pressure
in this feature comes from.

## The self-hosted realities

Three constraints that a hosted SaaS would not have, and that shape most of what follows:

**1. There is no SMTP server.** A self-hoster may have one; most will not, and requiring one to
finish setup would be a bad first experience. So:
- **Invitations are links**, generated in the app and shared however the owner likes — text,
  chat, reading it aloud. Email delivery is an *optional enhancement* if SMTP is configured.
- **Password reset is not an email flow.** An `OWNER` resets another member's password in the
  app, and a documented CLI command resets any password from the host shell.

**2. The instance may be reachable from the internet.** Many self-hosters expose their server.
Open registration would mean anyone who finds it can create an account on someone's private
finances. So **registration is closed after the first user** — see below.

**3. Nobody is coming to help.** There is no support desk. Every irreversible action needs a
recovery path that works from the host shell, because that is all the user has.

## Rules and behaviour

### First run

- A **fresh instance has no users**. The first visit shows a create-first-account screen, not a
  login.
- The first user created becomes an **instance administrator** and the **`OWNER`** of a new
  household created at the same time. There is no such thing as a user without a household.
- **After the first user, self-service registration is closed.** New people join by invitation.
  An instance administrator may re-open registration explicitly; it is off by default.
- Setup must complete with no configuration beyond a database password (ADR-0016).

### Sign in

- Email and password. **Always available, permanently** (ADR-0018) — it cannot be removed from
  the build, only hidden on an instance where OIDC is proven working.
- **Identical response for an unknown email and a wrong password**: same status, same body, and
  comparable latency. Always run a password comparison, against a dummy hash when no user was
  found. The legacy app's distinct messages were a user-enumeration oracle; do not reproduce it.
- **Web** receives a session; the session id rotates on login. **Mobile** receives an opaque
  bearer token. Same credentials, same user store, same authorization (ADR-0018).
- Rate limited per IP **and** per email, with exponential backoff. Never a permanent lock — that
  is a denial of service against the real user.
- Authentication events — success, failure, logout, lockout, token issue, token revoke — are
  logged with user, source IP and outcome. This is the audit trail.

### Sessions and devices

- **Web session**: cookie `HttpOnly` / `Secure` / `SameSite=Lax`, CSRF token required on every
  state-changing request. Idle timeout 30 minutes, absolute 12 hours, both server-enforced.
- **Mobile token**: opaque, stored server-side, revocable. Records a device label, created-at and
  last-used-at. Sliding expiry with an absolute cap.
- Every user has a **logged-in devices** view listing their own sessions and tokens, each
  individually revocable. Revoking is immediate — that is why the tokens are opaque rather than
  self-contained.
- An **`OWNER`** also sees **Household devices**: every member of their household by name and role,
  with each member's devices (label, kind, signed in, last used), and can sign any one of them
  out. The API includes the owner's own entry (and co-owners'), with the device in use marked
  `current`; the screens leave the owner's own entry out. Same handles as the own list, so nothing
  shown is a credential. The lookup is confined to members of the owner's verified household, so
  any other handle is a `404` — as is a token already revoked or expired, on both device
  endpoints, so a replayed sign-out writes no audit line. Each sign-out is logged as `member
  device revoked householdId= memberId= byUserId= kind=`, and the underlying `device revoked
  userId= kind=` line carries no handle either. `MEMBER` and `VIEWER` get `403 owner-only`. It
  ends that device only: the member can sign in again with their password — to keep someone out,
  remove them from the household.
- Logout invalidates server-side and is idempotent: logging out when not logged in also succeeds,
  revealing nothing.

### Households and membership

- **An instance holds exactly one household** (ADR-0026). Every user who has a membership has it
  in that household; there is no switcher, and no way to create a second. All financial APIs
  resolve scope from the caller's verified membership (ADR-0017), which is why the endpoints are
  named `/current` — the shape survives if a managed deployment ever needs more.
- A user may exist **without** a membership (an OIDC-provisioned user before invitation). They
  sign in successfully and see an empty state, not an error.
- Roles: **`OWNER`** (everything, including invites, role changes, removal, deletion),
  **`MEMBER`** (read and write financial data), **`VIEWER`** (read only).
- **A household always has at least one `OWNER`.** The last owner cannot be removed, demoted, or
  leave. The only way out is to transfer ownership first, or delete the household.
- **Nobody may change their own role**, and only an `OWNER` may change anyone's.


### Joining tells you what you are joining

**Before an invited person's account exists**, the acceptance screen states plainly that the
person running this instance can see everything they record: every transaction, every balance,
every note. Not in a linked policy, not in small print — in the flow, in those words, above the
button.

This is a security control, not copy (ADR-0026). One household per instance and no encryption
against the operator is an honest model *only if the person joining knows it*. Without the
disclosure it is the same weak model with better documentation, and someone shares their finances
with a housemate's server believing otherwise. A change that weakens or buries this wording is a
security change and needs review as one.

### Invitations

- An `OWNER` creates an invitation for an email address and a role. The app returns a **link
  containing a single-use, high-entropy token**, which the owner shares however they like.
- Invitations **expire** (default 7 days), are **single-use**, and are revocable before use.
- Accepting: an existing user joins the household; a new person creates their account through the
  invitation. **This is the only way to register once the first user exists.**
- The invited email is a label, not an authorization: possession of the link is what grants
  access, so the link is a credential and must be treated as one — never logged, never in a URL
  we record. The token is in the link's path, which Spring prints at `DEBUG`; `CredentialPathLogFilter`
  drops those lines, the frontend's nginx redacts `/join/…` and `/api/invitations/…` in its access log
  and the join page sends no `Referer` (#157, `InvitationLogDisclosureIT`, `tools/nginx-check.sh`).

### Removing and leaving

- An `OWNER` removes a member; any member may leave (except the last owner).
- Removal **revokes access only**. It never deletes household financial data — that data belongs
  to the household, not the person (ADR-0017).
- Rows the departing member authored keep their attribution, or are anonymised if they delete
  their user entirely. They are never silently reassigned to someone else.
- Removal immediately invalidates that user's sessions and tokens **for that household**.

### Optional OIDC

Off by default. Configured **at runtime by an instance administrator in the app**, not by
environment variable (`../architecture/security-model.md`). It adds a login route and changes
nothing downstream.

- An OIDC login may provision a *user* if the administrator allows it, but **never grants
  household membership**. A newly provisioned user has no household and no financial data until
  invited. Otherwise everyone in the provider's directory lands inside someone's finances.
- Password login may be hidden on an instance **only after at least one `OWNER` has completed a
  successful OIDC login**. The setting is refused otherwise, and a documented CLI command
  re-enables it.

## Data model

```
users                 id, email (citext, unique), display_name, password_hash,
                      status (ACTIVE|DISABLED), is_instance_admin, created_at, updated_at
households            id, name, base_currency, created_at, updated_at
household_members     id, household_id, user_id, role (OWNER|MEMBER|VIEWER), joined_at,
                      display_currency (nullable — falls back to household base, ADR-0022),
                      locale (nullable — falls back to platform locale, ADR-0023)
                      unique (household_id, user_id)
household_invitations id, household_id, email, role, token_hash, expires_at,
                      accepted_at, revoked_at, created_by
auth_tokens           id, user_id, token_hash, device_label, created_at, last_used_at,
                      expires_at, revoked_at
instance_settings     registration_open, oidc_* , password_login_enabled
```

Plus Spring Session's tables for the web transport.

- `password_hash` and `token_hash` are **never** selected into a DTO. What is *structural* is the
  object model: `PasswordCredential` and `AuthToken` are the only mappings of those columns, they
  expose no accessor for them, and no DTO has a field one could land in — so a secret cannot be
  copied out of an object that has been loaded (`SecretsAreUnreadableTest`). What is *not*
  structural is the query: both are persistent attributes, so one line of JPQL
  (`select c.passwordHash from PasswordCredential c`) would return a `String`, and no test that
  inspects instances can see a query written in an annotation. `SecretsAreNotProjectedTest` reads
  every query string under `com.budgetowl..persistence` and fails on a projection; a hash may be
  matched in a `WHERE` and written in a `SET`, never selected. The only query that selects
  `password_hash` is `PasswordCredentialRepository.findByEmail`, which hydrates the entity.
- Invitation and auth tokens are stored **hashed**, never in plaintext — a database dump must not
  yield working credentials.
- `household_members` is the membership graph, not financial data, so it carries `user_id` rather
  than the `household_id`-only rule that applies to financial tables.

Migrations: `V2__users.sql`, `V3__households.sql`, `V4__invitations.sql`, `V5__auth_tokens.sql`,
`V6__instance_settings.sql`, `V7__spring_session.sql`, `V8__harden_auth_constraints.sql`. Numbered
from 2 because `V1__baseline.sql` shipped with slice 1 and is frozen (ADR-0007). `V8` is the
slice-2 security audit: it tightens four rules that V2–V6 already meant to state, and where it
drops and recreates a constraint the name is kept, because the name is what
`RedactedThrowable.violatedConstraint` surfaces and `ApiExceptionHandler` branches on. Read V2/V6
for the intent and V8 for what is enforced.

Three invariants are enforced by the **schema**, not by a service, because a service cannot
enforce them without racing:

- **The last-owner rule.** `households.owner_count` is maintained by a trigger on
  `household_members`, and a `DEFERRABLE INITIALLY DEFERRED` constraint trigger re-reads it at
  `COMMIT` — and, since `V8`, also checks that an `OWNER` membership actually exists. The counter
  is what makes the concurrent case safe; it is not the invariant, and anything that writes it
  directly (a restored backup, a `TRUNCATE`, psql) could otherwise switch the rule off silently
  and permanently. Two concurrent removals must update the same `households` row, so the second blocks and
  then recomputes against the committed value; exactly one succeeds. Deferred rather than a `CHECK`
  because a household is legitimately created with no owner and given one a statement later in the
  same transaction — and because PostgreSQL cannot defer a `CHECK`. Failure arrives at `COMMIT` as
  SQLSTATE `23514` with constraint `ck_households_at_least_one_owner`.
- **One household per instance** (ADR-0026): `uq_households_singleton`, a unique index on a
  constant expression.
- **One instance administrator**: `uq_users_single_instance_admin`, the same trick restricted to
  admin rows. With `instance_settings.setup_completed_at`, which the setup transaction claims with
  a conditional `UPDATE`, this is what stops two simultaneous callers of
  `/api/setup/first-user` both winning.

Invitation and bearer tokens are stored as a lowercase-hex SHA-256 and the columns are constrained
to that shape, so a plaintext credential cannot be written at all. `users.password_hash` is
constrained to an encoded form for the same reason.

## API

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/setup/status` | Is this a fresh instance? | public |
| `POST` | `/api/setup/first-user` | Create the first user + household | public, only while no user exists |
| `POST` | `/api/auth/login` | Start a session (web) | public, rate-limited |
| `POST` | `/api/auth/token` | Issue a bearer token (mobile) | public, rate-limited |
| `POST` | `/api/auth/logout` | End the current session/token | authenticated (401 when not — see below) |
| `GET` | `/api/auth/me` | Current user + households + current role | authenticated |
| `GET` | `/api/auth/devices` | This user's sessions and tokens | authenticated |
| `DELETE` | `/api/auth/devices/{id}` | Revoke one | authenticated, own only |
| `GET` | `/api/households/current/devices` | Every member's devices, by member | `OWNER` |
| `DELETE` | `/api/households/current/devices/{id}` | Sign out one member's device | `OWNER`, this household's members only |
| `POST` | `/api/auth/password` | Change own password | authenticated |
| `GET` | `/api/households/current` | Current household | authenticated, member |
| `PUT` | `/api/households/current` | Rename, set base currency | `OWNER` |
| `GET` | `/api/households/current/members` | List members | authenticated, member |
| `POST` | `/api/households/current/invitations` | Create an invitation link | `OWNER` |
| `DELETE` | `/api/households/current/invitations/{id}` | Revoke | `OWNER` |
| `POST` | `/api/invitations/{token}/accept` | Join (existing or new user) | public + token |
| `PATCH` | `/api/households/current/members/{id}` | Change role | `OWNER`, not self |
| `PATCH` | `/api/households/current/members/me` | Own display currency and locale | authenticated, self only |
| `DELETE` | `/api/auth/me` | Delete own user | authenticated; refused while owning a household — **not built**, see below |
| `DELETE` | `/api/households/current/members/{id}` | Remove, or leave | `OWNER`, or self |

The only public routes in the entire application are the setup pair, login, token issue,
invitation acceptance, and `GET /api/meta` (slice 15, ADR-0042) — six in all. Everything else
denies by default (ADR-0016 non-negotiable 2).

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/meta` | `{"app":"budget-owl","apiVersion":1,"minimumClientApiVersion":1}` and nothing else, so the mobile app can identify a server before it sends a password | public, rate-limited per address (`MetaRateLimiter`, 60 a minute), `Cache-Control: no-store`; `MetaIT` pins the exact body |

## UI

**Web:** first-run setup · login · household settings with members and roles · invitation dialog
that produces a copyable link · invitation acceptance · logged-in devices · own preferences.
**No household switcher** — there is one household (ADR-0026). Built; behaviour is below.

**Mobile:** a server URL field before anything else — the instance is the user's, so this is
step one and must handle LAN hostnames, self-signed certificates and non-standard ports
(`../guides/flutter-style.md`). Then login and devices, with **Household devices** for an owner.

## Threat model

Worked through before implementation (`/threat-model`, 2026-09-26). This feature *is* the security
boundary — everything in `../architecture/security-model.md` applies; below is what is specific to
it.

### Assets

| Asset | Why it is worth taking |
|---|---|
| **Password hashes** | Offline cracking yields credentials people reuse elsewhere |
| **Session cookies / bearer tokens** | Direct impersonation, no cracking needed |
| **Invitation tokens** | Possession *is* the authorization — a link is a credential |
| **The household's financial record** | The reason the product exists. Auth is the only gate in front of it |
| **Member email addresses** | PII, and a target list for whoever finds the instance |
| **Instance-admin capability** | Reaches logs, backups, exports — i.e. everyone's data (ADR-0026) |

### Actors

1. **An unauthenticated stranger who found the instance.** The primary adversary: a self-hosted
   box may be internet-facing with no WAF, no rate-limiting proxy, and nobody watching.
2. **An invited `MEMBER` or `VIEWER`** trying to act beyond their role.
3. **Someone holding a leaked invitation link** — forwarded, screenshotted, in a chat backup.
4. **A hostile page in a member's browser** (CSRF; XSS if we ever allow injection).
5. **Someone with a stolen cookie or token**, from a shared machine or a backup.
6. *Not* an adversary: **the instance operator.** See Accepted risks.

### Attacks considered

Each written as a finishable sentence. Attacks that could not be finished were dropped, and are
listed as ruled out — that is what stops this analysis being redone.

**Live, and mitigated:**

- *An attacker POSTs `/api/auth/login` with a list of addresses and reads the response to learn
  which exist.* → identical status, body and comparable latency for unknown-email and
  wrong-password; always hash-compare, against a dummy hash when no user was found.
- *An attacker finds an internet-facing fresh-looking instance and POSTs `/api/setup/first-user`
  to become its administrator.* → the endpoint is refused the moment any user exists, checked in
  the same transaction as the insert so two simultaneous callers cannot both win.
- *An attacker brute-forces one account, or sprays one password across many accounts.* → rate
  limiting per IP **and** per email with exponential backoff; never a permanent lock, which
  would be a DoS against the real user.
- *A `VIEWER` sends `PATCH /api/households/current/members/{id}` to promote themselves.* → role
  checked in the service layer; nobody may change their own role at all, and only an `OWNER` may
  change anyone's.
- *A `MEMBER` sends `POST /api/households/current/invitations` to add an accomplice.* → owner-only,
  enforced in the service, with a `MEMBER`-gets-`403` test.
- *An attacker replays a used or expired invitation link.* → single-use and expiring, both
  enforced in the accept transaction; expired, revoked and already-used all return an identical
  generic failure so the link's history is not disclosed.
- *An attacker brute-forces the invitation token space.* → high-entropy token, hashed at rest,
  and acceptance is rate-limited like login.
- *A hostile page makes a member's browser POST an invitation or a role change.* → session
  transport requires a CSRF token on every state-changing request; `SameSite=Lax` is defence in
  depth, not the control.
- *An attacker who has stolen a cookie keeps using it after the member logs out.* → sessions and
  tokens are server-side and revocable; logout invalidates server-side, and revocation is
  immediate. This is why bearer tokens are opaque rather than self-contained.
- *An attacker fixes a session id before login and reuses it afterwards.* → session id rotates on
  login, with an explicit test.
- *A removed member keeps using a mobile token.* → removal revokes that user's sessions and
  tokens for the household immediately.
- *Two owners remove each other simultaneously, leaving the household with no administrator.* →
  the last-owner rule is enforced as a database constraint inside the transaction, not as
  application logic that races.
- *A user deletes their own account while owning the household, stranding its data.* → refused,
  with a specific reason (one of the few places a specific message is correct).
- *An attacker reads a password hash or token out of an API response.* → hashes are never
  selected into a DTO; projections that cannot carry them, rather than annotations that must be
  remembered. Tests assert on raw JSON, not on DTO types.
- *An attacker harvests credentials from logs or a bug report.* → no hash, token, invitation token
  or `Authorization` header value is ever logged. Authentication events log user, source IP and
  outcome only.
- *An OIDC-provisioned user from the provider's whole directory lands inside the household.* →
  OIDC may provision a *user*, never a membership. No membership means no financial data.
- *An administrator disables password login before OIDC works and locks everyone out.* → refused
  until at least one `OWNER` has completed a successful OIDC login; a CLI command re-enables it.
- *An unauthenticated caller enumerates members via `GET /api/households/current/members`.* →
  authenticated and member-only; the only public routes in the entire application are the setup
  pair, login, token issue, invitation acceptance, and `GET /api/meta` (which says only "this is
  Nightjar Budget, API 1").

**Ruled out, with reasons:**

- *Cross-household data leakage.* There is one household per instance (ADR-0026), so there is no
  second household to leak to. **This removed what used to be the highest-value test in the
  codebase**, and the risk did not disappear with it — it moved onto role enforcement and
  authentication, which is why those carry explicit tests on every endpoint below.
- *Tampering with a `householdId` in a request body.* The household is never read from the
  request; it is resolved from verified membership. The parameter does not exist to tamper with.
- *Timing attacks on the token comparison.* Tokens are looked up by hash, so the comparison is a
  database index lookup, not a byte loop over a secret.
- *Privilege escalation via the invited email address.* The email on an invitation is a label,
  not an authorization — possession of the link grants access. Which is exactly why the link is
  treated as a credential.

### Controls, and where each is enforced

| Control | Layer |
|---|---|
| Deny by default; six public routes, explicitly listed (`GET /api/meta` since slice 15) | `SecurityConfig`; `AuthorizationEndpoints.publicEndpoints` |
| Unauthenticated → `401` (not `403`) | `HttpStatusEntryPoint`, already in place from slice 1 |
| Role checks (`OWNER` / `MEMBER` / `VIEWER`) | service layer, never the controller |
| Household resolved from verified membership | service layer |
| Last-owner rule | **database constraint**, inside the transaction |
| First-user-only setup | database check in the same transaction as the insert |
| Password hashing | Spring Security `PasswordEncoder`, adaptive (argon2/bcrypt) |
| Constant-response login | service layer: dummy-hash compare when no user found |
| Weaker hash upgraded on sign-in | `AuthenticationService`: after a successful sign-in only, guarded by the hash it verified |
| Rate limiting per IP and per email | `AuthRateLimiter`, called first in the auth services (see below) |
| CSRF token on state-changing session requests | `SecurityConfig`, session transport only |
| Session id rotation on login | `SecurityConfig` |
| Hashes unreturnable | projections in the persistence layer, not DTO annotations |
| Credentials never logged | logging config + an explicit test |
| Invitation single-use and expiring | accept transaction |
| Join-time disclosure (ADR-0026) | the acceptance UI, above the button |

### Tests proving each control

Every one of these must fail if its control is removed. That is the whole point of listing them.
The backend tests that do it are named alongside each; `*IT` are end-to-end over real HTTP against
a Testcontainers PostgreSQL, `*Test` are unit tests.

1. `401` unauthenticated on **every** non-public endpoint, enumerated — not a sample.
   → `AuthorizationBrowserSweepIT`, and the same list under a bearer token in
   `AuthorizationBearerSweepIT`; `AuthorizationIT` proves the list names every endpoint.
2. `VIEWER` gets `403` on every write; `MEMBER` gets `403` on every owner-only endpoint.
   → `AuthorizationRoleSweepIT.answers403ToAViewerOnEveryWrite`, `...ToAMemberOnEveryOwnerOnlyEndpoint`.
3. Nobody can change their own role, including an `OWNER`.
   → `AuthorizationIT.refusesAnOwnerChangingTheirOwnRole`, `...refusesAMemberPromotingThemselves`.
4. Unknown email and wrong password return the same status, same body, and comparable latency.
   → `AuthenticationIT.answersIdenticallyForAnUnknownEmailAndAWrongPassword` and
   `...takesComparableTimeFor...`; `AuthenticationServiceTest` proves the dummy comparison runs.
5. `/api/setup/first-user` is refused once a user exists — including two concurrent callers.
   → `SetupIT.refusesASecondFirstUser`, `...exactlyOneOfTwoSimultaneousCallersBecomesTheAdministrator`.
6. Last-owner rule holds with two concurrent transactions; exactly one succeeds.
   → `LastOwnerRuleIT` (database), `HouseholdIT.refusesToLetTheLastOwnerLeave` (the answer a caller gets).
7. Session id changes across login. → `AuthenticationIT.changesTheSessionIdAcrossLogin`.
8. Missing or wrong CSRF token → `403` on the session transport.
   → `TransportIT.refusesAStateChangingSessionRequestWithNoCsrfToken`, `...WithTheWrongCsrfToken`.
9. The same endpoint behaves identically under session and bearer transports (ADR-0018).
   → `TransportIT.answersIdenticallyOnBothTransportsFor...`, compared on the bytes.
10. Invitation: expired, revoked and already-used all produce an identical response.
    → `InvitationIT.answersIdenticallyForUsedRevokedExpiredAndUnknownLinks` (four cases, not three).
11. Invitation accepted twice → second attempt fails.
    → `InvitationIT.refusesASecondAcceptanceOfTheSameLink`.
12. **Raw JSON assertions** that no response body contains `password_hash`, `token_hash`, or any
    token value — asserted on the serialized string, not on the DTO type.
    → `CredentialDisclosureIT.neverPutsACredentialInAResponseBody` and `...returnsATokenExactlyOnceAndNeverAgain`;
    a token necessarily appears in the one response that issues it, so "never" is "exactly once".
13. Log output contains no token, hash, or `Authorization` value after a full login/logout cycle.
    → `CredentialDisclosureIT.logsNoCredentialDuringAFullSignInAndSignOut`, and the same at `DEBUG`.
    `SecretsAreNotPrintableTest` makes the leak that test found unwritable again.
14. Revoked token and logged-out session are rejected on the very next request.
    → `AuthenticationIT.rejectsARevokedTokenOnTheVeryNextRequest`, `...rejectsTheOldSessionImmediatelyAfterLogout`.
15. A signed-in user with no membership gets `403` from a household endpoint, not a crash.
    → `AuthorizationIT.answers403NotACrashForASignedInUserWithNoMembership`.

### Accepted risks

- **The instance operator can read everything.** Deliberate (ADR-0026): encrypting against the
  person who holds the database, the volume and the backups would be theatre. Mitigated by
  *disclosure* rather than by cryptography — the acceptance screen says so in plain words before
  an invited person's account exists. That disclosure is therefore a security control, and
  weakening or burying its wording is a security change.
- **An invitation link in a chat backup is a live credential** until it expires or is used. Bounded
  by single-use and a 7-day default expiry, and revocable. Not eliminated: any shareable-link
  invitation has this property, and SMTP cannot be assumed (ADR-0016).
- **No MFA in this slice.** Out of scope and recorded as such. It is the most valuable future
  addition to this feature, and it needs its own ADR.
- **Rate limiting is per-instance and in-memory.** Adequate for one household on one box;
  it would not survive a multi-instance deployment, which this product does not have.

## What the backend actually does, where it differs from the text above

Decisions taken while building the service and web layers. Each one is a deviation, a resolution
of something ambiguous, or a consequence worth knowing before reading the code.

**Logout is authenticated, and answers `401` when it is not.** The API table says authenticated and
the threat model's first test enumerates every non-public endpoint, so it cannot also be the
"succeeds when not logged in" endpoint the *Sessions and devices* section describes. What is
idempotent is the effect: logging out twice, or with a token that is already revoked, reveals
nothing beyond the ordinary `401`.

**Nothing hands out a credential except login and token issue.** Neither `POST
/api/setup/first-user` nor `POST /api/invitations/{token}/accept` signs anybody in; both create the
account and the caller signs in afterwards. An endpoint that both creates an administrator and
issues a credential has two chances to be wrong instead of one, and an invitation that handed out
a session would turn a forwarded link into an account takeover.

**Accepting an invitation is refused for any signed-in caller** with
`invitation-requires-sign-out`, not only for one signed in "as somebody else". Comparing the
invited address with the signed-in one would answer a question about who the link is for, and the
address on an invitation is a label rather than an authorization. Sign out, then accept.

**The invitation response returns the token and a relative `acceptPath`, not an absolute link.**
The only origin the server has is the `Host` header, which the caller sets; a credential-bearing
URL assembled from it is a phishing link with our name on it. The client composes the link from
its own origin.

**The invitation token is in the path, and that has a cost.** `POST
/api/invitations/{token}/accept` is the API the spec asks for, so a request line containing a live
invitation token exists. Nothing this application logs contains it — asserted in
`CredentialDisclosureIT` against our own loggers — but Spring's request-line logging at `DEBUG`
does, and so would any reverse proxy's access log. The shipped level is `INFO`. A deployment that
fronts the API with nginx should exclude that path from its access log.

**There is no endpoint that lists invitations.** The API table has create and revoke-by-id only, so
the id comes from the creation response. Not an oversight to fix silently: adding a list endpoint
is a new row in that table and a new `401`/role test.

**A `VIEWER` may change their own password and their own display preferences.** "A `VIEWER` may
read but never write" is about household data. `PATCH /api/households/current/members/me` and
`POST /api/auth/password` are self-scoped and carry no role requirement, exactly as the API table
says.

**Changing a password revokes every session and token of that user, including the one that made the
request.** Changing a password you believe has leaked and staying signed in everywhere it leaked to
would be worth very little. The UI signs in again afterwards.

**Rate limiting lives in the services, not in a filter.** The threat model's table says "filter in
front of the auth endpoints"; a filter can key on the IP but not on the email, because the email is
in a request body a filter would have to buffer and parse before the framework does. `AuthRateLimiter`
is called as the first statement of `AuthenticationService.authenticate`, `AuthTokenService`'s issue
path and `InvitationService.accept`, and is keyed on the IP **and** the submitted email — submitted,
not found, so an address that does not exist is throttled exactly like one that does.

**CSRF is exempted for exactly two shapes**, and disabled for none:

1. `POST /api/auth/token` — how a cookie-less mobile client obtains a bearer token in the first
   place, and so the one route that cannot be asked for a token it has no way to hold.
2. A request carrying an `Authorization: Bearer` header **that is not one of the public writes**
   (`POST /api/auth/login`, `POST /api/setup/first-user`, `POST /api/invitations/{token}/accept`).

**Both are conditional on the request not carrying the session cookie.** That clause is the
control, and it is stated here because the code one reads is `SecurityConfig.csrfExempt` and the
reason is not local to it. Two bypasses lived in the gap between this paragraph and that method,
both found and closed in slice 2, both now pinned by tests in `TransportIT`:

- The exemption fired on the mere *presence* of an `Authorization` header, which the caller
  chooses. A request with the victim's session cookie, no CSRF token and
  `Authorization: Bearer anything` skipped the check and was then authenticated by the cookie —
  a proven `201` creating an `OWNER` invitation, returning a working invite link.
- With no cookie at all, the same header turned CSRF off on the public writes: `POST /api/auth/login`
  answered `200` and signed the caller in. Login CSRF puts a visitor into the attacker's account,
  where they then type.

Neither was reachable from a browser, because setting `Authorization` cross-origin needs a
preflight and this server has no CORS configuration at all. **That is not a control.** The first
allowed origin anyone adds would have made both live, with nothing in the CSRF code to stop it.

**A bearer request leaves no session behind.** Setting the security context was enough for
`SessionManagementFilter` to persist it and return `Set-Cookie: BUDGETOWL_SESSION` — a second,
independent credential for the same user that `revokeOwn` never touched, so a revoked or logged-out
token still had `OWNER` write access until the session idled out. It also minted one session row
per request and filled the devices screen with indistinguishable `Web browser` entries. The filter
now blocks session *creation* for a token-authenticated request; an existing session stays
readable, so a browser request that also carries a token is unaffected.

**The devices list identifies a session by a SHA-256 of its id.** The session id *is* the cookie, so
a devices screen listing real ids would hand over every live credential the user has. Tokens are
identified by their row id, which is useless without the token.

**Session timeouts are split.** The idle timeout is Spring Session's (`spring.session.timeout`,
30 minutes); the absolute one is ours, because Spring Session has no notion of it —
`AbsoluteSessionTimeoutFilter` ends a session older than `budgetowl.security.session.absolute-timeout`
(12 hours) however active it has been.

**Passwords are checked against a bundled list**, `backend/src/main/resources/security/breached-passwords.txt`.
A file rather than a breach API: nothing in the core may require a service we operate or an internet
connection (ADR-0016). An operator who wants a real corpus mounts a larger file over it.

**Maximum password length is 72 bytes**, which is BCrypt's limit rather than a policy choice. Spring
Security's encoder throws past it — from `matches` as well as `encode` — so every path that hands a
submitted password to the encoder checks the length first and refuses rather than failing.

**`DELETE /api/auth/me` is not built.** Self-deletion is refused while owning a household, and the
way out is to transfer ownership or delete the household — and household deletion is out of scope
for this slice, so self-deletion arrives with it. The row stays in the API table as the record of
where it will live.

**An instance can never be left with no way to log in.** Password login may be hidden only while
OIDC is *switched on* and an `OWNER` has completed a login through it —
`ck_instance_settings_password_login_lockout`, tightened in `V8`. Checking the owner-login
timestamp alone let OIDC be switched off afterwards, which is the operator locked out of their own
financial records on their own hardware. `InstanceSettings.disableOidc()` restores password login
and discards the timestamp, and `configureOidc` discards it when the issuer or client id changes:
a login against a different provider proves nothing about this one.

**Invitation acceptance claims the invitation with a conditional UPDATE**
(`HouseholdInvitationRepository.markAccepted`), before it does anything else, exactly as first-run
setup claims `setup_completed_at`. Read-check-write cannot be single-use: two holders of one link
read it in the same instant and both join. A rowcount of 0 is answered with the same generic
`invitation-unusable` as expired, revoked and never-existed — losing the race must not become a
fifth, distinguishable outcome.

**Every bulk `@Modifying` query sets `clearAutomatically` and `flushAutomatically`.** A bulk update
goes round the persistence context, and Hibernate writes *every* column when it flushes a dirty
entity — so an instance loaded before the update does not merely hold a stale value, it restores
it. Left alone that un-revokes a token, reverts a password change, or writes
`setup_completed_at` back to `NULL` and re-opens `POST /api/setup/first-user`. A caller that needs
the row afterwards must re-read it; `save()` on the instance it held before would merge the old
snapshot back over the row.

**Test 12 is implemented as "once, and never again".** Its literal wording — no response body
contains any token value — cannot hold: a bearer token and an invitation link have to come back
exactly once, or there is no way to have one. `CredentialDisclosureIT` asserts that each appears in
exactly one body across a full journey, and that no body ever contains a password hash, a token
hash or a session id.

## What the web client does

`frontend/src/app/features/{setup,login,household,join,devices,preferences}`, with the session,
CSRF, error and i18n plumbing in `core/`.

| Route | Screen | Notes |
|---|---|---|
| `/setup` | First-run setup | Only while `GET /api/setup/status` says the instance is fresh. Creates the user, then signs in with the same credentials (the server hands out none). Tells the *operator* they can see everything the household records. |
| `/login` | Sign in | Email + password. A fresh instance is sent to `/setup`. `?reason=expired\|created\|joined\|password-changed` shows a note. One sentence for every bad credential; a `429` says how long to wait. |
| `/join/:token` | Accept an invitation | **Public.** Carries the join-time disclosure. See below. |
| `/household` | Household settings | Owner: rename, base currency, invite, change roles, remove. Member/viewer: read-only, and may leave. The only owner is told why they cannot leave. A user with no membership sees "you are not part of a household yet" — never an error. |
| `/devices` | Logged-in devices | Browsers (summarised as "Chrome on Linux") and phones, each revocable. Signing out the browser in use asks first. An owner also gets **Household devices**: every other member under their name and role, each device revocable without a prompt (their own devices are the first list, not repeated). |
| `/preferences` | Own preferences | Display currency and locale, via `PATCH …/members/me`. "Follow the default" is sent as `null`, which is a meaning rather than a gap. |

**The disclosure is in `JoinFormComponent`'s template**, ahead of the fields and the button, as
full-size body text — not a link, not collapsed. The submit button's `aria-describedby` points at
it, so a screen-reader user hears it at the button. `join.page.spec.ts` asserts it is present,
visible (not hidden, not inside `<details>`/`<dialog>`), in the flow (no link), and above the
button; the Playwright `join.spec.ts` asserts the same by rendered position and font size. Each of
removing it, collapsing it, moving it below the button and shortening its wording was checked to
fail the suite. Editing the wording is a security change.

**Credentials.** The client holds none: the session is an `HttpOnly` cookie, nothing is written to
`localStorage`/`sessionStorage` except the theme, and nothing sensitive is logged. Every `/api/`
request gets `withCredentials` from one interceptor. CSRF uses Angular's `withXsrfConfiguration`
with `XSRF-TOKEN` / `X-XSRF-TOKEN`, spelled out and matching `SecurityConfig`. A `401` on a request
made while signed in routes to `/login?reason=expired`; the profile probe, login, logout and the
public endpoints are exempt, or a wrong password would redirect instead of explaining itself.

**Invitation links** are built in the browser from `window.location.origin` and the server's
relative `acceptPath`, and refused if the path is not same-origin. The token is held in memory
while the dialog is open and dropped when it closes. Copy falls back to selecting the text, because
a self-hosted instance on `http://` has no async clipboard.

**The join page cannot know whether the invited address already has an account** (there is no
preview endpoint, and one would be an oracle). It asks for a name and password and says that an
existing user leaves both empty. If the server answers `validation-failed` for a bare acceptance,
the fields are marked.

**i18n** is runtime (ADR-0023): English is `frontend/src/i18n/en.json`, compiled in and typed, so a
template that asks for a missing key fails to build; other languages are the same file shape served
from `/i18n/<language>.json` and fall back to English per key. Errors render from the API's `code`.
Dates, numbers and currency names come from `Intl`. `dir` follows the language. Only English ships.

**Not built in the web client:** change-own-password (`POST /api/auth/password`), leaving via the
API is built but self-deletion is not, OIDC login, and any reaction to `registrationOpen` /
`passwordLoginEnabled` from the status endpoint (nothing can set them yet).

## Deployment notes

**The runtime connection must not be the database owner — and now it is not** (ADR-0030, closing
finding **F8**). While it was, every database-level guarantee in this document was advisory: a
table owner can `TRUNCATE` past row triggers, `ALTER TABLE ... DROP CONSTRAINT`, or
`ALTER TABLE ... DISABLE TRIGGER`, so the last-owner rule, the owner-count trigger and every
`CHECK` in `V8`/`V9` were bypassable from the application's own connection pool.

**Two roles.** Flyway connects as the owner (`DB_USER` / `DB_PASSWORD`); the connection pool that
serves requests connects as a non-owning role (`DB_APP_USER` / `DB_APP_PASSWORD`) holding
`SELECT, INSERT, UPDATE, DELETE` and nothing else. Both application variables fall back to the
owner's values, so an instance that has not been reconfigured keeps running — unrestricted. The
pieces:

| Piece | Where |
|---|---|
| Creates the role (fresh volume only) | `deploy/db-init/10-create-app-role.sh` |
| Grants it DML, conditional on the role existing | `backend/src/main/resources/db/migration/V10__application_role_grants.sql` |
| Splits the two credentials | `backend/src/main/resources/application.yml` |
| Proves the restriction against a real restricted role | `ApplicationRoleRestrictionsIT` |

### Upgrading an instance that already exists

The init script runs **only when the database volume is empty**, so an instance already running
Nightjar Budget has to create the role once, by hand. Do it **before** starting the new version.

1. Add both variables to `.env` — they are a pair, and setting one alone fails at start-up with an
   authentication error:

   ```
   DB_APP_USER=budgetowl_app
   DB_APP_PASSWORD=<a new password, not the one in DB_PASSWORD>
   ```

2. Recreate the `db` container so it picks up the mounted script and the new variables. This does
   not touch the data volume:

   ```
   docker compose up -d db
   ```

3. Create the role:

   ```
   docker compose exec db /docker-entrypoint-initdb.d/10-create-app-role.sh
   ```

   The script is idempotent, and on an already-migrated database it applies `V10`'s grants itself.

4. Start the new application version:

   ```
   docker compose up -d
   ```

If the order gets reversed — the new version starts first — `V10` records itself as applied
against a database with no such role, grants nothing, and the application then fails every query
with `permission denied`. Step 3 is also the repair: run it, then restart the `api` container.

Leaving `DB_APP_PASSWORD` unset is supported, and is what an unattended upgrade does. No role is
created, the pool connects as the owner exactly as before, and the init script says so in the `db`
container's log. The restriction is simply not in effect until the step above is taken.

`REVOKE UPDATE (owner_count) ON households` is still **not** done, and `V10` records why: the
column is maintained by `sync_household_owner_count()`, an invoker-rights trigger function, so
revoking the column from the application role would break every legitimate membership write rather
than only the illegitimate direct `UPDATE`. Making it meaningful needs the function to become
`SECURITY DEFINER` with a pinned `search_path` — a migration and a test of its own.

## Edge cases

- Invitation for an email that is already a member → refused, without confirming the address.
- Invitation accepted by a user who is signed in as somebody else → refused; sign out first.
- Expired, revoked, or already-used invitation → identical generic failure for all three.
- Last owner tries to leave, be removed, or demote themselves → refused with a clear reason
  (this is the one place a specific message is right; it is not an enumeration surface).
- A signed-in user with **no** membership (OIDC-provisioned, not yet invited) calling a
  financial endpoint → `403`, not a crash and not an empty success.
- A member removed while they have an active mobile token → next request fails cleanly, app
  routes to a signed-out state rather than crashing.
- OIDC user with no household membership → signs in successfully and sees an empty state
  explaining they need an invitation. Not an error.
- Registration re-opened, then closed, with an invitation outstanding → the invitation still works.
- Two owners removing each other simultaneously → the last-owner rule must hold under
  concurrency, which means enforcing it in a transaction, not in application logic that races.
- One invitation link presented twice at the same instant → exactly one acceptance succeeds; the
  other gets the same generic failure as a link that never existed.
- An administrator switches OIDC off while password login is hidden → password login comes back
  with it, rather than the instance having no login route.

## Out of scope

Deliberately not in this slice — do not re-propose without a decision:

- **MFA / TOTP.** Wanted eventually. Worth revisiting once the product is real; it is a new ADR.
- **Social login** (Google, Apple). OIDC covers the self-hoster case; consumer social login is a
  different product decision.
- **Email delivery of invitations.** The link is the mechanism; SMTP is a later enhancement.
- **Per-category or per-account permissions.** Three household-wide roles only. Finer-grained
  permission systems are a large feature and usually unwanted.
- **Household deletion.** Needs the full data-erasure story from `../domain/model.md` invariant 6.
- **Transferring an instance to a new administrator.**
- **Audit log UI.** Events are logged; a screen for them is later.

## Resolved decisions

**A user cannot delete their own account while they own a household.** The request is refused with
a clear reason, and the way out is to transfer ownership or delete the household first. This is
the last-owner rule seen from the other side: allowing it would leave a household with financial
data and no administrator, which is the "weird behaviour" that has no good recovery. Deleting a
household is out of scope for this slice, so in practice self-deletion arrives with it.

**A member may set their own display currency.** It is a per-member preference on
`household_members`, distinct from the household's base currency (ADR-0022). Amounts are always
stored in the account's own currency and converted only for display — so this setting changes
what a member *sees*, never what is recorded. Members of one household may each see different
currencies over identical underlying data.

**A member may set their own language and locale**, independently of currency (ADR-0023). One
household, two people, two languages is a normal case rather than an edge one.

## Open questions

None blocking. Household deletion — and therefore self-deletion — is scoped to a later slice.

## Testing notes

Beyond the mandatory set in `../guides/testing-style.md`:

- Session id **changes** across login (fixation).
- Unknown email and wrong password produce byte-identical responses and comparable latency.
- Logout invalidates server-side: reusing the old cookie or token afterwards gives `401`.
- **Every endpoint behaves identically under session and bearer transports.** An endpoint that
  authorizes correctly for web but not mobile is a real and easy bug.
- **`VIEWER` gets `403` on every write endpoint**; `MEMBER` gets `403` on every `OWNER` endpoint.
- Cross-household: a member of household A gets `404` on household B's resources.
- The last-owner rule holds under **concurrent** removal attempts, and when `owner_count` has been
  desynchronised from the memberships it is supposed to count.
- An invitation is single-use: the second acceptance fails, and so does a **simultaneous** one.
- Password login cannot be disabled before an `OWNER` has completed an OIDC login, and OIDC cannot
  be switched off while it is the only route in.
- No `password_hash`, `token_hash` or invitation token appears in any response — asserted against
  the raw JSON, not the DTO type — and no query under `..persistence` selects one into a
  projection, asserted against the query strings themselves.
- A bulk `@Modifying` update is not silently undone by an entity loaded before it.
- Registration is closed after the first user: `POST /api/setup/first-user` fails on a
  non-empty instance.

## Redesign (A), 0.9.0: Settings, Household, Sign in and first run

Issue #180, ADR-0085. Phase 7 of `../plans/redesign-a.md` (0.9.x), except the first-run welcome on
Home, which ships with Home (`dashboard.md`, *Redesign (A)*). Mockups:
`../plans/redesign-a/settings-*.png`, `household-*.png`, `signin-*.png`, `onboarding-*.png`. Tokens from
`design/tokens/warm.css`. These screens are tidy and plain: no nightjar except on Sign in and first run.
**No rule above changes.**

### Settings → Preferences

`h1` *"Settings"*, the tabs (*Preferences · Household · Banks · Admin*), *"Just for you, Alex. Others
in your household choose their own."* Rows in cards, each a label, one hint line and a control. On a
desktop the cards are two stacks (0.9.1): *Look and language* then *Reminders and calendars* on the
left, *Privacy and sign-in* then *About* on the right, so no hole opens beside the tall first card;
that is also the reading order.

- **Look and language**: *Theme* · *"Dark is easier at night."* · **Light / Dark / Match device**
  (stored on the device, as today); *Language* · *"Dates and numbers follow it."* · the locale
  (`PATCH /api/households/current/members/me`); *Show amounts in* · *"Your household uses US
  dollars."* · the display currency (same call).
- **Privacy and sign-in**: *Password* · **Change** (`POST /api/auth/password`; the web form is new,
  the endpoint is not); *Signed-in devices* · *"This laptop and 2 phones"* (from `GET
  /api/auth/devices`, `kind` and `current`) · **Review**; *Sign out* · *"On this device only."* ·
  **Sign out**.
- **Reminders and calendars**: rows opening Notifications and Calendar feed (their own pages).
- **About**: *"Nightjar Budget 0.9.0"* (`GET /api/release-notes`; see *As built*) · **What's new**; *"Your data"* · *"Stored on your
  server only."*
- Cut from the mockup, because nothing is built behind them: *Week starts on* (the check-in uses ISO
  weeks), *Hide amounts on open*, *"Changed 3 months ago"* and *"Updated 2 days ago"*. Each would be a
  feature of its own.

### Settings → Household

*"Rivera Household · US dollars"* (`name`, `baseCurrency`) and **Invite someone** (`OWNER`).

- **People** (`GET /api/households/current/members`): a row per member: a monogram avatar (the
  hashing rule, keyed on `displayName`), *"Alex Rivera (you)"*, *"alex@example.test · joined June 1"*
  (`email`, `joinedAt`), *"Sees euros, in German"* when `displayCurrency` or `locale` differ from the
  household's, and a role chip. An `OWNER` changes another member's role from the chip's menu (`PATCH
  …/members/{id}`), confirmed first (see *As built* below).
- **Who can do what**, three rows, one fact each: *Owner* · *"Everything, plus people."*; *Member* ·
  *"Add, change and pay."*; *Viewer* · *"Sees it all, changes nothing."* The roles keep today's labels
  **Owner**, **Member** and **Viewer** (owner decision, 2026-12-26); the one-line facts say what each can do.
- **Household**: *Name* · **Rename** and *Main currency* · *"Totals use it."* (`PUT
  /api/households/current`, `OWNER`).
- Open invitations, devices of members and leaving stay as today, restyled.

### Sign in

A centred `--surface` card, `--radius-xl`, `--shadow-2`, on `--bg`, at most 26 rem wide; the logo
mark above it. `h1` *"Welcome back"*, *"Sign in to Nightjar Budget on budget.home.lan"* (the browser's host;
on the phone the server's address). **Email**, **Password** (`--touch-lg` fields, `--line-strong`
edges), **Sign in** (primary, full width). With OIDC on, a divider and **Sign in with your home login**
(the existing wording if it differs). Footer, `--text-small` `--ink-3`, lock icon: *"Your data stays
on this server."* (the mockup's *"not with us"* implied a company holding it). Errors keep the
existing words, in `--negative` under the form, announced.

### First run (create the first account)

`/setup`, while `GET /api/setup/status` says `setupComplete: false`. One centred card, three steps,
*"Step 2 of 3"* above the heading; **Back** and **Continue**. Nothing is sent until the last step, so
a reload starts over and **no endpoint changes**: the last step sends the existing
`POST /api/setup/first-user` with all five fields.

1. *"Let's get you set up"* · your name, email and password, with the existing password rule's words.
2. *"Name your household"* · *"The people you budget with. You can invite them next."* · **Household
   name**, **Main currency** with *"Totals use this. Accounts can still be in other currencies."*
3. *"Ready when you are"* · the household name and currency as a summary, *"You'll be its owner and
   this server's admin."*, and **Create my household**.

Then Home's first-run welcome. `mascot-happy.svg` sits above step 1 only.

### As built (web), where it differs from the text above

- **Tabs** are drawn by the shell (`mobile-app.md`, *Redesign (A)*), not by each page.
- **Language and Show amounts in save as they change**; there is no Save button. A change made while
  an earlier one is still saving is sent once that save is done (the latest only), and the screen keeps
  showing it rather than snapping back.
- **Theme** gained a real *Match device*: it is the default, and choosing it stores nothing, so the
  page follows the device's setting live. *Light* and *Dark* are stored on the device as before.
- **Password**: **Change** opens the form in place (*Current password*, *New password*, the existing
  12-character rule, *"Changing it signs you out everywhere, here too."*). On success the server has
  already ended every session, this one included, so the client clears its own state and goes to
  sign-in with *"Password changed. Sign in again with the new one."*; it does not call logout, which
  would be refused. A wrong current password (`403 current-password-incorrect`) says so, clears both
  password fields, and signs nobody out.
- **About** reads the version from `GET /api/release-notes` (the newest release), because
  `GET /api/meta` carries no app version. With none, the row says *"Nightjar Budget"* alone.
- **Notifications** and **Calendar feed** are their own pages, `/preferences/notifications` and
  `/preferences/calendar`, each with a way back to Preferences. **Devices** is reached from *Signed-in
  devices* · **Review**, with the same way back.
- **Roles**: an owner picks another member's role from a select drawn as a chip (the phone: the chip's
  menu). **A role change asks first** (owner decision, 2026-12-27): *"Make Sam a viewer?"* with one line
  of what the new role allows (*"Viewers can see everything but can't change anything."*, *"Members
  can see and change the household's money."*, *"Owners can do everything, including inviting and
  removing people."*) and **Make viewer** / **Make member** / **Make owner**, through the same confirm
  as removing and leaving (web `ConfirmDialog`, phone `confirmAction`). **Cancel** sends nothing and
  the select still shows the role they have. On **Make …** it saves as before; a refused change (the
  last owner) is explained and the select goes back. The request is unchanged, so an older phone
  that changes a role without asking still works.
- **Sign in** draws no *Sign in with…* button: neither client has an OIDC sign-in flow yet (see *What
  the web client does*), so there is nothing to offer.
- **First run** keeps the operator note (*"you can see everything your household records"*) on step 3,
  above **Create my household**. Each step checks its own fields before **Continue**, and **Back**
  keeps what was typed.
- **Join** takes the same centred card as Sign in; its words and calls are unchanged.

### Phone and tests

The phone's Preferences, Household and sign-in screens take the same rows and copy; the phone has
no `/setup` (first run is done on the web), unchanged. Tests: role labels map to wire values;
the setup steps send one request with all fields; Sign in shows OIDC only when enabled; no cut row is
drawn. User guide: *your-display-settings*, *invite-someone*, *manage-members*, *sign-in*,
*create-your-account*, *your-devices*.

### As built (phone), where it differs from the text above

- **Settings is a place in More** (the phone's shell, `mobile-app.md`): the shell draws its tabs,
  *Preferences*, *Household*, *Banks* where connections are in use and *Admin* for the administrator,
  above each page, and each page is titled by its tab rather than *Settings*, as the phone's other
  tabbed places are.
- **Language and Show amounts in save as they change**, as on the web: no Save button, a choice made
  during a save is sent once that save is done (the latest only), and offline both are disabled
  beside the offline note. *Language*'s hint is the phone's own (*"This app is English-only for
  now…"*), because the phone does not format by the member's locale yet.
- **Password**: **Change** opens a sheet. On `204` the phone signs out through the ordinary sign-out
  (token out of secure storage, best-effort logout, wipe) and sign-in shows *"Password changed. Sign
  in again with the new one."*; on `403 current-password-incorrect` it says so under the field and
  stays signed in. Both fields are cleared after every attempt; the request is never queued or
  retried.
- **Signed-in devices** counts this user's other devices from `GET /api/auth/devices`; with no answer
  (an older server) the row is not drawn.
- **Notifications** and **Calendar feed** open their own pages (`/more/preferences/notifications`,
  `/more/preferences/calendar`).
- **Admin**'s tiles read `GET /api/admin/health` when the page opens; with no answer they say
  *"Couldn't check"*. The tiles stack on a phone. Calendar links stay a row in *Optional features*.
- **Currency hints** show the code and symbol (*"USD · $"*): the phone has no table of currency names.
- **First run** is on the phone too (the text above says it is not; the connect screen's *Set up a
  new server* offers it, `mobile-app.md`): the same three steps and words as the web, the currency starting at
  *USD*, one `POST /api/setup/first-user` with all five fields at the end. The password is cleared
  after any attempt, as before, so a refused create goes back to step 1 to type it again.
- **Sign in** draws no *Sign in with…*, as on the web. **Connect** and **join** take the warm card;
  their requests are unchanged.
