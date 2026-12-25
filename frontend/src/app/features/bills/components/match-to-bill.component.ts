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

/** What a choice in the picker is: `bill:<id>` or `debt:<id>`. */
const BILL = 'bill:';
const DEBT = 'debt:';

/** What happened, said in one line. */
type Said =
  | { kind: 'bill'; decided: string; bill: string }
  | { kind: 'debt'; debt: string }
  | { kind: 'removed' };

/**
 * "Match to a bill or debt" on a money-out row (#163, #170). One button; its picker lists the
 * month's active bills and the household's open debts.
 *
 * - A **bill**: *Always match "TECO PEOPLES" to [TECO]*. Saving adds that payee, exactly, to the
 *   bill's statement names and decides this row at once (#163).
 * - A **debt**: records the debt's payment, linked to this row, at the row's amount and date. No
 *   second row is written: the money already moved (ADR-0045). When the debt has a planned extra
 *   left that month, *Counts toward {Month}'s planned extra* is offered, its part what is left,
 *   capped at the row. A card the plan reads from its account is paid with *Pay a card*, so it is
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
      <p class="alert alert-success match" role="status">{{ line }}</p>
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
      <div class="stack-tight match">
        <label [for]="id">{{ 'billMatch.row.pick' | t }}</label>
        <select
          [id]="id"
          class="input"
          [value]="chosen()"
          (change)="choose($any($event.target).value)"
        >
          @if (bills().length > 0) {
            <optgroup [label]="'billMatch.row.bills' | t">
              @for (bill of bills(); track bill.id) {
                <option [value]="billPrefix + bill.id">{{ bill.name }}</option>
              }
            </optgroup>
          }
          @if (debts().length > 0) {
            <optgroup [label]="'billMatch.row.debts' | t">
              @for (debt of debts(); track debt.id) {
                <option [value]="debtPrefix + debt.id">{{ debt.name }}</option>
              }
            </optgroup>
          }
        </select>
        @if (chosenBill()) {
          <p class="field-hint">{{ 'billMatch.row.billHint' | t: { payee: payee() ?? '' } }}</p>
        }
        @if (extra()) {
          <label class="check">
            <input
              type="checkbox"
              [checked]="countExtra()"
              (change)="countExtra.set($any($event.target).checked)"
            />
            {{ 'debt.payment.countsToward' | t: { month: monthName() } }}
          </label>
        }
        @if (hasCards()) {
          <p class="field-hint">{{ 'billMatch.row.cards' | t }}</p>
        }
        @if (loaded() && bills().length === 0 && debts().length === 0) {
          <p class="field-hint">{{ 'billMatch.row.nothing' | t }}</p>
        }
        <app-error-alert [error]="error()" />
        <div class="cluster">
          <button
            type="button"
            class="btn btn-primary btn-small"
            [disabled]="busy() || chosen() === ''"
            (click)="save()"
          >
            {{ 'common.save' | t }}
          </button>
          <button
            type="button"
            class="btn btn-secondary btn-small"
            [disabled]="busy()"
            (click)="open.set(false)"
          >
            {{ 'common.cancel' | t }}
          </button>
        </div>
      </div>
    }
  `,
  styles: `
    .match {
      flex-basis: 100%;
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

  protected readonly billPrefix = BILL;
  protected readonly debtPrefix = DEBT;
  protected readonly id = `match-to-bill-${nextId++}`;
  protected readonly open = signal(false);
  protected readonly loaded = signal(false);
  protected readonly busy = signal(false);
  protected readonly bills = signal<readonly Bill[]>([]);
  protected readonly debts = signal<readonly Debt[]>([]);
  protected readonly hasCards = signal(false);
  private readonly plannedExtras = signal<readonly PlannedExtra[]>([]);
  protected readonly chosen = signal('');
  protected readonly countExtra = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  private readonly said = signal<Said | null>(null);

  protected readonly chosenBill = computed(() =>
    this.chosen().startsWith(BILL) ? this.chosen().slice(BILL.length) : null,
  );
  private readonly chosenDebt = computed(() =>
    this.chosen().startsWith(DEBT) ? this.chosen().slice(DEBT.length) : null,
  );

  /** The size of the row: what a debt payment from it records. */
  private readonly size = computed(() => this.amount().replace(/^-/, ''));

  /** The planned extra a payment to the chosen debt could count toward this month, or null. */
  protected readonly extra = computed<PlannedExtra | null>(() => {
    const debt = this.chosenDebt();
    return debt === null
      ? null
      : (openExtrasFor(this.plannedExtras(), debt, this.date().slice(0, 7))[0] ?? null);
  });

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
      const first = bills[0] ? BILL + bills[0].id : payable[0] ? DEBT + payable[0].id : '';
      this.chosen.set(first);
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.loaded.set(true);
    }
  }

  protected choose(value: string): void {
    this.chosen.set(value);
    this.countExtra.set(false);
  }

  protected async save(): Promise<void> {
    if (this.busy()) {
      return;
    }
    const billId = this.chosenBill();
    const debtId = this.chosenDebt();
    this.busy.set(true);
    this.error.set(null);
    try {
      if (billId !== null) {
        const bill = this.bills().find((one) => one.id === billId);
        const payee = this.payee();
        if (!bill || !payee) {
          return;
        }
        const answer = await firstValueFrom(this.names.add(bill.id, payee, this.transactionId()));
        this.said.set({ kind: 'bill', decided: answer.decided, bill: bill.name });
      } else if (debtId !== null) {
        const debt = this.debts().find((one) => one.id === debtId);
        if (!debt) {
          return;
        }
        const extra = this.countExtra() ? this.extra() : null;
        await firstValueFrom(
          this.debtsService.logPayment(debt.id, {
            paidDate: this.date(),
            amount: this.size(),
            transactionId: this.transactionId(),
            recordTransaction: false,
            ...(extra
              ? {
                  plannedExtraId: extra.id,
                  plannedExtraPart: defaultExtraPart(extra.remaining, this.size()),
                }
              : {}),
          }),
        );
        this.said.set({ kind: 'debt', debt: debt.name });
      } else {
        return;
      }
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
