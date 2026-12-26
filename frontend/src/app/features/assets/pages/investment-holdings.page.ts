import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { currentDate } from '../../../core/period';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Asset, SecurityPrices } from '../data/asset.models';
import { shortfall, trimDecimal } from '../data/asset-text';
import { AssetsService } from '../data/assets.service';
import {
  CreatePositionRequest,
  EntryKind,
  HOLDINGS_RANGES,
  Holdings,
  HoldingsRange,
  InvestmentEntry,
  Position,
  PriceSource,
  SecurityType,
  TICKER_TYPES,
} from '../data/investment.models';
import { InvestmentsService } from '../data/investments.service';
import { MoveMoneyDialogComponent } from '../components/move-money-dialog.component';
import { Move, Moves, RecordMoveRequest, isNegative } from '../data/moves.models';
import { MovesService } from '../data/moves.service';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { bankLines } from '../../bank/data/bank-check';

/** Plain decimal text: shares to 8 places, a price or an amount to 4. The server checks again. */
const SHARES = /^\d{1,9}(\.\d{1,8})?$/;
const PRICE = /^\d{1,6}(\.\d{1,4})?$/;
const TICKER = /^\s*[A-Za-z0-9][A-Za-z0-9.-]{0,14}\s*$/;

export const TYPE_KEY: Readonly<Record<SecurityType, MessageKey>> = {
  STOCK: 'assets.invest.type.STOCK',
  BOND: 'assets.invest.type.BOND',
  FUND: 'assets.invest.type.FUND',
  CASH: 'assets.invest.type.CASH',
  OTHER: 'assets.invest.type.OTHER',
};

const SOURCE_KEY: Readonly<Record<PriceSource, MessageKey>> = {
  MANUAL: 'assets.invest.price.MANUAL',
  BANK: 'assets.invest.price.BANK',
  FEED: 'assets.invest.price.FEED',
};

const RANGE_KEY: Readonly<Record<HoldingsRange, MessageKey>> = {
  '1w': 'assets.history.range.1w',
  '1m': 'assets.history.range.1m',
  '3m': 'assets.history.range.3m',
  '1y': 'assets.history.range.1y',
  all: 'assets.history.range.all',
};

/** One holding, every sentence already chosen. */
interface Row {
  readonly position: Position;
  readonly title: string;
  readonly sub: string;
  readonly quantity: string;
  readonly price: string;
  readonly value: string;
  readonly change: string | null;
}

/**
 * `/assets/:id/holdings` — what an investment holds (#99, docs/features/assets.md "Investments"):
 * its value and where it came from, the allocation by type, each holding with its value and
 * change over the range, and the cash line. A member adds holdings, records Bought and Sold
 * entries, types a price, changes a type and deletes a holding; a `VIEWER` reads it all and sees
 * no control that writes.
 *
 * **No money moves here.** An entry records shares, not a purchase, and a bank's value is a
 * valuation; the page says so beside every form and beside the bank's figure (CLAUDE.md #13).
 */
