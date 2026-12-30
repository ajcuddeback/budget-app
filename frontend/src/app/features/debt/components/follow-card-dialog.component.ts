import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { magnitude } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account } from '../../accounts/data/account.models';
import { Debt } from '../data/debt.models';

/**
 * **Follow the linked card** (ADR-0092): one confirm step that says what changes. It names the
 * card, and the two balances: what the plan will use (the card's ledger, the bank's figure when the
 * card is linked) and what it uses now (the debt kept by hand). The browser does no arithmetic on
 * the two: both figures are the server's, side by side.
 */
@Component({
  selector: 'app-follow-card-dialog',
  imports: [TranslatePipe, MoneyPipe, ModalDirective, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './follow-card-dialog.component.html',
  styles: `
    .follow-not-carried {
      margin-block-end: var(--space-1);
    }
    .follow-not-carried-list {
      margin: 0;
      padding-inline-start: var(--space-5);
    }
  `,
})
export class FollowCardDialogComponent {
  readonly debt = input.required<Debt>();
  readonly cards = input.required<readonly Account[]>();
  /** The card to start on: the one that looks like this debt, else the first. */
  readonly suggested = input<string | null>(null);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<string>();
  readonly closed = output<void>();

  protected readonly chosenId = signal<string | null>(null);

  protected readonly chosen = computed<Account | null>(() => {
    const id = this.chosenId();
    return this.cards().find((card) => card.id === id) ?? this.cards()[0] ?? null;
  });

  /** What the card owes, as a positive figure: its ledger balance is negative when it owes. */
  protected readonly cardOwes = computed(() => {
    const card = this.chosen();
    return card ? magnitude(card.balance) : null;
  });

  constructor() {
    effect(() => {
      this.chosenId.set(this.suggested() ?? this.cards()[0]?.id ?? null);
    });
  }

  protected choose(event: Event): void {
    this.chosenId.set((event.target as HTMLSelectElement).value);
  }

  protected submit(): void {
    const card = this.chosen();
    if (card && !this.busy()) {
      this.submitted.emit(card.id);
    }
  }
}
