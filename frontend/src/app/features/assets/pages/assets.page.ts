import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ChipComponent } from '../../../shared/components/chip.component';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { IconName } from '../../../shared/components/icons.generated';
import { MascotNoteComponent } from '../../../shared/components/mascot-note.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Debt } from '../../debt/data/debt.models';
import { DebtsService } from '../../debt/data/debts.service';
import { AssetDialogComponent } from '../components/asset-dialog.component';
import { HoldingDialogComponent } from '../components/holding-dialog.component';
import { MetalHistoryComponent } from '../components/metal-history.component';
import { Asset, AssetKind, HousePriceIndex, NetWorth } from '../data/asset.models';
import { HoldingFormValue, accountName, buildSellRequest, saleSentences } from '../data/asset-sale';
import {
  AssetFormValue,
  DebtLines,
  Said,
  SourceSaid,
  buildCreateAsset,
  buildUpdateAsset,
  debtLines,
  metaLine,
  sourceLine,
  sourceNotes,
} from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
import { MetalRange } from '../data/metal-history.models';
import { MetalHistoryService } from '../data/metal-history.service';

/**
 * The groups of `/assets` (0.9.1), in their order: one per kind, so each group's subtotal is the
 * server's own `assetsByKind` figure and nothing is added up here.
 */
const GROUPS: readonly {
  readonly id: string;
  readonly heading: MessageKey;
  readonly kind: AssetKind;
}[] = [
  { id: 'homes', heading: 'assets.group.homes', kind: 'PROPERTY' },
  { id: 'vehicles', heading: 'assets.group.vehicles', kind: 'VEHICLE' },
  { id: 'metals', heading: 'assets.group.metals', kind: 'PRECIOUS_METAL' },
  { id: 'investments', heading: 'assets.group.investments', kind: 'INVESTMENT' },
  { id: 'other', heading: 'assets.group.other', kind: 'OTHER' },
];

/** A group with more things than this starts folded, so a long run of metals is one line. */
export const FOLD_OVER = 4;

/** Each kind's icon, from `design/icons/`. */
const ICON: Readonly<Record<AssetKind, IconName>> = {
  PROPERTY: 'house',
  VEHICLE: 'car',
  PRECIOUS_METAL: 'coins',
  INVESTMENT: 'chart',
  OTHER: 'gem',
};

/** One asset's card, with its sentences already chosen. */
interface AssetCard {
  readonly asset: Asset;
  readonly icon: IconName;
  readonly meta: string;
  readonly source: SourceSaid;
  readonly notes: readonly Said[];
  readonly debt: DebtLines | null;
  /** Its own page: a metal's Buy and sell, an investment's Holdings, anything else's values. */
  readonly page: readonly string[];
  /** A value in another currency: shown, and left out of the base-currency net worth. */
  readonly otherCurrency: boolean;
  /** Writers only: a car's Estimate the value, a home's Follow house prices (#173). */
  readonly estimate: boolean;
  readonly follow: boolean;
}

interface Group {
  readonly id: string;
  readonly kind: AssetKind;
  readonly heading: MessageKey;
  readonly icon: IconName;
  readonly cards: readonly AssetCard[];
  /** The server's total for the kind, in the base currency; null until net worth is read. */
  readonly subtotal: string | null;
  readonly countKey: MessageKey;
}

/** One sold asset on the Sold list. */
interface SoldRow {
  readonly asset: Asset;
  readonly summary: Said;
  /** A whole sale of a non-metal can be undone from here; a metal's is undone in its history. */
  readonly canUndo: boolean;
}

/** A refusal that means the page is out of date, not that the person did something wrong. */
const STALE_CODES: readonly string[] = ['asset-already-sold', 'asset-not-sold', 'stale-version'];

/**
 * `/assets`, *Things you own* — what the household owns that is not an account
 * (docs/features/assets.md).
 *
 * What it is all worth today (the server's net worth `assets`), then a group for each kind held:
 * a card per asset with what it is, its value, where the value came from in words and, for one
 * that secures a debt, what is still owed and what is yours outright. **Every figure is the
 * server's.** A `VIEWER` sees every figure and no control.
 */
