import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { LastAccountService } from '../../../core/last-account.service';
import { amountFraction, compareAmounts } from '../../../core/money';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { ContributionDialogComponent } from '../components/contribution-dialog.component';
import { GoalDialogComponent } from '../components/goal-dialog.component';
import { GoalChip, goalChip, goalLines, goalMeta } from '../data/goal-card';
import { Goal, isPreviewAnswer } from '../data/goal.models';
import {
  ContributionFormValue,
  Direction,
  GoalFormValue,
  Said,
  buildContribution,
  buildCreateGoal,
  buildDraftPreview,
  projectionSaid,
} from '../data/goal-patch';
import { GoalsService } from '../data/goals.service';

/** One goal card, its words already chosen. */
interface GoalRow {
  readonly goal: Goal;
  readonly meta: Said;
  readonly chip: GoalChip | null;
  readonly lines: readonly Said[];
  /** The bar's fill, 0 to 100. The one place an amount becomes a number: a ratio, aria-hidden. */
  readonly filled: number;
  /** Saved is below zero after a large withdrawal: drawn in the negative role. */
  readonly negative: boolean;
}

/** A contribution being entered from a card. */
interface Contributing {
  readonly goal: Goal;
  readonly direction: Direction;
}

/** Goals in one currency. There is only one group unless the household saves in several. */
interface CurrencyGroup {
  readonly currency: string;
  readonly rows: readonly GoalRow[];
}

/**
 * `/goals` — what the household is saving for, as a grid of cards (*Redesign (A)*).
 *
 * - **Grouped by currency only when there is more than one**, the accounts rule, and **never
 *   totalled across goals**: a sum of savings goals is a number with nothing to act on.
 * - **Each card says one fact a line**, from the server's figures. The chip compares two months;
 *   the client never subtracts two amounts. The full projection sentence is on the goal's page.
 * - **Set money aside and Take some out** open the goal page's own dialog and send the same body
 *   (CLAUDE.md #13: a set-aside from an account records the transfer).
 * - **The empty state says what a goal is for**, and never draws a $0 of $0 bar.
 * - **Finished (archived) goals sit behind a toggle**, in their own section.
 * - **A `VIEWER` sees every figure and no control.**
 */
