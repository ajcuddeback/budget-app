package com.budgetowl.bank.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request bodies for bank connections. */
public final class BankRequests {

    private BankRequests() {}

    public record ConnectRequest(@NotBlank @Size(max = 4096) String setupToken) {

        /** The token is a credential: MVC logs request bodies at {@code DEBUG}. */
        @Override
        public String toString() {
            return "ConnectRequest[redacted]";
        }
    }

    public record AcknowledgeRequest(@NotNull Integer textVersion) {}

    public record SaveLinksRequest(
            @NotNull @Size(max = 100) List<@NotNull @Valid LinkChoice> links) {

        @Override
        public String toString() {
            return "SaveLinksRequest[redacted]";
        }
    }

    /**
     * What to do with one bank account.
     *
     * @param accountKey as the provider-accounts answer gave it
     * @param action {@code LINK} to an existing account, {@code CREATE} one, {@code INVEST} (track
     *     it as an investment, #99), or {@code SKIP} ("Don't sync")
     * @param assetId with {@code INVEST}: the investment to track it as; absent to create one named
     *     {@code name}
     * @param debtId with {@code LOAN} (#165): the debt it keeps; absent to create one named {@code
     *     name}, of {@code debtType} (Personal loan when absent), with {@code apr} and {@code
     *     minimumPayment}, owing what the bank says
     */
    public record LinkChoice(
            @NotNull @Pattern(regexp = "^[0-9a-f]{64}$") String accountKey,
            @NotNull @Pattern(regexp = "^(LINK|CREATE|INVEST|LOAN|SKIP)$") String action,
            UUID accountId,
            LocalDate syncFrom,
            Boolean moveSyncedRows,
            @Size(max = 80) String name,
            @Size(max = 40) String type,
            @Pattern(regexp = "^[0-9]{4}$") String lastFour,
            @Pattern(regexp = "^-?\\d{1,15}(\\.\\d{1,4})?$") String openingBalance,
            UUID assetId,
            UUID debtId,
            @Pattern(regexp = "^(PERSONAL_LOAN|CAR_LOAN|STUDENT_LOAN|MORTGAGE|MEDICAL|OTHER)$")
                    String debtType,
            @Pattern(regexp = "^\\d{1,3}(\\.\\d{1,4})?$") String apr,
            @Pattern(regexp = "^\\d{1,15}(\\.\\d{1,4})?$") String minimumPayment) {

        @Override
        public String toString() {
            return "LinkChoice[redacted]";
        }
    }

    public record ChangeLinkRequest(@NotNull LocalDate syncFrom) {}

    public record AnswerRequest(
            @NotNull @Pattern(regexp = "^(SAME|NEW|SKIP)$") String answer,
            @NotBlank @Size(max = 64) String matchToken) {

        @Override
        public String toString() {
            return "AnswerRequest[redacted]";
        }
    }
}
