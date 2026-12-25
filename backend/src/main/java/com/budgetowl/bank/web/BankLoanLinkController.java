package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.service.BankLinkService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A bank loan tracked as a debt (#165, rule 32b): stop tracking it. Owner only. */
@RestController
@RequestMapping("/api/bank-loan-links")
public class BankLoanLinkController {

    private final BankLinkService links;

    public BankLoanLinkController(BankLinkService links) {
        this.links = links;
    }

    /** The debt and every balance recorded for it stay; the household keeps it from then on. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlink(TransportAuthentication caller, @PathVariable UUID id) {
        links.unlinkLoan(caller.userId(), id);
    }
}
