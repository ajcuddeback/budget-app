import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  NotificationSettings,
  SetDestinationRequest,
  TestResult,
  UpdateNotificationSettingsRequest,
} from './notifications.models';

const BASE = '/api/notification-settings';

/**
 * The caller's own notification settings (`NotificationSettingsController`). No id anywhere: the
 * server acts on the signed-in member's row and nobody else's.
 *
 * The destination's URL, topic and token go out in a body and never come back.
 */
@Injectable({ providedIn: 'root' })
export class NotificationsService {
  private readonly http = inject(HttpClient);

  settings(): Observable<NotificationSettings> {
    return this.http.get<NotificationSettings>(BASE);
  }

  update(request: UpdateNotificationSettingsRequest): Observable<NotificationSettings> {
    return this.http.patch<NotificationSettings>(BASE, request);
  }

  setDestination(request: SetDestinationRequest): Observable<NotificationSettings> {
    return this.http.put<NotificationSettings>(`${BASE}/destination`, request);
  }

  removeDestination(): Observable<NotificationSettings> {
    return this.http.delete<NotificationSettings>(`${BASE}/destination`);
  }

  test(): Observable<TestResult> {
    return this.http.post<TestResult>(`${BASE}/test`, {});
  }
}
