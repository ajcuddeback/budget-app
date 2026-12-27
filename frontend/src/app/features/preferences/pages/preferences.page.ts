import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { OwnPreferences } from '../../household/data/household.models';
import { HouseholdService } from '../../household/data/household.service';
import { NotificationSettingsComponent } from '../components/notification-settings.component';
import { CalendarLinkCardComponent } from '../../calendar/components/calendar-link-card.component';
import { PreferencesFormComponent } from '../components/preferences-form.component';
import {
  NotificationSettings,
  SetDestinationRequest,
  TestResult,
  UpdateNotificationSettingsRequest,
} from '../data/notifications.models';
import { NotificationsService } from '../data/notifications.service';

@Component({
  selector: 'app-preferences-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    PreferencesFormComponent,
    NotificationSettingsComponent,
    CalendarLinkCardComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './preferences.page.html',
})
export class PreferencesPage implements OnInit {
  private readonly households = inject(HouseholdService);
  private readonly notificationsApi = inject(NotificationsService);
  protected readonly auth = inject(AuthService);

  protected readonly saving = signal(false);
  protected readonly saved = signal(false);
  protected readonly error = signal<ApiError | null>(null);

  /** Null until read, and left null by a server that has no notifications yet. */
  protected readonly notifications = signal<NotificationSettings | null>(null);
  protected readonly notifyBusy = signal(false);
  protected readonly notifyError = signal<ApiError | null>(null);
  protected readonly notifyNotice = signal<MessageKey | null>(null);
  protected readonly testResult = signal<TestResult | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      this.notifications.set(await firstValueFrom(this.notificationsApi.settings()));
    } catch {
      // An older server, or no household: the section is simply not shown.
    }
  }

  protected async save(preferences: OwnPreferences): Promise<void> {
    this.saving.set(true);
    this.saved.set(false);
    this.error.set(null);
    try {
      await firstValueFrom(this.households.updateOwnPreferences(preferences));
      // The profile carries the preference, and re-reading it applies the language straight away.
      await this.auth.refresh();
      this.saved.set(true);
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.saving.set(false);
    }
  }

  protected saveDestination(request: SetDestinationRequest): Promise<void> {
    return this.notify(
      this.notificationsApi.setDestination(request),
      'notifications.savedDestination',
    );
  }

  protected removeDestination(): Promise<void> {
    return this.notify(this.notificationsApi.removeDestination(), 'notifications.removed');
  }

  protected saveAlerts(request: UpdateNotificationSettingsRequest): Promise<void> {
    return this.notify(this.notificationsApi.update(request), 'notifications.savedAlerts');
  }

  protected async sendTest(): Promise<void> {
    if (this.notifyBusy()) {
      return;
    }
    this.notifyBusy.set(true);
    this.notifyError.set(null);
    this.notifyNotice.set(null);
    this.testResult.set(null);
    try {
      this.testResult.set(await firstValueFrom(this.notificationsApi.test()));
      this.notifications.set(await firstValueFrom(this.notificationsApi.settings()));
    } catch (thrown) {
      this.notifyError.set(asApiError(thrown));
    } finally {
      this.notifyBusy.set(false);
    }
  }

  private async notify(call: Observable<NotificationSettings>, notice: MessageKey): Promise<void> {
    if (this.notifyBusy()) {
      return;
    }
    this.notifyBusy.set(true);
    this.notifyError.set(null);
    this.notifyNotice.set(null);
    this.testResult.set(null);
    try {
      this.notifications.set(await firstValueFrom(call));
      this.notifyNotice.set(notice);
    } catch (thrown) {
      this.notifyError.set(asApiError(thrown));
      try {
        this.notifications.set(await firstValueFrom(this.notificationsApi.settings()));
      } catch {
        // The alert already says the save failed.
      }
    } finally {
      this.notifyBusy.set(false);
    }
  }
}
