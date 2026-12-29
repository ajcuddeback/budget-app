import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom, forkJoin } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { AdminTilesComponent, HealthRead } from '../components/admin-tiles.component';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { AdminAccountListComponent } from '../components/account-list.component';
import { InstanceFactsComponent } from '../components/instance-facts.component';
import { MetalPricesSwitchComponent } from '../components/metal-prices-switch.component';
import { HousePriceIndexSwitchComponent } from '../components/house-price-index-switch.component';
import { SecurityPricesSwitchComponent } from '../components/security-prices-switch.component';
import {
  NotificationsSwitchChange,
  NotificationsSwitchComponent,
} from '../components/notifications-switch.component';
import { VinLookupSwitchComponent } from '../components/vin-lookup-switch.component';
import { CalendarFeedsSwitchComponent } from '../components/calendar-feeds-switch.component';
import { BankConnectionsSwitchComponent } from '../components/bank-connections-switch.component';
import { TimeZonePickerComponent } from '../components/time-zone-picker.component';
import { SigningInFormComponent } from '../components/signing-in-form.component';
import { AdminAccount, InstanceInfo, InstanceSettings } from '../data/admin.models';
import { AdminService } from '../data/admin.service';
import { optionalFeaturesOn } from '../data/optional-features';
import { IconComponent } from '../../../shared/components/icon.component';
import {
  SettingsField,
  SigningInFormValue,
  buildSettingsPatch,
  differingSettings,
  settingsPatchIsEmpty,
} from '../data/settings-patch';

/** Field names for the conflict notice. Names only — one of these fields is a secret. */
const FIELD_LABEL_KEY: Readonly<Record<SettingsField, MessageKey>> = {
  registrationOpen: 'admin.field.registrationOpen',
  passwordLoginEnabled: 'admin.field.passwordLoginEnabled',
  oidcEnabled: 'admin.field.oidcEnabled',
  oidcIssuerUri: 'admin.field.oidcIssuerUri',
  oidcClientId: 'admin.field.oidcClientId',
  oidcClientSecretSet: 'admin.field.oidcClientSecret',
  oidcProvisioningEnabled: 'admin.field.oidcProvisioningEnabled',
};

/**
 * The operator's screen: the instance, how people sign in, and who can.
 *
 * Smart — it fetches, coordinates and holds the state; the three components it renders take inputs
 * and emit outputs. Administrator-only, and that is the server's decision: the masthead hides the
 * link and a guard refuses the route, but `403 not-instance-admin` is what actually holds
 * (ADR-0029).
 *
 * Two behaviours are worth knowing before changing anything here:
 *
 * - **A `409 stale-version` re-reads the server's copy without touching the form.** The person
 *   keeps what they typed, is told which settings somebody else changed, and chooses. Nothing is
 *   written until they do, and "save mine anyway" sends the diff against the *refreshed* copy —
 *   never against the one that lost the race, which would silently undo the other change.
 * - **Turning the provider off is confirmed first**, because the server also switches password
 *   login back on. That is the right behaviour and a surprise if nobody said so.
 */
