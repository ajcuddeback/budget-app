package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import java.util.List;
import java.util.Map;

/**
 * The one refusal for a metal holding or an investment position that would go below zero: it names
 * the first such day and how much would be missing then (#90), so the household knows what to fix.
 */
final class HoldingShortfall {

    private HoldingShortfall() {}

    /**
     * @param code {@link ErrorCode#METAL_QUANTITY_NEGATIVE} or {@link
     *     ErrorCode#INVESTMENT_QUANTITY_NEGATIVE}
     * @throws InvalidRequestException with params {@code field} ({@code quantity}), {@code date}
     *     and {@code short}, the missing quantity as a plain decimal string ({@code "2.5"})
     */
    static void refuseIfNegative(List<Movement> movements, ErrorCode code, String message) {
        MetalMovements.firstShortfall(movements)
                .ifPresent(
                        shortfall -> {
                            throw new InvalidRequestException(
                                    code,
                                    message,
                                    Map.of(
                                            "field", "quantity",
                                            "date", shortfall.date().toString(),
                                            "short",
                                                    shortfall
                                                            .amount()
                                                            .stripTrailingZeros()
                                                            .toPlainString()));
                        });
    }
}
