import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of } from 'rxjs';
import { AuthService } from '../../core/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { PlaceTab, PlaceTabsComponent } from '../../shared/components/place-tabs.component';
import { bankListed } from '../bank/data/bank.models';
import { BankService } from '../bank/data/bank.service';

/**
 * The Settings place's tabs (mobile-app.md, *Places, tabs and routes*): Preferences, Household,
 * Banks where bank connections are in use (the same rule as the menu), Admin for an instance
 * administrator. A server without bank connections, or a failed read, leaves Banks out.
 */
@Component({
  selector: 'app-settings-tabs',
  imports: [PlaceTabsComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<app-place-tabs [label]="label()" [tabs]="tabs()" />`,
})
export class SettingsTabsComponent {
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  private readonly banksListed = toSignal(
    inject(BankService)
      .status()
      .pipe(
        map(bankListed),
        catchError(() => of(false)),
      ),
    { initialValue: false },
  );

  protected readonly label = computed(() => this.i18n.t('settings.title'));

  protected readonly tabs = computed<readonly PlaceTab[]>(() => [
    { label: this.i18n.t('nav.preferences'), link: '/preferences' },
    { label: this.i18n.t('nav.household'), link: '/household' },
    ...(this.banksListed() ? [{ label: this.i18n.t('bank.nav'), link: '/bank-connections' }] : []),
    ...(this.auth.isInstanceAdmin() ? [{ label: this.i18n.t('nav.admin'), link: '/admin' }] : []),
  ]);
}
