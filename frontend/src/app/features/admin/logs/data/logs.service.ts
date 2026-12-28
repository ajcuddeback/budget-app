import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import {
  LogEntryDetail,
  LogPage,
  LogSettings,
  SetLogLevelRequest,
  UpdateLogSettingsRequest,
} from './logs.models';

const BASE = '/api/admin/logs';

/** The page size the console asks for; the API's own default. */
export const LOG_PAGE_SIZE = 50;

export interface LogExport {
  file: Blob;
  /** `X-Log-Export-Truncated: true` — there were more than the 5,000 the file holds. */
  truncated: boolean;
}

/**
 * Admin → Logs' routes (docs/features/logs.md, "API"). The administrator's alone (ADR-0029): the
 * route guard is a courtesy and `403 not-instance-admin` is the control.
 *
 * The cookie and the CSRF header come from the interceptors, as for every other call — the export
 * is fetched through `HttpClient` as a blob for exactly that reason, never by pointing the browser
 * at the URL. It is a `POST` with no body (it writes the audit trail and takes the server's one
 * download pass, so CSRF has to cover it), and Angular's XSRF interceptor adds `X-XSRF-TOKEN` to a
 * relative `POST` on its own. Only the documented query parameters are ever put in a URL.
 */
@Injectable({ providedIn: 'root' })
export class LogsService {
  private readonly http = inject(HttpClient);

  list(params: Record<string, string>, page: number): Observable<LogPage> {
    return this.http.get<LogPage>(BASE, {
      params: { ...params, page: String(page), size: String(LOG_PAGE_SIZE) },
    });
  }

  entry(id: string): Observable<LogEntryDetail> {
    return this.http.get<LogEntryDetail>(`${BASE}/${encodeURIComponent(id)}`);
  }

  export(params: Record<string, string>, format: 'TEXT' | 'JSON'): Observable<LogExport> {
    return this.http
      .post(`${BASE}/export`, null, {
        params: { ...params, format },
        responseType: 'blob',
        observe: 'response',
      })
      .pipe(
        map((response) => ({
          file: response.body ?? new Blob([]),
          truncated: response.headers.get('X-Log-Export-Truncated') === 'true',
        })),
      );
  }

  settings(): Observable<LogSettings> {
    return this.http.get<LogSettings>(`${BASE}/settings`);
  }

  /** Retention. `version` is what the caller read; a stale one answers `409 stale-version`. */
  updateSettings(request: UpdateLogSettingsRequest): Observable<LogSettings> {
    return this.http.patch<LogSettings>(`${BASE}/settings`, request);
  }

  setLevel(area: string, request: SetLogLevelRequest): Observable<LogSettings> {
    return this.http.put<LogSettings>(`${BASE}/levels/${encodeURIComponent(area)}`, request);
  }
}
