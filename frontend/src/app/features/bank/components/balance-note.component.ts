import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, magnitude } from '../../../core/money';
import type { AccountBank } from '../../accounts/data/account.models';
import { bankLines } from '../data/bank-check';
import { BankGap, BankGapGroup } from '../data/bank.models';
import { BankService } from '../data/bank.service';

let nextId = 0;

/**
 * What the bank says about a linked account (rules 32 and 32b). When it differs from Budget Owl,
 * one line says both: "Your bank says …, which is … more.". Opening it lists what was entered
 * that no bank line matches yet, each a link to the row in Transactions, where its usual actions
 * are, and under them *Use the bank's balance*. Then, a line each, the day of the bank's balance and
 * when Budget Owl last reached the bank, or that it cannot now (#174). Every
 * figure is the server's. Nothing is ever corrected on its own: the button opens Correct balance.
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
            @if (found.notAtBank.count > 0) {
              <p class="small muted">
                {{
                  (found.notAtBank.count === 1
                    ? 'bank.gap.notAtBankOne'
                    : 'bank.gap.notAtBankCount'
                  ) | t: { count: found.notAtBank.count }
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
      @if (bank().openQuestions > 0) {
        <p class="small">
          <a class="link" routerLink="/bank-connections/questions">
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
        <p>
          <button
            type="button"
            class="btn btn-secondary btn-small"
            [disabled]="busy()"
            (click)="correctRequested.emit()"
          >
            {{ 'bank.note.correct' | t }}
            <span class="visually-hidden">{{ name() }}</span>
          </button>
        </p>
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
  protected readonly regionId = `bank-gap-${nextId++}`;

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
}
