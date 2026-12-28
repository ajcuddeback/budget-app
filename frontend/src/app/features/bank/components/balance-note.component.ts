import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, magnitude } from '../../../core/money';
import type { AccountBank } from '../../accounts/data/account.models';
import { CheckSaid, bankLines } from '../data/bank-check';
import { bankStatus } from '../data/bank-status';
import { BankGap, BankGapGroup, BankPending, BankPendingGroup } from '../data/bank.models';
import { BankService } from '../data/bank.service';

let nextId = 0;

/** How many pending rows the account shows (rule 33g); the rest are counted. */
const PENDING_SHOWN = 10;

/**
 * What the bank says about a linked account (rules 32 and 32b). When it differs from Budget Owl,
 * one line says both: "Your bank says …, which is … more.". Opening it lists what was entered
 * that no bank line matches yet, each a link to the row in Transactions, where its usual actions
 * are, and under them *Use the bank's balance*. Then, a line each, the day of the bank's balance and
 * when Budget Owl last reached the bank, or that it cannot now (#174). Then one status line (rule
 * 33g, #184) and, when the bank holds pending charges, what they are: shown, never counted. Every
 * figure is the server's. Nothing is ever corrected on its own: the button opens Correct balance,
 * and says first when pending charges would be counted twice (rule 32c).
 */
