package com.budgetowl.instance.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * The runtime configuration of this instance: one row, forever.
 *
 * <p>Configured in the app by the instance administrator rather than by environment variable
 * (docs/architecture/security-model.md), because a self-hoster changing an OIDC issuer should not
 * have to edit a compose file and restart. Every column has a safe default and the row is created
 * by migration {@code V6}, so first run needs nothing beyond a database password (ADR-0016).
 *
 * <p>Two invariants here are the database's, not this class's:
 *
 * <ul>
 *   <li>{@code setup_completed_at} is claimed by a conditional UPDATE, so two simultaneous callers
 *       of {@code /api/setup/first-user} cannot both win. See {@code
 *       InstanceSettingsRepository.claimFirstUserSetup}.
 *   <li>{@code ck_instance_settings_password_login_lockout} refuses any state with no login route
 *       at all: password login may be off only while OIDC is <em>switched on</em> and an {@code
 *       OWNER} has actually completed a login through it. Checking the timestamp alone (V6) let
 *       OIDC be switched off afterwards, which is a lockout; V8 ties the two together. A mechanism
 *       rather than a warning, so nobody can lock themselves out of their own server.
 * </ul>
 */
@Entity
@Table(name = "instance_settings")
public class InstanceSettings {

    /** There is one row and its id is 1. {@code ck_instance_settings_single_row} enforces it. */
    public static final short SINGLETON_ID = 1;

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private short id;

    @Column(name = "registration_open", nullable = false)
    private boolean registrationOpen;

    @Column(name = "password_login_enabled", nullable = false)
    private boolean passwordLoginEnabled;

    @Column(name = "oidc_enabled", nullable = false)
    private boolean oidcEnabled;

    @Column(name = "oidc_issuer_uri")
    private String oidcIssuerUri;

    @Column(name = "oidc_client_id")
    private String oidcClientId;

    @Column(name = "oidc_client_secret")
    private String oidcClientSecret;

    @Column(name = "oidc_provisioning_enabled", nullable = false)
    private boolean oidcProvisioningEnabled;

    @Column(name = "oidc_owner_login_at")
    private Instant oidcOwnerLoginAt;

    @Column(name = "setup_completed_at")
    private Instant setupCompletedAt;

    /** Live metal prices (V40, ADR-0050). Off until the administrator turns them on. */
    @Column(name = "metal_prices_enabled", nullable = false)
    private boolean metalPricesEnabled;

    /** Investment prices (V74, ADR-0071). Off until the administrator turns them on. */
    @Column(name = "security_prices_enabled", nullable = false)
    private boolean securityPricesEnabled;

    /** The house price index (V77, ADR-0072). Off until the administrator turns it on. */
    @Column(name = "house_price_index_enabled", nullable = false)
    private boolean housePriceIndexEnabled;

    /** VIN lookup (V78, ADR-0073). Off until the administrator turns it on. */
    @Column(name = "vin_lookup_enabled", nullable = false)
    private boolean vinLookupEnabled;

    /** Calendar links (V80, ADR-0075). Off until the administrator turns them on. */
    @Column(name = "calendar_feeds_enabled", nullable = false)
    private boolean calendarFeedsEnabled;

    /**
     * Bank connections (V84, ADR-0077). Off until the administrator turns them on; V84 turned it on
     * for an instance that already had a connection.
     */
    @Column(name = "bank_connections_enabled", nullable = false)
    private boolean bankConnectionsEnabled;

    /**
     * Notifications to members' own ntfy topics and webhooks (V79, ADR-0074). Off until turned on.
     */
    @Column(name = "notifications_enabled", nullable = false)
    private boolean notificationsEnabled;

