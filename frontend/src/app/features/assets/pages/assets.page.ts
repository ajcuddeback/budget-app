import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { addAmounts } from '../../../core/money';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Debt } from '../../debt/data/debt.models';
import { DebtsService } from '../../debt/data/debts.service';
import { HoldingDialogComponent } from '../components/holding-dialog.component';
import { AssetDialogComponent } from '../components/asset-dialog.component';
import { MetalHistoryComponent } from '../components/metal-history.component';
import { ValueHistoryComponent } from '../components/value-history.component';
import {
  ASSET_KINDS,
  Asset,
  AssetKind,
  HousePriceIndex,
  METALS,
  Metal,
} from '../data/asset.models';
import { HoldingFormValue, accountName, buildSellRequest, saleSentences } from '../data/asset-sale';
import {
  AssetFormValue,
  Formatters,
  KIND_KEY,
  METAL_COLOR,
  METAL_KEY,
  Said,
  buildCreateAsset,
  buildUpdateAsset,
  equitySaid,
  holdingSaid,
  homeIndexSaid,
  sourceLines,
} from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
import { CheckFormatters } from '../../bank/data/bank-check';
import { MetalRange } from '../data/metal-history.models';
import { MetalHistoryService } from '../data/metal-history.service';
import {
  ASSETS_TABS,
  AssetsTab,
  AssetsTabService,
  TAB_KIND,
  isAssetsTab,
} from '../data/assets-tab.service';
import { ValueKind, ValueRange } from '../data/value-history.models';
import { ValueHistoryService } from '../data/value-history.service';

const METAL_OPEN_PREFIX = 'budget-owl.assets.metal-open.';

/** The metals this device left unfolded. Any failure to read reads as all folded. */
function readOpenMetals(): ReadonlySet<Metal> {
  const open = new Set<Metal>();
  for (const metal of METALS) {
    try {
      if (localStorage.getItem(METAL_OPEN_PREFIX + metal) === '1') {
        open.add(metal);
      }
    } catch {
      return new Set();
    }
  }
  return open;
}

/** One asset on the list, with its sentences already chosen. */
interface AssetRow {
  readonly asset: Asset;
  /** Where the value came from, one fact a line (#174). */
  readonly source: readonly Said[];
  /**
   * A way in to an estimate that is available and off (#173): a car's from what was paid, a
   * home's from house prices in its area. Writers only.
   */
  readonly prompt: 'car' | 'home' | null;
  readonly holding: Said | null;
  readonly metal: MessageKey | null;
  readonly equity: Said | null;
  /** A home following the house price index that has no newer figure yet, or was held back. */
  readonly index: Said | null;
  /** A value in another currency: shown, and left out of the base-currency net worth. */
  readonly otherCurrency: boolean;
}

/** A run of rows under one heading; `metal` is null for a kind that is not split. */
interface Section {
  readonly metal: MessageKey | null;
  /** The metal itself, and its token colour; null for a kind that is not split. */
  readonly metalId: Metal | null;
  readonly color: string | null;
  /** How many holdings the section folds away. */
  readonly count: number;
  /** The base-currency total of the section's values; null when none is to add. */
  readonly total: string | null;
  readonly rows: readonly AssetRow[];
}

/** One sold asset on a tab's Sold list. */
interface SoldRow {
  readonly asset: Asset;
  readonly summary: Said;
  /** A whole sale of a non-metal can be undone from here; a metal's is undone in its history. */
  readonly canUndo: boolean;
}

/** A refusal that means the page is out of date, not that the person did something wrong. */
const STALE_CODES: readonly string[] = ['asset-already-sold', 'asset-not-sold', 'stale-version'];

interface KindGroup {
  readonly kind: AssetKind;
  readonly heading: MessageKey;
  /** The base-currency total of the kind's values; null when none is to add. */
  readonly total: string | null;
  /** How many active assets the kind has. */
  readonly active: number;
  readonly sections: readonly Section[];
  /** Assets of this kind that were sold, newest sale first (#103). Not in any total. */
  readonly sold: readonly SoldRow[];
}

