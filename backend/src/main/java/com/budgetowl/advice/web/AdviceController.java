package com.budgetowl.advice.web;

import com.budgetowl.advice.service.AdviceService;
import com.budgetowl.advice.web.AdviceResponses.AdviceResponse;
import com.budgetowl.auth.service.TransportAuthentication;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.YearMonth;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Over by, named by account, and the rule-based tips (docs/features/money-flow.md, "Over by",
 * "Tips"; #30, #31).
 *
 * <p>Thin, as every controller here: the household and the role are the service's to resolve, and
 * nothing in a body names a household or a user. <b>Nothing here moves money</b>; dismissing a tip
 * writes only that it was dismissed.
 */
@RestController
public class AdviceController {

    /** A tip key as the server builds one; anything else is a {@code 400} before the service. */
    static final String TIP_KEY = "^[a-z-]{1,32}:[0-9a-f:-]{7,80}$";

    private final AdviceService advice;

    public AdviceController(AdviceService advice) {
        this.advice = advice;
    }

    /**
     * Any member, a {@code VIEWER} included.
     *
     * @param period the month, as {@code 2026-12}. Bound as a {@code YearMonth}, so a malformed one
     *     is a {@code 400} before anything here runs
     */
    @GetMapping("/api/periods/{period}/advice")
    AdviceResponse advice(TransportAuthentication caller, @PathVariable YearMonth period) {
        return AdviceResponse.of(advice.advise(caller.userId(), period));
    }

    /**
     * Hides a tip for the whole household. {@code OWNER} or {@code MEMBER}, enforced in the
     * service; a key that is not a tip offered now is a {@code 404}.
     */
    @PostMapping("/api/tips/dismissals")
    ResponseEntity<Void> dismiss(
            TransportAuthentication caller, @Valid @RequestBody DismissTipRequest body) {
        advice.dismiss(caller.userId(), body.key());
        return ResponseEntity.noContent().build();
    }

    /**
     * @param key the {@code key} of a tip from {@code GET /api/periods/{period}/advice}
     */
    record DismissTipRequest(@NotBlank @Pattern(regexp = TIP_KEY) String key) {

        @Override
        public String toString() {
            return "DismissTipRequest[redacted]";
        }
    }
}
