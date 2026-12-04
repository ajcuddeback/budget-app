import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { isPastMonth, plannedExtraProgress } from '../data/planned-extra';
import { PlannedExtra } from '../data/planned-extra.models';

/** One row, with the words it needs said once so the template does no logic. */
interface ExtraRowView {
  readonly row: PlannedExtra;
  readonly past: boolean;
  readonly progress: { readonly key: MessageKey; readonly params?: MessageParams };
  /** A past row is history: it is deleted and never changed. */
  readonly editable: boolean;
}

/**
 * A debt's planned extras, as the Payments tab lists them (#68, ADR-0057): the month, the amount
 * and *Not paid yet*, *Paid $1,500.00 of $2,000.00* or *Paid*. Past rows are shown as history.
 *
 * Presentational. With `canWrite` off — a `VIEWER` — there is no control at all, absent rather
 * than disabled-looking. Every figure is the server's own string.
 */
@Component({
  selector: 'app-planned-extras-list',
  imports: [MoneyPipe, PeriodPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './planned-extras-list.component.html',
  styleUrl: './planned-extras-list.component.css',
})
export class PlannedExtrasListComponent {
  private readonly i18n = inject(I18nService);

  readonly rows = input.required<readonly PlannedExtra[]>();
  /** The current month, `YYYY-MM`: earlier rows are history. */
  readonly currentMonth = input.required<string>();
  readonly canWrite = input(false);
  readonly busy = input(false);
  readonly label = input.required<string>();

  readonly edited = output<PlannedExtra>();
  readonly removed = output<PlannedExtra>();

  protected readonly views = computed<readonly ExtraRowView[]>(() =>
    this.rows().map((row) => {
      const past = isPastMonth(row.month, this.currentMonth());
      const money = (amount: string) => this.i18n.formatMoney(amount, row.currency);
      const progress = plannedExtraProgress(row);
      return {
        row,
        past,
        editable: !past,
        progress:
          progress === 'paid'
            ? { key: 'plannedExtra.paid' as const }
            : progress === 'unpaid'
              ? { key: 'plannedExtra.unpaid' as const }
              : {
                  key: 'plannedExtra.partlyPaid' as const,
                  params: { paid: money(row.paid), amount: money(row.amount) },
                },
      };
    }),
  );

  protected monthLabel(month: string): string {
    return this.i18n.formatMonth(month);
  }
}