@Component({
  selector: 'app-goals-page',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    MoneyPipe,
    AvatarComponent,
    ChipComponent,
    IconComponent,
    GoalDialogComponent,
    ContributionDialogComponent,
    ConfirmDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './goals.page.html',
  styleUrl: './goals.page.css',
})
export class GoalsPage {
  private readonly goalsService = inject(GoalsService);
  private readonly accountsService = inject(AccountsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly lastAccount = inject(LastAccountService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  private readonly goals = signal<readonly Goal[]>([]);
  protected readonly accounts = signal<readonly Account[]>([]);
  protected readonly showArchived = signal(false);

  protected readonly adding = signal(false);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly previewSaid = signal<readonly Said[]>([]);
  protected readonly previewUnavailable = signal(false);
  protected readonly notice = signal<Said | null>(null);
  protected readonly contributing = signal<Contributing | null>(null);
  protected readonly markingDone = signal<Goal | null>(null);
  /** A failed *Mark as done*: the confirmation closes and the page says why. */
  protected readonly actionError = signal<ApiError | null>(null);

  /** Which preview answer is current. A slow answer to an older question is dropped. */
  private previewRequest = 0;

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly baseCurrency = computed(() => this.auth.membership()?.baseCurrency ?? '');

  private readonly active = computed(() => this.goals().filter((goal) => !goal.archived));

  protected readonly archived = computed<readonly GoalRow[]>(() =>
    this.goals()
      .filter((goal) => goal.archived)
      .map((goal) => this.row(goal)),
  );

  protected readonly empty = computed(() => this.active().length === 0);

  /** Today as `YYYY-MM-DD`, in the viewer's own calendar — a date is a calendar question. */
  protected readonly today = computed(() => {
    const now = new Date();
    return `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
  });

  /** What "From" may name for the goal being contributed to: open accounts in its currency. */
  protected readonly fromAccounts = computed(() => {
    const currency = this.contributing()?.goal.currency;
    return this.accounts().filter((account) => !account.archived && account.currency === currency);
  });

  protected readonly lastFrom = computed(() =>
    this.lastAccount.pick('goal-contribution', this.fromAccounts()),
  );

  protected readonly keptIn = computed(() => {
    const goal = this.contributing()?.goal;
    return goal?.accountId ? (this.accountById(goal.accountId) ?? null) : null;
  });

  /**
   * The active goals, grouped by currency in the server's own order within each group. One group
   * gets no heading: a currency label over a list that is all one currency is noise.
   */
  protected readonly groups = computed<readonly CurrencyGroup[]>(() => {
    const byCurrency = new Map<string, GoalRow[]>();
    for (const goal of this.active()) {
      const rows = byCurrency.get(goal.currency) ?? [];
      rows.push(this.row(goal));
      byCurrency.set(goal.currency, rows);
    }
    return [...byCurrency.entries()].map(([currency, rows]) => ({ currency, rows }));
  });

  protected readonly grouped = computed(() => this.groups().length > 1);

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
    const [goals, accounts] = await Promise.all([
      firstValueFrom(this.goalsService.list(true, 0, 200)),
      firstValueFrom(this.accountsService.list()),
    ]);
    this.goals.set(goals.content);
    this.accounts.set(accounts.content);
  }

  protected openContribute(goal: Goal, direction: Direction): void {
    this.resetDialog();
    this.contributing.set({ goal, direction });
  }

  protected async submitContribution(form: ContributionFormValue): Promise<void> {
    const contributing = this.contributing();
    if (contributing === null) {
      return;
    }
    const { goal, direction } = contributing;
    await this.write(
      () =>
        firstValueFrom(this.goalsService.contribute(goal.id, buildContribution(form, direction))),
      { key: direction === 'in' ? 'goals.contribute.recordedIn' : 'goals.contribute.recordedOut' },
    );
    if (direction === 'in' && goal.accountId) {
      this.lastAccount.remember('goal-contribution', form.fromAccountId);
    }
  }

  protected askMarkDone(goal: Goal): void {
    this.resetDialog();
    this.markingDone.set(goal);
  }

  /** *Mark as done* is archiving: the goal keeps its history and joins the finished goals. */
  protected async markDone(): Promise<void> {
    const goal = this.markingDone();
    if (goal === null) {
      return;
    }
    this.dialogBusy.set(true);
    try {
      await firstValueFrom(this.goalsService.archive(goal.id));
      this.resetDialog();
      this.notice.set({ key: 'goals.done.done' });
      await this.read();
    } catch (thrown) {
      this.resetDialog();
      this.actionError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /** One write from a dialog: busy while in flight, the error kept in the dialog, then re-read. */
  private async write(send: () => Promise<unknown>, done: Said): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await send();
      this.resetDialog();
      this.notice.set(done);
      await this.read();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected toggleArchived(): void {
    this.showArchived.update((shown) => !shown);
  }

  protected openAdd(): void {
    this.resetDialog();
    this.adding.set(true);
  }

  protected closeDialog(): void {
    this.resetDialog();
  }

  /**
   * Asks the server what this goal would report. **A convenience, never a gate**: a refused or
   * failed preview says so and saving still works, and nothing here works the figure out instead.
   */
  protected async askPreview(form: GoalFormValue): Promise<void> {
    const request = ++this.previewRequest;
    const body = buildDraftPreview(form);
    if (body === null) {
      this.previewSaid.set([]);
      this.previewUnavailable.set(false);
      return;
    }
    try {
      const answer: unknown = await firstValueFrom(this.goalsService.previewDraft(body));
      if (request !== this.previewRequest) {
        return;
      }
      if (isPreviewAnswer(answer)) {
        this.previewSaid.set(
          projectionSaid(
            {
              currency: answer.currency,
              targetMonth: body.targetMonth ?? null,
              monthlyContribution: answer.monthlyContribution,
              reached: answer.reached,
              overdue: answer.overdue,
              projection: answer.projection,
            },
            this.formatters,
            'one-amount',
          ),
        );
        this.previewUnavailable.set(false);
      } else {
        this.previewSaid.set([]);
        this.previewUnavailable.set(true);
      }
    } catch {
      if (request !== this.previewRequest) {
        return;
      }
      this.previewSaid.set([]);
      this.previewUnavailable.set(true);
    }
  }

  protected async submitGoal(form: GoalFormValue): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const request = buildCreateGoal(form);
      await firstValueFrom(this.goalsService.create(request));
      this.resetDialog();
      this.notice.set({ key: 'goals.created', params: { name: request.name } });
      await this.read();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  private resetDialog(): void {
    this.actionError.set(null);
    this.adding.set(false);
    this.contributing.set(null);
    this.markingDone.set(null);
    this.dialogBusy.set(false);
    this.dialogError.set(null);
    // A preview belongs to the dialog that asked for it.
    this.previewRequest += 1;
    this.previewSaid.set([]);
    this.previewUnavailable.set(false);
  }

  private readonly formatters = {
    money: (amount: string, currency: string) => this.i18n.formatMoney(amount, currency),
    month: (period: string) => this.i18n.formatMonth(period),
  };

  private accountById(id: string): Account | undefined {
    return this.accounts().find((account) => account.id === id);
  }

  private row(goal: Goal): GoalRow {
    const account = goal.accountId === null ? undefined : this.accountById(goal.accountId);
    const fraction = amountFraction(goal.saved, goal.targetAmount) ?? 0;
    return {
      goal,
      meta: goalMeta(goal, account?.name ?? null, this.formatters),
      chip: goalChip(goal),
      lines: goalLines(goal, this.formatters),
      filled: Math.min(Math.max(fraction, 0), 1) * 100,
      negative: compareAmounts(goal.saved, '0') === -1,
    };
  }
}
