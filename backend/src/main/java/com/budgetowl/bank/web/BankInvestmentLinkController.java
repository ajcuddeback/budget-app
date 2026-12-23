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

/** A bank account tracked as an investment (#99, rule 32a): stop tracking it. Owner only. */
@RestController
@RequestMapping("/api/bank-investment-links")
public class BankInvestmentLinkController {

    private final BankLinkService links;

    public BankInvestmentLinkController(BankLinkService links) {
        this.links = links;
    }

    /** Its values and positions stay; the investment keeps the bank's last value. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlink(TransportAuthentication caller, @PathVariable UUID id) {
        links.unlinkInvestment(caller.userId(), id);
    }
}
