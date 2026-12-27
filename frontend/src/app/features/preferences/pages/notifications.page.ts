import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { NotificationSettingsComponent } from '../components/notification-settings.component';
import {
  NotificationSettings,
  SetDestinationRequest,
  TestResult,
  UpdateNotificationSettingsRequest,
} from '../data/notifications.models';
import { NotificationsService } from '../data/notifications.service';

/** Where your own reminders go, and which ones you get. Reached from Preferences. */
@Component({
  selector: 'app-notifications-page',
  imports: [RouterLink, TranslatePipe, NoHouseholdComponent, NotificationSettingsComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './notifications.page.html',
})
export class NotificationsPage implements OnInit {
  private readonly api = inject(NotificationsService);
  protected readonly auth = inject(AuthService);

  /** Null until read, and left null by a server that has no notifications yet. */
  protected readonly notifications = signal<NotificationSettings | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);
  protected readonly testResult = signal<TestResult | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      this.notifications.set(await firstValueFrom(this.api.settings()));
    } catch {
      // An older server, or no household: the card is simply not shown.
    }
  }

  protected saveDestination(request: SetDestinationRequest): Promise<void> {
    return this.save(this.api.setDestination(request), 'notifications.savedDestination');
  }

  protected removeDestination(): Promise<void> {
    return this.save(this.api.removeDestination(), 'notifications.removed');
  }

  protected saveAlerts(request: UpdateNotificationSettingsRequest): Promise<void> {
    return this.save(this.api.update(request), 'notifications.savedAlerts');
  }

  protected async sendTest(): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.testResult.set(null);
    try {
      this.testResult.set(await firstValueFrom(this.api.test()));
      this.notifications.set(await firstValueFrom(this.api.settings()));
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  private async save(call: Observable<NotificationSettings>, notice: MessageKey): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.testResult.set(null);
    try {
      this.notifications.set(await firstValueFrom(call));
      this.notice.set(notice);
    } catch (thrown) {
      this.error.set(asApiError(thrown));
      try {
        this.notifications.set(await firstValueFrom(this.api.settings()));
      } catch {
        // The alert already says the save failed.
      }
    } finally {
      this.busy.set(false);
    }
  }
}
