import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { Debt } from '../../debt/data/debt.models';
import { DebtsService } from '../../debt/data/debts.service';
import { defaultExtraPart, openExtrasFor } from '../../debt/data/planned-extra';
import { PlannedExtra } from '../../debt/data/planned-extra.models';
import { PlannedExtrasService } from '../../debt/data/planned-extras.service';
import { DebtChip } from '../../transactions/data/transaction.models';
import { Bill } from '../data/bills.models';
import { BillsService } from '../data/bills.service';
import { StatementNamesService } from '../data/statement-names';

let nextId = 0;

/** A payment recorded from this row, and the planned extra it may count toward. */
interface Linked {
  debtId: string;
  paymentId: string;
  version: number;
  extra: PlannedExtra | null;
  counted: boolean;
}

/** What happened, said in one line. */
type Said =
  | { kind: 'bill'; decided: string; bill: string }
  | { kind: 'debt'; debt: string }
  | { kind: 'removed' };

/**
 * "Match to a bill or debt" on a money-out row (#163, #170). One button; it opens the month's
 * active bills and the household's open debts, and **a tap on one applies it**: the form keeps its
 * one Save and Cancel.
 *
 * - A **bill**: *Always match "VOLTA PIONEER" to [VOLTA]*. Saving adds that payee, exactly, to the
 *   bill's statement names and decides this row at once (#163).
 * - A **debt**: records the debt's payment, linked to this row, at the row's amount and date. No
 *   second row is written: the money already moved (ADR-0045). When the debt has a planned extra
 *   left that month, *Counts toward {Month}'s planned extra* is shown under the result; ticking it
 *   corrects the payment at once, its part what is left, capped at the row. A card the plan reads from its account is paid with *Pay a card*, so it is
 *   not listed; one line says so.
 *
 * A row already a debt's payment shows *Paid toward {debt}* and *Remove* in the button's place:
 * removing the payment keeps the row. It says what happened in one line.
 */
