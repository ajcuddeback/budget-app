import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AdminAccountList,
  InstanceInfo,
  InstanceSettings,
  UpdateSettingsRequest,
} from './admin.models';
import { SystemHealth } from './health.models';

const BASE = '/api/admin';

/**
 * The administrator-only routes (`AdminController`).
 *
 * Nothing is scoped by a household here: this is the instance, not its money. The caller is the
 * session, and the server refuses everybody but the one administrator (ADR-0029) — hiding the
 * screen is a courtesy, the `403 not-instance-admin` is the control.
 *
 * **The client secret goes out in a body and never comes back.** Never in a URL, a query parameter
 * or a `GET`: those land in browser history, a proxy log and a referrer header.
 */
@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly http = inject(HttpClient);

  instance(): Observable<InstanceInfo> {
    return this.http.get<InstanceInfo>(`${BASE}/instance`);
  }

  settings(): Observable<InstanceSettings> {
    return this.http.get<InstanceSettings>(`${BASE}/settings`);
  }

  /** A partial change. `version` is what the caller read; a stale one answers `409`. */
  updateSettings(request: UpdateSettingsRequest): Observable<InstanceSettings> {
    return this.http.patch<InstanceSettings>(`${BASE}/settings`, request);
  }

  /** The zone names `timeZone` accepts. */
  timeZones(): Observable<{ content: string[] }> {
    return this.http.get<{ content: string[] }>(`${BASE}/time-zones`);
  }

  /** System health (ADR-0070). Read-only, and it takes no parameters: there is nothing to steer. */
  health(): Observable<SystemHealth> {
    return this.http.get<SystemHealth>(`${BASE}/health`);
  }

  accounts(): Observable<AdminAccountList> {
    return this.http.get<AdminAccountList>(`${BASE}/users`);
  }
}
