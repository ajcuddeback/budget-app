package com.budgetowl.admin.web;

import com.budgetowl.common.Change;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Request bodies for the admin endpoints. Entities are never request bodies.
 *
 * <p><b>The client secret goes in and never comes out.</b> This is the only shape in the codebase
 * that accepts one, and {@code AdminResponses} has no field for it — so the asymmetry is visible in
 * the types rather than maintained by care.
 *
 * <p>{@code toString} is redacted, and here that is not a precaution: Spring MVC logs the
 * deserialized body at {@code DEBUG}, and the generated one would print an OIDC client secret into
 * the log of every instance whose operator was debugging a login problem — which is exactly when
 * they would have turned {@code DEBUG} on.
 */
public final class AdminRequests {

    private AdminRequests() {}

    /** A partial change. A class with setters, so an absent secret and a cleared one differ. */
    public static final class UpdateSettingsRequest {

        private Boolean registrationOpen;

        private Boolean passwordLoginEnabled;

        private Boolean oidcEnabled;

        @Size(max = 500)
        private String oidcIssuerUri;

        @Size(max = 200)
        private String oidcClientId;

        @Size(max = 500)
        private String oidcClientSecret;

        private boolean secretMentioned;

        private Boolean oidcProvisioningEnabled;

        /** Optional; absent leaves live metal prices as they are (ADR-0050). */
        private Boolean metalPricesEnabled;

        /** Optional; absent leaves investment prices as they are (ADR-0071). */
        private Boolean securityPricesEnabled;

        /** Optional; absent leaves the house price index as it is (ADR-0072). */
        private Boolean housePriceIndexEnabled;

        /** Optional; absent leaves VIN lookup as it is (ADR-0073). */
        private Boolean vinLookupEnabled;

        /** Optional; absent leaves notifications as they are (ADR-0074). */
        private Boolean notificationsEnabled;

        /**
         * Optional; absent leaves the home-network hosts as they are, and a list replaces them
         * (ADR-0074). Each entry is checked again by the service.
         */
        @Size(max = 10)
        private List<@NotNull @Size(max = 260) String> notificationsLanHosts;

        /**
         * Optional; absent leaves calendar links as they are. Off deletes every link (ADR-0075).
         */
        private Boolean calendarFeedsEnabled;

        /**
         * Optional; absent leaves bank connections as they are. On needs a usable connections key;
         * off keeps every connection, link and synced row (ADR-0077).
         */
        private Boolean bankConnectionsEnabled;

        /** Optional; absent leaves the time zone as it is. Checked against the tz database. */
        @Size(max = 64)
        private String timeZone;

        /** Required: optimistic locking only works if the caller says which version it read. */
        @NotNull private Long version;

        public void setRegistrationOpen(Boolean registrationOpen) {
            this.registrationOpen = registrationOpen;
        }

        public void setPasswordLoginEnabled(Boolean passwordLoginEnabled) {
            this.passwordLoginEnabled = passwordLoginEnabled;
        }

        public void setOidcEnabled(Boolean oidcEnabled) {
            this.oidcEnabled = oidcEnabled;
        }

        public void setOidcIssuerUri(String oidcIssuerUri) {
            this.oidcIssuerUri = oidcIssuerUri;
        }

        public void setOidcClientId(String oidcClientId) {
            this.oidcClientId = oidcClientId;
        }

        /** Called by Jackson only when the property is present — that is the whole mechanism. */
        public void setOidcClientSecret(String oidcClientSecret) {
            this.oidcClientSecret = oidcClientSecret;
            this.secretMentioned = true;
        }

        public void setOidcProvisioningEnabled(Boolean oidcProvisioningEnabled) {
            this.oidcProvisioningEnabled = oidcProvisioningEnabled;
        }

        public void setMetalPricesEnabled(Boolean metalPricesEnabled) {
            this.metalPricesEnabled = metalPricesEnabled;
        }

        public void setSecurityPricesEnabled(Boolean securityPricesEnabled) {
            this.securityPricesEnabled = securityPricesEnabled;
        }

        public Boolean securityPricesEnabled() {
            return securityPricesEnabled;
        }

        public void setHousePriceIndexEnabled(Boolean housePriceIndexEnabled) {
            this.housePriceIndexEnabled = housePriceIndexEnabled;
        }

        public Boolean housePriceIndexEnabled() {
            return housePriceIndexEnabled;
        }

        public void setVinLookupEnabled(Boolean vinLookupEnabled) {
            this.vinLookupEnabled = vinLookupEnabled;
        }

        public Boolean vinLookupEnabled() {
            return vinLookupEnabled;
        }

        public void setNotificationsEnabled(Boolean notificationsEnabled) {
            this.notificationsEnabled = notificationsEnabled;
        }

        public Boolean notificationsEnabled() {
            return notificationsEnabled;
        }

        public void setNotificationsLanHosts(List<String> notificationsLanHosts) {
            this.notificationsLanHosts = notificationsLanHosts;
        }

        public List<String> notificationsLanHosts() {
            return notificationsLanHosts;
        }

        public void setCalendarFeedsEnabled(Boolean calendarFeedsEnabled) {
            this.calendarFeedsEnabled = calendarFeedsEnabled;
        }

        public Boolean calendarFeedsEnabled() {
            return calendarFeedsEnabled;
        }

        public void setBankConnectionsEnabled(Boolean bankConnectionsEnabled) {
            this.bankConnectionsEnabled = bankConnectionsEnabled;
        }

        public Boolean bankConnectionsEnabled() {
            return bankConnectionsEnabled;
        }

        public void setTimeZone(String timeZone) {
            this.timeZone = timeZone;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

        public String timeZone() {
            return timeZone;
        }

        public Boolean metalPricesEnabled() {
            return metalPricesEnabled;
        }

        public Boolean registrationOpen() {
            return registrationOpen;
        }

        public Boolean passwordLoginEnabled() {
            return passwordLoginEnabled;
        }

        public Boolean oidcEnabled() {
            return oidcEnabled;
        }

        public String oidcIssuerUri() {
            return oidcIssuerUri;
        }

        public String oidcClientId() {
            return oidcClientId;
        }

        public Boolean oidcProvisioningEnabled() {
            return oidcProvisioningEnabled;
        }

        public Long version() {
            return version;
        }

        /** A blank secret clears it rather than storing one made of spaces. */
        public Change<String> oidcClientSecretChange() {
            if (!secretMentioned) {
                return Change.unchanged();
            }
            return oidcClientSecret == null || oidcClientSecret.isBlank()
                    ? Change.cleared()
                    : Change.setTo(oidcClientSecret);
        }

        /** Redacted — see the class Javadoc. It says whether a secret was sent, never what. */
        @Override
        public String toString() {
            return "UpdateSettingsRequest[version="
                    + version
                    + ", secretSent="
                    + secretMentioned
                    + "]";
        }
    }
}
