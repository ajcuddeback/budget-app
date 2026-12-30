import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ChipComponent } from '../../../shared/components/chip.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account } from '../../accounts/data/account.models';
import { PairChoice, pairChoices } from '../data/pair-choices';
import { Transaction } from '../data/transaction.models';

/** What the person narrowed the list to, using the ledger's own account and date filters. */
export interface PairFilter {
  accountId: string;
  from: string;
  to: string;
}

/**
 * "This is a transfer…": pick the row in another account that this one is the other half of.
 *
 * Presentational: the page fetches the rows and does the pairing. Three rules are visible here
 * (file-import.md rule 12):
 *
 * - **Nothing is chosen for you.** No radio is checked until the person checks one: a guess that was
 *   wrong would hide a real expense inside a transfer. A typed or imported row's list is in ledger
 *   order, unranked. A synced row's list starts with its likely other half, tagged *Same amount*
 *   (equal and opposite synced rows, nearest date first; ADR-0082's 2026-12-30 amendment), then the
 *   rest in ledger order ({@link pairChoices}).
 * - **The loss is said before the button**, in one short line: both rows lose their category (and
 *   payee) and stop counting as spending. It sits above the confirm button, always.
 * - **The filters are folded away** behind *Filter*: the ranked list works without them.
 * - **Only rows that could be the other half are listed**: not this row, not one in the same
 *   account, not one that is already a transfer leg or a balance correction, not one that went the
 *   same way. Those are the pair rules, not a guess. That is display; the server checks every rule
 *   again and refuses with a code the alert renders.
 */
@Component({
  selector: 'app-pair-dialog',
  imports: [
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ModalDirective,
    ErrorAlertComponent,
    ChipComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './pair-dialog.component.html',
  styleUrl: './pair-dialog.component.css',
})
export class PairDialogComponent {
  /** The row the person started from. */
  readonly row = input.required<Transaction>();
  /** The household's accounts, for the account filter. The row's own is left out. */
  readonly accounts = input.required<readonly Account[]>();
  /** One page of the ledger under the current filter, as the server sent it. */
  readonly candidates = input.required<readonly Transaction[]>();
  /** A synced row's likely other half (`GET /api/bank-pairs/rows/{id}/suggestions`), or none. */
  readonly suggestions = input<readonly Transaction[]>([]);
  readonly filter = input.required<PairFilter>();
  readonly loading = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly hasPrevious = input(false);
  readonly hasNext = input(false);

  readonly filterChanged = output<PairFilter>();
  readonly pageRequested = output<1 | -1>();
  readonly paired = output<Transaction>();
  readonly closed = output<void>();

  private readonly i18n = inject(I18nService);

  /** Nothing until the person picks. Never set from code. */
  protected readonly chosenId = signal<string | null>(null);

  /** The account and date filters, folded away until asked for: the list works without them. */
  protected readonly filtersOpen = signal(false);

  /** "−$612.40 · Emergency Fund · Aug 19, 2026": the row the person started from, on one line. */
  protected readonly thisRowLine = computed(() => {
    const row = this.row();
    return this.i18n.t('pairing.thisRow', {
      amount: this.i18n.formatMoney(row.amount, row.currency),
      account: row.accountName,
      date: this.i18n.formatDate(row.date),
    });
  });

  protected readonly otherAccounts = computed(() =>
    this.accounts().filter((account) => account.id !== this.row().accountId),
  );

  /** The rows to choose from: the likely other half first for a synced row, then the page. */
  protected readonly choices = computed<readonly PairChoice[]>(() => {
    const filter = this.filter();
    const inFilter = this.suggestions().filter(
      (candidate) =>
        (!filter.accountId || candidate.accountId === filter.accountId) &&
        (!filter.from || candidate.date >= filter.from) &&
        (!filter.to || candidate.date <= filter.to),
    );
    return pairChoices(this.row(), this.candidates(), inFilter);
  });

  protected readonly chosen = computed(
    () => this.choices().find((choice) => choice.row.id === this.chosenId())?.row ?? null,
  );

  protected change(patch: Partial<PairFilter>): void {
    this.chosenId.set(null);
    this.filterChanged.emit({ ...this.filter(), ...patch });
  }

  protected page(step: 1 | -1): void {
    this.chosenId.set(null);
    this.pageRequested.emit(step);
  }

  protected confirm(): void {
    const chosen = this.chosen();
    if (chosen) {
      this.paired.emit(chosen);
    }
  }
}
