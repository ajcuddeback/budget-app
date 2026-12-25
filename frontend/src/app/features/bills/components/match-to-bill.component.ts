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
import { Bill } from '../data/bills.models';
import { BillsService } from '../data/bills.service';
import { Decided, StatementNamesService } from '../data/statement-names';

let nextId = 0;

/**
 * "Match to a bill" on a money-out row (#163): *Always match "TECO PEOPLES" to [TECO]*. Saving
 * adds that payee, exactly, to the bill's statement names and decides this row at once. It says
 * what happened in one line.
 */
@Component({
  selector: 'app-match-to-bill',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (said(); as line) {
      <p class="alert alert-success" role="status">{{ line }}</p>
    } @else if (!open()) {
      <button type="button" class="btn btn-ghost" [disabled]="disabled()" (click)="start()">
        {{ 'billMatch.row.action' | t }}
      </button>
    } @else {
      <div class="stack-tight match">
        <label [for]="id">{{ 'billMatch.row.label' | t: { payee: payee() } }}</label>
        <select
          [id]="id"
          class="input"
          [value]="chosen()"
          (change)="chosen.set($any($event.target).value)"
        >
          @for (bill of bills(); track bill.id) {
            <option [value]="bill.id">{{ bill.name }}</option>
          }
        </select>
        @if (bills().length === 0 && loaded()) {
          <p class="field-hint">{{ 'billMatch.row.noBills' | t }}</p>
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
  `,
})
export class MatchToBillComponent {
  private readonly billsService = inject(BillsService);
  private readonly names = inject(StatementNamesService);
  private readonly i18n = inject(I18nService);

  readonly transactionId = input.required<string>();
  readonly payee = input.required<string>();
  /** `YYYY-MM-DD`, the row's: which month's bills to list. */
  readonly date = input.required<string>();
  readonly disabled = input(false);
  /** A bill was matched; the page reads the ledger again. */
  readonly matched = output<Decided>();

  protected readonly id = `match-to-bill-${nextId++}`;
  protected readonly open = signal(false);
  protected readonly loaded = signal(false);
  protected readonly busy = signal(false);
  protected readonly bills = signal<readonly Bill[]>([]);
  protected readonly chosen = signal('');
  protected readonly error = signal<ApiError | null>(null);
  private readonly decided = signal<{ decided: Decided; bill: string } | null>(null);

  protected readonly said = computed(() => {
    const done = this.decided();
    if (!done) {
      return null;
    }
    switch (done.decided) {
      case 'MARKED':
        return this.i18n.t('billMatch.row.marked', { bill: done.bill });
      case 'ASKED':
        return this.i18n.t('billMatch.row.asked');
      default:
        return this.i18n.t('billMatch.row.saved');
    }
  });

  protected async start(): Promise<void> {
    this.open.set(true);
    if (this.loaded()) {
      return;
    }
    try {
      const page = await firstValueFrom(this.billsService.list(this.date().slice(0, 7), false));
      const active = page.content.filter((bill) => bill.active);
      this.bills.set(active);
      this.chosen.set(active[0]?.id ?? '');
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.loaded.set(true);
    }
  }

  protected async save(): Promise<void> {
    const bill = this.bills().find((one) => one.id === this.chosen());
    if (!bill || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      const answer = await firstValueFrom(
        this.names.add(bill.id, this.payee(), this.transactionId()),
      );
      this.decided.set({ decided: answer.decided, bill: bill.name });
      this.matched.emit(answer.decided);
    } catch (thrown) {
      this.error.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }
}