    /**
     * The home-network hosts a notification may be sent to (V79, ADR-0074): exact {@code host} or
     * {@code host:port} entries, at most ten, checked by the notification service before they are
     * stored.
     */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "notifications_lan_hosts", nullable = false)
    private String[] notificationsLanHosts = new String[0];

    /**
     * The zone "today" is read in (V45, ADR-0053); null until chosen, and then UTC. The service
     * checks it is a real one.
     */
    @Column(name = "time_zone")
    private String timeZone;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, insertable = false)
    private Instant updatedAt;

    /**
     * Optimistic lock for the admin console (V16).
     *
     * <p>One row and, by ADR-0029, one administrator — which is the reason to have this rather than
     * a reason to skip it: the lost update this prevents is the same person in two tabs, and the
     * field being lost is how they sign in.
     */
    @Version
    @Column(name = "version", nullable = false, insertable = false)
    private long version;

    protected InstanceSettings() {
        // for JPA
    }

    public short id() {
        return id;
    }

    public boolean isRegistrationOpen() {
        return registrationOpen;
    }

    public boolean isPasswordLoginEnabled() {
        return passwordLoginEnabled;
    }

    public boolean isOidcEnabled() {
        return oidcEnabled;
    }

    public String oidcIssuerUri() {
        return oidcIssuerUri;
    }

    public String oidcClientId() {
        return oidcClientId;
    }

    public boolean isOidcProvisioningEnabled() {
        return oidcProvisioningEnabled;
    }

    public Instant oidcOwnerLoginAt() {
        return oidcOwnerLoginAt;
    }

    public Instant setupCompletedAt() {
        return setupCompletedAt;
    }

    public boolean isSetupComplete() {
        return setupCompletedAt != null;
    }

    public void openRegistration() {
        this.registrationOpen = true;
    }

    public void closeRegistration() {
        this.registrationOpen = false;
    }

    /**
     * Refused by {@code ck_instance_settings_password_login_lockout} unless OIDC is switched on
     * <em>and</em> an {@code OWNER} has signed in through it. The database says no even if a
     * service forgets to. It is an ordinary {@code CHECK}, so it is evaluated per statement rather
     * than deferred to {@code COMMIT} — stricter, not laxer, and what makes it hold here is that
     * Hibernate writes this entity as one {@code UPDATE} carrying the whole final state.
     */
    public void disablePasswordLogin() {
        this.passwordLoginEnabled = false;
    }

    public void enablePasswordLogin() {
        this.passwordLoginEnabled = true;
    }

    public void recordOwnerOidcLoginAt(Instant when) {
        this.oidcOwnerLoginAt = Objects.requireNonNull(when, "when");
    }

    /**
     * Points the instance at an OIDC provider and switches it on.
     *
     * <p>Changing <em>any part of the client credential</em> — the issuer, the client id or the
     * client secret — discards {@link #oidcOwnerLoginAt} and brings password login back. That
     * timestamp is the evidence that <em>this</em> credential can sign an {@code OWNER} in;
     * carrying it across to a different one would let password login stay hidden on the strength of
     * a login that happened with something else.
     *
     * <p><b>The secret is in that comparison, and was not at first.</b> With only the issuer and
     * the client id compared, an administrator whose instance was legally in the "password login
     * hidden, OIDC proven" state could {@code PATCH} a single mistyped secret, keep the proof, keep
     * password login hidden — and the token exchange would then fail for everybody. {@code
     * ck_instance_settings_password_login_lockout} is satisfied throughout, because it can only see
     * that OIDC is on and that somebody once signed in; it cannot see that the credential has
     * changed underneath. That is a complete lockout, recoverable only from the host shell, reached
     * by one request that looks entirely routine.
     *
     * <p>The cost is accepted deliberately: rotating a working secret now un-hides password login
     * until an {@code OWNER} proves the route again. That is the same bargain already struck for
     * the issuer, and it fails in the safe direction — a login route too many, briefly, rather than
     * none at all.
     */
    public void configureOidc(String issuerUri, String clientId, String clientSecret) {
        String newIssuer = Objects.requireNonNull(issuerUri, "issuerUri");
        String newClientId = Objects.requireNonNull(clientId, "clientId");
        String newSecret = Objects.requireNonNull(clientSecret, "clientSecret");
        if (!newIssuer.equals(oidcIssuerUri)
                || !newClientId.equals(oidcClientId)
                || !newSecret.equals(oidcClientSecret)) {
            this.oidcOwnerLoginAt = null;
            this.passwordLoginEnabled = true;
        }
        this.oidcIssuerUri = newIssuer;
        this.oidcClientId = newClientId;
        this.oidcClientSecret = newSecret;
        this.oidcEnabled = true;
    }

    /**
     * Switches OIDC off, and brings password login back with it.
     *
     * <p>Turning off the only login route locks the operator out of their own financial records on
     * their own hardware, with psql on the host as the only way back in. So this is not merely "set
     * two booleans": the OIDC login route is disappearing, and password login — the permanent
     * capability (ADR-0018) — is restored in the same change so that one route always remains.
     * {@code ck_instance_settings_password_login_lockout} refuses the statement otherwise, which is
     * the backstop; doing it here is what stops an administrator meeting that error at all.
     *
     * <p>{@link #oidcOwnerLoginAt} is cleared too. It attests that an {@code OWNER} completed an
     * OIDC login against a provider that is switched on, and once it is not, it attests to nothing.
     * Re-enabling OIDC therefore needs a fresh owner login before password login can be hidden
     * again.
     */
    public void disableOidc() {
        this.oidcEnabled = false;
        this.oidcProvisioningEnabled = false;
        this.oidcOwnerLoginAt = null;
        this.passwordLoginEnabled = true;
    }

    public boolean isMetalPricesEnabled() {
        return metalPricesEnabled;
    }

    /**
     * Whether this server may ask a price provider for spot prices. Off means no outbound request
     * at all; the prices already stored stay, and holdings keep showing their age.
     */
    public void allowMetalPrices(boolean allowed) {
        this.metalPricesEnabled = allowed;
    }

    public boolean isSecurityPricesEnabled() {
        return securityPricesEnabled;
    }

    /** The administrator's switch for investment prices. Whether a key exists is the caller's. */
    public void allowSecurityPrices(boolean allowed) {
        this.securityPricesEnabled = allowed;
    }

    public boolean isHousePriceIndexEnabled() {
        return housePriceIndexEnabled;
    }

    /**
     * Whether this server may download the house price index, a public file. Off means no request
     * at all; the index already stored stays, and homes keep their last estimate with its date.
     */
    public void allowHousePriceIndex(boolean allowed) {
        this.housePriceIndexEnabled = allowed;
    }

    public boolean isVinLookupEnabled() {
        return vinLookupEnabled;
    }

    /**
     * Whether a member may ask the VIN decoder about a VIN. Off means no outbound request at all;
     * details already saved stay.
     */
    public void allowVinLookup(boolean allowed) {
        this.vinLookupEnabled = allowed;
    }

    public boolean isNotificationsEnabled() {
        return notificationsEnabled;
    }

    /**
     * The administrator's switch for notifications. Whether the instance key exists is the caller's
     * to check. Off means nothing is sent; members' settings are kept.
     */
    public void allowNotifications(boolean allowed) {
        this.notificationsEnabled = allowed;
    }

    public List<String> notificationsLanHosts() {
        return List.of(notificationsLanHosts);
    }

    /** Replaces the home-network hosts notifications may go to; already checked by the caller. */
    public void listNotificationLanHosts(List<String> hosts) {
        this.notificationsLanHosts = hosts.toArray(String[]::new);
    }

    public boolean isCalendarFeedsEnabled() {
        return calendarFeedsEnabled;
    }

    /**
     * Whether members may make calendar links and {@code /cal/{token}.ics} answers. Turning it off
     * also deletes every link, which is the caller's to do in the same transaction (ADR-0075).
     */
    public void allowCalendarFeeds(boolean allowed) {
        this.calendarFeedsEnabled = allowed;
    }

    public boolean isBankConnectionsEnabled() {
        return bankConnectionsEnabled;
    }

    /**
     * Whether bank connections may talk to the bank (ADR-0077). Whether the instance key exists is
     * the caller's to check. Off keeps every connection, link and synced row.
     */
    public void allowBankConnections(boolean allowed) {
        this.bankConnectionsEnabled = allowed;
    }

    public String timeZone() {
        return timeZone;
    }

    public void useTimeZone(String name) {
        this.timeZone = Objects.requireNonNull(name, "name");
    }

    /** An OIDC login may provision a user; it never grants household membership. */
    public void allowOidcProvisioning(boolean allowed) {
        this.oidcProvisioningEnabled = allowed;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    /**
     * Whether a client secret is configured — <b>not what it is</b>.
     *
     * <p>This is the only thing any surface is allowed to know about it. An administrator who
     * cannot remember the secret replaces it, which is also what they should do if they are unsure
     * whether it leaked.
     */
    public boolean hasOidcClientSecret() {
        return oidcClientSecret != null && !oidcClientSecret.isBlank();
    }

    /**
     * The configured client secret. Deliberately not a getter-shaped name and not part of any
     * projection: it is a credential the operator typed in, and it leaves this class only on the
     * way to the OIDC client.
     */
    public String oidcClientSecretForClientConfiguration() {
        return oidcClientSecret;
    }

    @Override
    public String toString() {
        return "InstanceSettings[registrationOpen="
                + registrationOpen
                + ", passwordLoginEnabled="
                + passwordLoginEnabled
                + ", oidcEnabled="
                + oidcEnabled
                + ", setupComplete="
                + isSetupComplete()
                + ", metalPricesEnabled="
                + metalPricesEnabled
                + ", securityPricesEnabled="
                + securityPricesEnabled
                + ", housePriceIndexEnabled="
                + housePriceIndexEnabled
                + ", vinLookupEnabled="
                + vinLookupEnabled
                + ", notificationsEnabled="
                + notificationsEnabled
                + ", notificationsLanHosts="
                + notificationsLanHosts.length
                + ", calendarFeedsEnabled="
                + calendarFeedsEnabled
                + ", bankConnectionsEnabled="
                + bankConnectionsEnabled
                + "]";
    }
}