@Component({
  selector: 'app-investment-holdings-page',
  imports: [
    RouterLink,
    ReactiveFormsModule,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    MoveMoneyDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './investment-holdings.page.html',
  styleUrl: './investment-holdings.page.css',
})
export class InvestmentHoldingsPage {
  private readonly assetsService = inject(AssetsService);
  private readonly investments = inject(InvestmentsService);
  private readonly movesService = inject(MovesService);
  private readonly accountsService = inject(AccountsService);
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
  protected readonly holdings = signal<Holdings | null>(null);
  protected readonly feed = signal<SecurityPrices | null>(null);
  protected readonly range = signal<HoldingsRange>('1m');

  protected readonly busy = signal(false);
  protected readonly failure = signal<ApiError | null>(null);
  protected readonly notice = signal<string | null>(null);

  /** The holding whose details are open, and its entries. */
  protected readonly openId = signal<string | null>(null);
  protected readonly entries = signal<readonly InvestmentEntry[]>([]);
  protected readonly deleting = signal<Position | null>(null);

  /** #161: the money moved in and out over the range; `null` from a server without it. */
  protected readonly moves = signal<Moves | null>(null);
  protected readonly accounts = signal<readonly Account[]>([]);
  protected readonly moveOpen = signal(false);
  protected readonly moveError = signal<ApiError | null>(null);

  protected readonly ranges = HOLDINGS_RANGES;
  protected readonly rangeKey = RANGE_KEY;
  protected readonly typeKey = TYPE_KEY;
  protected readonly tickerTypes = TICKER_TYPES;

  protected readonly today = currentDate();

  /** The add form: plain text, as typed; the server checks every field again. */
  protected readonly addForm = this.fb.group({
    type: this.fb.control<SecurityType>('FUND'),
    symbol: ['', [Validators.maxLength(20)]],
    name: ['', [Validators.maxLength(100)]],
    quantity: [''],
    date: [currentDate()],
    price: [''],
  });
  protected readonly addProblem = signal<MessageKey | null>(null);

  /** The open holding's forms. */
  protected readonly entryForm = this.fb.group({
    kind: this.fb.control<EntryKind>('BOUGHT'),
    date: [currentDate()],
    quantity: [''],
  });
  protected readonly priceForm = this.fb.group({ date: [currentDate()], price: [''] });
  protected readonly typeControl = this.fb.control<SecurityType>('FUND');
  protected readonly detailProblem = signal<MessageKey | null>(null);

  private readonly addType = toSignal(this.addForm.controls.type.valueChanges, {
    initialValue: this.addForm.controls.type.value,
  });
  protected readonly addingCash = computed(() => this.addType() === 'CASH');

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly currency = computed(
    () => this.holdings()?.currency ?? this.asset()?.currency ?? '',
  );

  /** The value now, as the asset list says it, and where it came from. */
  protected readonly valueText = computed(() => {
    const asset = this.asset();
    return asset?.value == null ? null : this.money(asset.value, asset.currency);
  });

  /** Where the value came from, one fact a line: a bank's figure says its day and the last check. */
  protected readonly sourceText = computed<readonly string[]>(() => {
    const asset = this.asset();
    if (!asset) {
      return [];
    }
    if (asset.valueSource === 'BANK' && asset.valueAsOf) {
      return bankLines(
        asset.valueAsOf,
        asset.bankCheck ?? null,
        {
          date: (iso) => this.i18n.formatDate(iso),
          time: (iso) => this.i18n.formatTime(iso),
        },
        new Date(),
      ).map((line) => this.t(line.key, line.params));
    }
    if (asset.valuation === 'HOLDINGS') {
      return [
        this.t(asset.value === null ? 'assets.invest.noneYet' : 'assets.invest.fromHoldings'),
      ];
    }
    return [
      asset.valueAsOf
        ? this.t('assets.updated', { month: this.i18n.formatMonth(asset.valueAsOf.slice(0, 7)) })
        : this.t('assets.noValue'),
    ];
  });

  protected readonly hasCash = computed(() => this.holdings()?.cash != null);

  protected readonly rows = computed<readonly Row[]>(() => {
    const held = this.holdings();
    if (!held) {
      return [];
    }
    const all = held.cash ? [...held.positions, held.cash] : held.positions;
    return all.map((position) => this.row(position, held.currency));
  });

  protected readonly allocation = computed(() => {
    const held = this.holdings();
    return (held?.allocation ?? []).map((part) => ({
      type: part.type,
      label: this.t(TYPE_KEY[part.type]),
      value: this.money(part.value, held!.currency),
      share: this.i18n.formatPercent(part.share),
    }));
  });

  protected readonly openRow = computed(
    () => this.rows().find((row) => row.position.id === this.openId()) ?? null,
  );

  /** An entry is refused for the open holding, so its shortfall is in that holding's terms. */
  protected readonly failureValues = computed(() => {
    const failure = this.failure();
    const position = this.openRow()?.position;
    return failure && position
      ? shortfall(failure, (quantity) => this.held(position, quantity))
      : {};
  });

  protected readonly deleteText = computed(() => {
    const position = this.deleting();
    return position === null
      ? { heading: '', message: '' }
      : {
          heading: this.t('assets.invest.deleteHeading'),
          message: this.t('assets.invest.deleteBody', { name: this.title(position) }),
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
      const assets = await firstValueFrom(this.assetsService.list());
      const found = assets.content.find((candidate) => candidate.id === this.id());
      if (!found || found.kind !== 'INVESTMENT') {
        this.notFound.set(true);
        return;
      }
      this.asset.set(found);
      this.holdings.set(await firstValueFrom(this.investments.holdings(found.id, this.range())));
      void this.readMoves(found.id);
      this.noHousehold.set(false);
      try {
        this.feed.set(await firstValueFrom(this.investments.securityPrices()));
      } catch {
        // A server a release behind, or a failure: the page works without saying it.
        this.feed.set(null);
      }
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

  protected async chooseRange(range: HoldingsRange): Promise<void> {
    this.range.set(range);
    await this.reread();
  }

  /** The asset and its holdings again: every figure is the server's. */
  private async reread(): Promise<void> {
    const asset = this.asset();
    if (!asset) {
      return;
    }
    const assets = await firstValueFrom(this.assetsService.list());
    this.asset.set(assets.content.find((candidate) => candidate.id === asset.id) ?? asset);
    this.holdings.set(await firstValueFrom(this.investments.holdings(asset.id, this.range())));
    void this.readMoves(asset.id);
  }

  // ------------------------------------------------------------ money in and out (#161)

  /** A server a release behind has no moves: the line and the button are then not offered. */
  private async readMoves(id: string): Promise<void> {
    try {
      this.moves.set(await firstValueFrom(this.movesService.list(id, this.range())));
    } catch {
      this.moves.set(null);
    }
  }

  /** One plain sentence: what went in, what came out, and what it grew by, worked out. */
  protected readonly growthText = computed(() => {
    const moved = this.moves();
    if (!moved) {
      return '';
    }
    const params = {
      date: this.i18n.formatDate(moved.from),
      putIn: this.money(moved.putIn, moved.currency),
      takenOut: this.money(moved.takenOut, moved.currency),
    };
    if (moved.growth === null) {
      return this.t('moves.growthNone', params);
    }
    const down = isNegative(moved.growth);
    const size = down ? moved.growth.trim().slice(1) : moved.growth;
    return this.t(down ? 'moves.growthDown' : 'moves.growth', {
      ...params,
      growth: this.money(size, moved.currency),
    });
  });

  protected moveTitle(move: Move): string {
    return this.t(move.kind === 'CONTRIBUTION' ? 'moves.added' : 'moves.takenOut', {
      account: move.accountName,
    });
  }

  protected moveDate(move: Move): string {
    return this.i18n.formatDate(move.date);
  }

  protected moveAmount(move: Move): string {
    return this.money(move.amount, move.currency);
  }

  protected async openMove(): Promise<void> {
    this.moveError.set(null);
    try {
      const page = await firstValueFrom(this.accountsService.list(false));
      this.accounts.set(page.content);
    } catch (thrown) {
      this.failure.set(asApiError(thrown));
      return;
    }
    this.moveOpen.set(true);
  }

  protected async recordMove(request: RecordMoveRequest): Promise<void> {
    const asset = this.asset();
    if (!asset) {
      return;
    }
    this.busy.set(true);
    this.moveError.set(null);
    try {
      const recorded = await firstValueFrom(this.movesService.record(asset.id, request));
      this.moveOpen.set(false);
      this.notice.set(
        this.t(recorded.kind === 'CONTRIBUTION' ? 'moves.addedNotice' : 'moves.takenOutNotice', {
          amount: this.money(recorded.amount, recorded.currency),
          account: recorded.accountName,
        }),
      );
      await this.reread();
    } catch (thrown) {
      this.moveError.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected async undoMove(move: Move): Promise<void> {
    const asset = this.asset();
    if (!asset) {
      return;
    }
    this.busy.set(true);
    this.failure.set(null);
    try {
      await firstValueFrom(this.movesService.undo(asset.id, move.id));
      this.notice.set(this.t('moves.undone'));
      await this.reread();
    } catch (thrown) {
      this.failure.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected async addHolding(): Promise<void> {
    const asset = this.asset();
    if (!asset || this.busy()) {
      return;
    }
    const form = this.addForm.getRawValue();
    const cash = form.type === 'CASH';
    const quantity = form.quantity.trim();
    const price = form.price.trim();
    if (!cash && !TICKER.test(form.symbol)) {
      this.addProblem.set('assets.invest.tickerProblem');
      return;
    }
    if (!SHARES.test(quantity) || /^0*(\.0*)?$/.test(quantity)) {
      this.addProblem.set(cash ? 'assets.invest.amountProblem' : 'assets.invest.quantityProblem');
      return;
    }
    if (!cash && price !== '' && !PRICE.test(price)) {
      this.addProblem.set('assets.invest.priceProblem');
      return;
    }
    this.addProblem.set(null);
    const request: CreatePositionRequest = {
      type: form.type,
      quantity,
      date: form.date,
      ...(cash ? {} : { symbol: form.symbol.trim().toUpperCase() }),
      ...(form.name.trim() === '' ? {} : { name: form.name.trim() }),
      ...(!cash && price !== '' ? { price } : {}),
    };
    await this.write(async () => {
      const added = await firstValueFrom(this.investments.addPosition(asset.id, request));
      this.addForm.patchValue({ symbol: '', name: '', quantity: '', price: '' });
      this.notice.set(this.t('assets.invest.added', { name: this.title(added) }));
    });
  }

  protected async toggle(position: Position): Promise<void> {
    if (this.openId() === position.id) {
      this.openId.set(null);
      return;
    }
    this.openId.set(position.id);
    this.entries.set([]);
    this.entryForm.reset({ kind: 'BOUGHT', date: currentDate(), quantity: '' });
    this.priceForm.reset({ date: currentDate(), price: '' });
    this.typeControl.setValue(position.type);
    this.detailProblem.set(null);
    await this.readEntries(position);
  }

  private async readEntries(position: Position): Promise<void> {
    const asset = this.asset();
    if (!asset) {
      return;
    }
    try {
      const page = await firstValueFrom(this.investments.entries(asset.id, position.id));
      this.entries.set(page.content);
    } catch (thrown) {
      this.failure.set(asApiError(thrown));
    }
  }

  protected async addEntry(position: Position): Promise<void> {
    const asset = this.asset();
    const entry = this.entryForm.getRawValue();
    const quantity = entry.quantity.trim();
    if (!asset || this.busy()) {
      return;
    }
    if (!SHARES.test(quantity) || /^0*(\.0*)?$/.test(quantity)) {
      this.detailProblem.set(
        position.type === 'CASH' ? 'assets.invest.amountProblem' : 'assets.invest.quantityProblem',
      );
      return;
    }
    this.detailProblem.set(null);
    await this.write(async () => {
      await firstValueFrom(
        this.investments.addEntry(asset.id, position.id, {
          kind: entry.kind,
          date: entry.date,
          quantity,
        }),
      );
      this.entryForm.patchValue({ quantity: '' });
      this.notice.set(this.t('assets.invest.entryAdded'));
      await this.readEntries(position);
    });
  }

  protected async deleteEntry(position: Position, entry: InvestmentEntry): Promise<void> {
    const asset = this.asset();
    if (!asset || this.busy()) {
      return;
    }
    await this.write(async () => {
      await firstValueFrom(this.investments.deleteEntry(asset.id, position.id, entry.id));
      this.notice.set(this.t('assets.invest.entryDeleted'));
      await this.readEntries(position);
    });
  }

  protected async setPrice(position: Position): Promise<void> {
    const asset = this.asset();
    const typed = this.priceForm.getRawValue();
    const price = typed.price.trim();
    if (!asset || this.busy()) {
      return;
    }
    if (!PRICE.test(price) || /^0*(\.0*)?$/.test(price)) {
      this.detailProblem.set('assets.invest.priceProblem');
      return;
    }
    this.detailProblem.set(null);
    await this.write(async () => {
      await firstValueFrom(
        this.investments.addPrice(asset.id, position.id, { date: typed.date, price }),
      );
      this.priceForm.patchValue({ price: '' });
      this.notice.set(this.t('assets.invest.priceSet', { name: this.title(position) }));
    });
  }

  protected async saveType(position: Position): Promise<void> {
    const asset = this.asset();
    const type = this.typeControl.value;
    if (!asset || this.busy() || type === position.type) {
      return;
    }
    await this.write(async () => {
      await firstValueFrom(
        this.investments.changePosition(asset.id, position.id, {
          type,
          version: position.version,
        }),
      );
      this.notice.set(this.t('assets.invest.typeSaved', { name: this.title(position) }));
    });
  }

  protected askDelete(position: Position): void {
    this.deleting.set(position);
  }

  protected async confirmDelete(): Promise<void> {
    const asset = this.asset();
    const position = this.deleting();
    if (!asset || !position) {
      return;
    }
    await this.write(async () => {
      await firstValueFrom(this.investments.deletePosition(asset.id, position.id));
      this.deleting.set(null);
      this.openId.set(null);
      this.notice.set(this.t('assets.invest.deleted', { name: this.title(position) }));
    });
  }

  /** One write: busy, the refusal said once, and every figure read again afterwards. */
  private async write(action: () => Promise<void>): Promise<void> {
    this.busy.set(true);
    this.failure.set(null);
    this.notice.set(null);
    try {
      await action();
      await this.reread();
    } catch (thrown) {
      this.failure.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  protected entryTitle(position: Position, entry: InvestmentEntry): string {
    if (entry.opening) {
      return this.t('assets.history2.opening', { date: this.i18n.formatDate(entry.date) });
    }
    const cash = position.type === 'CASH';
    const key: MessageKey =
      entry.kind === 'BOUGHT'
        ? cash
          ? 'assets.invest.entry.added'
          : 'assets.invest.entry.bought'
        : cash
          ? 'assets.invest.entry.takenOut'
          : 'assets.invest.entry.sold';
    return this.t(key, { quantity: this.amount(position, entry.quantity) });
  }

  /** The opening entry's title has its date, so its second line is what was held then. */
  protected entrySub(position: Position, entry: InvestmentEntry): string {
    if (entry.opening) {
      const held = this.held(position, entry.quantity);
      return entry.source === 'BANK' ? this.t('assets.invest.entry.heldFromBank', { held }) : held;
    }
    const date = this.i18n.formatDate(entry.date);
    return entry.source === 'BANK' ? this.t('assets.invest.entry.fromBank', { date }) : date;
  }

  protected entryName(position: Position, entry: InvestmentEntry): string {
    return `${this.title(position)}, ${this.entryTitle(position, entry)}, ${this.entrySub(position, entry)}`;
  }

  protected title(position: Position): string {
    return position.type === 'CASH' ? this.t('assets.invest.cash') : (position.symbol ?? '');
  }

  /** A quantity of this holding as a bare figure: "42.5", or an amount for cash. */
  private amount(position: Position, quantity: string): string {
    return position.type === 'CASH' ? this.money(quantity, this.currency()) : trimDecimal(quantity);
  }

  /** A quantity of this holding: "42.5 shares", or an amount for cash. */
  private held(position: Position, quantity: string): string {
    const amount = this.amount(position, quantity);
    return position.type === 'CASH' ? amount : this.t('assets.invest.shares', { quantity: amount });
  }

  private row(position: Position, currency: string): Row {
    const cash = position.type === 'CASH';
    const price = cash
      ? ''
      : position.price === null
        ? this.t('assets.invest.noPrice')
        : this.t('assets.invest.priceLine', {
            price: this.money(position.price.price, position.price.currency),
            source: this.t(SOURCE_KEY[position.price.source]),
            date: this.i18n.formatDate(position.price.date),
          });
    const sub = [
      position.name,
      position.type === 'CASH' ? null : this.t(TYPE_KEY[position.type]),
      position.source === 'BANK' ? this.t('assets.invest.fromYourBank') : null,
    ]
      .filter((part): part is string => part !== null && part !== '')
      .join(' · ');
    return {
      position,
      title: this.title(position),
      sub,
      quantity: cash ? '' : this.held(position, position.quantity),
      price,
      value:
        position.value === null
          ? this.t('assets.invest.noValue')
          : this.money(position.value, currency),
      change: position.change === null ? null : this.changeText(position.change, currency),
    };
  }

  private changeText(change: string, currency: string): string {
    const negative = change.trim().startsWith('-');
    const amount = this.money(negative ? change.trim().slice(1) : change, currency);
    if (/^-?0*(\.0*)?$/.test(change.trim())) {
      return this.t('assets.invest.changeNone');
    }
    return this.t(negative ? 'assets.invest.changeDown' : 'assets.invest.changeUp', { amount });
  }

  private money(amount: string, currency: string): string {
    return this.i18n.formatMoney(amount, currency);
  }

  private t(key: MessageKey, params?: Record<string, string | number>): string {
    return this.i18n.t(key, params);
  }
}
