import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
  WritableSignal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { MascotNoteComponent } from '../../../shared/components/mascot-note.component';
import { AccountDialogComponent, ConflictingField } from '../components/account-dialog.component';
import { AccountListComponent } from '../components/account-list.component';
import { orderedByName } from '../data/account-grouping';
import {
  AccountTab,
  AccountTabView,
  bankNameOf,
  chosenTab,
  connectionsToCheck,
  currencyCard,
  groupAccounts,
  newestSync,
  soonestCheck,
  tabsOf,
} from '../data/accounts-overview';
import {
  AccountField,
  AccountFormValue,
  buildAccountCreate,
  buildAccountPatch,
  differingFields,
} from '../data/account-patch';
import {
  Account,
  BalanceCorrectionPreview,
  BalanceCorrectionRequest,
  accountTypeKey,
  isKnownToHaveHistory,
} from '../data/account.models';
import { localToday } from '../data/card.models';
import { plainAmount } from '../../bank/data/link-form';
import { CorrectBalanceComponent } from '../components/correct-balance.component';
import { AccountsService } from '../data/accounts.service';
import { CardsService } from '../data/cards.service';
import { CreditUsage, HouseholdCardUsage } from '../../../shared/credit-usage';
import { CurrencyCardComponent } from '../components/currency-card.component';
import { OwedListComponent } from '../components/owed-list.component';
import { AssetsService } from '../../assets/data/assets.service';
import type { NetWorth } from '../../assets/data/asset.models';
import { BankService } from '../../bank/data/bank.service';
import type { BankConnection } from '../../bank/data/bank.models';
import { localDay } from '../../bank/data/bank-check';
import { syncBlockedBy } from '../../bank/data/bank-text';
import { DebtsService } from '../../debt/data/debts.service';
import { handKeptLike } from '../../debt/data/follow-card';
import type { Debt } from '../../debt/data/debt.models';

/** A read beside the list: its rows, or that it failed. `null` before it answers. */
interface Said {
  key: MessageKey;
  params: MessageParams;
}

type Side<T> = { ok: true; value: T } | { ok: false } | null;

/** What the dialog is open for. A `null` account means "add one". */
interface DialogTarget {
  account: Account | null;
}

interface PendingAction {
  kind: 'archive' | 'delete';
  account: Account;
}

/** Where the chosen tab is kept for this browser session: a tab's name, never a figure. */
const TAB_KEY = 'budget-owl.accounts.tab';

/** Each tab's label, heading and one line under it. */
const TAB_TEXT: Readonly<Record<AccountTab, { label: MessageKey; lede: MessageKey }>> = {
  cash: { label: 'accounts.tab.cash', lede: 'accounts.tab.cashLede' },
  cards: { label: 'accounts.tab.cards', lede: 'accounts.tab.cardsLede' },
  loans: { label: 'accounts.tab.loans', lede: 'accounts.tab.loansLede' },
  investments: { label: 'accounts.tab.investments', lede: 'accounts.tab.investmentsLede' },
};

function readRememberedTab(): string | null {
  try {
    return sessionStorage.getItem(TAB_KEY);
  } catch {
    return null;
  }
}

/** How long typing must pause before the server is asked for the figures. */
const PREVIEW_DEBOUNCE_MS = 350;

const FIELD_LABEL_KEY: Readonly<Record<AccountField, MessageKey>> = {
  name: 'accounts.name',
  lastFour: 'accounts.lastFour',
  type: 'accounts.type',
  currency: 'accounts.currency',
  openingBalance: 'accounts.openingBalance',
  archived: 'accounts.state',
};

/**
 * Where the household's money lives.
 *
 * Smart: it fetches, coordinates and holds the state; the components below it take inputs and emit
 * outputs. A failed write leaves the screen as it was and says what happened beside the thing that
 * failed — a refused archive does not empty the list.
 *
 * Three behaviours here are the feature's rules rather than UI taste:
 *
 * - **Nothing is ever totalled across currencies** (ADR-0022). Accounts are grouped by currency
 *   and each group carries its own subtotal. There is no code path that adds two groups together.
 * - **A `409 stale-version` is answered by re-reading and saying what changed**, never by sending
 *   the same version again or quietly adopting the new one. The person chooses which copy wins.
 * - **The role decides what is offered; the server decides what is allowed.** A `VIEWER` sees no
 *   write buttons, and would still be refused with `403 read-only-role` if they reached one.
 */
