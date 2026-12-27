import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate } from '../../../core/period';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { applyServerFieldErrors, positiveAmount } from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { HoldingDialogComponent } from '../components/holding-dialog.component';
import { ValueHistoryComponent } from '../components/value-history.component';
import { VehicleCardComponent } from '../components/vehicle-card.component';
import { Asset, VinLookupStatus } from '../data/asset.models';
import { HoldingFormValue, accountName, buildSellRequest, saleSentences } from '../data/asset-sale';
import { AssetsService } from '../data/assets.service';
import { ValueEntry, ValueRange } from '../data/value-history.models';
import { ValueHistoryService } from '../data/value-history.service';

/** A date after today: the server refuses it, and the person should hear so first. */
function notInFuture(control: AbstractControl): ValidationErrors | null {
  const value: unknown = control.value;
  return typeof value === 'string' && value > currentDate() ? { futureDate: true } : null;
}

/**
 * `/assets/:id/values` — a non-metal asset's dated values (docs/features/assets.md, *Value history
 * (#102)*).
 *
 * The value now is the server's own (the latest entry); after every change the page reads it back.
 * An entry is never edited: a wrong one is deleted and entered again. An asset always keeps one
 * entry, so the only one has its Delete disabled and says why. A `VIEWER` reads and sees no control.
 */
