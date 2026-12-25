package com.budgetowl.investmove.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.idempotency.web.Idempotent;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.investmove.service.InvestmentMoveService.MoveView;
import com.budgetowl.investmove.service.InvestmentMoveService.NewMove;
import com.budgetowl.investmove.web.InvestmentMoveDtos.FileRowRequest;
import com.budgetowl.investmove.web.InvestmentMoveDtos.MoveResponse;
import com.budgetowl.investmove.web.InvestmentMoveDtos.MovesResponse;
import com.budgetowl.investmove.web.InvestmentMoveDtos.RecordMoveRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Money moved between an account and an investment (#161, docs/features/assets.md "Money in and
 * out").
 *
 * <p>Thin, as every controller here: the household, the role and every id are the service's to
 * resolve, and nothing in a body names a household or a user. Reads are any member's; writes are
 * {@code OWNER} or {@code MEMBER}, enforced in the service before any lookup.
 */
@RestController
public class InvestmentMoveController {

    private final InvestmentMoveService moves;

    public InvestmentMoveController(InvestmentMoveService moves) {
        this.moves = moves;
    }

    /** The investment's money in and out over a range, and how much it has grown. */
    @GetMapping("/api/assets/{id}/moves")
    MovesResponse list(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(required = false) String range) {
        return MovesResponse.of(moves.moves(caller.userId(), id, range));
    }

    /** Add money or Take money out: the account's row and the move, in one save. */
    @PostMapping("/api/assets/{id}/moves")
    @Idempotent
    ResponseEntity<MoveResponse> record(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody RecordMoveRequest body) {
        DeclinedBankRows.declare(body.bankRowsDeclined());
        MoveView recorded =
                moves.record(
                        caller.userId(),
                        id,
                        new NewMove(
                                body.kind(),
                                body.accountId(),
                                body.amount(),
                                body.date(),
                                body.note(),
                                body.bankMatchToken()));
        return ResponseEntity.created(URI.create("/api/assets/" + id + "/moves/" + recorded.id()))
                .body(MoveResponse.of(recorded));
    }

    /** Undo: a row it recorded goes with it; a row it only filed stays (ADR-0045). */
    @DeleteMapping("/api/assets/{id}/moves/{moveId}")
    ResponseEntity<Void> undo(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID moveId) {
        moves.undo(caller.userId(), id, moveId);
        return ResponseEntity.noContent().build();
    }

    /**
     * "This went to an investment" or "This came from an investment" on a ledger row. Idempotent:
     * filing it again to the same investment answers as the first time did.
     */
    @PutMapping("/api/transactions/{id}/investment-move")
    MoveResponse file(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody FileRowRequest body) {
        return MoveResponse.of(moves.file(caller.userId(), id, body.assetId()));
    }

    /** Take a row out of money moved; a row the move recorded goes with it. */
    @DeleteMapping("/api/transactions/{id}/investment-move")
    ResponseEntity<Void> unfile(TransportAuthentication caller, @PathVariable UUID id) {
        moves.unfile(caller.userId(), id);
        return ResponseEntity.noContent().build();
    }
}
