package com.budgetowl.admin.service;

import java.time.Instant;
import java.util.List;

/**
 * How this instance lets people sign in.
 *
 * <p><b>There is no client secret on this record, and there never will be.</b> A secret that is
 * read back lands in a browser cache, a screenshot, an HTTP log and a bug report, and there is no
 * operational need for it: an administrator who cannot remember it replaces it, which is also what
 * they should do if they are unsure whether it leaked.
 *
 * @param oidcClientSecretSet whether one is configured — the only thing any surface may know
 * @param passwordLoginLocked whether password login cannot currently be turned off, because no
 *     {@code OWNER} has completed an OIDC login yet. The console states the rule beside the switch
 *     rather than offering a control that fails
 * @param metalPricesSource the host the server would ask for spot prices, which the console names
 *     beside the switch (ADR-0050). From the environment, never from a request
 * @param securityPricesConfigured whether the self-hoster has set a key for investment prices; the
 *     key itself is never on this record (ADR-0071)
 * @param securityPricesSource the host the server would ask for closing prices
 * @param housePriceIndexSource the host the server would download the house price index from
 * @param housePriceIndexLoadedAt when the index was last stored; null for never (ADR-0072)
 * @param vinLookupSource the host a VIN would be sent to, which the console names beside the switch
 *     (ADR-0073)
 * @param notificationsEnabled whether members may send notifications (ADR-0074)
 * @param notificationsLanHosts the home-network hosts a destination may name (ADR-0074)
 * @param notificationsConfigured whether the instance key that seals destinations is set
 * @param calendarFeedsEnabled whether members may make calendar links (ADR-0075)
 * @param bankConnectionsEnabled whether bank connections may talk to the bank (ADR-0077)
 * @param bankConnectionsConfigured whether the server has a usable connections key; never the key
 * @param bankConnectionsWarnings codes for what is wrong with the key, if anything (ADR-0077)
 */
public record SettingsView(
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
        List<String> bankConnectionsWarnings) {}
