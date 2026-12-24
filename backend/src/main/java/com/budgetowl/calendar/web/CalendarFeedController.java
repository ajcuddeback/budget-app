package com.budgetowl.calendar.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.calendar.service.CalendarFeedService;
import com.budgetowl.calendar.service.CalendarFeedView;
import com.budgetowl.calendar.service.CalendarFeedsView;
import com.budgetowl.calendar.service.IssuedCalendarFeed;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A member's own calendar link (ADR-0075). Authenticated like every other route; a {@code VIEWER}
 * may use all three, because the link is read-only.
 */
@RestController
@RequestMapping("/api/calendar-feeds")
public class CalendarFeedController {

    private final CalendarFeedService feeds;

    public CalendarFeedController(CalendarFeedService feeds) {
        this.feeds = feeds;
    }

    @GetMapping
    FeedsResponse list(TransportAuthentication caller) {
        return FeedsResponse.of(feeds.overview(caller.userId()));
    }

    /** The only response that ever carries the link. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CreatedResponse create(
            TransportAuthentication caller,
            @Valid @RequestBody(required = false) CreateRequest body) {
        boolean includeAmounts =
                body != null && body.includeAmounts() != null && body.includeAmounts();
        return CreatedResponse.of(feeds.create(caller.userId(), includeAmounts));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        feeds.delete(caller.userId(), id);
    }

    /**
     * @param includeAmounts optional; absent or false leaves amounts out of the titles
     */
    public record CreateRequest(Boolean includeAmounts) {}

    public record FeedResponse(
            UUID id, Instant createdAt, Instant lastUsedAt, boolean includeAmounts) {

        static FeedResponse of(CalendarFeedView view) {
            return new FeedResponse(
                    view.id(), view.createdAt(), view.lastUsedAt(), view.includeAmounts());
        }
    }

    public record FeedsResponse(boolean available, List<FeedResponse> feeds) {

        static FeedsResponse of(CalendarFeedsView view) {
            return new FeedsResponse(
                    view.available(), view.feeds().stream().map(FeedResponse::of).toList());
        }
    }

    /**
     * @param path {@code /cal/<token>.ics}; the client joins it to its own origin
     */
    public record CreatedResponse(UUID id, String path, Instant createdAt, boolean includeAmounts) {

        static CreatedResponse of(IssuedCalendarFeed issued) {
            return new CreatedResponse(
                    issued.id(), issued.secretPath(), issued.createdAt(), issued.includeAmounts());
        }

        /** Redacted: the path is the credential. */
        @Override
        public String toString() {
            return "CreatedResponse[id=" + id + "]";
        }
    }
}
