package com.budgetowl.card.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.web.CardResponses.CardReminderResponse;
import com.budgetowl.card.web.CardResponses.CardRemindersResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the phone books its card reminders from (docs/features/money-flow.md, "Card reminders"). No
 * id in the path: the household is the caller's.
 */
@RestController
@RequestMapping("/api/card-reminders")
public class CardReminderController {

    private final CardService cards;

    public CardReminderController(CardService cards) {
        this.cards = cards;
    }

    /** Any member. */
    @GetMapping
    CardRemindersResponse reminders(TransportAuthentication caller) {
        return new CardRemindersResponse(
                cards.reminders(caller.userId()).stream().map(CardReminderResponse::of).toList());
    }
}