@Component({
  selector: 'app-assets-page',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    AssetDialogComponent,
    HoldingDialogComponent,
    MetalHistoryComponent,
    LineChartComponent,
    ChipComponent,
    IconComponent,
    MascotNoteComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './assets.page.html',
  styleUrl: './assets.page.css',
})
export class AssetsPage {
  private readonly assetsService = inject(AssetsService);
  private readonly debtsService = inject(DebtsService);
  private readonly accountsService = inject(AccountsService);
  private readonly historyService = inject(MetalHistoryService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  /** Active assets only (the server values a sold asset at 0). */
  private readonly assets = signal<readonly Asset[]>([]);
  private readonly soldAssets = signal<readonly Asset[]>([]);
  /** What it is all worth, for the header; null while unread or when the read failed. */
  protected readonly worth = signal<NetWorth | null>(null);
  /** Every account, read when a dialog that needs one first opens. */
  protected readonly accounts = signal<readonly Account[]>([]);
  private accountsRead = false;
  protected readonly debts = signal<readonly Debt[]>([]);
  protected readonly livePrices = signal(false);
  /** The house price index, read when a home's form first opens (#150); `null` when off. */
  protected readonly houseIndex = signal<HousePriceIndex | null>(null);
  private houseIndexRead = false;

  /** `undefined` while closed; `null` to add; an asset to edit it. */
  protected readonly editing = signal<Asset | null | undefined>(undefined);
  /** The home form opens with Follow house prices ticked: its card's action was chosen (#173). */
  protected readonly startFollowing = signal(false);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly deleting = signal<Asset | null>(null);
  protected readonly deleteError = signal<ApiError | null>(null);
  protected readonly notice = signal<Said | null>(null);

  /** Sell a whole asset (#103): the asset being sold, the dialog's state, and what it said. */
  protected readonly selling = signal<Asset | null>(null);
  protected readonly sellBusy = signal(false);
  protected readonly sellError = signal<ApiError | null>(null);
  protected readonly soldNotice = signal<readonly string[]>([]);
  protected readonly undoing = signal<Asset | null>(null);
  protected readonly undoBusy = signal(false);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly baseCurrency = computed(() => this.auth.membership()?.baseCurrency ?? '');
  protected readonly empty = computed(
    () => this.assets().length === 0 && this.soldAssets().length === 0,
  );
  protected readonly dialogOpen = computed(() => this.editing() !== undefined);
  protected readonly dialogAsset = computed(() => this.editing() ?? null);

  /** Debts another asset already secures: a debt secures one asset. */
  protected readonly takenDebtIds = computed(() => {
    const self = this.editing()?.id;
    return this.assets()
      .filter((asset) => asset.debtId !== null && asset.id !== self)
      .map((asset) => asset.debtId as string);
  });

  /** A group for each kind held, in the fixed order; the server's order within each. */
  protected readonly groups = computed<readonly Group[]>(() => {
    const now = new Date();
    const byKind = this.worth()?.assetsByKind ?? [];
    return GROUPS.map((group) => {
      const cards = this.assets()
        .filter((asset) => asset.kind === group.kind)
        .map((asset) => this.card(asset, now));
      return {
        id: group.id,
        kind: group.kind,
        heading: group.heading,
        icon: ICON[group.kind],
        cards,
        subtotal: byKind.find((total) => total.kind === group.kind)?.total ?? null,
        countKey: (cards.length === 1
          ? 'assets.group.countOne'
          : 'assets.group.countOther') as MessageKey,
      };
    }).filter((group) => group.cards.length > 0);
  });

  /** The groups the person folded or unfolded; any other starts by its size (FOLD_OVER). */
  private readonly folds = signal<ReadonlyMap<string, boolean>>(new Map());

  protected isOpen(group: Group): boolean {
    return this.folds().get(group.id) ?? group.cards.length <= FOLD_OVER;
  }

  protected toggle(group: Group): void {
    const next = new Map(this.folds());
    next.set(group.id, !this.isOpen(group));
    this.folds.set(next);
  }

  /** A type chip: unfold its group, then take the person there, focus on its heading. */
  protected jump(group: Group): void {
    const next = new Map(this.folds());
    next.set(group.id, true);
    this.folds.set(next);
    requestAnimationFrame(() => {
      const toggle = document.getElementById(`group-toggle-${group.id}`);
      toggle?.scrollIntoView?.({ block: 'start' });
      toggle?.focus({ preventScroll: true });
    });
  }

  /** What everything here was worth at each month end: the server's `trend`, two points or more. */
  protected readonly overTime = computed<readonly ChartSeries[]>(() => {
    const worth = this.worth();
    const trend = worth?.trend ?? [];
    if (worth === null || trend.length < 2) {
      return [];
    }
    const first = trend[0];
    const last = trend[trend.length - 1];
    return [
      {
        id: 'assets-over-time',
        name: this.i18n.t('assets.overTime.line'),
        role: 'selected',
        color: 'var(--chart-1)',
        said: this.i18n.t('assets.overTime.said', {
          from: this.i18n.formatMoney(first.assets, worth.currency),
          fromMonth: this.i18n.formatMonth(first.month),
          to: this.i18n.formatMoney(last.assets, worth.currency),
          toMonth: this.i18n.formatMonth(last.month),
        }),
        points: trend.map((point) => ({
          month: point.month,
          label: this.i18n.formatMonth(point.month),
          amount: point.assets,
        })),
      },
    ];
  });

  protected readonly overTimeFormat = (amount: string): string =>
    this.i18n.formatMoney(amount, this.worth()?.currency ?? this.baseCurrency());

  /** Everything sold, in the server's order (newest sale first). Not in any figure. */
  protected readonly sold = computed<readonly SoldRow[]>(() =>
    this.soldAssets().map((asset) => this.soldRow(asset)),
  );

  protected readonly historyRange = signal<MetalRange>('1m');

  private readonly holdsMetal = computed(() =>
    this.assets().some((asset) => asset.kind === 'PRECIOUS_METAL'),
  );

  protected readonly history = rxResource({
    params: () => (this.holdsMetal() && !this.loading() ? this.historyRange() : undefined),
    stream: ({ params }) => this.historyService.history(params),
  });

  /** A 404 is a server a release behind: no chart, and no error. */
  protected readonly historyShown = computed(
    () =>
      this.holdsMetal() &&
      !(this.history.status() === 'error' && asApiError(this.history.error()).status === 404),
  );

  protected readonly historyFailure = computed(() =>
    this.history.status() === 'error' ? asApiError(this.history.error()) : null,
  );

  protected readonly deleteText = computed(() => {
    const asset = this.deleting();
    return {
      heading: this.i18n.t('assets.delete.heading'),
      message: this.i18n.t('assets.delete.message', { name: asset?.name ?? '' }),
      action: this.i18n.t('assets.delete.confirm'),
    };
  });

  constructor() {
    void this.load();
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    try {
      await this.read();
      this.noHousehold.set(false);
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 403) {
        this.noHousehold.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  private async read(): Promise<void> {
    const [active, sold, debts, prices] = await Promise.all([
      firstValueFrom(this.assetsService.list('ACTIVE')),
      firstValueFrom(this.assetsService.list('SOLD')),
      firstValueFrom(this.debtsService.list(true)),
      firstValueFrom(this.assetsService.metalPrices()),
    ]);
    // Filtered again here: a server a release behind ignores `status` and answers every asset.
    this.assets.set(active.content.filter((asset) => asset.sold !== true));
    this.soldAssets.set(sold.content.filter((asset) => asset.sold === true));
    this.debts.set(debts.debts);
    this.livePrices.set(prices.enabled);
    void this.readWorth();
    // A home's card offers house prices only once the index is on and downloaded (#173).
    if (this.canWrite() && this.assets().some((asset) => asset.kind === 'PROPERTY')) {
      void this.ensureHouseIndex();
    }
  }

  /** The header's figure. Its failure costs only the sentence; the cards say every value. */
  private async readWorth(): Promise<void> {
    try {
      this.worth.set(await firstValueFrom(this.assetsService.netWorth()));
    } catch {
      this.worth.set(null);
    }
  }

  /** The accounts a dialog offers. Read once, when first needed; a failure leaves none to offer. */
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

  protected openAdd(): void {
    this.dialogError.set(null);
    this.startFollowing.set(false);
    this.editing.set(null);
    void this.ensureAccounts();
  }

  protected openSell(asset: Asset): void {
    this.sellError.set(null);
    this.selling.set(asset);
    void this.ensureAccounts();
  }

  protected closeSell(): void {
    this.selling.set(null);
    this.sellError.set(null);
  }

  protected async submitSell(form: HoldingFormValue): Promise<void> {
    const asset = this.selling();
    if (!asset || this.sellBusy()) {
      return;
    }
    this.sellBusy.set(true);
    this.sellError.set(null);
    try {
      const sale = await firstValueFrom(
        this.assetsService.sell(asset.id, buildSellRequest(asset, form)),
      );
      this.notice.set(null);
      this.soldNotice.set(
        saleSentences(
          asset,
          sale,
          accountName(this.accounts(), sale.accountId),
          (key, params) => this.i18n.t(key, params),
          (amount, currency) => this.i18n.formatMoney(amount, currency),
        ),
      );
      this.closeSell();
      await this.read();
    } catch (thrown) {
      const error = asApiError(thrown);
      this.sellError.set(error);
      if (error.code !== null && STALE_CODES.includes(error.code)) {
        await this.refresh();
      }
    } finally {
      this.sellBusy.set(false);
    }
  }

  protected askUndo(asset: Asset): void {
    this.deleteError.set(null);
    this.undoing.set(asset);
    void this.ensureAccounts();
  }

  protected cancelUndo(): void {
    this.undoing.set(null);
  }

  protected async confirmUndo(): Promise<void> {
    const asset = this.undoing();
    if (!asset || this.undoBusy()) {
      return;
    }
    this.undoBusy.set(true);
    try {
      await firstValueFrom(this.assetsService.undoSale(asset.id));
      this.undoing.set(null);
      this.soldNotice.set([]);
      this.notice.set({ key: 'assets.sell.undone', params: { name: asset.name } });
      await this.read();
    } catch (thrown) {
      this.undoing.set(null);
      const error = asApiError(thrown);
      this.deleteError.set(error);
      if (error.code !== null && STALE_CODES.includes(error.code)) {
        await this.refresh();
      }
    } finally {
      this.undoBusy.set(false);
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

  protected readonly undoText = computed(() => {
    const asset = this.undoing();
    const heading = this.i18n.t('assets.sell.undoHeading');
    const action = this.i18n.t('assets.sell.undo');
    if (!asset) {
      return { heading, message: '', action };
    }
    const account = accountName(this.accounts(), asset.soldAccountId ?? null);
    const message =
      (asset.soldAccountId ?? null) === null
        ? this.i18n.t('assets.sell.undoAlone', { name: asset.name })
        : this.i18n.t('assets.sell.undoInto', {
            name: asset.name,
            amount: this.i18n.formatMoney(asset.soldAmount ?? '', asset.currency),
            account: account ?? this.i18n.t('assets.history2.accountUnknown'),
          });
    return { heading, message, action };
  });

  /** **Update the value**: the asset's form, its value and date first among its fields. */
  protected openEdit(asset: Asset): void {
    this.dialogError.set(null);
    this.startFollowing.set(false);
    this.editing.set(asset);
    if (asset.kind === 'PROPERTY') {
      void this.ensureHouseIndex();
    }
  }

  /**
   * The areas a home may follow. Read once; a server a release behind, or a failure, leaves none,
   * and the form then offers no index.
   */
  private async ensureHouseIndex(): Promise<void> {
    if (this.houseIndexRead) {
      return;
    }
    this.houseIndexRead = true;
    try {
      this.houseIndex.set(await firstValueFrom(this.assetsService.houseIndex()));
    } catch {
      this.houseIndexRead = false;
    }
  }

  /** **Follow house prices**: the home's form, with Follow house prices already ticked (#173). */
  protected openFollow(asset: Asset): void {
    this.openEdit(asset);
    this.startFollowing.set(true);
  }

  protected closeDialog(): void {
    this.editing.set(undefined);
    this.dialogBusy.set(false);
    this.dialogError.set(null);
  }

  protected async submit(form: AssetFormValue): Promise<void> {
    const editing = this.editing();
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (editing) {
        await firstValueFrom(
          this.assetsService.update(editing.id, buildUpdateAsset(editing, form)),
        );
        this.soldNotice.set([]);
        this.notice.set({ key: 'assets.saved', params: { name: form.name.trim() } });
      } else {
        await firstValueFrom(this.assetsService.create(buildCreateAsset(form)));
        this.soldNotice.set([]);
        this.notice.set({ key: 'assets.created', params: { name: form.name.trim() } });
      }
      this.closeDialog();
      await this.read();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected askDelete(asset: Asset): void {
    this.deleteError.set(null);
    this.deleting.set(asset);
  }

  protected cancelDelete(): void {
    this.deleting.set(null);
  }

  protected async confirmDelete(): Promise<void> {
    const asset = this.deleting();
    if (!asset) {
      return;
    }
    try {
      await firstValueFrom(this.assetsService.remove(asset.id));
      this.deleting.set(null);
      this.soldNotice.set([]);
      this.notice.set({ key: 'assets.deleted', params: { name: asset.name } });
      await this.read();
    } catch (thrown) {
      this.deleting.set(null);
      this.deleteError.set(asApiError(thrown));
    }
  }

  /** "Aug 15" this year, "Aug 15, 2025" in another; a calendar day read in UTC, an instant locally. */
  private day(iso: string): string {
    const calendar = /^\d{4}-\d{2}-\d{2}$/.test(iso);
    const date = new Date(iso);
    const year = calendar ? date.getUTCFullYear() : date.getFullYear();
    return new Intl.DateTimeFormat(this.i18n.locale(), {
      month: 'short',
      day: 'numeric',
      ...(year === new Date().getFullYear() ? {} : { year: 'numeric' }),
      ...(calendar ? { timeZone: 'UTC' } : {}),
    }).format(date);
  }

  private soldRow(asset: Asset): SoldRow {
    const on = asset.soldOn ?? null;
    const amount = asset.soldAmount ?? null;
    const summary: Said =
      on !== null && amount !== null
        ? {
            key: 'assets.sell.soldOn',
            params: {
              date: this.i18n.formatDate(on),
              amount: this.i18n.formatMoney(amount, asset.currency),
            },
          }
        : on !== null
          ? { key: 'assets.sell.soldOnly', params: { date: this.i18n.formatDate(on) } }
          : { key: 'assets.sell.soldNoDate' };
    return { asset, summary, canUndo: asset.kind !== 'PRECIOUS_METAL' };
  }

  /** A home not following house prices while the index is on and downloaded (#173). */
  private canFollow(asset: Asset): boolean {
    const index = this.houseIndex();
    const downloaded = index !== null && index.states.length + index.metros.length > 0;
    return (
      asset.kind === 'PROPERTY' &&
      asset.estimate !== 'HOUSE_PRICE_INDEX' &&
      index?.enabled === true &&
      downloaded
    );
  }

  private card(asset: Asset, now: Date): AssetCard {
    const writer = this.canWrite();
    return {
      asset,
      icon: ICON[asset.kind],
      meta: metaLine(asset, (key, params) => this.i18n.t(key, params)),
      source: sourceLine(
        asset,
        { day: (iso) => this.day(iso), time: (iso) => this.i18n.formatTime(iso) },
        now,
      ),
      notes: sourceNotes(asset, { date: (iso) => this.i18n.formatDate(iso) }),
      debt: debtLines(asset),
      page: [
        '/assets',
        asset.id,
        asset.kind === 'PRECIOUS_METAL'
          ? 'entries'
          : asset.kind === 'INVESTMENT'
            ? 'holdings'
            : 'values',
      ],
      otherCurrency: asset.currency !== this.baseCurrency(),
      estimate: writer && asset.kind === 'VEHICLE' && !!asset.vehicle,
      follow: writer && this.canFollow(asset),
    };
  }
}