@Component({
  selector: 'app-bank-balance-note',
  imports: [NgTemplateOutlet, RouterLink, TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="bank-note">
      @if (differs()) {
        <p>
          <button
            type="button"
            class="gap-line"
            [attr.aria-expanded]="open()"
            [attr.aria-controls]="regionId"
            (click)="toggle()"
          >
            <span>
              {{
                gapKey()
                  | t
                    : {
                        bank: (bank().balance | money: currency()),
                        difference: (gapSize() | money: currency()),
                      }
              }}
            </span>
            <span class="chevron" aria-hidden="true">{{ open() ? '▴' : '▾' }}</span>
            <span class="visually-hidden">{{ name() }}</span>
          </button>
        </p>
        <div class="gap" [id]="regionId" [hidden]="!open()">
          @if (failed()) {
            <p class="small" role="alert">{{ 'bank.gap.loadFailed' | t }}</p>
            <ng-container [ngTemplateOutlet]="useBank" />
          } @else if (gap(); as found) {
            @if (found.pendingAtBank; as pending) {
              <!-- #184: the bank's pending charges are a reason too, and one closing line says
                   what both groups leave. -->
              @if (found.notAtBank.count > 0 || pending.count > 0) {
                @if (found.notAtBank.count > 0) {
                  <ng-container
                    [ngTemplateOutlet]="notAtBankList"
                    [ngTemplateOutletContext]="{ $implicit: found }"
                  />
                }
                @if (pending.count > 0) {
                  <p class="small muted">{{ 'bank.gap.pending' | t }}</p>
                  <ul class="entries pending-entries">
                    @for (entry of pending.entries; track $index) {
                      <li class="entry">
                        <span class="small">{{ entry.date | dateOnly }}</span>
                        <bdi>{{ entry.payeeName || ('transactions.noPayee' | t) }}</bdi>
                        <span class="amount">{{ entry.amount | money: found.currency }}</span>
                      </li>
                    }
                  </ul>
                  @if (morePending(pending); as count) {
                    <p class="small muted">{{ 'bank.pending.more' | t: { count: count } }}</p>
                  }
                  <p class="small">
                    {{
                      'bank.gap.pendingExplain'
                        | t: { amount: (pending.total | money: found.currency) }
                    }}
                  </p>
                }
                <p class="small">
                  @if (explainedAfterPending(found)) {
                    {{ 'bank.gap.together' | t }}
                  } @else {
                    {{
                      'bank.gap.stillUnexplained'
                        | t: { amount: (afterPending(found) | money: found.currency) }
                    }}
                  }
                </p>
              } @else {
                <p class="small">{{ 'bank.gap.nothing' | t }}</p>
              }
            } @else if (found.notAtBank.count > 0) {
              <ng-container
                [ngTemplateOutlet]="notAtBankList"
                [ngTemplateOutletContext]="{ $implicit: found }"
              />
              <p class="small">
                @if (explained(found)) {
                  {{ 'bank.gap.whole' | t }}
                } @else {
                  {{ 'bank.gap.rest' | t: { amount: (found.unexplained | money: found.currency) } }}
                }
              </p>
            } @else {
              <p class="small">{{ 'bank.gap.nothing' | t }}</p>
            }
            <ng-container [ngTemplateOutlet]="useBank" />
            @if (found.later.count > 0) {
              <p class="small muted">
                {{ 'bank.gap.later' | t: { date: (found.asOfDate | dateOnly) } }}
              </p>
              <ul class="entries">
                @for (entry of found.later.entries; track entry.transactionId) {
                  <li>
                    <a
                      class="link entry"
                      routerLink="/transactions"
                      [queryParams]="{ transaction: entry.transactionId }"
                    >
                      <span class="small muted">{{ entry.date | dateOnly }}</span>
                      <bdi>{{ entry.payeeName || ('transactions.noPayee' | t) }}</bdi>
                      <span class="amount">{{ entry.amount | money: found.currency }}</span>
                    </a>
                  </li>
                }
              </ul>
              @if (more(found.later); as count) {
                <p class="small muted">{{ 'bank.gap.more' | t: { count: count } }}</p>
              }
            }
          } @else if (open()) {
            <p class="small muted" role="status">{{ 'common.loading' | t }}</p>
          }
        </div>
      } @else if (bank().balance !== undefined && !comparable()) {
        <!-- Only when Budget Owl's figure is not there to compare (a server a release behind):
             when the two agree, the lines below say all there is to say. -->
        <p class="small">
          {{
            'bank.note.balance'
              | t: { amount: (bank().balance | money: currency()), date: (asOfDay() | dateOnly) }
          }}
        </p>
      }
      @for (line of checkLines(); track line.key) {
        <p class="small" [class.muted]="!line.key.startsWith('bank.check.failing')">
          {{ line.key | t: line.params }}
        </p>
      }
      @if (quietLines(); as lines) {
        <p class="small status" data-testid="bank-status">
          @for (line of lines; track line.key) {
            {{ line.key | t: line.params }}
          }
        </p>
      } @else if (newRows(); as fresh) {
        <p class="small status" data-testid="bank-status">
          <a
            class="link"
            routerLink="/transactions"
            [queryParams]="{ accountId: accountId(), newFromBank: 1 }"
            >{{ fresh.line.key | t: fresh.line.params }}</a
          >
        </p>
        @if (fresh.buried; as buried) {
          <p class="small muted">{{ buried.key | t: buried.params }}</p>
        }
      } @else if (statusLine(); as line) {
        <p class="small status" data-testid="bank-status">{{ line.key | t: line.params }}</p>
        @if (status().kind === 'leftOut') {
          <p class="small">
            <a class="link" routerLink="/bank-connections">{{
              'bank.status.changeSyncFrom' | t
            }}</a>
          </p>
        }
      }
      @if (pendingShown(); as found) {
        <section class="pending" [attr.aria-labelledby]="pendingId">
          <p class="small pending-title" [id]="pendingId">{{ 'bank.pending.heading' | t }}</p>
          <ul class="entries pending-entries">
            @for (entry of found.entries; track entry.id) {
              <li class="entry">
                <span class="small">{{ entry.date | dateOnly }}</span>
                <bdi>{{ entry.payeeName || ('transactions.noPayee' | t) }}</bdi>
                <span class="amount">{{ entry.amount | money: entry.currency }}</span>
              </li>
            }
          </ul>
          @if (found.more > 0) {
            <p class="small">{{ 'bank.pending.more' | t: { count: found.more } }}</p>
          }
          <p class="small">{{ 'bank.pending.notCounted' | t }}</p>
        </section>
      }
      @if (bank().openQuestions > 0) {
        <p class="small">
          <a class="link" routerLink="/needs-you">
            {{ (differs() ? 'bank.note.answerFirst' : 'bank.note.questions') | t }}
          </a>
        </p>
      }
    </div>

    <!-- Inside the opened list, under what explains the difference: the fix sits with the reasons
         rather than as one more button on the row. Not while bank questions are open: answering
         them may close the gap. -->
    <ng-template #useBank>
      @if (bank().openQuestions === 0 && canWrite()) {
        @if (warning()) {
          <!-- Rule 32c: pending charges are in the bank's figure and will arrive on their own.
               Said first, never a block: the household decides. -->
          <div
            #warn
            class="warn"
            role="group"
            tabindex="-1"
            [attr.aria-labelledby]="warnId"
            data-testid="bank-pending-warning"
          >
            @for (line of warningLines(); track line.key; let first = $first) {
              <p class="small" [attr.id]="first ? warnId : null">{{ line.key | t: line.params }}</p>
            }
            <div class="cluster warn-actions">
              <button type="button" class="btn btn-secondary btn-small" (click)="cancelWarning()">
                {{ 'common.cancel' | t }}
              </button>
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busy()"
                (click)="correctAnyway()"
              >
                {{ 'bank.gap.warn.correctAnyway' | t }}
                <span class="visually-hidden">{{ name() }}</span>
              </button>
            </div>
          </div>
        } @else {
          <p>
            <button
              #useButton
              type="button"
              class="btn btn-secondary btn-small"
              [disabled]="busy()"
              (click)="askToCorrect()"
            >
              {{ 'bank.note.correct' | t }}
              <span class="visually-hidden">{{ name() }}</span>
            </button>
          </p>
        }
      }
    </ng-template>

    <ng-template #notAtBankList let-found>
      <p class="small muted">
        {{
          (found.notAtBank.count === 1 ? 'bank.gap.notAtBankOne' : 'bank.gap.notAtBankCount')
            | t: { count: found.notAtBank.count }
        }}
      </p>
      <ul class="entries">
        @for (entry of found.notAtBank.entries; track entry.transactionId) {
          <li>
            <a
              class="link entry"
              routerLink="/transactions"
              [queryParams]="{ transaction: entry.transactionId }"
            >
              <span class="small muted">{{ entry.date | dateOnly }}</span>
              <bdi>{{ entry.payeeName || ('transactions.noPayee' | t) }}</bdi>
              <span class="amount">{{ entry.amount | money: found.currency }}</span>
            </a>
          </li>
        }
      </ul>
      @if (more(found.notAtBank); as count) {
        <p class="small muted">{{ 'bank.gap.more' | t: { count: count } }}</p>
      }
    </ng-template>
  `,
  styles: `
    .bank-note p {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .bank-note p + p,
    .bank-note p + .gap,
    .gap + p {
      margin-block-start: var(--space-1);
    }
    .gap-line {
      display: inline-flex;
      align-items: baseline;
      gap: var(--space-1);
      min-block-size: var(--touch);
      padding: var(--space-2) var(--space-3);
      border: 0;
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
      color: var(--ink);
      font: inherit;
      font-weight: 600;
      text-align: start;
      cursor: pointer;
    }
    .gap-line:hover {
      color: var(--color-accent-text-hover);
    }
    .gap {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      padding-inline-start: var(--space-3);
      border-inline-start: 2px solid var(--color-divider);
    }
    .gap[hidden] {
      display: none;
    }
    .entries {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .entry {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
      align-items: baseline;
      padding-block: var(--space-1);
    }
    .amount {
      font-variant-numeric: tabular-nums;
      margin-inline-start: auto;
    }
    /* Pending at the bank: shown, never counted, so muted and never a link (rule 18d). */
    .pending {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      margin-block-start: var(--space-1);
      padding-inline-start: var(--space-3);
      border-inline-start: 2px dashed var(--color-divider);
      color: var(--color-muted);
    }
    .pending-title {
      font-weight: 600;
    }
    .pending-entries .entry {
      padding-block: 0;
      color: var(--color-muted);
    }
    .warn {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      padding: var(--space-2) var(--space-3);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
      background: var(--color-surface);
    }
    .warn:focus-visible {
      outline: 2px solid var(--color-accent-text);
      outline-offset: 2px;
    }
    .warn-actions {
      gap: var(--space-2);
      margin-block-start: var(--space-1);
    }
  `,
})
export class BankBalanceNoteComponent {
  private readonly service = inject(BankService);
  private readonly i18n = inject(I18nService);

  readonly bank = input.required<AccountBank>();
  readonly accountId = input.required<string>();
  readonly currency = input.required<string>();
  readonly name = input.required<string>();
  readonly canWrite = input(false);
  readonly busy = input(false);
  /** The row already shows when the bank was last checked: only a failing check is said again. */
  readonly checkShown = input(false);

  readonly correctRequested = output<void>();

  protected readonly open = signal(false);
  protected readonly gap = signal<BankGap | null>(null);
  protected readonly failed = signal(false);
  protected readonly regionId = `bank-gap-${nextId}`;
  protected readonly pendingId = `bank-pending-${nextId}`;
  protected readonly warnId = `bank-warn-${nextId++}`;
  private readonly injector = inject(Injector);
  private readonly warnBox = viewChild<ElementRef<HTMLElement>>('warn');
  private readonly useButton = viewChild<ElementRef<HTMLButtonElement>>('useButton');

  /** Rule 32c's warning is showing in place of *Use the bank's balance*. */
  protected readonly warning = signal(false);
  /** The bank's pending rows for this account, or `null` until read (or when they cannot be). */
  protected readonly pending = signal<BankPending | null>(null);

  /** The one status line (rule 33g). */
  protected readonly status = computed(() =>
    bankStatus(this.bank(), {
      date: (iso) => this.i18n.formatDate(iso),
      yourBank: this.i18n.t('bank.status.yourBank'),
    }),
  );
  protected readonly quietLines = computed(() => {
    const status = this.status();
    return status.kind === 'quiet' ? status.lines : null;
  });
  protected readonly newRows = computed(() => {
    const status = this.status();
    return status.kind === 'new' ? status : null;
  });
  protected readonly statusLine = computed(() => {
    const status = this.status();
    return status.kind === 'leftOut' || status.kind === 'pending' ? status.line : null;
  });

  private readonly pendingCount = computed(() => this.bank().pendingCount ?? 0);

  /** At most 10, newest first as the server sends them, and how many more there are. */
  protected readonly pendingShown = computed(() => {
    const found = this.pending();
    // While the gap is open it lists the same charges among its reasons: said once, not twice.
    if (this.open() || this.pendingCount() === 0 || !found || found.entries.length === 0) {
      return null;
    }
    const entries = found.entries.slice(0, PENDING_SHOWN);
    return { entries, more: Math.max(0, found.count - entries.length) };
  });

  /** Rule 32c, a line each. */
  protected readonly warningLines = computed((): readonly CheckSaid[] => {
    const count = this.pendingCount();
    return count === 1
      ? [
          { key: 'bank.gap.warn.countOne' },
          { key: 'bank.gap.warn.arriveOne' },
          { key: 'bank.gap.warn.twiceOne' },
        ]
      : [
          { key: 'bank.gap.warn.countMany', params: { count } },
          { key: 'bank.gap.warn.arriveMany' },
          { key: 'bank.gap.warn.twiceMany' },
        ];
  });

  constructor() {
    // Read the pending rows when the bank says there are some; a failure shows none of the list
    // (the status line still says how many).
    effect(() => {
      const accountId = this.accountId();
      const count = this.pendingCount();
      untracked(() => void this.loadPending(accountId, count));
    });
  }

  private async loadPending(accountId: string, count: number): Promise<void> {
    if (count === 0) {
      this.pending.set(null);
      return;
    }
    try {
      this.pending.set(await firstValueFrom(this.service.pending(accountId)));
    } catch {
      this.pending.set(null);
    }
  }

  /** With pending charges, says first that correcting would count them twice (rule 32c). */
  protected askToCorrect(): void {
    if (this.pendingCount() === 0) {
      this.correctRequested.emit();
      return;
    }
    this.warning.set(true);
    afterNextRender(() => this.warnBox()?.nativeElement.focus(), { injector: this.injector });
  }

  protected correctAnyway(): void {
    this.warning.set(false);
    this.correctRequested.emit();
  }

  protected cancelWarning(): void {
    this.warning.set(false);
    afterNextRender(() => this.useButton()?.nativeElement.focus(), { injector: this.injector });
  }

  protected readonly asOfDay = computed(() => this.bank().asOfDate ?? this.bank().asOf);

  /**
   * The day of the bank's balance and, apart, when Budget Owl last reached the bank (#174). The
   * day is left to the older line that already says it when the two figures cannot be compared.
   */
  protected readonly checkLines = computed(() => {
    const bank = this.bank();
    const figureDay =
      bank.balance !== undefined && this.comparable() ? (bank.asOfDate ?? null) : null;
    const lines = bankLines(
      figureDay,
      { checkedAt: bank.lastSyncedAt ?? null, failing: bank.checkFailing ?? false },
      { date: (iso) => this.i18n.formatDate(iso), time: (iso) => this.i18n.formatTime(iso) },
      new Date(),
    );
    return this.checkShown()
      ? lines.filter((line) => !/^bank\.check\.(today|on|never)$/.test(line.key))
      : lines;
  });
  /** Budget Owl's figure came with the bank's, so the two can be compared at all. */
  protected readonly comparable = computed(() => {
    const { ledgerBalance, difference } = this.bank();
    return ledgerBalance !== undefined && difference !== undefined;
  });
  protected readonly differs = computed(() => {
    const { balance, difference, ledgerBalance } = this.bank();
    return (
      balance !== undefined &&
      ledgerBalance !== undefined &&
      difference !== undefined &&
      compareAmounts(difference, '0') !== 0
    );
  });

  /** Bank minus Budget Owl: more when the bank holds more. */
  protected readonly gapKey = computed(() =>
    compareAmounts(this.bank().difference ?? '0', '0') === 1
      ? 'bank.gap.saysMore'
      : 'bank.gap.saysLess',
  );
  protected readonly gapSize = computed(() => magnitude(this.bank().difference ?? '0'));

  /** Opens the reasons, reading them each time so they are never older than the line. */
  protected async toggle(): Promise<void> {
    const opening = !this.open();
    this.open.set(opening);
    this.warning.set(false);
    if (!opening) {
      return;
    }
    this.failed.set(false);
    this.gap.set(null);
    try {
      this.gap.set(await firstValueFrom(this.service.gap(this.accountId())));
    } catch {
      this.failed.set(true);
    }
  }

  protected more(group: BankGapGroup): number {
    return Math.max(0, group.count - group.entries.length);
  }

  protected explained(found: BankGap): boolean {
    return compareAmounts(found.unexplained, '0') === 0;
  }

  protected morePending(group: BankPendingGroup): number {
    return Math.max(0, group.count - group.entries.length);
  }

  protected afterPending(found: BankGap): string {
    return found.unexplainedAfterPending ?? found.unexplained;
  }

  protected explainedAfterPending(found: BankGap): boolean {
    return compareAmounts(this.afterPending(found), '0') === 0;
  }
}
