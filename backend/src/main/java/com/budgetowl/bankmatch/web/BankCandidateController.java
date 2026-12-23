package com.budgetowl.bankmatch.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bankmatch.web.BankCandidateDtos.BankCandidatesRequest;
import com.budgetowl.bankmatch.web.BankCandidateDtos.BankCandidatesResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The bank rows an action could use (rule 30). Writes nothing; a {@code POST} so no amount sits in
 * a URL. {@code OWNER} or {@code MEMBER}, enforced in the service.
 */
@RestController
@RequestMapping("/api/bank-candidates")
public class BankCandidateController {

    private final BankRows bankRows;

    public BankCandidateController(BankRows bankRows) {
        this.bankRows = bankRows;
    }

    @PostMapping
    BankCandidatesResponse candidates(
            TransportAuthentication caller, @Valid @RequestBody BankCandidatesRequest body) {
        return BankCandidatesResponse.of(
                bankRows.candidates(
                        caller.userId(),
                        body.legs().stream()
                                .map(
                                        leg ->
                                                new BankRows.Leg(
                                                        leg.accountId(), leg.amount(), leg.date()))
                                .toList()));
    }
}
