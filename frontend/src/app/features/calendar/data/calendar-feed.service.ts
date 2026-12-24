import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { CalendarFeeds, CreatedCalendarFeed } from './calendar-feed.models';

/** The caller's own private calendar link (ADR-0075). Any role may use these, a viewer included. */
@Injectable({ providedIn: 'root' })
export class CalendarFeedService {
  private readonly http = inject(HttpClient);

  list(): Observable<CalendarFeeds> {
    return this.http.get<CalendarFeeds>('/api/calendar-feeds');
  }

  /** Makes a new link, replacing any the caller had: the old one stops working at once. */
  create(includeAmounts: boolean): Observable<CreatedCalendarFeed> {
    return this.http.post<CreatedCalendarFeed>('/api/calendar-feeds', { includeAmounts });
  }

  delete(id: string): Observable<void> {
    return this.http.delete<void>(`/api/calendar-feeds/${encodeURIComponent(id)}`);
  }

  /** The link to paste into a calendar app: the server's path on this browser's own origin. */
  static linkFor(path: string, origin: string = window.location.origin): string {
    return origin + path;
  }
}
