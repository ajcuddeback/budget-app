package com.budgetowl.admin.web;

import com.budgetowl.admin.service.InstanceView;
import com.budgetowl.admin.service.SettingsView;
import com.budgetowl.auth.domain.UserStatus;
import com.budgetowl.auth.domain.UserSummary;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for the admin endpoints.
 *
 * <p><b>There is no field anywhere here for the OIDC client secret.</b> Not masked, not partially
 * shown — absent. A secret that is read back lands in a browser cache, a screenshot, an HTTP log
 * and a bug report, and an administrator who cannot remember theirs replaces it.
 *
 * <p>And no financial data: not a balance, not a transaction, not a count of them.
 */
public final class AdminResponses {

    private AdminResponses() {}

    /** What the operator needs to know about their server. */
    public record InstanceResponse(
            String version,
            Instant setupCompletedAt,
            UUID administratorId,
            String administratorEmail,
            String administratorName,
            long accountCount) {

        static InstanceResponse of(InstanceView view) {
            return new InstanceResponse(
                    view.version(),
                    view.setupCompletedAt(),
                    view.administratorId(),
                    view.administratorEmail(),
                    view.administratorName(),
                    view.accountCount());
        }
    }

    /**
     * How this instance lets people sign in.
     *
     * @param oidcClientSecretSet whether one is configured. The only thing said about it
     * @param passwordLoginLocked whether the switch cannot be used yet, so the console can state
     *     the rule beside it instead of offering a control that fails
     * @param metalPricesSource the host the server asks for spot prices while they are on
     * @param securityPricesConfigured a key for investment prices is set (never the key itself)
     * @param housePriceIndexSource the host the house price index is downloaded from
     * @param housePriceIndexLoadedAt when the index was last stored; null for never
     * @param vinLookupSource the host a VIN is sent to while the lookup is on
     * @param notificationsConfigured the instance key that seals destinations is set (ADR-0074)
     * @param calendarFeedsEnabled members may make calendar links (ADR-0075)
     * @param bankConnectionsEnabled bank connections may talk to the bank (ADR-0077). Added in
     *     0.8.0, as the one after it. Where the key comes from is System health's to say
     * @param bankConnectionsConfigured the server has a usable connections key (never the key)
     * @param bankConnectionsWarnings {@code STORED_UNREADABLE}, {@code FILE_UNUSED}, if any
     */
    public record SettingsResponse(
            boolean registrationOpen,
            boolean passwordLoginEnabled,
            boolean passwordLoginLocked,
            boolean oidcEnabled,
            String oidcIssuerUri,
            String oidcClientId,
            boolean oidcClientSecretSet,
            boolean oidcProvisioningEnabled,
            Instant oidcOwnerLoginAt,
            boolean metalPricesEnabled,
            String metalPricesSource,
            String timeZone,
            Instant updatedAt,
            long version,
            boolean securityPricesEnabled,
            boolean securityPricesConfigured,
            String securityPricesSource,
            boolean housePriceIndexEnabled,
            String housePriceIndexSource,
            Instant housePriceIndexLoadedAt,
            boolean vinLookupEnabled,
            String vinLookupSource,
            boolean notificationsEnabled,
            List<String> notificationsLanHosts,
            boolean notificationsConfigured,
            boolean calendarFeedsEnabled,
            boolean bankConnectionsEnabled,
            boolean bankConnectionsConfigured,
            List<String> bankConnectionsWarnings) {

        static SettingsResponse of(SettingsView view) {
            return new SettingsResponse(
                    view.registrationOpen(),
                    view.passwordLoginEnabled(),
                    view.passwordLoginLocked(),
                    view.oidcEnabled(),
                    view.oidcIssuerUri(),
                    view.oidcClientId(),
                    view.oidcClientSecretSet(),
                    view.oidcProvisioningEnabled(),
                    view.oidcOwnerLoginAt(),
                    view.metalPricesEnabled(),
                    view.metalPricesSource(),
                    view.timeZone(),
                    view.updatedAt(),
                    view.version(),
                    view.securityPricesEnabled(),
                    view.securityPricesConfigured(),
                    view.securityPricesSource(),
                    view.housePriceIndexEnabled(),
                    view.housePriceIndexSource(),
                    view.housePriceIndexLoadedAt(),
                    view.vinLookupEnabled(),
                    view.vinLookupSource(),
                    view.notificationsEnabled(),
                    view.notificationsLanHosts(),
                    view.notificationsConfigured(),
                    view.calendarFeedsEnabled(),
                    view.bankConnectionsEnabled(),
                    view.bankConnectionsConfigured(),
                    view.bankConnectionsWarnings());
        }
    }

    /** One account that can sign in. No financial data, and no password hash to have one. */
    public record AccountResponse(
            UUID id,
            String email,
            String displayName,
            UserStatus status,
            boolean instanceAdmin,
            Instant createdAt) {

        /** Redacted: an email address is a personal detail, whoever is reading the log. */
        @Override
        public String toString() {
            return "AccountResponse[id=" + id + ", status=" + status + "]";
        }

        static AccountResponse of(UserSummary summary) {
            return new AccountResponse(
                    summary.id(),
                    summary.email(),
                    summary.displayName(),
                    summary.status(),
                    summary.instanceAdmin(),
                    summary.createdAt());
        }
    }

    /** The accounts, with the count a client would otherwise compute and get wrong. */
    public record TimeZonesResponse(List<String> content) {}

    public record AccountsResponse(List<AccountResponse> content, int total) {

        static AccountsResponse of(List<UserSummary> summaries) {
            List<AccountResponse> rows = summaries.stream().map(AccountResponse::of).toList();
            return new AccountsResponse(rows, rows.size());
        }
    }
}