@Component({
  selector: 'app-accounts-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    AccountListComponent,
    AccountDialogComponent,
    CorrectBalanceComponent,
    ConfirmDialogComponent,
    CurrencyCardComponent,
    OwedListComponent,
    MascotNoteComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './accounts.page.html',
  styleUrl: './accounts.page.css',
})
export class AccountsPage {
  private readonly service = inject(AccountsService);
  private readonly cards = inject(CardsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly debtsService = inject(DebtsService);
  private readonly bankService = inject(BankService);
  private readonly assetsService = inject(AssetsService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  private readonly accounts = signal<readonly Account[]>([]);
  private readonly totalElements = signal(0);
  /**
   * Every card with a limit and the per-currency totals (#64), or `null` when they could not be
   * read (a server a release behind): then the list shows exactly what it did before.
   */
  private readonly cardUsage = signal<HouseholdCardUsage | null>(null);
  private usageTicket = 0;

  protected readonly usageById = computed<ReadonlyMap<string, CreditUsage>>(
    () => new Map((this.cardUsage()?.cards ?? []).map((card) => [card.accountId, card.usage])),
  );
  protected readonly usageTotals = computed(() => this.cardUsage()?.totals ?? []);

  protected readonly showArchived = signal(false);

  /** A `VIEWER` may read everything here and write nothing. The server agrees, and is the gate. */
  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly baseCurrency = computed(() => this.auth.membership()?.baseCurrency ?? '');

  protected readonly active = computed(() => this.accounts().filter((a) => !a.archived));
  protected readonly archived = computed(() => this.accounts().filter((a) => a.archived));

  /** `GET /api/debts`, `GET /api/bank-connections`, `GET /api/net-worth`: each fails on its own. */
  private readonly debts = signal<Side<readonly Debt[]>>(null);
  private readonly connections = signal<Side<readonly BankConnection[]>>(null);
  protected readonly worth = signal<Side<NetWorth>>(null);

  protected readonly debtsFailed = computed(() => this.debts()?.ok === false);

  /**
   * Each open card's hand-kept look-alike in the debt plan (ADR-0092), for the row's **Follow this
   * card**. Empty while the debts are unread or failed: the offer is never a guess on no data.
   */
  protected readonly followsByCard = computed<ReadonlyMap<string, { id: string; name: string }>>(
    () => {
      const debts = this.debts();
      const found = new Map<string, { id: string; name: string }>();
      if (!debts?.ok) {
        return found;
      }
      for (const card of this.accounts()) {
        if (card.type !== 'CREDIT_CARD' || card.archived) {
          continue;
        }
        const debt = handKeptLike(card, this.accounts(), debts.value);
        if (debt) {
          found.set(card.id, { id: debt.id, name: debt.name });
        }
      }
      return found;
    },
  );
  private readonly connectionList = computed(() => {
    const read = this.connections();
    return read?.ok ? read.value : [];
  });

  protected readonly groups = computed(() => {
    const read = this.debts();
    return groupAccounts(this.accounts(), read?.ok ? read.value : [], this.connectionList());
  });
  /**
   * The type tabs (0.9.1): only those holding something, in their fixed order. The choice is kept
   * for the browser session; a remembered tab that is now empty falls back to the first.
   */
  protected readonly tabs = computed(() => tabsOf(this.groups(), this.debtsFailed()));
  private readonly rememberedTab = signal<string | null>(readRememberedTab());
  protected readonly currentTabId = computed(() => chosenTab(this.tabs(), this.rememberedTab()));
  protected readonly tabText = TAB_TEXT;

  /** A tab's linked accounts: the bank line and *Check now* go with them. */
  protected linkedIn(tab: AccountTabView): readonly Account[] {
    return tab.accounts.filter((account) => !!account.bank);
  }

  protected selectTab(id: AccountTab): void {
    this.rememberedTab.set(id);
    try {
      sessionStorage.setItem(TAB_KEY, id);
    } catch {
      // Storage refused (a private window): the choice holds until the page is left.
    }
  }

  protected onTabKey(event: KeyboardEvent): void {
    const ids = this.tabs().map((tab) => tab.id);
    const at = ids.indexOf(this.currentTabId() ?? ids[0]);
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
    this.selectTab(ids[to]);
    const list = (event.currentTarget as HTMLElement | null)?.closest('[role="tablist"]');
    list?.querySelector<HTMLElement>(`#accounts-tab-${ids[to]}`)?.focus();
  }

  protected readonly bankNames = computed(
    () =>
      new Map(
        this.groups()
          .linked.map((account) => [account.id, bankNameOf(account.id, this.connectionList())])
          .filter((entry): entry is [string, string] => entry[1] !== null),
      ),
  );
  protected readonly currency = computed(() => currencyCard(this.accounts(), this.baseCurrency()));
  /** Bank connections are in use here: the empty state offers linking one. */
  protected readonly bankAvailable = computed(() => this.connections()?.ok === true);

  /** "Last check today at 6:00 AM." from the newest `bank.lastSyncedAt`. */
  protected readonly lastCheck = computed(() =>
    this.when(
      newestSync(this.groups().linked),
      'accounts.linked.lastToday',
      'accounts.linked.lastOn',
    ),
  );
  /** "Next check around 12:00 PM." from the soonest scheduled check. */
  protected readonly nextCheck = computed(() =>
    this.when(
      soonestCheck(this.connectionList()),
      'accounts.linked.nextToday',
      'accounts.linked.nextOn',
    ),
  );
  /** Why *Check now* is held, as on Banks: the first connection's reason, when every one is held. */
  protected readonly checkHeld = computed<MessageKey | null>(() => {
    const asked = connectionsToCheck(this.connectionList());
    const reasons = asked.map((connection) => syncBlockedBy(connection));
    return asked.length > 0 && reasons.every((reason) => reason !== null) ? reasons[0] : null;
  });
  protected readonly checking = signal(false);

  /** The server paginates. Saying so beats quietly showing part of a list of money. */
  protected readonly notShown = computed(() =>
    Math.max(0, this.totalElements() - this.accounts().length),
  );
  /** Two keys rather than "1 more accounts": the message catalogue has no plural machinery. */
  protected readonly notShownKey = computed<MessageKey>(() =>
    this.notShown() === 1 ? 'accounts.notShownOne' : 'accounts.notShown',
  );

  protected readonly dialog = signal<DialogTarget | null>(null);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly conflict = signal<readonly ConflictingField[] | null>(null);
  /** The server's copy, fetched when a conflict was found. */
  private latest: Account | null = null;
  /** What was typed when the conflict happened, so "keep mine" has something to keep. */
  private submittedForm: AccountFormValue | null = null;

  protected readonly currencyLocked = computed(() => {
    const account = this.dialog()?.account;
    return account ? isKnownToHaveHistory(account) : false;
  });

  /** Correct balance (#133). The preview is the server's; nothing here works out a figure. */
  protected readonly today = localToday();
  protected readonly correction = signal<Account | null>(null);
  protected readonly correctionPrefill = signal<BalanceCorrectionRequest | null>(null);
  protected readonly correctionPreview = signal<BalanceCorrectionPreview | null>(null);
  protected readonly correctionPreviewing = signal(false);
  protected readonly correctionPreviewError = signal<ApiError | null>(null);
  protected readonly correctionMatches = signal(false);
  protected readonly correctionBusy = signal(false);
  protected readonly correctionError = signal<ApiError | null>(null);
  /** Bumped on every change, so an answer for what was typed a moment ago is dropped. */
  private previewTicket = 0;
  private previewTimer: ReturnType<typeof setTimeout> | undefined;

  protected readonly busyId = signal<string | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);

  /** Which account the {@link actionError} is about, so the alert can name it. */
  protected readonly actionErrorAccount = signal<string | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);
  protected readonly pending = signal<PendingAction | null>(null);

