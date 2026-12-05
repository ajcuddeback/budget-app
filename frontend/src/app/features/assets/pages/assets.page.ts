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
import { Debt } from '../../debt/data/debt.models';
import { DebtsService } from '../../debt/data/debts.service';
import { AssetDialogComponent } from '../components/asset-dialog.component';
import { MetalHistoryComponent } from '../components/metal-history.component';
import { ValueHistoryComponent } from '../components/value-history.component';
import { ASSET_KINDS, Asset, AssetKind, METALS, Metal } from '../data/asset.models';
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
  valueSource,
} from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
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
  readonly source: Said;
  readonly holding: Said | null;
  readonly metal: MessageKey | null;
  readonly equity: Said | null;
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

interface KindGroup {
  readonly kind: AssetKind;
  readonly heading: MessageKey;
  /** The base-currency total of the kind's values; null when none is to add. */
  readonly total: string | null;
  readonly sections: readonly Section[];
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

  private readonly assets = signal<readonly Asset[]>([]);
  protected readonly debts = signal<readonly Debt[]>([]);
  protected readonly livePrices = signal(false);

  /** `undefined` while closed; `null` to add; an asset to edit it. */
  protected readonly editing = signal<Asset | null | undefined>(undefined);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly deleting = signal<Asset | null>(null);
  protected readonly deleteError = signal<ApiError | null>(null);
  protected readonly notice = signal<Said | null>(null);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly baseCurrency = computed(() => this.auth.membership()?.baseCurrency ?? '');
  protected readonly empty = computed(() => this.assets().length === 0);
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
    })).filter((group) => group.sections.some((section) => section.rows.length > 0));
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

  private readonly formatters: Formatters = {
    money: (amount, currency) => this.i18n.formatMoney(amount, currency),
    month: (period) => this.i18n.formatMonth(period),
    date: (iso) => this.i18n.formatDate(iso),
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
    const [assets, debts, prices] = await Promise.all([
      firstValueFrom(this.assetsService.list()),
      firstValueFrom(this.debtsService.list(true)),
      firstValueFrom(this.assetsService.metalPrices()),
    ]);
    this.assets.set(assets.content);
    this.debts.set(debts.debts);
    this.livePrices.set(prices.enabled);
  }

  protected openAdd(): void {
    this.dialogError.set(null);
    this.editing.set(null);
  }

  protected openEdit(asset: Asset): void {
    this.dialogError.set(null);
    this.editing.set(asset);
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
        this.notice.set({ key: 'assets.saved', params: { name: form.name.trim() } });
      } else {
        await firstValueFrom(this.assetsService.create(buildCreateAsset(form)));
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

  private row(asset: Asset, now: Date): AssetRow {
    return {
      asset,
      source: valueSource(asset, this.formatters, now),
      holding: holdingSaid(asset),
      metal: asset.metal === null ? null : METAL_KEY[asset.metal],
      equity: equitySaid(asset, this.formatters),
      otherCurrency: asset.currency !== this.baseCurrency(),
    };
  }
}