/**
 * `/assets` — what the household owns that is not an account (docs/features/assets.md).
 *
 * Grouped by kind, in the server's order within each. Each row states its value and where the
 * value came from — the date it was typed, or the spot price and its age — and, for an asset that
 * secures a debt, its equity. **Every figure is the server's.** A `VIEWER` sees every figure and no
 * control.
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
    ValueHistoryComponent,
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
  private readonly valueService = inject(ValueHistoryService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly remembered = inject(AssetsTabService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  /** Active assets only: every total and chart is of these (the server values a sold asset at 0). */
  private readonly assets = signal<readonly Asset[]>([]);
  private readonly soldAssets = signal<readonly Asset[]>([]);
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
  /** The home form opens with Follow house prices ticked: its row's prompt was chosen (#173). */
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

  /** Precious metals are split per metal, only the metals held; every other kind is one run. */
  protected readonly groups = computed<readonly KindGroup[]>(() => {
    const now = new Date();
    const rowsOf = (kind: AssetKind) =>
      this.assets()
        .filter((asset) => asset.kind === kind)
        .map((asset) => this.row(asset, now));
    return ASSET_KINDS.map((kind) => ({
      kind,
      heading: KIND_KEY[kind],
      total: this.kindTotal(rowsOf(kind)),
      active: rowsOf(kind).length,
      sections:
        kind === 'PRECIOUS_METAL'
          ? METALS.map((metal) => this.section(rowsOf(kind), metal)).filter(
              (section) => section.rows.length > 0,
            )
          : [
              {
                metal: null,
                metalId: null,
                color: null,
                count: 0,
                total: null,
                rows: rowsOf(kind),
              },
            ],
      sold: this.soldAssets()
        .filter((asset) => asset.kind === kind)
        .map((asset) => this.soldRow(asset)),
    })).filter(
      (group) => group.sold.length > 0 || group.sections.some((section) => section.rows.length > 0),
    );
  });

  /** The `tab` query parameter as written in the URL: possibly absent, possibly nonsense. */
  private readonly tabParam = toSignal(
    this.route.queryParamMap.pipe(map((params) => params.get('tab'))),
    { initialValue: null },
  );

  /** One tab per kind the household holds, in the fixed order. None at all when only one is held. */
  private readonly heldTabs = computed<readonly AssetsTab[]>(() =>
    ASSETS_TABS.filter((id) => this.groups().some((group) => group.kind === TAB_KIND[id])),
  );

  protected readonly tabs = computed<readonly { id: AssetsTab; label: MessageKey }[]>(() =>
    this.heldTabs().map((id) => ({ id, label: `assets.tabs.${id}` as MessageKey })),
  );

  protected readonly showTabs = computed(() => this.heldTabs().length > 1);

  /** URL first, then the tab last chosen this session, else the first held; an unheld one too. */
  protected readonly tab = computed<AssetsTab | null>(() => {
    const held = this.heldTabs();
    const param = this.tabParam();
    const wanted = isAssetsTab(param) ? param : this.remembered.last();
    return wanted !== null && held.includes(wanted) ? wanted : (held[0] ?? null);
  });

  /** The kind the open tab shows; with one kind held, that kind. */
  protected readonly shown = computed<KindGroup | null>(() => {
    const tab = this.tab();
    return tab === null ? null : (this.groups().find((g) => g.kind === TAB_KIND[tab]) ?? null);
  });

  protected async selectTab(tab: AssetsTab): Promise<void> {
    this.remembered.last.set(tab);
    await this.router.navigate([], {
      queryParams: { tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
    // The shell moves focus to <main> after every navigation. A tab change is not a new page:
    // put focus back where the person is working.
    document.getElementById(`assets-tab-${tab}`)?.focus({ preventScroll: true });
  }

  /** WAI-ARIA tabs: arrows wrap, Home/End jump, and moving focus activates. */
  protected onTabKey(event: KeyboardEvent): void {
    const ids = this.heldTabs();
    const current = this.tab();
    const at = current === null ? 0 : ids.indexOf(current);
    let to: number;
    switch (event.key) {
      case 'ArrowRight':
        to = (at + 1) % ids.length;
        break;
      case 'ArrowLeft':
        to = (at - 1 + ids.length) % ids.length;
        break;
      case 'Home':
        to = 0;
        break;
      case 'End':
        to = ids.length - 1;
        break;
      default:
        return;
    }
    event.preventDefault();
    void this.selectTab(ids[to]);
  }

  /** Only the Metals tab has the metals history to show. */
  private readonly holdsMetal = computed(() => this.tab() === 'metals');

  /** Which metals are unfolded; folded by default, and remembered on this device. */
  protected readonly openMetals = signal<ReadonlySet<Metal>>(readOpenMetals());

  protected isOpen(metal: Metal | null): boolean {
    return metal !== null && this.openMetals().has(metal);
  }

  protected toggleMetal(metal: Metal): void {
    const next = new Set(this.openMetals());
    const open = !next.has(metal);
    if (open) {
      next.add(metal);
    } else {
      next.delete(metal);
    }
    this.openMetals.set(next);
    try {
      localStorage.setItem(METAL_OPEN_PREFIX + metal, open ? '1' : '0');
    } catch {
      // Storage is blocked or full: the fold still works, it is just not remembered.
    }
  }

  protected holdingsKey(count: number): MessageKey {
    return count === 1 ? 'assets.metals.holdingOne' : 'assets.metals.holdings';
  }

  protected readonly historyRange = signal<MetalRange>('1m');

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

  protected readonly valueRange = signal<ValueRange>('1m');

  /** The open tab's kind when it is not metals: its Value over time. */
  private readonly valueKind = computed<ValueKind | null>(() => {
    const tab = this.tab();
    return tab === null || tab === 'metals' ? null : (TAB_KIND[tab] as ValueKind);
  });

  protected readonly valueHistory = rxResource({
    params: () => {
      const kind = this.valueKind();
      return kind !== null && !this.loading() ? { kind, range: this.valueRange() } : undefined;
    },
    stream: ({ params }) => this.valueService.kindHistory(params.kind, params.range),
  });

  /** A 404 is a server a release behind: no chart, and no error. */
  protected readonly valueHistoryShown = computed(
    () =>
      this.valueKind() !== null &&
      !(
        this.valueHistory.status() === 'error' &&
        asApiError(this.valueHistory.error()).status === 404
      ),
  );

  protected readonly valueFailure = computed(() =>
    this.valueHistory.status() === 'error' ? asApiError(this.valueHistory.error()) : null,
  );

  protected readonly deleteText = computed(() => {
    const asset = this.deleting();
    return {
      heading: this.i18n.t('assets.delete.heading'),
      message: this.i18n.t('assets.delete.message', { name: asset?.name ?? '' }),
      action: this.i18n.t('assets.delete.confirm'),
    };
  });

  private readonly formatters: Formatters & Pick<CheckFormatters, 'time'> = {
    money: (amount, currency) => this.i18n.formatMoney(amount, currency),
    month: (period) => this.i18n.formatMonth(period),
    date: (iso) => this.i18n.formatDate(iso),
    time: (iso) => this.i18n.formatTime(iso),
    duration: (seconds) => this.i18n.duration(seconds),
  };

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
    // A home's row offers house prices only once the index is on and downloaded (#173).
    if (this.canWrite() && this.assets().some((asset) => asset.kind === 'PROPERTY')) {
      void this.ensureHouseIndex();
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

  /** A home's prompt: its form, with Follow house prices in your area already ticked (#173). */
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
      // A new value, or a home that now follows house prices, changes the chart too.
      this.valueHistory.reload();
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

  private kindTotal(rows: readonly AssetRow[]): string | null {
    const values = rows
      .filter((row) => !row.otherCurrency && row.asset.value !== null)
      .map((row) => row.asset.value as string);
    return values.length === 0 ? null : addAmounts(values);
  }

  private section(rows: readonly AssetRow[], metal: Metal): Section {
    const held = rows.filter((row) => row.asset.metal === metal);
    const values = held
      .filter((row) => !row.otherCurrency && row.asset.value !== null)
      .map((row) => row.asset.value as string);
    return {
      metal: METAL_KEY[metal],
      metalId: metal,
      color: METAL_COLOR[metal],
      count: held.length,
      total: values.length === 0 ? null : addAmounts(values),
      rows: held,
    };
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

  /**
   * The estimate a row offers (#173): a car with its details but no estimate, and a home not
   * following house prices while the index is on and downloaded. A sold asset is not listed here.
   */
  private prompt(asset: Asset): 'car' | 'home' | null {
    if (!this.canWrite()) {
      return null;
    }
    if (asset.kind === 'VEHICLE') {
      return asset.vehicle && asset.estimate !== 'DEPRECIATION' ? 'car' : null;
    }
    const index = this.houseIndex();
    const downloaded = index !== null && index.states.length + index.metros.length > 0;
    return asset.kind === 'PROPERTY' &&
      asset.estimate !== 'HOUSE_PRICE_INDEX' &&
      index?.enabled === true &&
      downloaded
      ? 'home'
      : null;
  }

  private row(asset: Asset, now: Date): AssetRow {
    return {
      asset,
      source: sourceLines(asset, this.formatters, now),
      prompt: this.prompt(asset),
      holding: holdingSaid(asset),
      metal: asset.metal === null ? null : METAL_KEY[asset.metal],
      equity: equitySaid(asset, this.formatters),
      index: homeIndexSaid(asset),
      otherCurrency: asset.currency !== this.baseCurrency(),
    };
  }
}