  protected readonly confirmText = computed(() => {
    const action = this.pending();
    if (!action) {
      return null;
    }
    const name = action.account.name;
    return action.kind === 'archive'
      ? {
          heading: this.i18n.t('accounts.archiveHeading', { name }),
          message: this.i18n.t('accounts.archiveMessage'),
          action: this.i18n.t('accounts.archive'),
          // Reversible, so it does not wear the colour that means "this cannot be undone".
          tone: 'ordinary' as const,
        }
      : {
          heading: this.i18n.t('accounts.deleteHeading', { name }),
          message: this.i18n.t('accounts.deleteMessage'),
          tone: 'destructive' as const,
          action: this.i18n.t('accounts.delete'),
        };
  });

  constructor() {
    void this.load();
    void this.readSides();
    // Whenever the list changes (a load, a limit edited, a card archived), usage follows it.
    effect(() => {
      if (this.accounts().length > 0) {
        untracked(() => void this.readUsage());
      }
    });
  }

  private when(at: string | null, today: MessageKey, other: MessageKey): Said | null {
    if (!at) {
      return null;
    }
    const time = this.i18n.formatTime(at);
    return localDay(new Date(at)) === localDay(new Date())
      ? { key: today, params: { time } }
      : { key: other, params: { date: this.i18n.formatDate(at), time } };
  }