@Component({
  selector: 'app-match-to-bill',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (saidLine(); as line) {
      <div class="stack-tight match">
        <p class="alert alert-success" role="status">{{ line }}</p>
        @if (linked(); as paid) {
          @if (paid.extra) {
            <!-- The one follow-up a debt can need, under what was chosen, applied on tap. -->
            <label class="check">
              <input
                type="checkbox"
                [checked]="paid.counted"
                [disabled]="busy()"
                (change)="countToward($any($event.target).checked)"
              />
              {{ 'debt.payment.countsToward' | t: { month: monthName() } }}
            </label>
          }
        }
        <app-error-alert [error]="error()" />
      </div>
    } @else if (debtPayment(); as paid) {
      @if (!paid.recordedTransaction) {
        <div class="cluster match">
          <span>{{ 'billMatch.row.linkedDebt' | t: { debt: paid.name } }}</span>
          <button
            type="button"
            class="btn btn-ghost btn-small"
            [disabled]="disabled() || busy()"
            (click)="removeDebtPayment(paid)"
          >
            {{ 'billMatch.row.remove' | t }}
          </button>
          <app-error-alert [error]="error()" />
        </div>
      }
    } @else if (!open()) {
      <button type="button" class="btn btn-ghost" [disabled]="disabled()" (click)="start()">
        {{ 'billMatch.row.action' | t }}
      </button>
    } @else {
      <!-- Each choice applies on tap: the form keeps its one Save and Cancel. -->
      <div class="stack-tight match" role="group" [attr.aria-labelledby]="id">
        <p class="pick" [id]="id">{{ 'billMatch.row.pick' | t }}</p>
        @if (bills().length > 0) {
          <div class="cluster" role="group" [attr.aria-label]="'billMatch.row.bills' | t">
            <span class="small muted">{{ 'billMatch.row.bills' | t }}</span>
            @for (bill of bills(); track bill.id) {
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busy() || disabled()"
                (click)="matchBill(bill)"
              >
                {{ bill.name }}
              </button>
            }
          </div>
          <p class="field-hint">{{ 'billMatch.row.billHint' | t: { payee: payee() ?? '' } }}</p>
        }
        @if (debts().length > 0) {
          <div class="cluster" role="group" [attr.aria-label]="'billMatch.row.debts' | t">
            <span class="small muted">{{ 'billMatch.row.debts' | t }}</span>
            @for (debt of debts(); track debt.id) {
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busy() || disabled()"
                (click)="matchDebt(debt)"
              >
                {{ debt.name }}
              </button>
            }
          </div>
        }
        @if (hasCards()) {
          <p class="field-hint">{{ 'billMatch.row.cards' | t }}</p>
        }
        @if (loaded() && bills().length === 0 && debts().length === 0) {
          <p class="field-hint">{{ 'billMatch.row.nothing' | t }}</p>
        }
        <app-error-alert [error]="error()" />
      </div>
    }
  `,
  styles: `
    .match {
      flex-basis: 100%;
    }
    .match .cluster .btn {
      inline-size: auto;
    }
    .pick {
      margin: 0;
      font-weight: 700;
    }
    .check {
      display: flex;
      gap: var(--space-2);
      align-items: center;
    }
  `,
})
export class MatchToBillComponent {
  private readonly billsService = inject(BillsService);
  private readonly debtsService = inject(DebtsService);
  private readonly extrasService = inject(PlannedExtrasService);
  private readonly names = inject(StatementNamesService);
  private readonly i18n = inject(I18nService);

  readonly transactionId = input.required<string>();
  /** The row's payee, or null: a bill needs one (it saves the name), a debt does not. */
  readonly payee = input<string | null>(null);
  /** `YYYY-MM-DD`, the row's: which month's bills and planned extras to list. */
  readonly date = input.required<string>();
  /** The row's own amount, signed (money out is negative). */
  readonly amount = input('');
  /** The row's account currency: only debts in it are listed. */
  readonly currency = input('');
  /** Whether the row is free to be a debt's payment: nothing else owns it and it is not split. */
  readonly debtsAllowed = input(true);
  /** The debt payment this row already is, if any. */
  readonly debtPayment = input<DebtChip | null>(null);
  readonly disabled = input(false);
  /** A bill or debt was matched, or the payment removed; the page reads the ledger again. */
  readonly matched = output<void>();

  protected readonly id = `match-to-bill-${nextId++}`;
  protected readonly open = signal(false);
  protected readonly loaded = signal(false);
  protected readonly busy = signal(false);
  protected readonly bills = signal<readonly Bill[]>([]);
  protected readonly debts = signal<readonly Debt[]>([]);
  protected readonly hasCards = signal(false);
  private readonly plannedExtras = signal<readonly PlannedExtra[]>([]);
  protected readonly error = signal<ApiError | null>(null);
  private readonly said = signal<Said | null>(null);
  /** The payment just recorded from this row, and the planned extra it may count toward. */
  protected readonly linked = signal<Linked | null>(null);

  /** The size of the row: what a debt payment from it records. */
  private readonly size = computed(() => this.amount().replace(/^-/, ''));

  protected readonly monthName = computed(() => this.i18n.formatMonth(this.date().slice(0, 7)));

  protected readonly saidLine = computed(() => {
    const done = this.said();
    if (!done) {
      return null;
    }
    switch (done.kind) {
      case 'debt':
        return this.i18n.t('billMatch.row.paidDebt', { debt: done.debt });
      case 'removed':
        return this.i18n.t('billMatch.row.removed');
      default:
        switch (done.decided) {
          case 'MARKED':
            return this.i18n.t('billMatch.row.marked', { bill: done.bill });
          case 'ASKED':
            return this.i18n.t('billMatch.row.asked');
          default:
            return this.i18n.t('billMatch.row.saved');
        }
    }
  });

  protected async start(): Promise<void> {
    this.open.set(true);
    if (this.loaded()) {
      return;
    }
    const month = this.date().slice(0, 7);
    try {
      const [bills, debts, extras] = await Promise.all([
        this.payee()
          ? firstValueFrom(this.billsService.list(month, false)).then((page) =>
              page.content.filter((bill) => bill.active),
            )
          : Promise.resolve([] as Bill[]),
        this.debtsAllowed()
          ? firstValueFrom(this.debtsService.list()).then((list) => list.debts)
          : Promise.resolve([] as Debt[]),
        this.debtsAllowed()
          ? firstValueFrom(this.extrasService.list({ month })).then(
              (page) => page.content,
              // A server a release behind has no planned extras: the link is simply not offered.
              () => [] as PlannedExtra[],
            )
          : Promise.resolve([] as PlannedExtra[]),
      ]);
      const open = debts.filter((debt) => !debt.archived && debt.paidOffAt === null);
      const cards = open.filter((debt) => debt.balanceFromAccount === true);
      const payable = open.filter(
        (debt) =>
          debt.balanceFromAccount !== true &&
          (this.currency() === '' || debt.currency === this.currency()),
      );
      this.bills.set(bills);
      this.debts.set(payable);
      this.hasCards.set(cards.length > 0);
      this.plannedExtras.set(extras);
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.loaded.set(true);
    }
  }

  /** A bill: saves the payee as its statement name and decides this row at once (#163). */
  protected async matchBill(bill: Bill): Promise<void> {
    const payee = this.payee();
    if (!payee) {
      return;
    }
    await this.run(async () => {
      const answer = await firstValueFrom(this.names.add(bill.id, payee, this.transactionId()));
      this.said.set({ kind: 'bill', decided: answer.decided, bill: bill.name });
    });
  }

  /**
   * A debt: records its payment from this row, writing no second row. When the debt has a planned
   * extra left this month, the box to count toward it is shown under the result.
   */
  protected async matchDebt(debt: Debt): Promise<void> {
    await this.run(async () => {
      const payment = await firstValueFrom(
        this.debtsService.logPayment(debt.id, {
          paidDate: this.date(),
          amount: this.size(),
          transactionId: this.transactionId(),
          recordTransaction: false,
        }),
      );
      const extra = openExtrasFor(this.plannedExtras(), debt.id, this.date().slice(0, 7))[0];
      this.linked.set({
        debtId: debt.id,
        paymentId: payment.id,
        version: payment.version,
        extra: extra ?? null,
        counted: false,
      });
      this.said.set({ kind: 'debt', debt: debt.name });
    });
  }

  /** Counts the payment toward the planned extra, or stops counting it: a correction, at once. */
  protected async countToward(on: boolean): Promise<void> {
    const paid = this.linked();
    if (!paid?.extra || this.busy()) {
      return;
    }
    const extra = paid.extra;
    this.busy.set(true);
    this.error.set(null);
    try {
      const corrected = await firstValueFrom(
        this.debtsService.correctPayment(paid.debtId, paid.paymentId, {
          version: paid.version,
          plannedExtraId: on ? extra.id : null,
          plannedExtraPart: on ? defaultExtraPart(extra.remaining, this.size()) : null,
        }),
      );
      this.linked.set({ ...paid, version: corrected.version, counted: on });
      this.matched.emit();
    } catch (thrown) {
      this.error.set(asApiError(thrown));
      // The box shows what is stored, not what was tapped.
      this.linked.set({ ...paid });
    } finally {
      this.busy.set(false);
    }
  }

  private async run(write: () => Promise<void>): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      await write();
      this.matched.emit();
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }

  /** Removes the payment; the row stays, and the debt's balance moves back. */
  protected async removeDebtPayment(paid: DebtChip): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.debtsService.removePayment(paid.debtId, paid.paymentId));
      this.said.set({ kind: 'removed' });
      this.matched.emit();
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }
}
