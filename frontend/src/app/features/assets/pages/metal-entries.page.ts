import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { HoldingDialogComponent } from '../components/holding-dialog.component';
import { Asset } from '../data/asset.models';
import {
  HoldingFormValue,
  HoldingMode,
  accountName,
  buildBuyRequest,
  buildSellRequest,
  gainSentence,
  saleSentences,
  weightText,
} from '../data/asset-sale';
import { METAL_KEY, shortfall } from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
import { MetalEntry } from '../data/metal-history.models';
import { MetalHistoryService } from '../data/metal-history.service';

/** One line of History, with every sentence already chosen. */
interface HistoryRow {
  readonly entry: MetalEntry;
  readonly title: string;
  readonly sub: string;
  /** What was paid or received, or that no price was recorded. */
  readonly amount: string;
  /** Where the money went, or that no account changed; null for an entry with no price at all. */
  readonly account: string | null;
  /** The gain or loss on a sale, when the server knows the cost. */
  readonly gain: string | null;
  readonly canSetPaid: boolean;
  readonly undoLabel: string;
  /** For a screen reader: which entry a button belongs to. */
  readonly name: string;
}

/** What the open dialog is for: Sell, Add more, or the opening entry's price. */
interface Open {
  readonly mode: HoldingMode;
  readonly entry: MetalEntry | null;
}

/** A refusal that means the page is out of date, not that the person did something wrong. */
const STALE_CODES: readonly string[] = ['asset-already-sold', 'asset-not-sold', 'stale-version'];

/**
 * `/assets/:id/entries` — one metal holding: **Sell**, **Add more** and **History**
 * (docs/features/assets.md, *Sell and Add more*; #103). It replaces the old Bought and sold page.
 *
 * - The holding now is the server's sum of its entries, read back after every change.
 * - **Money that moves, moves an account.** A sale or purchase that names an account says so, and
 *   undoing it says the money will be taken back out of, or put back into, that account. With no
 *   account the screen says no money moved.
 * - The gain or loss is the server's, information only; the browser never works one out.
 * - The opening entry reads *Owned before {date}*; *Set what you paid* records a price and moves
 *   no money.
 * - A `VIEWER` reads the history and sees no control that writes.
 */
