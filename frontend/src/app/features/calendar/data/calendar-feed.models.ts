/** A member's calendar link as the list shows it: never the token (ADR-0075). */
export interface CalendarFeed {
  id: string;
  createdAt: string;
  /** When a calendar app last read it; `null` until one has. Recorded at most hourly. */
  lastUsedAt: string | null;
  includeAmounts: boolean;
}

export interface CalendarFeeds {
  /** Whether the instance administrator has turned calendar links on. */
  available: boolean;
  /** The caller's own link, if any: at most one. */
  feeds: CalendarFeed[];
}

/** A link just made: the only response that ever carries it. */
export interface CreatedCalendarFeed {
  id: string;
  /** `/cal/<token>.ics`. A path: the client adds its own origin. */
  path: string;
  createdAt: string;
  includeAmounts: boolean;
}
