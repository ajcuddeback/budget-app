import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate, shiftDate } from '../../../core/period';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Asset } from '../data/asset.models';
import { METAL_KEY, trimDecimal } from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
import { MetalEntry, MetalEntryKind } from '../data/metal-history.models';
import { MetalHistoryService } from '../data/metal-history.service';

/** Mirrors `MetalRequests.QUANTITY`: above zero, up to 6 decimals. The server is the check. */
const QUANTITY = /^\d{1,9}(\.\d{1,6})?$/;
const ABOVE_ZERO = /[1-9]/;

const KINDS: readonly MetalEntryKind[] = ['BOUGHT', 'SOLD'];

const KIND_KEY: Readonly<Record<MetalEntryKind, MessageKey>> = {
  BOUGHT: 'assets.entries.kind.BOUGHT',
  SOLD: 'assets.entries.kind.SOLD',
};

/**
 * `/assets/:id/entries` — a metal holding's dated Bought and Sold entries (docs/features/assets.md,
 * *Bought and Sold entries*).
 *
 * The holding's quantity is the server's sum of its entries; after every change the page says what
 * it now is, from the server's own answer. An entry is never edited: a wrong one is deleted and
 * entered again. The server refuses an entry that would take the holding below zero on any date.
 * A `VIEWER` reads the entries and sees no control.
 */
@Component({
  selector: 'app-metal-entries-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    FieldErrorComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './metal-entries.page.html',
  styleUrl: './metal-entries.page.css',
})
export class MetalEntriesPage {
  private readonly assetsService = inject(AssetsService);
  private readonly history = inject(MetalHistoryService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly fb = inject(NonNullableFormBuilder);

  /** From the route (`withComponentInputBinding`). */
  readonly id = input.required<string>();

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly notFound = signal(false);

  protected readonly asset = signal<Asset | null>(null);
  protected readonly entries = signal<readonly MetalEntry[]>([]);

  protected readonly busy = signal(false);
  protected readonly failure = signal<ApiError | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly deleting = signal<MetalEntry | null>(null);

  protected readonly kinds = KINDS;
  protected readonly kindKey = KIND_KEY;
  protected readonly metalKey = METAL_KEY;

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  /** The server's own date rule: not after tomorrow, for a household east of the server. */
  protected readonly latestDate = shiftDate(currentDate(), 1);

  protected readonly form = this.fb.group({
    kind: this.fb.control<MetalEntryKind>('BOUGHT'),
    date: [currentDate(), [Validators.required]],
    quantity: [
      '',
      [Validators.required, Validators.pattern(QUANTITY), Validators.pattern(ABOVE_ZERO)],
    ],
  });

  protected readonly unitLabel = computed<MessageKey>(() =>
    this.asset()?.unit === 'GRAM' ? 'assets.unit.GRAM' : 'assets.unit.TROY_OUNCE',
  );

  /** "62.2 g": the holding now, as the server last said it. */
  protected readonly holding = computed(() => {
    const asset = this.asset();
    return asset?.quantity == null ? null : this.quantityText(asset, asset.quantity);
  });

  /** A refusal that names a date (`metal-quantity-negative`) or a limit is said here, not generically. */
  protected readonly limitReached = computed(
    () => this.failure()?.status === 409 && this.failure()?.code === 'asset-limit-reached',
  );

  protected readonly deleteText = computed(() => {
    const entry = this.deleting();
    return {
      heading: this.i18n.t('assets.entries.delete.heading'),
      message: entry
        ? this.i18n.t('assets.entries.delete.message', {
            kind: this.i18n.t(KIND_KEY[entry.kind]),
            quantity: this.quantityText(this.asset(), entry.quantity),
            date: this.i18n.formatDate(entry.date),
          })
        : '',
      action: this.i18n.t('assets.entries.delete.confirm'),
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

  private async readAsset(): Promise<void> {
    const assets = await firstValueFrom(this.assetsService.list());
    const found = assets.content.find((candidate) => candidate.id === this.id());
    if (!found || found.kind !== 'PRECIOUS_METAL') {
      this.asset.set(null);
      this.notFound.set(true);
      return;
    }
    this.asset.set(found);
  }

  private async read(): Promise<void> {
    await this.readAsset();
    if (this.notFound()) {
      return;
    }
    const page = await firstValueFrom(this.history.entries(this.id()));
    this.entries.set(page.content);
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
      const recorded = await firstValueFrom(
        this.history.add(this.id(), {
          kind: value.kind,
          date: value.date,
          quantity: value.quantity.trim(),
        }),
      );
      const asset = this.asset();
      if (asset) {
        this.asset.set({ ...asset, quantity: recorded.holdingQuantity });
      }
      this.notice.set(
        this.i18n.t('assets.entries.added', {
          quantity: this.quantityText(asset, recorded.holdingQuantity),
        }),
      );
      this.form.controls.quantity.reset('');
      this.form.controls.quantity.markAsUntouched();
      const page = await firstValueFrom(this.history.entries(this.id()));
      this.entries.set(page.content);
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

  protected askDelete(entry: MetalEntry): void {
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
      await firstValueFrom(this.history.remove(this.id(), entry.id));
      this.deleting.set(null);
      await this.read();
      this.notice.set(this.i18n.t('assets.entries.removed', { quantity: this.holding() ?? '' }));
    } catch (thrown) {
      this.deleting.set(null);
      this.failure.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected dateText(iso: string): string {
    return this.i18n.formatDate(iso);
  }

  protected quantityOf(entry: MetalEntry): string {
    return this.quantityText(this.asset(), entry.quantity);
  }

  private quantityText(asset: Asset | null, quantity: string): string {
    return this.i18n.t(
      asset?.unit === 'GRAM' ? 'assets.entries.qtyGrams' : 'assets.entries.qtyOunces',
      { quantity: trimDecimal(quantity) },
    );
  }
}