@Component({
  selector: 'app-metal-entries-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    HoldingDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './metal-entries.page.html',
  styleUrl: './metal-entries.page.css',
})
export class MetalEntriesPage {
  private readonly assetsService = inject(AssetsService);
  private readonly history = inject(MetalHistoryService);
  private readonly accountsService = inject(AccountsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  /** From the route (`withComponentInputBinding`). */
  readonly id = input.required<string>();

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly notFound = signal(false);

  protected readonly asset = signal<Asset | null>(null);
  protected readonly entries = signal<readonly MetalEntry[]>([]);
  /** Every account, archived too: an entry's account may since have been archived. */
  protected readonly accounts = signal<readonly Account[]>([]);

  protected readonly busy = signal(false);
  protected readonly failure = signal<ApiError | null>(null);
  protected readonly notice = signal<readonly string[]>([]);
  protected readonly open = signal<Open | null>(null);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly deleting = signal<MetalEntry | null>(null);

  protected readonly metalKey = METAL_KEY;

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  /** Nothing to sell once sold out; adding more brings the holding back. */
  protected readonly canSell = computed(() => this.canWrite() && this.asset()?.sold !== true);

  /** "62.2 g": the holding now, as the server last said it. */
  protected readonly holding = computed(() => {
    const asset = this.asset();
    return asset?.quantity == null ? null : this.weight(asset, asset.quantity);
  });

  protected readonly failureValues = computed(() =>
    shortfall(this.failure(), (quantity) => this.weight(this.asset(), quantity)),
  );

  /** A refusal that names a limit is said here, not generically. */
  protected readonly limitReached = computed(
    () => this.failure()?.status === 409 && this.failure()?.code === 'asset-limit-reached',
  );

  protected readonly rows = computed<readonly HistoryRow[]>(() => {
    const asset = this.asset();
    return asset === null ? [] : this.entries().map((entry) => this.row(asset, entry));
  });

  protected readonly deleteText = computed(() => {
    const entry = this.deleting();
    const asset = this.asset();
    if (!entry || !asset) {
      return { heading: '', message: '', action: '' };
    }
    const quantity = this.weight(asset, entry.quantity);
    const account = this.accountText(entry);
    const amount = entry.amount === null ? '' : this.money(entry.amount, asset.currency);
    const sale = entry.kind === 'SOLD';
    const message =
      entry.accountId === null
        ? sale
          ? this.t('assets.history2.undoAlone', { quantity })
          : this.t('assets.history2.deleteAlone', {
              quantity,
              date: this.i18n.formatDate(entry.date),
            })
        : this.t(sale ? 'assets.history2.undoInto' : 'assets.history2.deleteFrom', {
            quantity,
            amount,
            account,
          });
    return {
      heading: this.t(sale ? 'assets.history2.undoHeading' : 'assets.history2.deleteHeading'),
      message,
      action: this.t(sale ? 'assets.history2.undoSale' : 'common.delete'),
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
    // No `status`: a sold-out holding is still this page's to show, and to add more to.
    const assets = await firstValueFrom(this.assetsService.list());
    const found = assets.content.find((candidate) => candidate.id === this.id());
    if (!found || found.kind !== 'PRECIOUS_METAL') {
      this.asset.set(null);
      this.notFound.set(true);
      return;
    }
    this.asset.set(found);
    const page = await firstValueFrom(this.history.entries(this.id()));
    this.entries.set(page.content);
    try {
      this.accounts.set((await firstValueFrom(this.accountsService.list(true))).content);
    } catch {
      // Names are a nicety: without them an entry says "an account", and the page still works.
      this.accounts.set([]);
    }
  }

  protected openDialog(mode: HoldingMode, entry: MetalEntry | null = null): void {
    this.failure.set(null);
    this.dialogError.set(null);
    this.open.set({ mode, entry });
  }

  protected closeDialog(): void {
    this.open.set(null);
    this.dialogError.set(null);
  }

  protected async submitDialog(value: HoldingFormValue): Promise<void> {
    const open = this.open();
    const asset = this.asset();
    if (!open || !asset || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.dialogError.set(null);
    this.notice.set([]);
    try {
      if (open.mode === 'sell') {
        const sale = await firstValueFrom(
          this.assetsService.sell(asset.id, buildSellRequest(asset, value)),
        );
        this.notice.set(
          saleSentences(
            asset,
            sale,
            accountName(this.accounts(), sale.accountId),
            (key, params) => this.t(key, params),
            (amount, currency) => this.money(amount, currency),
          ),
        );
      } else if (open.mode === 'buy') {
        const request = buildBuyRequest(value);
        const recorded = await firstValueFrom(this.history.add(asset.id, request));
        const what = this.weight(asset, recorded.quantity);
        this.notice.set([
          recorded.accountId === null
            ? this.t('assets.buy.done.alone', { what })
            : this.t('assets.buy.done.from', {
                what,
                amount: this.money(recorded.amount ?? '', asset.currency),
                account: this.accountText(recorded),
              }),
        ]);
      } else if (open.entry) {
        await firstValueFrom(
          this.history.setOpeningPrice(asset.id, open.entry.id, value.amount.trim()),
        );
        this.notice.set([this.t('assets.history2.paidSaved')]);
      }
      this.closeDialog();
      await this.read();
    } catch (thrown) {
      const error = asApiError(thrown);
      this.dialogError.set(error);
      if (error.code !== null && STALE_CODES.includes(error.code)) {
        await this.refresh();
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
    if (!entry || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.notice.set([]);
    try {
      await firstValueFrom(this.history.remove(this.id(), entry.id));
      this.deleting.set(null);
      await this.read();
      this.notice.set([
        this.t(entry.kind === 'SOLD' ? 'assets.history2.undone' : 'assets.entries.removed', {
          quantity: this.holding() ?? '',
        }),
      ]);
    } catch (thrown) {
      this.deleting.set(null);
      const error = asApiError(thrown);
      this.failure.set(error);
      if (error.code !== null && STALE_CODES.includes(error.code)) {
        await this.refresh();
      }
    } finally {
      this.busy.set(false);
    }
  }

  /** Reads again after a refusal that means somebody else changed this. A failure here is quiet. */
  private async refresh(): Promise<void> {
    try {
      await this.read();
    } catch {
      // The refusal already on screen is the useful word.
    }
  }

  private t(key: MessageKey, params?: MessageParams): string {
    return this.i18n.t(key, params);
  }

  private money(amount: string, currency: string): string {
    return this.i18n.formatMoney(amount, currency);
  }

  private weight(asset: Asset | null, quantity: string): string {
    return weightText(asset, quantity, (key, params) => this.t(key, params));
  }

  private accountText(entry: { accountId: string | null }): string {
    return (
      accountName(this.accounts(), entry.accountId) ?? this.t('assets.history2.accountUnknown')
    );
  }

  private row(asset: Asset, entry: MetalEntry): HistoryRow {
    const sale = entry.kind === 'SOLD';
    const quantity = this.weight(asset, entry.quantity);
    const date = this.i18n.formatDate(entry.date);
    const title = entry.opening
      ? this.t('assets.history2.opening', { date })
      : this.t(sale ? 'assets.history2.sold' : 'assets.history2.bought', { quantity });
    const priced = entry.amount !== null;
    const account =
      entry.accountId !== null
        ? this.t(sale ? 'assets.history2.into' : 'assets.history2.from', {
            account: this.accountText(entry),
          })
        : priced
          ? this.t('assets.history2.noAccount')
          : null;
    return {
      entry,
      title,
      sub: entry.opening ? quantity : date,
      amount: priced
        ? this.t(sale ? 'assets.history2.received' : 'assets.history2.paid', {
            amount: this.money(entry.amount ?? '', asset.currency),
          })
        : this.t('assets.history2.noPrice'),
      account,
      gain: sale
        ? gainSentence(
            entry.gain,
            asset.currency,
            (key, params) => this.t(key, params),
            (amount, currency) => this.money(amount, currency),
          )
        : null,
      canSetPaid: entry.opening && !priced,
      undoLabel: this.t(sale ? 'assets.history2.undoSale' : 'common.delete'),
      name: `${title}, ${entry.opening ? quantity : date}`,
    };
  }
}
