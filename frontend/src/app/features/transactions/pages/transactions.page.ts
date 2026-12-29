import { toSignal } from '@angular/core/rxjs-interop';
import { BankPairsService } from '../../bank/data/bank-pairs.service';
import { BankService } from '../../bank/data/bank.service';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Observable, catchError, firstValueFrom, map, of } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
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
import { AssetsService } from '../../assets/data/assets.service';
import { MovesService } from '../../assets/data/moves.service';
import { MoveTarget } from '../data/transaction-patch';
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
import { Ledger, LedgerQuery, Transaction, transferGroupIdOf } from '../data/transaction.models';
import {
  AttachRequest,
  DuplicateMatch,
  PlanCandidateQuery,
  PlanCandidates,
} from '../data/plan-link.models';
import { PlanLinkService } from '../data/plan-link.service';
import { LEDGER_PAGE_SIZE, TransactionsService } from '../data/transactions.service';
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
    TranslatePipe,
    MoneyPipe,
    ErrorAlertComponent,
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
  private readonly moves = inject(MovesService);
  private readonly assetsService = inject(AssetsService);
  private readonly lastAccount = inject(LastAccountService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly bankPairs = inject(BankPairsService);
  private readonly bankService = inject(BankService);
  private readonly injector = inject(Injector);

  /**
   * Card payments still waiting for the bank's side (ADR-0082): their rows say so instead of
   * "Needs a category". Any failure, an older server's included, leaves the rows as they were.
   */
  protected readonly waitingIds = toSignal(
    this.bankPairs.overview().pipe(
      map(
        (overview) =>
          new Set(
            overview.waiting
              .filter((one) => one.state === 'WAITING')
              .map((one) => one.row.transactionId),
          ) as ReadonlySet<string>,
      ),
      catchError(() => of(new Set<string>() as ReadonlySet<string>)),
    ),
    { initialValue: new Set<string>() as ReadonlySet<string> },
  );

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  private readonly ledger = signal<Ledger | null>(null);
  protected readonly accounts = signal<readonly Account[]>([]);
  /** Whether any account is linked to a bank, so the New from your bank filter means something. */
  protected readonly anyLinked = computed(() => this.accounts().some((account) => !!account.bank));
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
  protected readonly filterFrom = signal('');
  protected readonly filterTo = signal('');
  protected readonly filterSearch = signal('');
  /** Only rows with this tag; the ledger then also says the tag's total across every page. */
  protected readonly filterTagId = signal('');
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

  protected readonly transactions = computed(() => this.ledger()?.content ?? []);
  protected readonly totalElements = computed(() => this.ledger()?.totalElements ?? 0);
  protected readonly totalPages = computed(() => this.ledger()?.totalPages ?? 0);
  protected readonly pageTotal = computed(() => this.ledger()?.pageTotal ?? null);
  protected readonly pageTotalCurrency = computed(() => this.ledger()?.pageTotalCurrency ?? '');
  /** Whether the answer is about a tag, so the line under the list can say its total. */
  protected readonly showsTagTotal = computed(
    () => this.filterTagId() !== '' && this.ledger()?.tagTotal !== undefined,
  );
  protected readonly tagTotal = computed(() => this.ledger()?.tagTotal ?? null);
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
      this.filterFrom() !== '' ||
      this.filterTo() !== '' ||
      this.filterSearch().trim() !== '' ||
      this.filterTagId() !== '' ||
      this.filterNewFromBank(),
  );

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

  protected readonly confirmText = computed(() => {
    const target = this.pendingDelete();
    if (!target) {
      return null;
    }
    return {
      heading: this.i18n.t('transactions.deleteHeading'),
      message: this.i18n.t('transactions.deleteMessage'),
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
    // `?tagId=`, from a tag's count on the Categories page. Scoped by the server like any filter.
    const tagged = query.get('tagId');
    if (tagged) {
      this.filterTagId.set(tagged);
    }
    const fresh = query.get('newFromBank');
    if (fresh === '1' || fresh === 'true') {
      this.filterNewFromBank.set(true);
    }
    void this.load(query.get('transaction'));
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
      }
      // Alongside the rest, not after it: nothing waits on tags, and a failure leaves none.
      void this.loadTags();
      const [ledger, accounts, categories] = await Promise.all([
        firstValueFrom(this.service.list(this.query())),
        firstValueFrom(this.accountsService.list()),
        firstValueFrom(this.categoriesService.list()),
      ]);
      this.showLedger(ledger);
      this.accounts.set(accounts.content);
      this.categories.set(categories.content);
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

  /**
   * The household's tags. A failure leaves none: the filter is then not offered and the form's
   * Tags field still takes names, which the server matches or creates.
   */
  private async loadTags(): Promise<void> {
    this.tags.set(await firstValueFrom(this.tagsService.listOrNone()));
  }

  /** Re-queries the ledger alone, leaving the accounts and categories already in hand. */
  private async reloadLedger(): Promise<void> {
    try {
      this.showLedger(await firstValueFrom(this.service.list(this.query())));
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    }
  }

  /**
   * Shows a ledger page, keeping the New marker on rows already shown as New this visit, and once
   * it has rendered tells the server they were seen (rule 33d).
   */
  private showLedger(ledger: Ledger): void {
    const content = ledger.content.map((row) => {
      if (row.newFromBank) {
        this.shownNew.add(row.id);
        return row;
      }
      return this.shownNew.has(row.id) ? { ...row, newFromBank: true } : row;
    });
    this.ledger.set({ ...ledger, content });
    const through = newestNew(ledger.content);
    if (through !== null && (this.seenThrough === null || Date.parse(through) > this.seenThrough)) {
      this.seenThrough = Date.parse(through);
      afterNextRender(() => void this.markSeen(through), { injector: this.injector });
    }
  }

  /** Moves the caller's own New mark forward. Advisory: a failure only means New shows again. */
  private async markSeen(through: string): Promise<void> {
    try {
      await firstValueFrom(this.bankService.markRowsSeen(through));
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

  protected async toggleUncategorised(): Promise<void> {
    const next = !this.filterUncategorised();
    this.filterUncategorised.set(next);
    if (next) {
      this.filterCategoryId.set('');
    }
    await this.refilter();
  }

  protected async setFrom(value: string): Promise<void> {
    this.filterFrom.set(value);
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

  protected async setTagFilter(value: string): Promise<void> {
    this.filterTagId.set(value);
    await this.refilter();
  }

  protected async clearFilters(): Promise<void> {
    this.filterAccountId.set('');
    this.filterCategoryId.set('');
    this.filterUncategorised.set(false);
    this.filterFrom.set('');
    this.filterTo.set('');
    this.filterSearch.set('');
    this.filterTagId.set('');
    this.filterNewFromBank.set(false);
    await this.refilter();
  }

  /** Any filter change goes back to page 0: page 3 of a different query is not a page at all. */
  private async refilter(): Promise<void> {
    this.page.set(0);
    await this.reloadLedger();
  }

  protected async goToPage(next: number): Promise<void> {
    if (next < 0 || next >= this.totalPages()) {
      return;
    }
    this.page.set(next);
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
          ? 'planLink.doneIncome'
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
    this.pendingDelete.set(transaction);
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
  }

  // ------------------------------------------------------------------ pairing (rule 12)

  protected readonly pairTarget = signal<Transaction | null>(null);
  protected readonly pairFilter = signal<PairFilter>({ accountId: '', from: '', to: '' });
  protected readonly pairCandidates = signal<readonly Transaction[]>([]);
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
   * is suggested or preselected (rule 12).
   */
  protected async openPair(row: Transaction): Promise<void> {
    this.resetTransferState();
    this.dialog.set(null);
    this.transferDialog.set(null);
    this.pairError.set(null);
    this.pairFilter.set({ accountId: '', from: '', to: '' });
    this.pairPageIndex.set(0);
    this.pairTarget.set(row);
    await this.loadPairCandidates();
  }

  protected closePair(): void {
    this.pairTarget.set(null);
    this.pairCandidates.set([]);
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

  protected readonly pageSize = LEDGER_PAGE_SIZE;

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
