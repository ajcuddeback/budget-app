package com.budgetowl.calendar.service;

import java.util.List;

/**
 * @param available whether the administrator has turned calendar links on, so a client can say why
 *     there is no button rather than offer one that fails
 * @param feeds the caller's own link, if any: at most one
 */
public record CalendarFeedsView(boolean available, List<CalendarFeedView> feeds) {}
