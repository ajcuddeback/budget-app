package com.budgetowl.calendar.web;

import com.budgetowl.calendar.service.CalendarFeedService;
import com.budgetowl.common.web.ClientAddress;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * {@code GET /cal/{token}.ics}, the seventh public route and the only one whose caller is never
 * authenticated: a calendar app can send neither cookie nor header (ADR-0075). Every refusal is the
 * {@code 404} of a missing route, so nothing says whether the feature is on or a token worked.
 */
@RestController
public class CalendarFeedRouteController {

    static final MediaType TEXT_CALENDAR = MediaType.parseMediaType("text/calendar;charset=utf-8");

    private final CalendarFeedService feeds;

    public CalendarFeedRouteController(CalendarFeedService feeds) {
        this.feeds = feeds;
    }

    @GetMapping("/cal/{file}")
    ResponseEntity<String> feed(@PathVariable String file, HttpServletRequest request)
            throws NoResourceFoundException {
        String calendar =
                feeds.render(file, ClientAddress.of(request))
                        .orElseThrow(
                                () ->
                                        // The path given is the pattern, never the request URI:
                                        // nothing that carries the token is handed to anything.
                                        new NoResourceFoundException(
                                                HttpMethod.GET, "/cal/{file}", "/cal/{file}"));
        return ResponseEntity.ok()
                .contentType(TEXT_CALENDAR)
                .header(HttpHeaders.CACHE_CONTROL, "no-store, private")
                .header("Referrer-Policy", "no-referrer")
                .body(calendar);
    }
}
