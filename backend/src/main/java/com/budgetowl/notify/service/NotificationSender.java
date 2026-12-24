package com.budgetowl.notify.service;

import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.UnsealException;
import com.budgetowl.notify.domain.DeliveryFailure;
import com.budgetowl.notify.domain.DestinationKind;
import com.budgetowl.notify.domain.NotificationSettings;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.apache.hc.core5.http.ContentType;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Opens a member's destination and sends one message to it (rule 18). Never inside a transaction:
 * the caller has committed its claim first (java-style.md, ADR-0074 decision 6).
 *
 * <ul>
 *   <li>ntfy: the text as the body, {@code Title: Budget Owl}, and the token as {@code
 *       Authorization: Bearer} if one is saved. Nothing else.
 *   <li>Webhook: {@code {"source","event","title","message","count","sentAt"}}. No ids.
 * </ul>
 */
@Service
public class NotificationSender {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SecretSealer sealer;
    private final NotificationHttpClient client;
    private final Clock clock;

    public NotificationSender(SecretSealer sealer, NotificationHttpClient client, Clock clock) {
        this.sealer = sealer;
        this.client = client;
        this.clock = clock;
    }

    /**
     * @param settings read in a transaction that has ended; only its sealed values and kind are
     *     used
     * @param lanAllowed the administrator's home network switch, as it is now
     */
    public NotificationHttpClient.Outcome send(
            NotificationSettings settings, NotificationMessage message, boolean lanAllowed) {
        Optional<DestinationKind> kind = settings.kind();
        Optional<SealedSecret> sealedTarget = settings.sealedTarget();
        if (kind.isEmpty() || sealedTarget.isEmpty()) {
            return NotificationHttpClient.Outcome.failed(DeliveryFailure.ADDRESS_REFUSED);
        }
        Secret url;
        Optional<Secret> token;
        try {
            url = sealer.unseal(sealedTarget.get(), settings.targetBinding());
            Optional<SealedSecret> sealedToken = settings.sealedToken();
            token =
                    sealedToken.isEmpty()
                            ? Optional.empty()
                            : Optional.of(
                                    sealer.unseal(sealedToken.get(), settings.tokenBinding()));
        } catch (UnsealException unreadable) {
            return NotificationHttpClient.Outcome.failed(DeliveryFailure.KEY_UNAVAILABLE);
        }
        Optional<NotificationTarget> target =
                NotificationUrlPolicy.stored(url.reveal(), lanAllowed);
        if (target.isEmpty()) {
            // Saved under a home network switch that has since been turned off, say.
            return NotificationHttpClient.Outcome.failed(DeliveryFailure.ADDRESS_REFUSED);
        }
        NotificationHttpClient.Request request =
                switch (kind.get()) {
                    case NTFY -> ntfy(target.get(), token, message);
                    case WEBHOOK -> webhook(target.get(), message);
                };
        return client.send(request, lanAllowed);
    }

    private static NotificationHttpClient.Request ntfy(
            NotificationTarget target, Optional<Secret> token, NotificationMessage message) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Title", NotificationMessage.TITLE);
        token.ifPresent(value -> headers.put("Authorization", "Bearer " + value.reveal()));
        return new NotificationHttpClient.Request(
                target,
                ContentType.create("text/plain", StandardCharsets.UTF_8),
                message.text().getBytes(StandardCharsets.UTF_8),
                headers);
    }

    private NotificationHttpClient.Request webhook(
            NotificationTarget target, NotificationMessage message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "budget-owl");
        body.put("event", message.event().name());
        body.put("title", NotificationMessage.TITLE);
        body.put("message", message.text());
        body.put("count", message.count());
        body.put("sentAt", clock.instant().toString());
        return new NotificationHttpClient.Request(
                target, ContentType.APPLICATION_JSON, JSON.writeValueAsBytes(body), Map.of());
    }
}
