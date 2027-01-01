import { MascotNoteComponent } from '../../../shared/components/mascot-note.component';
import { SheetComponent } from '../../../shared/components/sheet.component';
import { BankPairsService } from '../../bank/data/bank-pairs.service';
import { syncSummary } from '../../bank/data/sync-summary';
import { IconComponent } from '../../../shared/components/icon.component';
import { BankService } from '../../bank/data/bank.service';
import { StatementNamesService } from '../../bills/data/statement-names';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  effect,
  untracked,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { PageAction, pageAction } from '../../../core/shell/page-action';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { currentPeriod, shiftPeriod } from '../../../core/period';
import { LastAccountService } from '../../../core/last-account.service';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { DebtsService } from '../../debt/data/debts.service';
import { Category } from '../../categories/data/category.models';
import { CategoriesService } from '../../categories/data/categories.service';
import { pickableCategories } from '../../categories/data/category-tree';
import { Tag, hasTagName } from '../../categories/data/tag.models';
import { TagsService } from '../../categories/data/tags.service';
import { Envelope } from '../../envelopes/data/envelope.models';
import { EnvelopesService } from '../../envelopes/data/envelopes.service';
import { GoalsService } from '../../goals/data/goals.service';
import { BillsService } from '../../bills/data/bills.service';
import { AssetsService } from '../../assets/data/assets.service';
import { MovesService } from '../../assets/data/moves.service';
import { MoveTarget } from '../data/transaction-patch';
import {
  CategoryPick,
  DetailPanelComponent,
  PayeeCategory,
} from '../components/detail-panel.component';
import { DuplicateWarningComponent } from '../components/duplicate-warning.component';
import { PlanLinkPanelComponent } from '../components/plan-link-panel.component';
import { PutInEnvelopeComponent } from '../components/put-in-envelope.component';
import { TransactionDialogComponent } from '../components/transaction-dialog.component';
import { TransactionListComponent } from '../components/transaction-list.component';
import { PairDialogComponent, PairFilter } from '../components/pair-dialog.component';
import { CardPaymentNoticeComponent } from '../../accounts/components/card-payment-notice.component';
import { PayACardSheetComponent } from '../../accounts/pages/pay-a-card-sheet.component';
import { GoalChoice, TransferDialogComponent } from '../components/transfer-dialog.component';
import {
  TransactionFormValue,
  buildTransactionCreate,
  buildTransactionPatch,
  movedTo,
  patchIsEmpty,
  signedAmount,
} from '../data/transaction-patch';
import {
  DayTotal,
  Ledger,
  LedgerQuery,
  LedgerSource,
  Transaction,
  isLedgerSource,
  transferGroupIdOf,
} from '../data/transaction.models';
import {
  AttachRequest,
  DuplicateMatch,
  PlanCandidateQuery,
  PlanCandidates,
} from '../data/plan-link.models';
import { PlanLinkService } from '../data/plan-link.service';
import { TransactionsService } from '../data/transactions.service';
import {
  NO_SIGNALS,
  RowSignals,
  dayTotalsByDate,
  payeeCategoryIds,
  signalsFrom,
} from '../data/timeline';
import {
  TransferFormValue,
  buildTransferCreate,
  buildTransferPatch,
  isCrossCurrency,
  transferPatchIsEmpty,
} from '../data/transfer-patch';
import { isOpenCard } from '../../accounts/data/card-payment.models';
import { Transfer } from '../data/transfer.models';
import { TransfersService } from '../data/transfers.service';

/** What the dialog is open for. A `null` transaction means "record one". */
interface DialogTarget {
  transaction: Transaction | null;
}

/** What the transfer sheet is open for. A `null` transfer means "move money". */
interface TransferTarget {
  transfer: Transfer | null;
}

/**
 * A transfer somebody asked to delete, with the leg they clicked.
 *
 * Both halves are needed: the group id is what `DELETE` takes, and the leg is what the row's busy
 * state and any error are about.
 */
interface PendingTransferDelete {
  transferGroupId: string;
  leg: Transaction;
}

/**
 * The ledger: what actually happened to the household's money.
 *
 * Smart: it fetches, coordinates and holds the state; the list and dialog below take inputs and
 * emit outputs. A failed write leaves the screen as it was.
 *
 * Four behaviours here are the feature's rules rather than UI taste:
 *
 * - **Nothing is totalled across currencies** (ADR-0022). The page total comes from the server and
 *   is absent when a page mixes them. There is no addition in this component.
 * - **"Needs a category" is a filter you can stand in**, because it is the work queue that turns a
 *   pile of transactions into a budget. It is a separate flag from the category filter, since "any
 *   category" and "no category" are different questions.
 * - **Archived accounts are not offered for new entries.** The server refuses with `409
 *   account-archived`; the picker simply does not list them.
 * - **The role decides what is offered; the server decides what is allowed.** A `VIEWER` sees no
 *   write buttons and would still be refused with `403 read-only-role`.
 * - **A transfer is one thing with two rows in this list** (ADR-0033). Both legs appear, because an
 *   account whose balance moved for no visible reason is a bug report, but Edit and Delete on
 *   either of them go to the transfer's own endpoints: a leg on its own is refused with `409
 *   transfer-leg-not-separate`.
 */
/** How long the form's date, account or payee sit still before the bill list is asked for. */
const FORM_PLAN_DEBOUNCE_MS = 300;

