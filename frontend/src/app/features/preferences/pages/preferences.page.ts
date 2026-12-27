import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ThemeService } from '../../../core/theme.service';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { DevicesService } from '../../devices/data/devices.service';
import { OwnPreferences } from '../../household/data/household.models';
import { HouseholdService } from '../../household/data/household.service';
import { ReleaseNotesService } from '../../whats-new/data/release-notes.service';
import { PasswordFormComponent } from '../components/password-form.component';
import { PreferencesFormComponent } from '../components/preferences-form.component';
import { ChangePasswordRequest, PasswordService } from '../data/password.service';

/**
 * Settings → Preferences: what this person sees and how they sign in. Just theirs; others in the
 * household choose their own. Notifications and the calendar feed have their own pages.
 */
@Component({
  selector: 'app-preferences-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    IconComponent,
    NoHouseholdComponent,
    PasswordFormComponent,
    PreferencesFormComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './preferences.page.html',
})
export class PreferencesPage {
  private readonly households = inject(HouseholdService);
  private readonly passwords = inject(PasswordService);
  private readonly devicesApi = inject(DevicesService);
  private readonly releaseNotes = inject(ReleaseNotesService);
  private readonly passwordForm = viewChild(PasswordFormComponent);
  protected readonly auth = inject(AuthService);
  protected readonly theme = inject(ThemeService);

  protected readonly saving = signal(false);
  protected readonly saved = signal(false);
  protected readonly error = signal<ApiError | null>(null);

  protected readonly changingPassword = signal(false);
  protected readonly passwordBusy = signal(false);
  protected readonly passwordError = signal<ApiError | null>(null);

  private readonly devices = rxResource({ stream: () => this.devicesApi.list() });
  private readonly releases = rxResource({ stream: () => this.releaseNotes.list() });

  /** "This browser and 2 more". Left out when the list cannot be read. */
  protected readonly devicesSummary = computed<{ key: MessageKey; count: number } | null>(() => {
    if (!this.devices.hasValue()) {
      return null;
    }
    const others = this.devices.value().filter((device) => !device.current).length;
    if (others === 0) {
      return { key: 'preferences.devicesOnlyThis', count: 0 };
    }
    return {
      key: others === 1 ? 'preferences.devicesSummary.one' : 'preferences.devicesSummary.many',
      count: others,
    };
  });

  /** The server's version, as its newest release note names it. */
  protected readonly version = computed(() =>
    this.releases.hasValue() ? (this.releases.value()[0]?.version ?? null) : null,
  );

  /** A choice made while a save was still going: sent once that save is done, the latest only. */
  private queued: OwnPreferences | null = null;

  protected async save(preferences: OwnPreferences): Promise<void> {
    if (this.saving()) {
      this.queued = preferences;
      return;
    }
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
    const next = this.queued;
    this.queued = null;
    if (next) {
      await this.save(next);
    }
  }

  protected async changePassword(request: ChangePasswordRequest): Promise<void> {
    this.passwordBusy.set(true);
    this.passwordError.set(null);
    try {
      await firstValueFrom(this.passwords.change(request));
    } catch (thrown) {
      this.passwordError.set(asApiError(thrown));
      this.passwordForm()?.clearPasswords();
      this.passwordBusy.set(false);
      return;
    }
    // The server has signed this person out everywhere, this browser included.
    await this.auth.passwordChanged();
  }

  protected closePassword(): void {
    this.changingPassword.set(false);
    this.passwordError.set(null);
  }

  protected signOut(): void {
    void this.auth.logout();
  }
}