@Component({
  selector: 'app-value-entries-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    ErrorAlertComponent,
    FieldErrorComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    ValueHistoryComponent,
    HoldingDialogComponent,
    VehicleCardComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './value-entries.page.html',
  styleUrl: './value-entries.page.css',
})
export class ValueEntriesPage {
  private readonly assetsService = inject(AssetsService);
  private readonly accountsService = inject(AccountsService);
  private readonly values = inject(ValueHistoryService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly fb = inject(NonNullableFormBuilder);

  /** From the route (`withComponentInputBinding`). */
  readonly id = input.required<string>();
  /**
   * `?details=edit` opens a car's details form, `?details=estimate` with Estimate its value ticked:
   * the ways in from the Assets list (#173). Anything else opens nothing.
   */
  readonly details = input<string | undefined>(undefined);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly notFound = signal(false);

  protected readonly asset = signal<Asset | null>(null);
  /** Whether a car's details may offer Look up (#151); null while unknown or from an older server. */
  protected readonly vinLookup = signal<VinLookupStatus | null>(null);
  protected readonly entries = signal<readonly ValueEntry[]>([]);

  protected readonly busy = signal(false);
  protected readonly failure = signal<ApiError | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly deleting = signal<ValueEntry | null>(null);

  /** Sell this asset whole, or undo that sale (#103). */
  protected readonly selling = signal(false);
  protected readonly undoing = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly saleNotice = signal<readonly string[]>([]);
  protected readonly accounts = signal<readonly Account[]>([]);
  private accountsRead = false;

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly sold = computed(() => this.asset()?.sold === true);

  protected readonly soldText = computed(() => {
    const asset = this.asset();
    const on = asset?.soldOn ?? null;
    const amount = asset?.soldAmount ?? null;
    if (on !== null && amount !== null && asset) {
      return this.i18n.t('assets.sell.soldOn', {
        date: this.i18n.formatDate(on),
        amount: this.i18n.formatMoney(amount, asset.currency),
      });
    }
    return on !== null
      ? this.i18n.t('assets.sell.soldOnly', { date: this.i18n.formatDate(on) })
      : this.i18n.t('assets.sell.soldNoDate');
  });

  protected readonly undoText = computed(() => {
    const asset = this.asset();
    const account = accountName(this.accounts(), asset?.soldAccountId ?? null);
    return {
      heading: this.i18n.t('assets.sell.undoHeading'),
      message:
        asset === null
          ? ''
          : (asset.soldAccountId ?? null) === null
            ? this.i18n.t('assets.sell.undoAlone', { name: asset.name })
            : this.i18n.t('assets.sell.undoInto', {
                name: asset.name,
                amount: this.i18n.formatMoney(asset.soldAmount ?? '', asset.currency),
                account: account ?? this.i18n.t('assets.history2.accountUnknown'),
              }),
      action: this.i18n.t('assets.sell.undo'),
    };
  });

  /** An asset keeps at least one value: the only entry cannot be deleted. */
  protected readonly onlyOne = computed(() => this.entries().length === 1);

  protected readonly today = currentDate();

  protected readonly form = this.fb.group({
    date: [currentDate(), [Validators.required, notInFuture]],
    value: ['', [Validators.required, positiveAmount]],
  });

  protected readonly range = signal<ValueRange>('1m');

  protected readonly history = rxResource({
    params: () =>
      this.asset() && !this.loading() ? { id: this.id(), range: this.range() } : undefined,
    stream: ({ params }) => this.values.assetHistory(params.id, params.range),
  });

  /** A 404 is a server a release behind: no chart, and no error. */
  protected readonly historyShown = computed(
    () => !(this.history.status() === 'error' && asApiError(this.history.error()).status === 404),
  );

  protected readonly historyFailure = computed(() =>
    this.history.status() === 'error' ? asApiError(this.history.error()) : null,
  );

  protected readonly series = computed(() =>
    this.history.hasValue() ? [this.history.value()] : null,
  );

  protected readonly deleteText = computed(() => {
    const entry = this.deleting();
    return {
      heading: this.i18n.t('assets.values.delete.heading'),
      message: entry
        ? this.i18n.t('assets.values.delete.message', {
            value: this.i18n.formatMoney(entry.value, entry.currency),
            date: this.i18n.formatDate(entry.date),
          })
        : '',
      action: this.i18n.t('assets.values.delete.confirm'),
    };
  });

  constructor() {
    void this.load();
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    this.notFound.set(false);
    try {
      await this.read();
      this.noHousehold.set(false);
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 403) {
        this.noHousehold.set(true);
      } else if (error.status === 404) {
        this.notFound.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  private async read(): Promise<void> {
    const assets = await firstValueFrom(this.assetsService.list());
    const found = assets.content.find((candidate) => candidate.id === this.id());
    if (!found || found.kind === 'PRECIOUS_METAL') {
      this.asset.set(null);
      this.notFound.set(true);
      return;
    }
    this.asset.set(found);
    const page = await firstValueFrom(this.values.entries(this.id()));
    this.entries.set(page.content);
    if (found.kind === 'VEHICLE' && this.canWrite() && this.vinLookup() === null) {
      void this.readVinLookup();
    }
  }

  /** Only a writer is offered Look up; a server without it (404) offers none. */
  private async readVinLookup(): Promise<void> {
    try {
      this.vinLookup.set(await firstValueFrom(this.assetsService.vinLookupStatus()));
    } catch {
      this.vinLookup.set(null);
    }
  }

  /** The car's details were saved: its value may have moved with them. */
  protected async vehicleSaved(): Promise<void> {
    try {
      await this.refresh();
    } catch (thrown) {
      this.failure.set(asApiError(thrown));
    }
  }

  /**
   * A curve point comes straight back while the estimate is on (the server reconciles it), so it
   * offers no Delete then.
   */
  protected deletable(entry: ValueEntry): boolean {
    return !(entry.source === 'ESTIMATE' && this.asset()?.estimate === 'DEPRECIATION');
  }

  /** Reads the asset and its entries again after a change, without the page's loading state. */
  private async refresh(): Promise<void> {
    await this.read();
    this.history.reload();
  }

  protected async submit(): Promise<void> {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.busy.set(true);
    this.failure.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(
        this.values.add(this.id(), { date: value.date, value: value.value.trim() }),
      );
      this.notice.set(this.i18n.t('assets.values.added'));
      this.form.controls.value.reset('');
      this.form.controls.value.markAsUntouched();
      await this.refresh();
    } catch (thrown) {
      const error = asApiError(thrown);
      this.failure.set(error);
      if (error.status === 400) {
        applyServerFieldErrors(this.form, error);
      }
    } finally {
      this.busy.set(false);
    }
  }

  private async ensureAccounts(): Promise<void> {
    if (this.accountsRead) {
      return;
    }
    this.accountsRead = true;
    try {
      this.accounts.set((await firstValueFrom(this.accountsService.list(true))).content);
    } catch {
      this.accountsRead = false;
    }
  }

  protected openSell(): void {
    this.dialogError.set(null);
    this.selling.set(true);
    void this.ensureAccounts();
  }

  protected closeSell(): void {
    this.selling.set(false);
    this.dialogError.set(null);
  }

  protected async submitSell(form: HoldingFormValue): Promise<void> {
    const asset = this.asset();
    if (!asset || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.dialogError.set(null);
    this.notice.set(null);
    try {
      const sale = await firstValueFrom(
        this.assetsService.sell(asset.id, buildSellRequest(asset, form)),
      );
      this.saleNotice.set(
        saleSentences(
          asset,
          sale,
          accountName(this.accounts(), sale.accountId),
          (key, params) => this.i18n.t(key, params),
          (amount, currency) => this.i18n.formatMoney(amount, currency),
        ),
      );
      this.closeSell();
      await this.refresh();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected askUndo(): void {
    this.failure.set(null);
    this.undoing.set(true);
    void this.ensureAccounts();
  }

  protected cancelUndo(): void {
    this.undoing.set(false);
  }

  protected async confirmUndo(): Promise<void> {
    const asset = this.asset();
    if (!asset || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.notice.set(null);
    try {
      await firstValueFrom(this.assetsService.undoSale(asset.id));
      this.undoing.set(false);
      this.saleNotice.set([]);
      this.notice.set(this.i18n.t('assets.sell.undone', { name: asset.name }));
      await this.refresh();
    } catch (thrown) {
      this.undoing.set(false);
      this.failure.set(asApiError(thrown));
      try {
        await this.refresh();
      } catch {
        // The failure above is the one worth showing.
      }
    } finally {
      this.busy.set(false);
    }
  }

  protected askDelete(entry: ValueEntry): void {
    this.failure.set(null);
    this.deleting.set(entry);
  }

  protected cancelDelete(): void {
    this.deleting.set(null);
  }

  protected async confirmDelete(): Promise<void> {
    const entry = this.deleting();
    if (!entry) {
      return;
    }
    this.busy.set(true);
    this.notice.set(null);
    try {
      await firstValueFrom(this.values.remove(this.id(), entry.id));
      this.deleting.set(null);
      await this.refresh();
      this.notice.set(this.i18n.t('assets.values.removed'));
    } catch (thrown) {
      this.deleting.set(null);
      this.failure.set(asApiError(thrown));
      // `asset-value-last` can mean another member deleted the rest first: show what is true now.
      try {
        await this.refresh();
      } catch {
        // The failure above is the one worth showing.
      }
    } finally {
      this.busy.set(false);
    }
  }

  /** Where an entry came from; a source this build does not know is said generally. */
  protected sourceKey(entry: ValueEntry): MessageKey {
    switch (entry.source) {
      case 'MANUAL':
        return 'assets.values.source.MANUAL';
      case 'INDEX':
        return 'assets.values.source.INDEX';
      case 'ESTIMATE':
        return 'assets.values.source.ESTIMATE';
      default:
        return 'assets.values.source.other';
    }
  }

  protected dateText(iso: string): string {
    return this.i18n.formatDate(iso);
  }
}
