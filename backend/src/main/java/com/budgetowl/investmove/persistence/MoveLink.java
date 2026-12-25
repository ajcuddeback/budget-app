package com.budgetowl.investmove.persistence;

import com.budgetowl.investmove.domain.MoveKind;
import java.util.UUID;

/** What a ledger row says about the move that filed it: the row's chip. */
public record MoveLink(
        UUID transactionId,
        UUID moveId,
        UUID assetId,
        String assetName,
        MoveKind kind,
        boolean recordedTransaction) {

    @Override
    public String toString() {
        return "MoveLink[moveId=" + moveId + "]";
    }
}
