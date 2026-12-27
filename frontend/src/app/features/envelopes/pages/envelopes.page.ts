import {
  ChangeDetectionStrategy,
  Component,
  ResourceRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { pageAction } from '../../../core/shell/page-action';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { LastAccountService } from '../../../core/last-account.service';
import { magnitude } from '../../../core/money';
import { currentDate, currentPeriod, isPeriod, shiftPeriod } from '../../../core/period';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { MonthSwitcherComponent } from '../../../shared/components/month-switcher.component';
import { OwlNoteComponent } from '../../../shared/components/owl-note.component';
import { SpendingCardComponent } from '../../../shared/components/spending-card.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Category } from '../../categories/data/category.models';
import { CategoriesService } from '../../categories/data/categories.service';
import { BillsService } from '../../bills/data/bills.service';
import { PeriodSummaryService } from '../../bills/data/summary.service';
import { ReportsService } from '../../insights/data/reports.service';
import { BillsMonthCardComponent } from '../components/bills-month-card.component';
import { EnvelopeCardComponent } from '../components/envelope-card.component';
import { EnvelopeLogComponent } from '../components/envelope-log.component';
import { FreshMonthComponent } from '../components/fresh-month.component';
import { StillFreeCardComponent } from '../components/still-free-card.component';
import { EnvelopeDialogComponent } from '../components/envelope-dialog.component';
import { QuickAddComponent } from '../components/quick-add.component';
import { StopRepeatingDialogComponent } from '../components/stop-repeating-dialog.component';
import {
  EntryFormValue,
  EnvelopeFormValue,
  buildEntryCreate,
  buildEntryPatch,
  buildEnvelopeCreate,
  buildEnvelopePatch,
  patchIsEmpty,
  startsRepeating,
} from '../data/envelope-patch';
import { furthestOver, repeatAll } from '../data/budget';
import { Envelope, EnvelopeEntry, EnvelopePage as EnvelopeList } from '../data/envelope.models';
import { EnvelopesService } from '../data/envelopes.service';

interface EnvelopeDialogTarget {
  envelope: Envelope | null;
  /** "Add envelope to this month": the current month, amount first, repeating. */
  quick: boolean;
}

interface EntryDialogTarget {
  envelope: Envelope;
  entry: EnvelopeEntry | null;
}

/** A raise the owl's note made, so **Undo** can put the old amount back. */
interface Raised {
  envelope: Envelope;
  previousAmount: string;
}

/** Envelopes whose over-plan note was left, on this device: an id names one month's copy. */
const LEFT_KEY = 'budget-owl.budget.fix-left';
const LEFT_KEPT = 50;

type PendingAction =
  | { kind: 'archive' | 'delete'; envelope: Envelope }
  | { kind: 'deleteEntry'; envelope: Envelope; entry: EnvelopeEntry };

/**
 * **Budget, This month**: what is still free, the month's envelopes as jars, where the money
 * went and the bills still to pay (`docs/features/envelopes.md`, *Redesign (A)*).
 *
 * Smart: it fetches, coordinates and holds the state. Each card reads on its own, so one failed
 * read stays in its card. Five behaviours here are the feature's rules rather than UI taste:
 *
 * - **`remaining` is the headline on every card**, and an overspent one says *Over by*. Nothing
 *   clamps it — "you are $11.20 over" is the information somebody needs.
 * - **The owl's one fix moves no money and says so.** Raising the plan to what was spent leaves
 *   Still free where it was (ADR-0064), and **Undo** puts the old amount back.
 * - **Logging spend is two taps from the list**: the card, then **Log spend**, which asks for an
 *   amount and nothing else.
 * - **The log says where every row came from.** A figure typed and a figure taken from a
 *   transaction are different kinds of claim and are never presented identically.
 * - **The totals are safe to add** where account balances are not (ADR-0022): every envelope in a
 *   household shares its base currency, so nothing is being converted. The server computes them
 *   anyway; this page does no arithmetic on money at all.
 */
@Component({
  selector: 'app-envelopes-page',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    ErrorAlertComponent,
    BillsMonthCardComponent,
    EnvelopeCardComponent,
    EnvelopeLogComponent,
    FreshMonthComponent,
    IconComponent,
    MonthSwitcherComponent,
    OwlNoteComponent,
    SpendingCardComponent,
    StillFreeCardComponent,
    NoHouseholdComponent,
    EnvelopeDialogComponent,
    QuickAddComponent,
    StopRepeatingDialogComponent,
    ConfirmDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './envelopes.page.html',
  styleUrl: './envelopes.page.css',
})
export class EnvelopesPage {
  private readonly service = inject(EnvelopesService);
  private readonly categoriesService = inject(CategoriesService);
  private readonly accountsService = inject(AccountsService);
  private readonly lastAccount = inject(LastAccountService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly summaryService = inject(PeriodSummaryService);
  private readonly billsService = inject(BillsService);
  private readonly reportsService = inject(ReportsService);
  private readonly query = inject(ActivatedRoute).snapshot.queryParamMap;
  /** `?period=2026-08`, from a transaction's chip or Bills & income: the month to open on. */
  private readonly askedPeriod = this.query.get('period');
  /** `?add=this-month`, from Home's quick action: open "Add envelope to this month". */
  private readonly askedToAdd = this.query.get('add') === 'this-month';

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  protected readonly thisMonth = currentPeriod();
  protected readonly period = signal(this.thisMonth);
  private readonly envelopes = signal<readonly Envelope[]>([]);
  /** Last month's single envelopes this month has none like: offered only on this month. */
  protected readonly couldRepeat = signal<readonly Envelope[]>([]);
  protected readonly stopping = signal<Envelope | null>(null);
  protected readonly categories = signal<readonly Category[]>([]);
  private readonly accounts = signal<readonly Account[]>([]);
  /**
   * What "Paid with" may name: open accounts in the envelope's currency. An account in another
   * currency would be refused (ADR-0022), so it is not offered.
   */
  protected readonly payableAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived && account.currency === this.currency()),
  );
  protected readonly lastPaidWith = computed(() =>
    this.lastAccount.pick('envelope-entry', this.payableAccounts()),
  );
  protected readonly totals = signal<{
    allocated: string;
    spent: string;
    remaining: string;
    currency: string;
  } | null>(null);

  protected readonly showArchived = signal(false);

  /** Set once the month to open on is chosen, so the other cards ask for the right one. */
  private readonly ready = signal(false);
  private readonly ask = computed(() => (this.ready() ? this.period() : undefined));

  protected readonly summary = rxResource({
    params: this.ask,
    stream: ({ params }) => this.summaryService.get(params),
  });
  protected readonly bills = rxResource({
    params: this.ask,
    stream: ({ params }) => this.billsService.list(params, false),
  });
  protected readonly spending = rxResource({
    params: this.ask,
    stream: ({ params }) => this.reportsService.spendingByCategory(params, params),
  });
  protected readonly lastMonthName = computed(() =>
    this.i18n.formatMonth(shiftPeriod(this.period(), -1)),
  );

  /** The envelope whose log is open, and the log itself. */
  protected readonly openLogFor = signal<string | null>(null);
  protected readonly opened = computed(
    () => this.envelopes().find((e) => e.id === this.openLogFor()) ?? null,
  );
  protected readonly logEntries = signal<readonly EnvelopeEntry[]>([]);
  protected readonly logLoading = signal(false);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly active = computed(() => this.envelopes().filter((e) => !e.archived));
  protected readonly archived = computed(() => this.envelopes().filter((e) => e.archived));
  protected readonly currency = computed(
    () => this.totals()?.currency ?? this.auth.membership()?.baseCurrency ?? '',
  );
  /** The month, named for the viewer's locale — "August 2026", never "2026-08". */
  protected readonly periodName = computed(() => this.i18n.formatMonth(this.period()));

  /** Envelope ids whose note was left on this device. */
  private readonly left = signal<readonly string[]>(readLeft());
  protected readonly raised = signal<Raised | null>(null);
  /** The owl's note: the envelope furthest over, unless it was left or has just been raised. */
  protected readonly fix = computed(() => {
    const worst = furthestOver(this.active());
    return worst && !this.left().includes(worst.id) && this.raised() === null ? worst : null;
  });
  protected readonly magnitude = magnitude;
  protected readonly repeatingAll = signal(false);
  protected readonly repeatAllNotice = signal<string | null>(null);

  protected readonly envelopeDialog = signal<EnvelopeDialogTarget | null>(null);
  protected readonly entryDialog = signal<EntryDialogTarget | null>(null);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);

  protected readonly busyId = signal<string | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly actionErrorSubject = signal<string | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);
  protected readonly noticeParams = signal<MessageParams | undefined>(undefined);
  protected readonly pending = signal<PendingAction | null>(null);

  /** Today as `YYYY-MM-DD`, in the viewer's own calendar — a date is a calendar question. */
  protected readonly today = currentDate();

  protected readonly confirmText = computed(() => {
    const action = this.pending();
    if (!action) {
      return null;
    }
    if (action.kind === 'archive') {
      return {
        heading: this.i18n.t('envelopes.archiveHeading', { name: action.envelope.name }),
        message: this.i18n.t('envelopes.archiveMessage'),
        action: this.i18n.t('envelopes.archive'),
        tone: 'ordinary' as const,
      };
    }
    if (action.kind === 'delete') {
      return {
        heading: this.i18n.t('envelopes.deleteHeading', { name: action.envelope.name }),
        // Says what goes and what stays. The transactions are the thing somebody is afraid of.
        message: this.i18n.t('envelopes.deleteMessage', { count: action.envelope.entryCount }),
        action: this.i18n.t('common.delete'),
        tone: 'destructive' as const,
      };
    }
    const entry = action.kind === 'deleteEntry' ? action.entry : null;
    return {
      heading: this.i18n.t('envelopes.deleteEntryHeading'),
      // Says that the transaction goes too, before a balance moves.
      message:
        entry?.recordedTransaction && entry.paidFromAccountName
          ? this.i18n.t('envelopes.deleteRecordedEntryMessage', {
              name: action.envelope.name,
              account: entry.paidFromAccountName,
            })
          : this.i18n.t('envelopes.deleteEntryMessage', { name: action.envelope.name }),
      action: this.i18n.t('common.delete'),
      tone: 'destructive' as const,
    };
  });

  /** "New envelope" from the jump bar. */
  private readonly asked = pageAction();

  constructor() {
    void this.load();
    effect(() => {
      if (this.asked() !== 'envelope' || this.loading()) {
        return;
      }
      untracked(() => {
        this.asked.set(null);
        if (this.canWrite()) {
          this.openAdd();
        }
      });
    });
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      // Which month to open on is decided before anything is fetched for it. The current month is
      // right whenever it has envelopes; when it does not and earlier months do, landing on an
      // empty screen looks broken to somebody who knows they set envelopes up. So the most recent
      // month that has any wins, and the header names it plainly.
      const periods = await firstValueFrom(this.service.periods());
      if (this.askedPeriod && isPeriod(this.askedPeriod)) {
        this.period.set(this.askedPeriod);
      } else if (!this.askedToAdd && periods.length > 0 && !periods.includes(this.period())) {
        // The server copies this month's repeats in before it answers, so a month listed here is
        // one with envelopes in it.
        this.period.set(periods[0]);
      }

      const [page, categories, accounts] = await Promise.all([
        firstValueFrom(this.service.list(this.period())),
        firstValueFrom(this.categoriesService.list()),
        firstValueFrom(this.accountsService.list()),
      ]);
      this.show(page);
      this.ready.set(true);
      this.categories.set(categories.content);
      this.accounts.set(accounts.content);
      this.noHousehold.set(false);
      if (this.askedToAdd && this.canWrite()) {
        this.openAddToThisMonth();
      }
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

  /** Re-reads this period's envelopes, leaving the categories already in hand. */
  private async reload(): Promise<void> {
    try {
      this.show(await firstValueFrom(this.service.list(this.period())));
      // An envelope archived or deleted from its log takes the log with it.
      const open = this.opened();
      if (open && !open.archived) {
        await this.openLog(open.id, true);
      } else {
        this.closeLog();
      }
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    }
  }

  /** After a write that changes the month's figures, the other cards read again too. */
  private refreshCards(): void {
    this.summary.reload();
    this.bills.reload();
  }

  private show(page: EnvelopeList): void {
    this.envelopes.set(page.content);
    this.couldRepeat.set(page.couldRepeat ?? []);
    this.totals.set({
      allocated: page.totalAllocated,
      spent: page.totalSpent,
      remaining: page.totalRemaining,
      currency: page.currency,
    });
  }

  // ------------------------------------------------------------------------------ the period

  protected async shift(step: number): Promise<void> {
    await this.goToPeriod(shiftPeriod(this.period(), step));
  }

  protected async goToPeriod(value: string): Promise<void> {
    this.period.set(value);
    this.openLogFor.set(null);
    this.raised.set(null);
    this.repeatAllNotice.set(null);
    this.notice.set(null);
    await this.reload();
  }

  protected toggleArchived(): void {
    this.showArchived.update((shown) => !shown);
  }

  // --------------------------------------------------------------------------------- the log

  protected async showLog(envelope: Envelope): Promise<void> {
    this.logEntries.set([]);
    await this.openLog(envelope.id, false);
  }

  protected closeLog(): void {
    this.openLogFor.set(null);
    this.logEntries.set([]);
  }

  private async openLog(envelopeId: string, quietly: boolean): Promise<void> {
    this.openLogFor.set(envelopeId);
    if (!quietly) {
      this.logLoading.set(true);
    }
    try {
      this.logEntries.set((await firstValueFrom(this.service.log(envelopeId))).content);
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      this.openLogFor.set(null);
    } finally {
      this.logLoading.set(false);
    }
  }

  // ------------------------------------------------------------------------- the owl's one fix

  /** **Raise to $41.20**: this month's plan becomes what was spent. No money moves. */
  protected async raiseToSpent(envelope: Envelope): Promise<void> {
    await this.run(
      envelope.id,
      envelope.name,
      async () => {
        const after = await firstValueFrom(
          this.service.update(envelope.id, {
            version: envelope.version,
            amount: envelope.spent,
            applyTo: 'THIS_MONTH',
          }),
        );
        this.raised.set({ envelope: after, previousAmount: envelope.amount });
      },
      null,
    );
  }

  /** **Undo**: the same change with the old amount, from the version the raise left. */
  protected async undoRaise(): Promise<void> {
    const raised = this.raised();
    if (!raised) {
      return;
    }
    const { envelope, previousAmount } = raised;
    await this.run(
      envelope.id,
      envelope.name,
      async () => {
        try {
          await firstValueFrom(
            this.service.update(envelope.id, {
              version: envelope.version,
              amount: previousAmount,
              applyTo: 'THIS_MONTH',
            }),
          );
        } catch (thrown) {
          // Changed or gone since the raise: this Undo can never work, so it goes, and the page
          // shows the envelope as it is now.
          const status = asApiError(thrown).status;
          if (status === 409 || status === 404) {
            this.raised.set(null);
            void this.reload();
            this.refreshCards();
          }
          throw thrown;
        }
        this.raised.set(null);
      },
      'budget.fix.undone',
      { name: envelope.name, amount: this.i18n.formatMoney(previousAmount, envelope.currency) },
    );
  }

  /** *"Eating Out went $11.20 over."* */
  protected overLine(envelope: Envelope): string {
    return this.i18n.t('budget.fix.over', {
      name: envelope.name,
      amount: this.i18n.formatMoney(magnitude(envelope.remaining), envelope.currency),
    });
  }

  /** *"Eating Out's plan is now $41.20."* */
  protected raisedLine({ envelope }: Raised): string {
    return this.i18n.t('budget.fix.raised', {
      name: envelope.name,
      amount: this.i18n.formatMoney(envelope.amount, envelope.currency),
    });
  }

  /** **Leave it**: no note for this envelope this month, on this device. */
  protected leaveIt(envelope: Envelope): void {
    this.left.set(rememberLeft(envelope.id));
  }

  // ------------------------------------------------------------------------ a fresh month

  /**
   * **Repeat August's 4 envelopes**: one after another, stopping at the first refusal and saying
   * which were repeated, so nobody is left guessing which of a burst of requests landed.
   */
  protected async repeatOffered(): Promise<void> {
    this.repeatingAll.set(true);
    this.resetDialogState();
    this.repeatAllNotice.set(null);
    const result = await repeatAll(this.couldRepeat(), (envelope) =>
      firstValueFrom(this.service.repeat(envelope.id)),
    );
    if (result.failed) {
      this.actionError.set(asApiError(result.failed.error));
      this.repeatAllNotice.set(
        result.repeated.length === 0
          ? this.i18n.t('budget.fresh.stoppedFirst', { name: result.failed.name })
          : this.i18n.t('budget.fresh.stoppedAt', {
              name: result.failed.name,
              names: result.repeated.join(', '),
            }),
      );
    } else {
      this.notice.set('budget.fresh.repeated');
    }
    this.repeatingAll.set(false);
    if (result.repeated.length > 0) {
      await this.reload();
      this.refreshCards();
    }
  }

  // ---------------------------------------------------------------------------------- writing

  protected openAdd(): void {
    this.resetDialogState();
    this.envelopeDialog.set({ envelope: null, quick: false });
  }

  /** "Add envelope to this month": always the current month, whichever one is on screen. */
  protected openAddToThisMonth(): void {
    this.resetDialogState();
    this.envelopeDialog.set({ envelope: null, quick: true });
  }

  protected openEdit(envelope: Envelope): void {
    this.resetDialogState();
    this.envelopeDialog.set({ envelope, quick: false });
  }

  /** "Repeat this every month?" on last month's envelope. */
  protected async repeat(envelope: Envelope): Promise<void> {
    await this.run(
      envelope.id,
      envelope.name,
      () => this.service.repeat(envelope.id),
      'envelopes.repeated',
    );
  }

  protected askToStop(envelope: Envelope): void {
    this.resetDialogState();
    this.stopping.set(envelope);
  }

  /** The month a stop is suggested from: the one after this envelope's, and never a past one. */
  protected stopSuggested(envelope: Envelope): string {
    const next = shiftPeriod(envelope.period, 1);
    return next < this.thisMonth ? this.thisMonth : next;
  }

  protected async stop(from: string): Promise<void> {
    const envelope = this.stopping();
    if (!envelope) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(this.service.stopRepeating(envelope.id, from));
      this.stopping.set(null);
      this.notice.set('envelopes.stopped');
      await this.reload();
      this.refreshCards();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected repeatsLabel(envelope: Envelope): string | null {
    if (!envelope.repeats) {
      return null;
    }
    return envelope.repeatsUntil
      ? this.i18n.t('envelopes.repeatsUntil', {
          month: this.i18n.formatMonth(envelope.repeatsUntil),
        })
      : this.i18n.t('envelopes.repeats');
  }

  /** Whether this month of a repeat is followed by more: only then is there something to stop. */
  protected repeatsOn(envelope: Envelope): boolean {
    return (
      envelope.repeats === true &&
      (envelope.repeatsUntil == null || envelope.repeatsUntil >= this.thisMonth)
    );
  }

  protected closeEnvelopeDialog(): void {
    this.envelopeDialog.set(null);
    this.resetDialogState();
  }

  protected async submitEnvelope(form: EnvelopeFormValue): Promise<void> {
    const target = this.envelopeDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target.envelope === null) {
        await firstValueFrom(this.service.create(buildEnvelopeCreate(form)));
        this.notice.set('envelopes.created');
        // A new envelope may be for another month; follow it there rather than leaving the
        // person looking at a list it is not in.
        if (form.period !== this.period()) {
          this.period.set(form.period);
        }
      } else {
        const patch = buildEnvelopePatch(target.envelope, form);
        const repeat = startsRepeating(target.envelope, form);
        if (patchIsEmpty(patch) && !repeat) {
          this.closeEnvelopeDialog();
          return;
        }
        if (!patchIsEmpty(patch)) {
          await firstValueFrom(this.service.update(target.envelope.id, patch));
        }
        if (repeat) {
          await firstValueFrom(this.service.repeat(target.envelope.id));
        }
        this.notice.set(repeat ? 'envelopes.repeated' : 'envelopes.updated');
      }
      this.envelopeDialog.set(null);
      await this.reload();
      this.refreshCards();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected openQuickAdd(envelope: Envelope): void {
    this.resetDialogState();
    this.entryDialog.set({ envelope, entry: null });
  }

  protected openEditEntry(envelope: Envelope, entry: EnvelopeEntry): void {
    this.resetDialogState();
    this.entryDialog.set({ envelope, entry });
  }

  protected closeEntryDialog(): void {
    this.entryDialog.set(null);
    this.resetDialogState();
  }

  protected async submitEntry(form: EntryFormValue): Promise<void> {
    const target = this.entryDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target.entry === null) {
        await firstValueFrom(this.service.logEntry(target.envelope.id, buildEntryCreate(form)));
        this.lastAccount.remember('envelope-entry', form.paidFromAccountId);
        this.notice.set('envelopes.logged');
      } else {
        const patch = buildEntryPatch(target.entry, form);
        if (patchIsEmpty(patch)) {
          this.closeEntryDialog();
          return;
        }
        await firstValueFrom(this.service.updateEntry(target.envelope.id, target.entry.id, patch));
        this.notice.set('envelopes.entryUpdated');
      }
      this.entryDialog.set(null);
      await this.reload();
      this.refreshCards();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected askToArchive(envelope: Envelope): void {
    this.pending.set({ kind: 'archive', envelope });
  }

  protected askToDelete(envelope: Envelope): void {
    this.pending.set({ kind: 'delete', envelope });
  }

  protected askToDeleteEntry(envelope: Envelope, entry: EnvelopeEntry): void {
    this.pending.set({ kind: 'deleteEntry', envelope, entry });
  }

  protected cancelPending(): void {
    this.pending.set(null);
  }

  protected async confirmPending(): Promise<void> {
    const action = this.pending();
    if (!action) {
      return;
    }
    this.pending.set(null);
    switch (action.kind) {
      case 'archive':
        await this.run(
          action.envelope.id,
          action.envelope.name,
          () => this.service.archive(action.envelope.id),
          'envelopes.archived',
        );
        break;
      case 'delete':
        await this.run(
          action.envelope.id,
          action.envelope.name,
          () => this.service.remove(action.envelope.id),
          'envelopes.deleted',
        );
        break;
      case 'deleteEntry':
        await this.run(
          action.entry.id,
          action.envelope.name,
          () => this.service.removeEntry(action.envelope.id, action.entry.id),
          'envelopes.entryDeleted',
        );
        break;
    }
  }

  protected async unarchive(envelope: Envelope): Promise<void> {
    await this.run(
      envelope.id,
      envelope.name,
      () => this.service.unarchive(envelope.id),
      'envelopes.unarchived',
    );
  }

  /**
   * Runs one row-level request, keeping the failure beside the thing it was about.
   *
   * A refused write must not empty the screen: the state is reloaded only on success, and on
   * failure the list is exactly as it was with an explanation naming the envelope.
   */
  private async run(
    id: string,
    subject: string,
    request: () => Observable<unknown> | Promise<unknown>,
    said: MessageKey | null,
    saidParams?: MessageParams,
  ): Promise<void> {
    this.busyId.set(id);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
    this.notice.set(null);
    this.noticeParams.set(undefined);
    try {
      const pending = request();
      await (pending instanceof Promise ? pending : firstValueFrom(pending));
      this.notice.set(said);
      this.noticeParams.set(saidParams);
      await this.reload();
      this.refreshCards();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      this.actionErrorSubject.set(subject);
    } finally {
      this.busyId.set(null);
    }
  }

  /** Where one card's read has got to: each card shows its own loading and failure. */
  protected cardState(resource: ResourceRef<unknown>): 'loading' | 'failed' | 'ready' {
    if (resource.hasValue()) {
      return 'ready';
    }
    return resource.status() === 'error' ? 'failed' : 'loading';
  }

  private resetDialogState(): void {
    this.dialogBusy.set(false);
    this.dialogError.set(null);
    this.notice.set(null);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
  }
}

function readLeft(): readonly string[] {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(LEFT_KEY) ?? '[]');
    return Array.isArray(stored) ? stored.filter((id): id is string => typeof id === 'string') : [];
  } catch {
    // Blocked site data or a stray value: the note shows again, which breaks nothing.
    return [];
  }
}

/** Adds `id` to what was left and returns the list, newest last, keeping the most recent few. */
function rememberLeft(id: string): readonly string[] {
  const next = [...readLeft().filter((kept) => kept !== id), id].slice(-LEFT_KEPT);
  try {
    localStorage.setItem(LEFT_KEY, JSON.stringify(next));
  } catch {
    // As above: forgetting a dismissal breaks nothing.
  }
  return next;
}