@Component({
  selector: 'app-transactions-page',
  imports: [
    RouterLink,
    IconComponent,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ErrorAlertComponent,
    DetailPanelComponent,
    SheetComponent,
    MascotNoteComponent,
    NoHouseholdComponent,
    TransactionListComponent,
    TransactionDialogComponent,
    TransferDialogComponent,
    PayACardSheetComponent,
    CardPaymentNoticeComponent,
    PairDialogComponent,
    ConfirmDialogComponent,
    PutInEnvelopeComponent,
    PlanLinkPanelComponent,
    DuplicateWarningComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './transactions.page.html',
  styleUrl: './transactions.page.css',
})
export class TransactionsPage {
  private readonly service = inject(TransactionsService);
  private readonly router = inject(Router);
  private readonly planLinks = inject(PlanLinkService);
  private readonly transfersService = inject(TransfersService);
  private readonly accountsService = inject(AccountsService);
  private readonly categoriesService = inject(CategoriesService);
  private readonly tagsService = inject(TagsService);
  private readonly debtsService = inject(DebtsService);
  private readonly envelopesService = inject(EnvelopesService);
  private readonly goalsService = inject(GoalsService);
  private readonly billsService = inject(BillsService);
  private readonly moves = inject(MovesService);
  private readonly assetsService = inject(AssetsService);
  private readonly lastAccount = inject(LastAccountService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly bankPairs = inject(BankPairsService);
  private readonly bank = inject(BankService);
  private readonly statementNames = inject(StatementNamesService);
  private readonly injector = inject(Injector);

  /**
   * What *Needs you* asks about rows on this page, for their chips. Any read that fails, an older
   * server's included, leaves the rows without its questions.
   */
  protected readonly signals = signal<RowSignals>(NO_SIGNALS);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  private readonly ledger = signal<Ledger | null>(null);
  /** The pages before the newest one, kept as **Show more** appends. */
  private readonly earlierRows = signal<readonly Transaction[]>([]);
  /** Those pages' day totals, so a day header keeps its figure once the next page is read. */
  private readonly earlierDayTotals = signal<readonly DayTotal[]>([]);
  protected readonly loadingMore = signal(false);
  /** How many rows the current filters leave with no category, for its chip and the mascot note. */
  protected readonly uncategorisedCount = signal(0);
  /** Nothing recorded at all, whatever the filters: the first-run sentence instead of a list. */
  protected readonly neverRecorded = signal(false);
  protected readonly usesBanks = signal(false);
  protected readonly accounts = signal<readonly Account[]>([]);
  /** Whether any account is linked to a bank, so the New from your bank filter means something. */
  protected readonly anyLinked = computed(() => this.accounts().some((account) => !!account.bank));
  /**
   * *"Synced today at 4:01 AM · CITI, Riverbank"* under the lede, or which bank is behind (0.9.1, owner
   * request 4). From each linked account's `bank`, as the account's own lines are; `null` when no
   * open account is linked, so a household without bank sync sees nothing.
   */
  protected readonly syncLine = computed(() =>
    syncSummary(
      this.accounts(),
      {
        date: (iso) => this.i18n.formatDate(iso),
        time: (iso) => this.i18n.formatTime(iso),
        yourBank: this.i18n.t('bank.status.yourBank'),
        list: (names) =>
          new Intl.ListFormat(this.i18n.locale(), { type: 'unit', style: 'short' }).format(names),
      },
      new Date(),
    ),
  );
  protected readonly categories = signal<readonly Category[]>([]);

  /** The live filter. Every change re-queries from page 0: a filtered page 3 is meaningless. */
  protected readonly filterAccountId = signal('');
  protected readonly filterCategoryId = signal('');
  /**
   * Opens pressed when the link that brought the member here asked for it —
   * `/transactions?filter=uncategorised` from Insights' "Give them a category". The queue is how
   * that figure gets smaller (docs/features/reporting.md, decision 4).
   */
  protected readonly filterUncategorised = signal(
    inject(ActivatedRoute).snapshot.queryParamMap.get('filter') === 'uncategorised',
  );
  /** The month in view by default, first day to last (transactions.md). */
  private readonly monthStart = `${currentPeriod()}-01`;
  private readonly monthEnd = lastDayOf(currentPeriod());
  protected readonly filterFrom = signal(this.monthStart);
  protected readonly filterTo = signal(this.monthEnd);
  protected readonly filterSearch = signal('');
  /** Only rows with this tag; the ledger then also says the tag's total across every page. */
  protected readonly filterTagId = signal('');
  /** `?payeeId=`, from a payee chosen in the jump bar: one payee's rows, asked by id. */
  protected readonly filterPayeeId = signal('');
  /** The filtered payee's name, from the rows it matched; null before any row is in. */
  protected readonly filterPayeeName = computed(() => {
    const id = this.filterPayeeId();
    return id === ''
      ? null
      : (this.ledger()?.content.find((row) => row.payeeId === id)?.payeeName ?? null);
  });
  /** *From your bank* or *Typed by hand*; `''` is both. One at a time. */
  protected readonly filterSource = signal<LedgerSource | ''>('');
  /**
   * Only the rows New from the bank (#184, rule 33d): `?newFromBank=1`, from an account's
   * *"2 new transactions from your bank"*. Sent to the server as `newFromBank=true`.
   */
  protected readonly filterNewFromBank = signal(false);
  /**
   * Rows shown as New during this visit. Telling the server they were seen moves the caller's mark,
   * so a re-read would no longer flag them; they keep their marker until the page is left.
   */
  private readonly shownNew = new Set<string>();
  /** The newest `createdAt` already sent as seen, so each load sends it at most once. */
  private seenThrough: number | null = null;
  protected readonly page = signal(0);

  /** The household's tags, for the filter and the form's suggestions. Empty on an older server. */
  protected readonly tags = signal<readonly Tag[]>([]);
  protected readonly tagNames = computed(() => this.tags().map((tag) => tag.name));
  protected readonly filterTagName = computed(
    () => this.tags().find((tag) => tag.id === this.filterTagId())?.name ?? '',
  );

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly transactions = computed(() => [
    ...this.earlierRows(),
    ...(this.ledger()?.content ?? []),
  ]);
  protected readonly hasMore = computed(() => this.page() + 1 < (this.ledger()?.totalPages ?? 0));
  /** Whether the answer is about a tag, so the line under the list can say its total. */
  protected readonly showsTagTotal = computed(
    () => this.filterTagId() !== '' && this.ledger()?.tagTotal !== undefined,
  );
  protected readonly tagTotal = computed(() => this.ledger()?.tagTotal ?? null);
  /**
   * The server answers `source` and `payeeId` from the release that sends `dayTotals` (0.9.0). An
   * older one would ignore `source` and list everything under a chip that says otherwise, so the
   * two source chips are drawn only when the ledger says it has them.
   */
  protected readonly sourceAvailable = computed(() => this.ledger()?.dayTotals !== undefined);
  /** The day headers' totals, as the server sent them for every page shown. */
  protected readonly dayTotals = computed(() =>
    dayTotalsByDate([...this.earlierDayTotals(), ...(this.ledger()?.dayTotals ?? [])]),
  );
  protected readonly tagTotalCurrency = computed(() => this.ledger()?.tagTotalCurrency ?? '');

  /** Only unarchived accounts may take a new transaction. */
  protected readonly openAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived),
  );
  protected readonly pickableCategories = computed(() => pickableCategories(this.categories()));

  /** Whether any filter is set, so the empty state can say "no matches" rather than "none yet". */
  protected readonly filtered = computed(
    () =>
      this.filterAccountId() !== '' ||
      this.filterCategoryId() !== '' ||
      this.filterUncategorised() ||
      this.filterFrom() !== this.monthStart ||
      this.filterTo() !== this.monthEnd ||
      this.filterSearch().trim() !== '' ||
      this.filterTagId() !== '' ||
      this.filterSource() !== '' ||
      this.filterPayeeId() !== '' ||
      this.filterNewFromBank(),
  );

  /** `YYYY-MM` when the dates are one whole month, the chip's value; else empty. */
  protected readonly filterMonth = computed(() => {
    const from = this.filterFrom();
    const to = this.filterTo();
    if (!/^\d{4}-\d{2}-01$/.test(from)) {
      return '';
    }
    const month = from.slice(0, 7);
    return to === lastDayOf(month) ? month : '';
  });
  /** Whole months, one or more back to back: what the end line and **Show July** can extend. */
  protected readonly wholeMonths = computed(() => {
    const from = this.filterFrom();
    const to = this.filterTo();
    return (
      /^\d{4}-\d{2}-01$/.test(from) &&
      /^\d{4}-\d{2}-\d{2}$/.test(to) &&
      to === lastDayOf(to.slice(0, 7)) &&
      from <= to
    );
  });
  protected readonly customDates = computed(
    () =>
      this.filterMonth() === '' &&
      !this.wholeMonths() &&
      (this.filterFrom() !== '' || this.filterTo() !== ''),
  );
  protected readonly earlierMonthName = computed(() =>
    this.i18n.formatMonthName(Number(shiftPeriod(this.filterFrom().slice(0, 7), -1).slice(5))),
  );

  // ---------------------------------------------------------------------- the detail panel

  private readonly selectedId = signal<string | null>(null);
  /** The row as chosen, until the list it came from has it again after a re-read. */
  private readonly chosen = signal<Transaction | null>(null);
  protected readonly selected = computed(() => {
    const id = this.selectedId();
    return id === null ? null : (this.transactions().find((row) => row.id === id) ?? this.chosen());
  });
  /** The other leg of a transfer the timeline drew as one row. */
  protected readonly selectedPartner = computed(() => {
    const row = this.selected();
    const group = row === null ? null : transferGroupIdOf(row);
    if (group === null || !this.showAccountColumn()) {
      return null;
    }
    return (
      this.transactions().find((leg) => leg.id !== row!.id && transferGroupIdOf(leg) === group) ??
      null
    );
  });
  protected readonly selectedAccount = computed(
    () => this.accounts().find((account) => account.id === this.selected()?.accountId) ?? null,
  );
  protected readonly selectedEnvelopes = computed(() => {
    const row = this.selected();
    return row ? (this.envelopesByPeriod()[row.date.slice(0, 7)] ?? []) : [];
  });

  /** Opens the panel on a row: its month's envelopes and, for a writer, what it might pay. */
  protected async select(row: Transaction): Promise<void> {
    this.closePlanLink();
    this.chosen.set(row);
    this.selectedId.set(row.id);
    void this.ensureEnvelopes(row.date.slice(0, 7));
    if (!this.canWrite() || row.transfer || row.balanceCorrection === true) {
      return;
    }
    void this.loadPayeeHistory(row);
    try {
      const found = await firstValueFrom(this.planLinks.candidates(row.id));
      if (this.selectedId() === row.id && this.planTarget() === null) {
        this.planCandidates.set(found);
      }
    } catch {
      // The row says "Nothing due near this date"; Match asks again and shows its own error.
    }
  }

  /** Closes the panel; the sheet puts focus back on the row it was opened from. */
  protected closePanel(): void {
    this.closePlanLink();
    this.selectedId.set(null);
    this.chosen.set(null);
    this.payeeHistory.set(null);
  }

  /** The open row's payee's latest rows, for *What was it?*; `null` until read, or for none. */
  private readonly payeeHistory = signal<{
    readonly rowId: string;
    readonly rows: readonly Transaction[];
  } | null>(null);

  /**
   * Up to two categories the payee was filed under before, newest first, named as the picker names
   * them. Worked out against the row as it is now, so the one just picked drops out.
   */
  protected readonly payeeCategories = computed((): readonly PayeeCategory[] => {
    const row = this.selected();
    const history = this.payeeHistory();
    if (row === null || history === null || history.rowId !== row.id || !this.canWrite()) {
      return [];
    }
    const known = new Map(this.pickableCategories().map((category) => [category.id, category]));
    return payeeCategoryIds(history.rows, row, new Set(known.keys())).map((id) => {
      const category = known.get(id)!;
      return {
        id,
        label: category.parentName
          ? this.i18n.t('transactions.categoryPath', {
              parent: category.parentName,
              name: category.name,
            })
          : category.name,
      };
    });
  });

  /**
   * Reads the payee's rows when the panel opens on one. A row filed by its splits, or moved to an
   * investment, is not offered one tap to a category. A failure leaves only **Other…**.
   */
  private async loadPayeeHistory(row: Transaction): Promise<void> {
    this.payeeHistory.set(null);
    const payeeId = row.payeeId;
    if (!payeeId || row.investment || (row.splits ?? []).length > 0) {
      return;
    }
    try {
      const page = await firstValueFrom(this.service.payeeHistory(payeeId));
      if (this.selectedId() === row.id) {
        // Narrowed here as well: a server older than `payeeId` answers with everybody's rows.
        this.payeeHistory.set({
          rowId: row.id,
          rows: page.content.filter((one) => one.payeeId === payeeId),
        });
      }
    } catch {
      // Other… still files it.
    }
  }

  /**
   * A *What was it?* chip: the write the edit form makes when only the category changed, the
   * version read and the category, nothing else. A synced row's amount, date and account are not
   * in it, so the bank's figures are left as they are.
   */
  protected async pickCategory(pick: CategoryPick): Promise<void> {
    const row = pick.transaction;
    await this.run(
      row,
      () => this.service.update(row.id, { version: row.version, categoryId: pick.categoryId }),
      'transactions.updated',
    );
    if (this.actionError() !== null) {
      await this.reloadLedger();
    }
  }

  /** The panel's accessible name: the payee, or the account for a row with none. */
  protected panelLabel(row: Transaction): string {
    return row.payeeName ?? row.accountName;
  }

  /**
   * Back from Match to the panel: the candidates stay, so the match row keeps saying what the
   * server suggested rather than "Nothing due near this date".
   */
  protected backFromMatch(): void {
    this.planTarget.set(null);
    this.planError.set(null);
  }

  protected openMatch(): void {
    const row = this.selected();
    if (row) {
      void this.openPlanLink(row);
    }
  }

  /** Delete, from Edit's footer: asked to confirm, as from anywhere else. */
  protected deleteFromEdit(row: Transaction): void {
    this.closeDialog();
    this.askToDelete(row);
  }

  /** Up to three payees from the rows already loaded, newest first, for *Add spending*. */
  protected readonly recentPayees = computed(() => {
    const names: string[] = [];
    for (const row of this.transactions()) {
      if (row.payeeName && !row.transfer && !names.includes(row.payeeName)) {
        names.push(row.payeeName);
      }
      if (names.length === 3) {
        break;
      }
    }
    return names;
  });

  /** With the ledger filtered to one account, the per-row account column is noise. */
  protected readonly showAccountColumn = computed(() => this.filterAccountId() === '');

  /**
   * Pre-selects the filtered account when recording a new transaction, else the one this person
   * recorded against last on this device.
   */
  protected readonly defaultAccountId = computed(() => {
    if (this.filterAccountId() !== '') {
      return this.filterAccountId();
    }
    const remembered = this.lastAccount.pick('transaction', this.openAccounts());
    return remembered === '' ? null : remembered;
  });

  /** The envelopes' currency, which is the household's. */
  protected readonly baseCurrency = computed(() => this.auth.membership()?.baseCurrency ?? '');

  /** Open envelopes per month, `YYYY-MM`, fetched as a form or a row asks for them. */
  private readonly envelopesByPeriod = signal<Readonly<Record<string, readonly Envelope[]>>>({});
  private readonly dialogPeriod = signal('');
  protected readonly dialogEnvelopes = computed(
    () => this.envelopesByPeriod()[this.dialogPeriod()] ?? [],
  );

  /** Today as `YYYY-MM-DD`, in the viewer's own zone — a date is a calendar question. */
  protected readonly today = computed(() => {
    const now = new Date();
    const month = `${now.getMonth() + 1}`.padStart(2, '0');
    const day = `${now.getDate()}`.padStart(2, '0');
    return `${now.getFullYear()}-${month}-${day}`;
  });

  protected readonly dialog = signal<DialogTarget | null>(null);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly payeeSuggestions = signal<readonly string[]>([]);

  protected readonly busyId = signal<string | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly actionErrorSubject = signal<string | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);
  protected readonly pendingDelete = signal<Transaction | null>(null);
  /**
   * The move back from savings the payment being deleted has (#212): one it recorded is removed
   * with it, the bank's transfer it linked is only unlinked, and the confirmation says which in
   * one line. `null` for every other row.
   */
  protected readonly pendingDeleteMove = signal<{
    amount: string;
    account: string;
    recorded: boolean;
  } | null>(null);

  protected readonly confirmText = computed(() => {
    const target = this.pendingDelete();
    if (!target) {
      return null;
    }
    return {
      heading: this.i18n.t('transactions.deleteHeading'),
      message: this.deleteMessage(target),
      action: this.i18n.t('common.delete'),
      tone: 'destructive' as const,
    };
  });

  // ------------------------------------------------------------------------------- transfers

  protected readonly transferDialog = signal<TransferTarget | null>(null);
  /** Accounts a debt is linked to: money moved into one is a card or loan payment. */
  protected readonly debtAccountIds = signal<ReadonlySet<string>>(new Set());
  protected readonly goals = signal<readonly GoalChoice[]>([]);
  protected readonly transferBusy = signal(false);
  protected readonly transferError = signal<ApiError | null>(null);
  protected readonly pendingTransferDelete = signal<PendingTransferDelete | null>(null);

  /**
   * Whether moving money is possible at all: it takes two accounts that can still take a
   * transaction. With one, the sheet could only offer an account to itself, which is refused.
   */
  protected readonly canTransfer = computed(() => this.openAccounts().length >= 2);

  // ----------------------------------------------------------------------------- Pay a card

  /** **Pay a card** is open (#66). Its own sheet, and its own words afterwards. */
  protected readonly payingCards = signal(false);
  /** What the last card payment did: the money, the debt plan, the bill. */
  protected readonly cardNotice = signal<readonly string[]>([]);
  /** It needs an open card to pay and, in the card's currency, an account to pay it from. */
  protected readonly hasOpenCard = computed(() =>
    this.accounts().some((account) => isOpenCard(account)),
  );

  protected openPayCards(): void {
    this.resetTransferState();
    this.dialog.set(null);
    this.transferDialog.set(null);
    this.payingCards.set(true);
  }

  protected closePayCards(): void {
    this.payingCards.set(false);
  }

  protected async cardsPaid(lines: readonly string[]): Promise<void> {
    this.payingCards.set(false);
    this.cardNotice.set(lines);
    await this.reloadLedger();
    // Every card and the source moved.
    await this.refreshAccounts();
  }

  protected readonly transferConfirmText = computed(() => {
    if (!this.pendingTransferDelete()) {
      return null;
    }
    return {
      heading: this.i18n.t('transfers.deleteHeading'),
      // Says that both halves go: a person who clicked Delete on one row is owed that sentence
      // before two balances move.
      // With a linked bank account, a half the bank brought in is kept (rule 30).
      message: this.accounts().some((account) => account.bank)
        ? `${this.i18n.t('transfers.deleteMessage')} ${this.i18n.t('bank.undoKeepsBankRows')}`
        : this.i18n.t('transfers.deleteMessage'),
      action: this.i18n.t('common.delete'),
      tone: 'destructive' as const,
    };
  });

  /** The + button's Add spending, and the jump bar's Move money and Pay a card. */
  private readonly asked = pageAction();

  /**
   * `?accountId=`, from the import page's "See them in the ledger", is only a starting filter: the
   * server scopes the query to the caller's household whatever id it is given.
   */
  constructor() {
    const query = inject(ActivatedRoute).snapshot.queryParamMap;
    const wanted = query.get('accountId');
    if (wanted) {
      this.filterAccountId.set(wanted);
    }
    const fresh = ['1', 'true'].includes(query.get('newFromBank') ?? '');
    // A link that starts on a filter wants every row it matches, not only this month's: a bank's
    // new rows may be filed under an earlier month.
    const payee = query.get('payeeId');
    if (wanted || fresh || payee || query.get('tagId') || this.filterUncategorised()) {
      this.filterFrom.set('');
      this.filterTo.set('');
    }
    // `?tagId=`, from a tag's count on the Categories page. Scoped by the server like any filter.
    const tagged = query.get('tagId');
    if (tagged) {
      this.filterTagId.set(tagged);
    }
    // `?source=BANK` or `?source=HAND`: the bank and typed-by-hand chips. Anything else is ignored.
    const source = query.get('source');
    if (isLedgerSource(source)) {
      this.filterSource.set(source);
    }
    // `?newFromBank=1`, from an account's "N new transactions from your bank" (rule 33d).
    if (fresh) {
      this.filterNewFromBank.set(true);
    }
    // `?payeeId=`, from a payee chosen in the jump bar: by id, so no name is ever in the address.
    if (payee) {
      this.filterPayeeId.set(payee);
    }
    void this.load(query.get('transaction'));
    effect(() => {
      const action = this.asked();
      if (action === null || this.loading()) {
        return;
      }
      untracked(() => {
        this.asked.set(null);
        this.runAction(action);
      });
    });
  }

  private runAction(action: PageAction): void {
    if (!this.canWrite() || this.openAccounts().length === 0) {
      return;
    }
    if (action === 'add') {
      this.openAdd();
    } else if (action === 'move' && this.canTransfer()) {
      this.openTransfer();
    } else if (action === 'pay-card' && this.hasOpenCard()) {
      this.openPayCards();
    }
  }

  /**
   * First load: the ledger plus the two lists the pickers and filters need.
   *
   * @param transactionId `?transaction=`, from a plan item's "Paid from …": the ledger opens on that
   *     transaction's account and day, so it is the row in front of the person
   */
  protected async load(transactionId: string | null = null): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      if (transactionId) {
        const shown = await firstValueFrom(this.service.get(transactionId));
        this.filterAccountId.set(shown.accountId);
        this.filterFrom.set(shown.date);
        this.filterTo.set(shown.date);
        void this.select(shown);
      }
      // Alongside the rest, not after it: nothing waits on tags, and a failure leaves none.
      void this.loadTags();
      const [ledger, accounts, categories] = await Promise.all([
        firstValueFrom(this.service.list(this.query())),
        firstValueFrom(this.accountsService.list()),
        firstValueFrom(this.categoriesService.list()),
      ]);
      this.showLedger(ledger);
      this.earlierRows.set([]);
      this.earlierDayTotals.set([]);
      this.accounts.set(accounts.content);
      this.categories.set(categories.content);
      this.noHousehold.set(false);
      void this.afterRead(ledger);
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

  /**
   * The household's tags. A failure leaves none: the filter is then not offered and the form's
   * Tags field still takes names, which the server matches or creates.
   */
  private async loadTags(): Promise<void> {
    this.tags.set(await firstValueFrom(this.tagsService.listOrNone()));
  }

  /**
   * Re-queries every page already shown, leaving the accounts and categories in hand. Grouping is
   * per page, as paging is: a write re-reads what the person was looking at, not the whole ledger.
   */
  private async reloadLedger(): Promise<void> {
    try {
      const pages = await Promise.all(
        Array.from({ length: this.page() + 1 }, (_, index) =>
          firstValueFrom(this.service.list({ ...this.query(), page: index })),
        ),
      );
      const newest = pages.at(-1)!;
      this.earlierRows.set(this.keepNew(pages.slice(0, -1).flatMap((one) => one.content)));
      this.earlierDayTotals.set(pages.slice(0, -1).flatMap((one) => one.dayTotals ?? []));
      this.showLedger(newest);
      void this.afterRead(pages[0]);
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    }
  }

  /** **Show more**: the next page, appended under the days already shown. */
  protected async showMore(): Promise<void> {
    if (!this.hasMore()) {
      return;
    }
    this.loadingMore.set(true);
    try {
      const next = await firstValueFrom(
        this.service.list({ ...this.query(), page: this.page() + 1 }),
      );
      this.earlierRows.update((rows) => [...rows, ...(this.ledger()?.content ?? [])]);
      this.earlierDayTotals.update((days) => [...days, ...(this.ledger()?.dayTotals ?? [])]);
      this.page.update((index) => index + 1);
      this.showLedger(next);
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.loadingMore.set(false);
    }
  }

  /** **Show July**: the month before the first day in view, added to what is shown. */
  protected async showEarlierMonth(): Promise<void> {
    this.filterFrom.set(`${shiftPeriod(this.filterFrom().slice(0, 7), -1)}-01`);
    await this.refilter();
  }

  /**
   * What a read leaves to find out besides the rows: the uncategorised count, the row questions,
   * and, on an empty first page, whether anything was ever recorded. Each failure leaves its own
   * part out; none of them is the ledger.
   */
  private async afterRead(first: Ledger): Promise<void> {
    // The whole queue, whatever else is filtered: it is what the chip and the mascot note count.
    const unfiled = firstValueFrom(this.service.list({ uncategorised: true, page: 0 })).then(
      (found) => found.totalElements,
      () => 0,
    );
    const everything =
      first.totalElements === 0 && !this.filtered()
        ? firstValueFrom(this.service.list({ page: 0 })).then(
            (found) => found.totalElements === 0,
            () => false,
          )
        : Promise.resolve(false);
    const [count, never] = await Promise.all([unfiled, everything, this.loadSignals()]);
    this.uncategorisedCount.set(count);
    this.neverRecorded.set(never);
    if (never) {
      const status = await firstValueFrom(this.bank.status()).catch(() => null);
      this.usesBanks.set(status !== null && status.configured && status.enabled !== false);
    }
  }

  private async loadSignals(): Promise<void> {
    const [inbox, questions, pairs] = await Promise.all([
      firstValueFrom(this.statementNames.inbox()).catch(() => null),
      firstValueFrom(this.bank.questions()).then(
        (page) => page.content,
        () => [],
      ),
      firstValueFrom(this.bankPairs.overview()).catch(() => null),
    ]);
    this.signals.set(signalsFrom(inbox, questions, pairs));
  }

  /**
   * Shows a ledger page, keeping the New marker on rows already shown as New this visit, and once
   * it has rendered tells the server they were seen (rule 33d).
   */
  private showLedger(ledger: Ledger): void {
    this.ledger.set({ ...ledger, content: this.keepNew(ledger.content) });
    const through = newestNew(ledger.content);
    if (through !== null && (this.seenThrough === null || Date.parse(through) > this.seenThrough)) {
      this.seenThrough = Date.parse(through);
      afterNextRender(() => void this.markSeen(through), { injector: this.injector });
    }
  }

  /** The rows, with New kept on each already shown as New this visit; new ones are remembered. */
  private keepNew(rows: readonly Transaction[]): Transaction[] {
    return rows.map((row) => {
      if (row.newFromBank) {
        this.shownNew.add(row.id);
        return row;
      }
      return this.shownNew.has(row.id) ? { ...row, newFromBank: true } : row;
    });
  }

  /** Moves the caller's own New mark forward. Advisory: a failure only means New shows again. */
  private async markSeen(through: string): Promise<void> {
    try {
      await firstValueFrom(this.bank.markRowsSeen(through));
    } catch {
      // Nothing to tell anyone: the rows stay New for next time.
    }
  }

  protected async toggleNewFromBank(): Promise<void> {
    this.filterNewFromBank.set(!this.filterNewFromBank());
    await this.refilter();
  }

  private query(): LedgerQuery {
    return {
      accountId: this.filterAccountId() || undefined,
      categoryId: this.filterCategoryId() || undefined,
      uncategorised: this.filterUncategorised() || undefined,
      from: this.filterFrom() || undefined,
      to: this.filterTo() || undefined,
      search: this.filterSearch() || undefined,
      tagId: this.filterTagId() || undefined,
      source: this.filterSource() || undefined,
      payeeId: this.filterPayeeId() || undefined,
      newFromBank: this.filterNewFromBank() || undefined,
      page: this.page(),
    };
  }

  // -------------------------------------------------------------------------------- filtering

  protected async setAccountFilter(value: string): Promise<void> {
    this.filterAccountId.set(value);
    await this.refilter();
  }

  protected async setCategoryFilter(value: string): Promise<void> {
    this.filterCategoryId.set(value);
    if (value !== '') {
      // Choosing a category and "uncategorised only" together is a contradiction, not a
      // narrower search. The explicit choice wins and the flag clears.
      this.filterUncategorised.set(false);
    }
    await this.refilter();
  }

  /** The work queue is every row with no category, so turning it on drops the dates too. */
  protected async toggleUncategorised(): Promise<void> {
    const next = !this.filterUncategorised();
    this.filterUncategorised.set(next);
    if (next) {
      this.filterCategoryId.set('');
      this.filterFrom.set('');
      this.filterTo.set('');
    } else {
      this.filterFrom.set(this.monthStart);
      this.filterTo.set(this.monthEnd);
    }
    await this.refilter();
  }

  protected async setFrom(value: string): Promise<void> {
    this.filterFrom.set(value);
    await this.refilter();
  }

  /** The month chip: that month, first day to last. */
  protected async setMonth(value: string): Promise<void> {
    if (value === '') {
      this.filterFrom.set('');
      this.filterTo.set('');
    } else {
      this.filterFrom.set(`${value}-01`);
      this.filterTo.set(lastDayOf(value));
    }
    await this.refilter();
  }

  protected async setTo(value: string): Promise<void> {
    this.filterTo.set(value);
    await this.refilter();
  }

  protected async setSearch(value: string): Promise<void> {
    this.filterSearch.set(value);
    await this.refilter();
  }

  /** *From your bank* and *Typed by hand* exclude each other: pressing the one on turns it off. */
  protected async toggleSource(source: LedgerSource): Promise<void> {
    this.filterSource.set(this.filterSource() === source ? '' : source);
    await this.refilter();
  }

  protected async setTagFilter(value: string): Promise<void> {
    this.filterTagId.set(value);
    await this.refilter();
  }

  protected async clearFilters(): Promise<void> {
    this.filterAccountId.set('');
    this.filterCategoryId.set('');
    this.filterUncategorised.set(false);
    this.filterFrom.set(this.monthStart);
    this.filterTo.set(this.monthEnd);
    this.filterSearch.set('');
    this.filterTagId.set('');
    this.filterSource.set('');
    this.filterPayeeId.set('');
    this.filterNewFromBank.set(false);
    await this.refilter();
  }

  protected async clearPayee(): Promise<void> {
    this.filterPayeeId.set('');
    await this.refilter();
  }

  /** Any filter change goes back to page 0: page 3 of a different query is not a page at all. */
  private async refilter(): Promise<void> {
    this.page.set(0);
    this.closePanel();
    await this.reloadLedger();
  }

  // ---------------------------------------------------------------------------------- writing

  protected openAdd(): void {
    this.resetDialogState();
    this.payeeSuggestions.set([]);
    this.transferDialog.set(null);
    this.dialog.set({ transaction: null });
  }

  protected openEdit(transaction: Transaction): void {
    this.resetDialogState();
    this.payeeSuggestions.set([]);
    this.transferDialog.set(null);
    this.dialog.set({ transaction });
    void this.loadInvestments();
  }

  /** What the category field may file a row to (#161). A failure only leaves the choice off. */
  protected readonly investments = signal<readonly MoveTarget[]>([]);

  private async loadInvestments(): Promise<void> {
    try {
      const page = await firstValueFrom(this.assetsService.list('ACTIVE'));
      this.investments.set(
        page.content
          .filter((asset) => asset.kind === 'INVESTMENT')
          .map((asset) => ({ id: asset.id, name: asset.name, currency: asset.currency })),
      );
    } catch {
      this.investments.set([]);
    }
  }

  /**
   * #97: the rule form, prefilled with this row's payee and category. The row itself is not
   * changed; the draft travels in the navigation's state, never in the URL.
   */
  /** #163: a row matched to a bill may now be its payment; its chip shows after a re-read. */
  protected reloadAfterBillMatch(): void {
    void this.reloadLedger();
  }

  protected createRuleFrom(transaction: Transaction | null): void {
    if (!transaction?.payeeName) {
      return;
    }
    this.closeDialog();
    void this.router.navigate(['/rules'], {
      state: {
        ruleDraft: { matchText: transaction.payeeName, categoryId: transaction.categoryId },
      },
    });
  }

  protected closeDialog(): void {
    this.dismissForm();
    this.resetDialogState();
  }

  /** Closes the form and forgets its bill list, keeping the page's notice (a save sets one). */
  private dismissForm(): void {
    this.dialog.set(null);
    this.formCandidates.set(null);
    this.formPlanSequence++;
    this.formPlanAsked = '';
    this.formPlanPending.set(false);
  }

  /** Fetches payee suggestions for what has been typed. A failure is silent: it is a convenience. */
  protected async suggestPayees(typed: string): Promise<void> {
    try {
      this.payeeSuggestions.set(await firstValueFrom(this.service.suggestPayees(typed)));
    } catch {
      // An autocomplete that cannot reach the server leaves an ordinary text field behind, which
      // is a perfectly good way to type a payee's name. Not worth an alert.
      this.payeeSuggestions.set([]);
    }
  }

  protected async submit(form: TransactionFormValue): Promise<void> {
    const target = this.dialog();
    if (!target) {
      return;
    }
    if (target.transaction === null) {
      // "Already recorded?" is asked of a new transaction only, and only advises: if the check
      // cannot be made, the save goes ahead.
      this.dialogBusy.set(true);
      this.dialogError.set(null);
      const matches = await this.findDuplicates(form);
      if (matches.length > 0) {
        this.dialogBusy.set(false);
        this.duplicateWarning.set({ form, matches });
        return;
      }
    }
    await this.save(form);
  }

  protected readonly duplicateWarning = signal<{
    form: TransactionFormValue;
    matches: readonly DuplicateMatch[];
  } | null>(null);

  protected cancelDuplicate(): void {
    this.duplicateWarning.set(null);
  }

  protected async saveAnyway(): Promise<void> {
    const pending = this.duplicateWarning();
    if (!pending) {
      return;
    }
    await this.save(pending.form);
    this.duplicateWarning.set(null);
  }

  private async findDuplicates(form: TransactionFormValue): Promise<readonly DuplicateMatch[]> {
    try {
      const found = await firstValueFrom(
        this.service.duplicates({
          accountId: form.accountId,
          amount: signedAmount(form),
          date: form.date,
          payeeName: form.payeeName,
        }),
      );
      return found.duplicates;
    } catch {
      // Advisory: a failed check, or a server without it, must never stop a save.
      return [];
    }
  }

  private async save(form: TransactionFormValue): Promise<void> {
    const target = this.dialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target.transaction === null) {
        const created = await firstValueFrom(this.service.create(buildTransactionCreate(form)));
        this.lastAccount.remember('transaction', form.accountId);
        this.notice.set(
          !form.planLink
            ? 'transactions.created'
            : skippedOnTheLoan(created) === 'ALREADY_LOGGED'
              ? 'transactions.createdLinkedAlreadyLogged'
              : skippedOnTheLoan(created) === 'ASKED'
                ? 'transactions.createdLinkedAsked'
                : 'transactions.createdLinked',
        );
      } else {
        const original = target.transaction;
        const patch = buildTransactionPatch(original, form);
        // #161: the category field may name an investment instead of a category.
        const wanted = movedTo(form);
        const current = original.investment?.assetId ?? null;
        const moveChanges = wanted !== current && original.investment?.recordedTransaction !== true;
        if (patchIsEmpty(patch) && !moveChanges) {
          this.closeDialog();
          return;
        }
        if (moveChanges && current !== null) {
          await firstValueFrom(this.moves.unfile(original.id));
        }
        let saved: Transaction | null = null;
        if (!patchIsEmpty(patch)) {
          saved = await firstValueFrom(this.service.update(original.id, patch));
        }
        if (moveChanges && wanted !== null) {
          await firstValueFrom(this.moves.file(original.id, wanted));
        }
        this.notice.set(
          moveChanges && wanted !== null
            ? 'moves.filed'
            : form.planLink
              ? skippedOnTheLoan(saved) === 'ALREADY_LOGGED'
                ? 'transactions.updatedLinkedAlreadyLogged'
                : skippedOnTheLoan(saved) === 'ASKED'
                  ? 'transactions.updatedLinkedAsked'
                  : 'transactions.updatedLinked'
              : 'transactions.updated',
        );
      }
      this.dismissForm();
      const known = this.tagNames();
      await Promise.all([
        this.reloadLedger(),
        // A name typed on the form that the household has no tag for has just become one.
        (form.tags ?? []).some((name) => !hasTagName(known, name)) ? this.loadTags() : null,
        // The balances on the accounts screen have moved; this page shows account names from the
        // same list, so it is refreshed rather than left holding a stale copy.
        this.refreshAccounts(),
      ]);
    } catch (thrown) {
      // Nothing was saved (a refused link rolls the whole request back), so the form stays open
      // and filled in.
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  // ------------------------------------------------- "Pays a bill" on the form (#115)

  protected readonly formCandidates = signal<PlanCandidates | null>(null);
  /** `false` once the server says it has no such list (an older release): the field goes away. */
  protected readonly formPlanAvailable = signal(true);
  /** From the moment a re-read is scheduled until its answer: Save holds a pre-filled choice. */
  protected readonly formPlanPending = signal(false);
  private formPlanTimer: ReturnType<typeof setTimeout> | null = null;
  private formPlanSequence = 0;
  /** The last question put to the list, so an unchanged form asks nothing again. */
  private formPlanAsked = '';
  private readonly leaving = inject(DestroyRef).onDestroy(() => {
    // A list asked for after the page is gone would answer nobody.
    this.formPlanSequence++;
    if (this.formPlanTimer !== null) {
      clearTimeout(this.formPlanTimer);
    }
  });

  /**
   * Re-reads the list when the form's date, direction, account or payee change, after a short
   * pause so typing a payee asks once. A failure leaves the field out: it is a convenience, and the
   * transaction can be recorded and linked later.
   */
  protected requestFormCandidates(query: PlanCandidateQuery | null): void {
    // The form says so on every keystroke (a note too); the same question is not asked twice.
    const asked = JSON.stringify(query);
    if (asked === this.formPlanAsked) {
      return;
    }
    this.formPlanAsked = asked;
    if (this.formPlanTimer !== null) {
      clearTimeout(this.formPlanTimer);
      this.formPlanTimer = null;
    }
    const sequence = ++this.formPlanSequence;
    if (query === null || !this.formPlanAvailable() || !this.canWrite()) {
      this.formCandidates.set(null);
      this.formPlanPending.set(false);
      return;
    }
    this.formPlanPending.set(true);
    this.formPlanTimer = setTimeout(() => {
      this.formPlanTimer = null;
      void this.loadFormCandidates(query, sequence);
    }, FORM_PLAN_DEBOUNCE_MS);
  }

  private async loadFormCandidates(query: PlanCandidateQuery, sequence: number): Promise<void> {
    try {
      const found = await firstValueFrom(this.planLinks.formCandidates(query));
      if (sequence === this.formPlanSequence) {
        this.formCandidates.set(found);
        this.formPlanPending.set(false);
      }
    } catch (thrown) {
      if (sequence !== this.formPlanSequence) {
        return;
      }
      this.formCandidates.set(null);
      this.formPlanPending.set(false);
      if (isOldServer(asApiError(thrown))) {
        this.formPlanAvailable.set(false);
      }
    }
  }

  // ------------------------------------------------------------ bill or paycheck link (#112)

  protected readonly planTarget = signal<Transaction | null>(null);
  protected readonly planCandidates = signal<PlanCandidates | null>(null);
  protected readonly planLoading = signal(false);
  protected readonly planBusy = signal(false);
  protected readonly planError = signal<ApiError | null>(null);

  /** Asks which bill or paycheck an already recorded transaction was, from its row's own button. */
  protected async openPlanLink(transaction: Transaction): Promise<void> {
    if (!this.canWrite()) {
      return;
    }
    this.planError.set(null);
    this.planCandidates.set(null);
    this.planTarget.set(transaction);
    this.planLoading.set(true);
    try {
      this.planCandidates.set(await firstValueFrom(this.planLinks.candidates(transaction.id)));
    } catch (thrown) {
      this.planError.set(asApiError(thrown));
    } finally {
      this.planLoading.set(false);
    }
  }

  /**
   * "Show all paychecks" (0.10.2): the same question over the wider list. A read that fails keeps
   * the list shown and says so; one that lands after the question closed is dropped.
   */
  protected async widenPlanLink(): Promise<void> {
    const target = this.planTarget();
    if (!target) {
      return;
    }
    this.planError.set(null);
    this.planLoading.set(true);
    try {
      const wider = await firstValueFrom(this.planLinks.candidates(target.id, true));
      if (this.planTarget() === target) {
        // A server a release behind ignores the ask: say this is the list there is.
        this.planCandidates.set({ ...wider, wider: true });
      }
    } catch (thrown) {
      this.planError.set(asApiError(thrown));
    } finally {
      this.planLoading.set(false);
    }
  }

  protected closePlanLink(): void {
    this.planTarget.set(null);
    this.planCandidates.set(null);
    this.planError.set(null);
  }

  protected async attachPlan(request: AttachRequest): Promise<void> {
    const target = this.planTarget();
    if (!target) {
      return;
    }
    this.planBusy.set(true);
    this.planError.set(null);
    try {
      const linked = await firstValueFrom(this.planLinks.attach(target.id, request));
      this.closePlanLink();
      this.notice.set(
        'incomeSourceId' in request
          ? request.replaceRecordedDeposit
            ? 'planLink.doneReplaced'
            : 'planLink.doneIncome'
          : linked.debtPaymentRecorded
            ? 'planLink.doneBillDebt'
            : linked.debtPaymentSkipped === 'ALREADY_LOGGED'
              ? 'planLink.doneBillAlreadyLogged'
              : linked.debtPaymentSkipped === 'ASKED'
                ? 'planLink.doneBillAsked'
                : 'planLink.doneBill',
      );
      await this.reloadLedger();
    } catch (thrown) {
      this.planError.set(asApiError(thrown));
    } finally {
      this.planBusy.set(false);
    }
  }

  protected async detachPlan(): Promise<void> {
    const target = this.planTarget();
    if (!target) {
      return;
    }
    this.planBusy.set(true);
    this.planError.set(null);
    try {
      await firstValueFrom(this.planLinks.detach(target.id));
      this.closePlanLink();
      this.notice.set('planLink.unlinked');
      await this.reloadLedger();
    } catch (thrown) {
      this.planError.set(asApiError(thrown));
    } finally {
      this.planBusy.set(false);
    }
  }

  protected askToDelete(transaction: Transaction): void {
    this.pendingDeleteMove.set(null);
    this.pendingDelete.set(transaction);
    void this.readPaymentMove(transaction);
  }

  /** "Your balance goes back…", led by what happens to the payment's move from savings (#212). */
  private deleteMessage(target: Transaction): string {
    const base = this.i18n.t('transactions.deleteMessage');
    const move = this.pendingDeleteMove();
    if (!move) {
      return base;
    }
    const line = move.recorded
      ? this.i18n.t('transactions.deleteAlsoMove', {
          amount: this.i18n.formatMoney(move.amount, target.currency),
          account: move.account,
        })
      : this.i18n.t('transactions.deleteUnlinksMove', { account: move.account });
    return `${line} ${base}`;
  }

  /**
   * A bill's payment may have moved money back from the bill's savings (#212): the bill's month
   * says so. Read only for a row that pays a bill, and only when the bills already read show the
   * server offers saving up or that bill saves up, so a server a release behind is asked nothing
   * more. Retired bills included: a retired bill's payment can still have its move. The confirmation
   * opens at once either way; a failure says nothing more.
   */
  private async readPaymentMove(transaction: Transaction): Promise<void> {
    const paid = transaction.bill;
    if (!paid || !this.billsService.mayHaveSavings(paid.billId)) {
      return;
    }
    try {
      const month = await firstValueFrom(this.billsService.list(paid.dueDate.slice(0, 7), true));
      const bill = month.content.find((one) => one.id === paid.billId);
      const occurrence = bill?.occurrences.find((one) => one.dueDate === paid.dueDate);
      if (
        this.pendingDelete()?.id === transaction.id &&
        bill?.saveUp &&
        occurrence?.fundMoveTransactionId &&
        occurrence.fundCovered
      ) {
        // A server a release behind sends no fundMoveRecorded with a move: it reads as recorded.
        this.pendingDeleteMove.set({
          amount: occurrence.fundCovered,
          account: bill.saveUp.accountName,
          recorded: occurrence.fundMoveRecorded !== false,
        });
      }
    } catch {
      // The confirmation reads as before.
    }
  }

  /**
   * Sends only the status. The server accepts it from a writer and refuses a stale version, in
   * which case the ledger is reloaded so the row shows what is true now.
   */
  protected async markCleared(transaction: Transaction): Promise<void> {
    await this.run(
      transaction,
      () =>
        this.service.update(transaction.id, { version: transaction.version, status: 'CLEARED' }),
      'transactions.markClearedDone',
    );
    if (this.actionError() !== null) {
      await this.reloadLedger();
    }
  }

  // ------------------------------------------------------------------- envelopes (money flow)

  /** The record form's date moved to another month: list that month's envelopes. */
  protected async chooseDialogPeriod(period: string): Promise<void> {
    this.dialogPeriod.set(period);
    await this.ensureEnvelopes(period);
  }

  protected readonly putTarget = signal<Transaction | null>(null);
  protected readonly putBusy = signal(false);
  protected readonly putLoading = signal(false);
  protected readonly putError = signal<ApiError | null>(null);
  protected readonly putEnvelopes = computed(() => {
    const target = this.putTarget();
    return target ? (this.envelopesByPeriod()[target.date.slice(0, 7)] ?? []) : [];
  });

  /** "Put in envelope": lists the envelopes of the transaction's own month. */
  protected async openPutInEnvelope(transaction: Transaction): Promise<void> {
    this.resetDialogState();
    this.dialog.set(null);
    this.transferDialog.set(null);
    this.putError.set(null);
    this.putTarget.set(transaction);
    this.putLoading.set(true);
    try {
      await this.ensureEnvelopes(transaction.date.slice(0, 7));
    } catch (thrown) {
      this.putError.set(asApiError(thrown));
    } finally {
      this.putLoading.set(false);
    }
  }

  protected closePutInEnvelope(): void {
    this.putTarget.set(null);
    this.putError.set(null);
  }

  protected async putInEnvelope(envelopeId: string): Promise<void> {
    const target = this.putTarget();
    if (!target) {
      return;
    }
    this.putBusy.set(true);
    this.putError.set(null);
    try {
      await firstValueFrom(
        this.envelopesService.logEntry(envelopeId, { transactionId: target.id }),
      );
      this.putTarget.set(null);
      this.notice.set('transactions.putInEnvelopeDone');
      await this.reloadLedger();
    } catch (thrown) {
      this.putError.set(asApiError(thrown));
    } finally {
      this.putBusy.set(false);
    }
  }

  /** Fetches a month's open envelopes once; a failure leaves "Envelope" simply not offered. */
  private async ensureEnvelopes(period: string): Promise<void> {
    if (Object.hasOwn(this.envelopesByPeriod(), period)) {
      return;
    }
    const page = await firstValueFrom(this.envelopesService.list(period, false)).catch(() => null);
    if (page) {
      this.envelopesByPeriod.update((known) => ({
        ...known,
        [period]: page.content.filter((envelope) => !envelope.archived),
      }));
    }
  }

  protected cancelDelete(): void {
    this.pendingDelete.set(null);
  }

  protected async confirmDelete(): Promise<void> {
    const target = this.pendingDelete();
    if (!target) {
      return;
    }
    this.pendingDelete.set(null);
    await this.run(target, () => this.service.remove(target.id), 'transactions.deleted');
    if (this.actionError() === null) {
      this.closePanel();
    }
  }

  // ------------------------------------------------------------------------- moving money

  protected openTransfer(): void {
    this.resetTransferState();
    // One sheet at a time: two open dialogs would trap focus in whichever rendered last.
    this.dialog.set(null);
    this.transferDialog.set({ transfer: null });
    void this.loadDebtAccounts();
    void this.loadGoals();
  }

  /** What "Counts toward a goal" may name. A failure only leaves the choice off the sheet. */
  private async loadGoals(): Promise<void> {
    try {
      const page = await firstValueFrom(this.goalsService.list(false, 0, 50));
      this.goals.set(page.content);
    } catch {
      this.goals.set([]);
    }
  }

  /**
   * Opens the transfer a leg belongs to.
   *
   * **Fetched, not assembled from the row.** The sheet needs both accounts, both figures and the
   * pair's version, and a leg carries none of them — and fetching means the version being edited is
   * the one the server holds now rather than one from whenever this page was loaded.
   */
  protected async openTransferEdit(leg: Transaction): Promise<void> {
    const transferGroupId = transferGroupIdOf(leg);
    if (!transferGroupId) {
      return;
    }
    this.resetTransferState();
    this.dialog.set(null);
    this.busyId.set(leg.id);
    void this.loadDebtAccounts();
    try {
      const transfer = await firstValueFrom(this.transfersService.get(transferGroupId));
      this.transferDialog.set({ transfer });
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      this.actionErrorSubject.set(leg.accountName);
    } finally {
      this.busyId.set(null);
    }
  }

  /**
   * Only for the sheet's note, so a failure is not shown: the note falls back to the account's
   * type alone.
   */
  private async loadDebtAccounts(): Promise<void> {
    try {
      const list = await firstValueFrom(this.debtsService.list(false));
      this.debtAccountIds.set(
        new Set(list.debts.flatMap((debt) => (debt.accountId ? [debt.accountId] : []))),
      );
    } catch {
      this.debtAccountIds.set(new Set());
    }
  }

  protected closeTransferDialog(): void {
    this.transferDialog.set(null);
    this.resetTransferState();
  }

  protected async submitTransfer(form: TransferFormValue): Promise<void> {
    const target = this.transferDialog();
    if (!target) {
      return;
    }
    this.transferBusy.set(true);
    this.transferError.set(null);
    try {
      if (target.transfer === null) {
        // Whether a second figure is sent is decided from the account list this page already
        // holds. Sending one within a single currency is a 400, and so is omitting one across
        // two: there is no safe default, only the right answer.
        const crossCurrency = isCrossCurrency(
          this.accounts(),
          form.fromAccountId,
          form.toAccountId,
        );
        await firstValueFrom(
          this.transfersService.create(buildTransferCreate(form, crossCurrency)),
        );
        this.notice.set('transfers.created');
      } else {
        const patch = buildTransferPatch(target.transfer, form);
        if (transferPatchIsEmpty(patch)) {
          // Nothing to save. A PATCH would bump the pair's version for no reason.
          this.closeTransferDialog();
          return;
        }
        await firstValueFrom(this.transfersService.update(target.transfer.id, patch));
        this.notice.set('transfers.updated');
      }
      this.transferDialog.set(null);
      await this.reloadLedger();
      // Two balances moved, not one.
      await this.refreshAccounts();
    } catch (thrown) {
      this.transferError.set(asApiError(thrown));
    } finally {
      this.transferBusy.set(false);
    }
  }

  protected askToDeleteTransfer(leg: Transaction): void {
    const transferGroupId = transferGroupIdOf(leg);
    if (!transferGroupId) {
      return;
    }
    this.pendingTransferDelete.set({ transferGroupId, leg });
  }

  protected cancelTransferDelete(): void {
    this.pendingTransferDelete.set(null);
  }

  protected async confirmTransferDelete(): Promise<void> {
    const target = this.pendingTransferDelete();
    if (!target) {
      return;
    }
    this.pendingTransferDelete.set(null);
    // The group id, never the leg's id: `DELETE /api/transactions/{leg}` is refused, and rightly.
    await this.run(
      target.leg,
      () => this.transfersService.remove(target.transferGroupId),
      'transfers.deleted',
    );
    if (this.actionError() === null) {
      this.closePanel();
    }
  }

  // ------------------------------------------------------------------ pairing (rule 12)

  protected readonly pairTarget = signal<Transaction | null>(null);
  protected readonly pairFilter = signal<PairFilter>({ accountId: '', from: '', to: '' });
  protected readonly pairCandidates = signal<readonly Transaction[]>([]);
  /** A synced row's likely other half, listed first and tagged; never chosen for the person. */
  protected readonly pairSuggestions = signal<readonly Transaction[]>([]);
  protected readonly pairLoading = signal(false);
  protected readonly pairBusy = signal(false);
  protected readonly pairError = signal<ApiError | null>(null);
  private readonly pairPageIndex = signal(0);
  private readonly pairTotalPages = signal(0);
  protected readonly pairHasPrevious = computed(() => this.pairPageIndex() > 0);
  protected readonly pairHasNext = computed(() => this.pairPageIndex() + 1 < this.pairTotalPages());

  /** A transfer somebody asked to split, fetched so the split carries the pair's own version. */
  protected readonly pendingSplit = signal<{ transfer: Transfer; leg: Transaction } | null>(null);

  protected readonly splitConfirmText = computed(() => {
    if (!this.pendingSplit()) {
      return null;
    }
    return {
      heading: this.i18n.t('pairing.splitHeading'),
      // Says the rows come back with no category, before anything is changed.
      message: this.i18n.t('pairing.splitMessage'),
      action: this.i18n.t('pairing.split'),
    };
  });

  /**
   * Opens "This is a transfer…" for a row. The list starts unfiltered, in ledger order; nothing
   * is preselected. A synced row's likely other half is listed first, tagged (2026-12-30); a typed or
   * imported row's list is never ranked (rule 12).
   */
  protected async openPair(row: Transaction): Promise<void> {
    this.resetTransferState();
    this.dialog.set(null);
    this.transferDialog.set(null);
    this.pairError.set(null);
    this.pairFilter.set({ accountId: '', from: '', to: '' });
    this.pairPageIndex.set(0);
    this.pairSuggestions.set([]);
    this.pairTarget.set(row);
    await Promise.all([this.loadPairCandidates(), this.loadPairSuggestions(row)]);
  }

  /** Only a synced row is ever suggested a partner (rule 12 keeps typed and imported rows manual). */
  private async loadPairSuggestions(row: Transaction): Promise<void> {
    if (row.synced !== true) {
      return;
    }
    const found = await firstValueFrom(this.bankPairs.suggestions(row.id));
    if (this.pairTarget()?.id === row.id) {
      this.pairSuggestions.set(found);
    }
  }

  protected closePair(): void {
    this.pairTarget.set(null);
    this.pairCandidates.set([]);
    this.pairSuggestions.set([]);
    this.pairError.set(null);
  }

  protected async changePairFilter(filter: PairFilter): Promise<void> {
    this.pairFilter.set(filter);
    this.pairPageIndex.set(0);
    await this.loadPairCandidates();
  }

  protected async pagePair(step: 1 | -1): Promise<void> {
    this.pairPageIndex.update((index) => Math.max(0, index + step));
    await this.loadPairCandidates();
  }

  private async loadPairCandidates(): Promise<void> {
    const filter = this.pairFilter();
    this.pairLoading.set(true);
    try {
      const ledger = await firstValueFrom(
        this.service.list({
          accountId: filter.accountId || undefined,
          from: filter.from || undefined,
          to: filter.to || undefined,
          page: this.pairPageIndex(),
        }),
      );
      this.pairCandidates.set(ledger.content);
      this.pairTotalPages.set(ledger.totalPages);
    } catch (thrown) {
      this.pairCandidates.set([]);
      this.pairError.set(asApiError(thrown));
    } finally {
      this.pairLoading.set(false);
    }
  }

  protected async confirmPair(other: Transaction): Promise<void> {
    const row = this.pairTarget();
    if (!row) {
      return;
    }
    this.pairBusy.set(true);
    this.pairError.set(null);
    try {
      // Both versions as read: a row edited elsewhere since is a 409, not a silent overwrite.
      await firstValueFrom(
        this.transfersService.pair(row.id, {
          withTransactionId: other.id,
          version: row.version,
          withVersion: other.version,
        }),
      );
      this.closePair();
      this.closePanel();
      this.notice.set('pairing.paired');
      await this.reloadLedger();
    } catch (thrown) {
      this.pairError.set(asApiError(thrown));
    } finally {
      this.pairBusy.set(false);
    }
  }

  /** Fetches the transfer a leg belongs to, for its version, then asks before splitting it. */
  protected async askToSplit(leg: Transaction): Promise<void> {
    const transferGroupId = transferGroupIdOf(leg);
    if (!transferGroupId) {
      return;
    }
    this.resetTransferState();
    this.busyId.set(leg.id);
    try {
      const transfer = await firstValueFrom(this.transfersService.get(transferGroupId));
      this.pendingSplit.set({ transfer, leg });
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      this.actionErrorSubject.set(leg.accountName);
    } finally {
      this.busyId.set(null);
    }
  }

  protected cancelSplit(): void {
    this.pendingSplit.set(null);
  }

  protected async confirmSplit(): Promise<void> {
    const target = this.pendingSplit();
    if (!target) {
      return;
    }
    this.pendingSplit.set(null);
    await this.run(
      target.leg,
      () => this.transfersService.split(target.transfer.id, target.transfer.version),
      'pairing.splitDone',
    );
    if (this.actionError() === null) {
      this.closePanel();
    }
  }

  private resetTransferState(): void {
    this.cardNotice.set([]);
    this.transferBusy.set(false);
    this.transferError.set(null);
    this.notice.set(null);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
  }

  private async run(
    transaction: Transaction,
    request: () => Observable<unknown>,
    said: MessageKey,
  ): Promise<void> {
    this.busyId.set(transaction.id);
    this.cardNotice.set([]);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(request());
      this.notice.set(said);
      await this.reloadLedger();
      await this.refreshAccounts();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      this.actionErrorSubject.set(transaction.payeeName ?? transaction.accountName);
    } finally {
      this.busyId.set(null);
    }
  }

  private async refreshAccounts(): Promise<void> {
    try {
      this.accounts.set((await firstValueFrom(this.accountsService.list())).content);
    } catch {
      // The ledger is what this screen is for and it has already been refreshed. A stale account
      // name is not worth replacing a successful save with an error.
    }
  }

  private resetDialogState(): void {
    this.closePlanLink();
    this.cardNotice.set([]);
    this.dialogBusy.set(false);
    this.dialogError.set(null);
    this.notice.set(null);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
  }
}

/** The last day of a `YYYY-MM` month, as `YYYY-MM-DD`. */
function lastDayOf(period: string): string {
  const [year, month] = period.split('-').map(Number);
  return `${period}-${`${new Date(year, month, 0).getDate()}`.padStart(2, '0')}`;
}

/** The newest `createdAt` among the rows the server flags New (rule 33d), as it sent it. */
export function newestNew(rows: readonly Transaction[]): string | null {
  let newest: string | null = null;
  for (const row of rows) {
    if (row.newFromBank && (newest === null || Date.parse(row.createdAt) > Date.parse(newest))) {
      newest = row.createdAt;
    }
  }
  return newest;
}

/**
 * Why the save's link logged nothing on the loan: `ALREADY_LOGGED`, the loan already had this
 * payment (0.8.2); `ASKED`, it may have, and Needs you asks (0.8.3). Null from an older server.
 */
function skippedOnTheLoan(saved: Transaction | null | undefined): string | null {
  return saved?.planLink?.debtPaymentSkipped ?? null;
}