@Component({
  selector: 'app-admin-page',
  imports: [
    RouterLink,
    TranslatePipe,
    AdminTilesComponent,
    ErrorAlertComponent,
    ConfirmDialogComponent,
    InstanceFactsComponent,
    MetalPricesSwitchComponent,
    SecurityPricesSwitchComponent,
    NotificationsSwitchComponent,
    HousePriceIndexSwitchComponent,
    VinLookupSwitchComponent,
    CalendarFeedsSwitchComponent,
    BankConnectionsSwitchComponent,
    TimeZonePickerComponent,
    SigningInFormComponent,
    AdminAccountListComponent,
    IconComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './admin.page.html',
  styleUrl: './admin.page.css',
})
export class AdminPage {
  private readonly service = inject(AdminService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);

  protected readonly instance = signal<InstanceInfo | null>(null);
  /** The server's copy: what the facts are read from, and what a change is diffed against. */
  protected readonly settings = signal<InstanceSettings | null>(null);
  protected readonly accounts = signal<readonly AdminAccount[]>([]);

  protected readonly myUserId = computed(() => this.auth.user()?.id ?? '');

  /**
   * Optional features start folded (the owner's decision, 2026-12-27): seven rows of switches are
   * a lot to read past on the way to sign-ups and people, and most visits change none of them.
   * The folded heading still says how many are on. Hidden, not removed, so a switch keeps its
   * state across a fold.
   */
  protected readonly featuresOpen = signal(false);
  protected readonly featuresOn = computed(() => {
    const current = this.settings();
    return current ? optionalFeaturesOn(current) : 0;
  });
  protected readonly featuresSummaryKey = computed<MessageKey>(() =>
    this.featuresOn() === 0 ? 'admin.features.allOff' : 'admin.features.onCount',
  );

  /** Read apart from the console, so a slow or failed health check never holds the page up. */
  protected readonly healthRead = signal<HealthRead>({ state: 'loading' });

  /**
   * Bumped when the form should be filled from {@link settings} again. Deliberately not every
   * time `settings` changes: a conflict re-reads the server's copy, and that must not discard
   * what somebody typed.
   */
  protected readonly formRevision = signal(0);

  /** Bumped to re-tick the provider switch after a cancelled confirmation. See {@link cancelOidcOff}. */
  protected readonly oidcRestore = signal(0);

  protected readonly saving = signal(false);
  protected readonly savedKey = signal<MessageKey | null>(null);
  protected readonly saveError = signal<ApiError | null>(null);

  /** Which settings somebody else changed, by name, while this page was open. */
  protected readonly conflict = signal<readonly MessageKey[] | null>(null);
  protected readonly inConflict = computed(() => this.conflict() !== null);

  /** Held back for the confirmation: turning the provider off brings password login with it. */
  protected readonly pendingOidcOff = signal<SigningInFormValue | null>(null);
  protected readonly oidcOffText = computed(() => ({
    heading: this.i18n.t('admin.oidcOffHeading'),
    message: this.i18n.t('admin.oidcOffMessage'),
    action: this.i18n.t('admin.oidcOffConfirm'),
  }));

  protected readonly indexSaving = signal(false);
  protected readonly indexError = signal<ApiError | null>(null);
  protected readonly indexSavedOn = signal<boolean | null>(null);
  /** When the house price index was last stored, as the console says a date. */
  protected readonly indexLoadedAt = computed(() => {
    const loaded = this.settings()?.housePriceIndexLoadedAt;
    return loaded ? this.i18n.formatDate(loaded) : null;
  });
  protected readonly metalSaving = signal(false);
  protected readonly metalError = signal<ApiError | null>(null);
  protected readonly metalSavedOn = signal<boolean | null>(null);
  protected readonly securitySaving = signal(false);
  protected readonly securityError = signal<ApiError | null>(null);
  protected readonly securitySavedOn = signal<boolean | null>(null);
  protected readonly notificationsSaving = signal(false);
  protected readonly notificationsError = signal<ApiError | null>(null);
  protected readonly notificationsSaved = signal(false);
  protected readonly vinSaving = signal(false);
  protected readonly vinError = signal<ApiError | null>(null);
  protected readonly vinSavedOn = signal<boolean | null>(null);
  protected readonly calendarSaving = signal(false);
  protected readonly calendarError = signal<ApiError | null>(null);
  protected readonly calendarSavedOn = signal<boolean | null>(null);
  protected readonly bankSaving = signal(false);
  protected readonly bankError = signal<ApiError | null>(null);
  protected readonly bankSavedOn = signal<boolean | null>(null);

  protected readonly zoneNames = signal<readonly string[]>([]);
  protected readonly zoneSaving = signal(false);
  protected readonly zoneError = signal<ApiError | null>(null);
  protected readonly zoneSaved = signal(false);
  protected readonly zoneFromDevice = signal(false);

  /** The last thing submitted, so "save mine anyway" can send it against the refreshed copy. */
  private submittedForm: SigningInFormValue | null = null;

  constructor() {
    void this.load();
    void this.loadHealth();
  }

  private async loadHealth(): Promise<void> {
    try {
      this.healthRead.set({ state: 'ready', health: await firstValueFrom(this.service.health()) });
    } catch {
      this.healthRead.set({ state: 'failed' });
    }
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    try {
      const [instance, settings, accounts] = await firstValueFrom(
        forkJoin([this.service.instance(), this.service.settings(), this.service.accounts()]),
      );
      this.instance.set(instance);
      this.settings.set(settings);
      this.accounts.set(accounts.content);
      this.formRevision.update((revision) => revision + 1);
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
      return;
    } finally {
      this.loading.set(false);
    }
    await this.loadZoneNames();
    await this.adoptDeviceZone();
  }

  /** From the server, so web and phone offer the same names. A failed read leaves the held one. */
  private async loadZoneNames(): Promise<void> {
    if (this.settings()?.timeZone === undefined) {
      return;
    }
    try {
      this.zoneNames.set((await firstValueFrom(this.service.timeZones())).content);
    } catch {
      this.zoneNames.set([]);
    }
  }

  /**
   * Once, and only while no zone has ever been chosen (`null`; an explicit UTC is a choice): the
   * administrator's own device says where the household is. Only reached by the administrator —
   * everybody else is refused the reads above. A failed save is not retried; the picker is there.
   */
  private async adoptDeviceZone(): Promise<void> {
    const deviceZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    if (this.settings()?.timeZone === null && deviceZone) {
      await this.setTimeZone(deviceZone, true);
    }
  }

  /** The form's submit. Turning the provider off is confirmed; everything else is saved. */
  protected submit(form: SigningInFormValue): void {
    const current = this.settings();
    if (!current) {
      return;
    }
    if (current.oidcEnabled && !form.oidcEnabled) {
      this.pendingOidcOff.set(form);
      return;
    }
    void this.save(form);
  }

  protected confirmOidcOff(): void {
    const form = this.pendingOidcOff();
    this.pendingOidcOff.set(null);
    if (form) {
      void this.save(form);
    }
  }

  protected cancelOidcOff(): void {
    this.pendingOidcOff.set(null);
    // Put the provider switch back. Nothing was sent, so the server still has the provider on,
    // and a form that goes on claiming otherwise is a screen describing a state that does not
    // exist. Only that one control moves — everything else the person typed stays.
    this.oidcRestore.update((revision) => revision + 1);
  }

  /** "Take the latest": discard what was typed and fill the form from the server's copy. */
  protected useLatest(): void {
    this.conflict.set(null);
    this.submittedForm = null;
    this.formRevision.update((revision) => revision + 1);
  }

  /**
   * "Save mine anyway": the same choices, now against the copy the person has been shown.
   *
   * Through {@link submit} rather than straight to the save, so a conflict cannot become the one
   * route that turns the provider off without the confirmation.
   */
  protected keepMine(): void {
    const form = this.submittedForm;
    this.conflict.set(null);
    if (form) {
      this.submit(form);
    }
  }

  private async save(form: SigningInFormValue): Promise<void> {
    const current = this.settings();
    if (!current) {
      return;
    }
    this.submittedForm = form;
    this.savedKey.set(null);
    this.saveError.set(null);

    const patch = buildSettingsPatch(current, form);
    if (settingsPatchIsEmpty(patch)) {
      // Nothing to send. Said plainly rather than reported as a save that did something.
      this.savedKey.set('admin.nothingChanged');
      return;
    }

    this.saving.set(true);
    try {
      const saved = await firstValueFrom(this.service.updateSettings(patch));
      this.settings.set(saved);
      this.conflict.set(null);
      this.submittedForm = null;
      this.formRevision.update((revision) => revision + 1);
      this.savedKey.set('admin.saved');
      // The accounts block does not change, but the instance block's count can: opening
      // registration is the one setting here that lets the number move on its own.
      void this.refreshInstance();
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 409 && error.code === 'stale-version') {
        await this.explainConflict(current);
      } else if (error.status === 409 && error.code === 'password-login-locked') {
        // The rule was met between the page loading and the click — the provider was turned off
        // in another tab, or an owner's proof was cleared. Say so, and show what is now true.
        this.saveError.set(error);
        await this.reread();
      } else {
        this.saveError.set(error);
      }
    } finally {
      this.saving.set(false);
    }
  }

  /**
   * Somebody else saved first. Re-read, name the settings that moved, and stop: the next move is
   * the administrator's. The form keeps what they typed, and nothing has been written.
   */
  private async explainConflict(opened: InstanceSettings): Promise<void> {
    try {
      const latest = await firstValueFrom(this.service.settings());
      this.settings.set(latest);
      this.conflict.set(differingSettings(opened, latest).map((field) => FIELD_LABEL_KEY[field]));
    } catch (thrown) {
      // The re-read failed too. Say that rather than inventing a list of what changed.
      this.saveError.set(asApiError(thrown));
    }
  }

  /** Back to the server's truth, form included. */
  private async reread(): Promise<void> {
    try {
      this.settings.set(await firstValueFrom(this.service.settings()));
      this.conflict.set(null);
      this.submittedForm = null;
      this.formRevision.update((revision) => revision + 1);
    } catch {
      // The alert already explains the failure the person was told about; a second one would not
      // add anything they can act on.
    }
  }

  /**
   * Live metal prices on or off. Its own save, so it never sends half a signing-in form. A
   * `409 stale-version` re-reads the copy and asks again rather than overwriting somebody else's
   * change; the signing-in form keeps what was typed either way.
   */
  protected async setMetalPrices(on: boolean): Promise<void> {
    const current = this.settings();
    if (!current || this.metalSaving()) {
      return;
    }
    this.metalSaving.set(true);
    this.metalError.set(null);
    this.metalSavedOn.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ metalPricesEnabled: on, version: current.version }),
      );
      this.settings.set(saved);
      this.metalSavedOn.set(saved.metalPricesEnabled === true);
    } catch (thrown) {
      this.metalError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.metalSaving.set(false);
    }
  }

  /** Investment prices on or off (ADR-0071): its own save, as the metal prices switch. */
  protected async setSecurityPrices(on: boolean): Promise<void> {
    const current = this.settings();
    if (!current || this.securitySaving()) {
      return;
    }
    this.securitySaving.set(true);
    this.securityError.set(null);
    this.securitySavedOn.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ securityPricesEnabled: on, version: current.version }),
      );
      this.settings.set(saved);
      this.securitySavedOn.set(saved.securityPricesEnabled === true);
    } catch (thrown) {
      this.securityError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.securitySaving.set(false);
    }
  }

  /** The house price index on or off (ADR-0072): its own save, as the metal prices switch. */
  protected async setHousePriceIndex(on: boolean): Promise<void> {
    const current = this.settings();
    if (!current || this.indexSaving()) {
      return;
    }
    this.indexSaving.set(true);
    this.indexError.set(null);
    this.indexSavedOn.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ housePriceIndexEnabled: on, version: current.version }),
      );
      this.settings.set(saved);
      this.indexSavedOn.set(saved.housePriceIndexEnabled === true);
    } catch (thrown) {
      this.indexError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.indexSaving.set(false);
    }
  }

  /** VIN lookup on or off (ADR-0073): its own save, as the price switches. */
  protected async setVinLookup(on: boolean): Promise<void> {
    const current = this.settings();
    if (!current || this.vinSaving()) {
      return;
    }
    this.vinSaving.set(true);
    this.vinError.set(null);
    this.vinSavedOn.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ vinLookupEnabled: on, version: current.version }),
      );
      this.settings.set(saved);
      this.vinSavedOn.set(saved.vinLookupEnabled === true);
    } catch (thrown) {
      this.vinError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.vinSaving.set(false);
    }
  }

  /** Either notification switch (ADR-0074): its own save, as the price switches, with the re-read. */
  protected async setNotifications(change: NotificationsSwitchChange): Promise<void> {
    const current = this.settings();
    if (!current || this.notificationsSaving()) {
      return;
    }
    this.notificationsSaving.set(true);
    this.notificationsError.set(null);
    this.notificationsSaved.set(false);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ ...change, version: current.version }),
      );
      this.settings.set(saved);
      this.notificationsSaved.set(true);
    } catch (thrown) {
      this.notificationsError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.notificationsSaving.set(false);
    }
  }

  /** Calendar links on or off (ADR-0075). Off ends every member's link, so it has its own save. */
  protected async setCalendarFeeds(on: boolean): Promise<void> {
    const current = this.settings();
    if (!current || this.calendarSaving()) {
      return;
    }
    this.calendarSaving.set(true);
    this.calendarError.set(null);
    this.calendarSavedOn.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ calendarFeedsEnabled: on, version: current.version }),
      );
      this.settings.set(saved);
      this.calendarSavedOn.set(saved.calendarFeedsEnabled === true);
    } catch (thrown) {
      this.calendarError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.calendarSaving.set(false);
    }
  }

  /** Bank connections on or off (ADR-0077): its own save, as the other switches. */
  protected async setBankConnections(on: boolean): Promise<void> {
    const current = this.settings();
    if (!current || this.bankSaving()) {
      return;
    }
    this.bankSaving.set(true);
    this.bankError.set(null);
    this.bankSavedOn.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ bankConnectionsEnabled: on, version: current.version }),
      );
      this.settings.set(saved);
      this.bankSavedOn.set(saved.bankConnectionsEnabled === true);
    } catch (thrown) {
      this.bankError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.bankSaving.set(false);
    }
  }

  /** The instance's time zone. Its own save, like the metal prices switch, with the same re-read. */
  protected async setTimeZone(timeZone: string, fromDevice = false): Promise<void> {
    const current = this.settings();
    if (!current || this.zoneSaving()) {
      return;
    }
    this.zoneSaving.set(true);
    this.zoneError.set(null);
    this.zoneSaved.set(false);
    this.zoneFromDevice.set(false);
    try {
      this.settings.set(
        await firstValueFrom(this.service.updateSettings({ timeZone, version: current.version })),
      );
      this.zoneSaved.set(!fromDevice);
      this.zoneFromDevice.set(fromDevice);
    } catch (thrown) {
      this.zoneError.set(asApiError(thrown));
      try {
        this.settings.set(await firstValueFrom(this.service.settings()));
      } catch {
        // The alert already says the save failed; a second one adds nothing to act on.
      }
    } finally {
      this.zoneSaving.set(false);
    }
  }

  private async refreshInstance(): Promise<void> {
    try {
      this.instance.set(await firstValueFrom(this.service.instance()));
    } catch {
      // A stale account count is not worth an error on a screen whose save just succeeded.
    }
  }
}