  protected totalParams(total: CreditUsage): MessageParams {
    return {
      percent: this.i18n.formatPercent(total.utilization),
      limit: this.i18n.formatMoney(total.creditLimit, total.currency),
      available: this.i18n.formatMoney(total.available, total.currency),
    };
  }

  /** The three reads beside the list. A failure hides or marks only its own card. */
  private async readSides(): Promise<void> {
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      return;
    }
    await Promise.all([
      this.readSide(
        this.debts,
        () => this.debtsService.list(),
        (list) => list.debts,
      ),
      this.readSide(
        this.connections,
        () => this.bankService.connections(),
        (page) => page.content,
      ),
      this.readSide(
        this.worth,
        () => this.assetsService.netWorth(),
        (worth) => worth,
      ),
    ]);
  }

  private async readSide<R, T>(
    into: WritableSignal<Side<T>>,
    read: () => Observable<R>,
    pick: (answer: R) => T,
  ): Promise<void> {
    try {
      into.set({ ok: true, value: pick(await firstValueFrom(read())) });
    } catch {
      into.set({ ok: false });
    }
  }

  protected retryDebts(): void {
    void this.readSide(
      this.debts,
      () => this.debtsService.list(),
      (list) => list.debts,
    );
  }

  /** *Check now*: each connection with a linked account, as Banks does; held ones are skipped. */
  protected async checkNow(): Promise<void> {
    if (this.checking()) {
      return;
    }
    this.checking.set(true);
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    this.notice.set(null);
    try {
      for (const connection of connectionsToCheck(this.connectionList())) {
        if (syncBlockedBy(connection) === null) {
          await firstValueFrom(this.bankService.sync(connection.id));
        }
      }
      this.notice.set('accounts.linked.checked');
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.checking.set(false);
      await Promise.all([
        this.refresh(),
        this.readSide(
          this.connections,
          () => this.bankService.connections(),
          (page) => page.content,
        ),
      ]);
    }
  }

  /** Beside the list: failing to read it never fails the page, and a stale answer is dropped. */
  private async readUsage(): Promise<void> {
    const ticket = ++this.usageTicket;
    try {
      const usage = await firstValueFrom(this.cards.usage());
      if (ticket === this.usageTicket) {
        this.cardUsage.set(usage);
      }
    } catch {
      if (ticket === this.usageTicket) {
        this.cardUsage.set(null);
      }
    }
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      // Signed in, but nobody has added them to the household. Not an error.
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      const page = await firstValueFrom(this.service.list());
      this.accounts.set(orderedByName(page.content));
      this.totalElements.set(page.totalElements);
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

  protected toggleArchived(): void {
    this.showArchived.update((shown) => !shown);
  }

  protected openAdd(): void {
    this.resetDialogState();
    this.dialog.set({ account: null });
  }

  protected openEdit(account: Account): void {
    this.resetDialogState();
    this.dialog.set({ account });
  }

  protected openCorrection(account: Account): void {
    this.resetDialogState();
    this.notice.set(null);
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    this.resetCorrectionFigures();
    this.correctionError.set(null);
    this.correctionPrefill.set(null);
    this.correction.set(account);
  }

  /** The same action, starting from what the bank said and the day it said it (rule 32). */
  protected openBankCorrection(account: Account): void {
    const bank = account.bank;
    if (!bank?.balance) {
      return;
    }
    this.openCorrection(account);
    this.correctionPrefill.set({
      statedBalance: plainAmount(bank.balance),
      asOf: bank.asOfDate,
    });
  }

  protected closeCorrection(): void {
    this.previewTicket += 1;
    clearTimeout(this.previewTimer);
    this.correction.set(null);
    this.resetCorrectionFigures();
    this.correctionError.set(null);
  }

  private resetCorrectionFigures(): void {
    this.correctionPreview.set(null);
    this.correctionPreviewing.set(false);
    this.correctionPreviewError.set(null);
    this.correctionMatches.set(false);
  }

  /** The form changed: forget the old figures at once, ask for new ones once typing pauses. */
  protected previewCorrection(request: BalanceCorrectionRequest | null): void {
    const account = this.correction();
    const ticket = ++this.previewTicket;
    clearTimeout(this.previewTimer);
    this.resetCorrectionFigures();
    if (!account || !request) {
      return;
    }
    this.correctionPreviewing.set(true);
    this.previewTimer = setTimeout(() => {
      void this.fetchPreview(account.id, request, ticket);
    }, PREVIEW_DEBOUNCE_MS);
  }

  private async fetchPreview(
    id: string,
    request: BalanceCorrectionRequest,
    ticket: number,
  ): Promise<void> {
    try {
      const preview = await firstValueFrom(this.service.previewCorrection(id, request));
      if (ticket === this.previewTicket) {
        this.correctionPreview.set(preview);
      }
    } catch (thrown) {
      if (ticket === this.previewTicket) {
        this.correctionPreviewError.set(asApiError(thrown));
      }
    } finally {
      if (ticket === this.previewTicket) {
        this.correctionPreviewing.set(false);
      }
    }
  }

  protected async submitCorrection(request: BalanceCorrectionRequest): Promise<void> {
    const account = this.correction();
    if (!account || this.correctionBusy()) {
      return;
    }
    this.correctionBusy.set(true);
    this.correctionError.set(null);
    try {
      const result = await firstValueFrom(this.service.correctBalance(account.id, request));
      this.replace({ ...account, balance: result.balance });
      this.closeCorrection();
      this.notice.set('accounts.correctBalance.saved');
      await this.refresh();
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 422 && error.code === 'balance-already-matches') {
        this.correctionMatches.set(true);
      } else {
        this.correctionError.set(error);
      }
    } finally {
      this.correctionBusy.set(false);
    }
  }

  /** Re-reads the list quietly, so the balance shown is the server's and not a patched copy. */
  private async refresh(): Promise<void> {
    try {
      const page = await firstValueFrom(this.service.list());
      this.accounts.set(orderedByName(page.content));
      this.totalElements.set(page.totalElements);
    } catch {
      // The patched balance stays; the next visit reads the list again.
    }
  }

  /** A linked account is unlinked first (bank-connections.md); the alert links there. */
  protected readonly bankLinked = computed(
    () => this.actionError()?.code === 'account-bank-linked',
  );

  /** A notice is about the last thing that happened, and that moment has passed. */
  private forgetNotice(): void {
    this.notice.set(null);
  }

  protected closeDialog(): void {
    this.dialog.set(null);
    this.resetDialogState();
  }

  protected async submit(form: AccountFormValue): Promise<void> {
    const target = this.dialog();
    if (!target) {
      return;
    }
    this.submittedForm = form;
    await this.save(target.account, form);
  }

  /** "Load the latest": the server's copy replaces the form, their edit is discarded knowingly. */
  protected useLatest(): void {
    if (!this.latest) {
      return;
    }
    this.conflict.set(null);
    this.dialogError.set(null);
    this.dialog.set({ account: this.latest });
  }

  /** "Keep mine": the same edit, now against the version they have been shown. Not silent. */
  protected async overwrite(): Promise<void> {
    const latest = this.latest;
    const form = this.submittedForm;
    if (!latest || !form) {
      return;
    }
    this.conflict.set(null);
    await this.save(latest, form);
  }

  private async save(target: Account | null, form: AccountFormValue): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target) {
        const saved = await firstValueFrom(
          this.service.update(target.id, buildAccountPatch(target, form)),
        );
        this.replace(saved);
        this.finish('accounts.saved');
      } else {
        const created = await firstValueFrom(this.service.create(buildAccountCreate(form)));
        this.accounts.update((all) => orderedByName([...all, created]));
        this.totalElements.update((total) => total + 1);
        this.finish('accounts.added');
      }
    } catch (thrown) {
      const error = asApiError(thrown);
      if (target && error.status === 409 && error.code === 'stale-version') {
        await this.explainConflict(target);
      } else {
        this.dialogError.set(error);
      }
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /**
   * Somebody else saved first. Re-read, show the list the new truth, and tell the person which
   * fields moved and what they now say — then stop, because the next move is theirs.
   */
  private async explainConflict(opened: Account): Promise<void> {
    try {
      const latest = await firstValueFrom(this.service.get(opened.id));
      this.latest = latest;
      this.replace(latest);
      this.conflict.set(
        differingFields(opened, latest).map((field) => ({
          labelKey: FIELD_LABEL_KEY[field],
          value: this.describe(field, latest),
        })),
      );
    } catch (thrown) {
      // The re-read failed too (it may have been deleted). Say that, rather than inventing a diff.
      this.dialogError.set(asApiError(thrown));
    }
  }

  private describe(field: AccountField, account: Account): string {
    switch (field) {
      case 'name':
        return account.name;
      case 'lastFour':
        return account.lastFour ?? this.i18n.t('accounts.lastFourNone');
      case 'type':
        return this.i18n.t(accountTypeKey(account.type));
      case 'currency':
        return account.currency;
      case 'openingBalance':
        return this.i18n.formatMoney(account.openingBalance, account.currency);
      case 'archived':
        return this.i18n.t(account.archived ? 'accounts.archivedTag' : 'accounts.activeTag');
    }
  }

  protected askToArchive(account: Account): void {
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    this.notice.set(null);
    this.pending.set({ kind: 'archive', account });
  }

  protected askToDelete(account: Account): void {
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    this.notice.set(null);
    this.pending.set({ kind: 'delete', account });
  }

  protected cancelPending(): void {
    this.pending.set(null);
  }

  protected async confirmPending(): Promise<void> {
    const action = this.pending();
    if (!action) {
      return;
    }
    const { kind, account } = action;
    this.busyId.set(account.id);
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    try {
      if (kind === 'archive') {
        this.replace(await firstValueFrom(this.service.archive(account.id)));
        this.notice.set('accounts.archivedNotice');
      } else {
        await firstValueFrom(this.service.remove(account.id));
        this.accounts.update((all) => all.filter((one) => one.id !== account.id));
        this.totalElements.update((total) => Math.max(0, total - 1));
        this.notice.set('accounts.deletedNotice');
      }
      this.pending.set(null);
    } catch (thrown) {
      // `account-not-empty` lands here: the sentence it renders names archiving as the way out.
      // The alert sits at the top of the card rather than beside the row that was refused, so with
      // several accounts it has to say which one it means — otherwise the reader is left matching
      // a refusal to an action they took a moment ago.
      this.pending.set(null);
      this.actionErrorAccount.set(account.name);
      this.actionError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
    }
  }

  /** Un-archiving loses nothing, so it does not ask first. */
  protected async unarchive(account: Account): Promise<void> {
    this.busyId.set(account.id);
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    this.notice.set(null);
    try {
      this.replace(await firstValueFrom(this.service.unarchive(account.id)));
      this.notice.set('accounts.unarchivedNotice');
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
    }
  }

  private replace(saved: Account): void {
    this.accounts.update((all) =>
      orderedByName(all.map((one) => (one.id === saved.id ? saved : one))),
    );
  }

  /** Close first, then say what happened: closing forgets the previous notice. */
  private finish(notice: MessageKey): void {
    this.closeDialog();
    this.actionError.set(null);
    this.actionErrorAccount.set(null);
    this.notice.set(notice);
  }

  private resetDialogState(): void {
    this.forgetNotice();
    this.dialogError.set(null);
    this.conflict.set(null);
    this.latest = null;
    this.submittedForm = null;
  }
}
