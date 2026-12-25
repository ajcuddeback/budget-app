import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate } from '../../../core/period';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';
import { Asset } from '../data/asset.models';
import { accountsFor } from '../data/asset-sale';
import { MoveKind, RecordMoveRequest, ValueRule, valueRuleKey } from '../data/moves.models';

/**
 * **Add money / Take money out** on an investment (#161). One sheet, one choice of direction, the
 * account, the amount and the day. Saving records the account's row and the move together (CLAUDE.md
 * rule 13); the bank's own row is offered first, so a synced transfer is never recorded twice.
 *
 * It says, before saving, what happens to the value: from the bank, updated by this, or the cash
 * line (ADR-0079).
 */
@Component({
  selector: 'app-move-money-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog appModal class="dialog" aria-labelledby="move-title" (dismissed)="closed.emit()">
      <form [formGroup]="form" (ngSubmit)="submit()" class="stack" novalidate>
        <h2 class="card-title" id="move-title">
          {{ 'moves.sheet.title' | t: { name: asset().name } }}
        </h2>

        <app-error-alert [error]="error()" />

        <!-- The app's two-way choice, as the account balance has it: tokens, not the browser's. -->
        <div class="two-way" role="radiogroup" [attr.aria-label]="'moves.sheet.direction' | t">
          <label class="two-way-option" [class.is-chosen]="kind() === 'CONTRIBUTION'">
            <input type="radio" formControlName="kind" value="CONTRIBUTION" />
            {{ 'moves.sheet.add' | t }}
          </label>
          <label class="two-way-option" [class.is-chosen]="kind() === 'WITHDRAWAL'">
            <input type="radio" formControlName="kind" value="WITHDRAWAL" />
            {{ 'moves.sheet.takeOut' | t }}
          </label>
        </div>

        <div class="field">
          <label for="move-account">
            {{ (kind() === 'CONTRIBUTION' ? 'moves.sheet.from' : 'moves.sheet.into') | t }}
          </label>
          <select
            id="move-account"
            class="input"
            formControlName="accountId"
            aria-describedby="move-account-error"
          >
            <option value="" disabled>{{ 'moves.sheet.chooseAccount' | t }}</option>
            @for (account of choosable(); track account.id) {
              <option [value]="account.id">{{ account.name }}</option>
            }
          </select>
          @if (choosable().length === 0) {
            <p class="field-hint">
              {{ 'moves.sheet.noAccounts' | t: { currency: asset().currency } }}
            </p>
          }
          <app-field-error [control]="form.controls.accountId" errorId="move-account-error" />
        </div>

        <div class="cluster">
          <div class="field">
            <label for="move-amount">
              {{ 'moves.sheet.amount' | t: { currency: asset().currency } }}
            </label>
            <!-- type="text" with inputmode="decimal", never type="number" (ADR-0006). -->
            <input
              id="move-amount"
              class="input"
              type="text"
              inputmode="decimal"
              autocomplete="off"
              formControlName="amount"
              aria-describedby="move-amount-error"
            />
            <app-field-error [control]="form.controls.amount" errorId="move-amount-error" />
          </div>
          <div class="field">
            <label for="move-date">{{ 'moves.sheet.date' | t }}</label>
            <input
              id="move-date"
              class="input"
              type="date"
              formControlName="date"
              [max]="today"
              aria-describedby="move-date-error"
            />
            <app-field-error [control]="form.controls.date" errorId="move-date-error" />
          </div>
        </div>

        <app-bank-row-offer
          [legs]="bankLegs()"
          [error]="error()"
          (tokens)="bankTokens.set($event)"
          (looking)="bankLooking.set($event)"
          (declined)="bankDeclined.set($event)"
        />

        <p class="field-hint" data-testid="move-value-rule">{{ ruleKey() | t }}</p>

        <div class="cluster dialog-actions">
          <button
            type="submit"
            class="btn btn-primary"
            [disabled]="busy() || bankLooking() || choosable().length === 0"
          >
            {{
              (kind() === 'CONTRIBUTION' ? 'moves.sheet.saveAdd' : 'moves.sheet.saveTakeOut') | t
            }}
          </button>
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="closed.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
        </div>
      </form>
    </dialog>
  `,
})
export class MoveMoneyDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly asset = input.required<Asset>();
  readonly accounts = input.required<readonly Account[]>();
  readonly valueRule = input<ValueRule>('VALUE_ENTRY');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<RecordMoveRequest>();
  readonly closed = output<void>();

  protected readonly today = currentDate();

  readonly form = this.fb.group({
    kind: ['CONTRIBUTION' as MoveKind, [Validators.required]],
    accountId: ['', [Validators.required]],
    amount: ['', [Validators.required, positiveAmount, aboveZero]],
    date: [this.today, [Validators.required]],
  });

  private readonly value = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });

  protected readonly kind = computed(() => this.value().kind ?? 'CONTRIBUTION');
  protected readonly choosable = computed(() =>
    accountsFor(this.accounts(), this.asset().currency),
  );
  protected readonly ruleKey = computed(() => valueRuleKey(this.valueRule()));

  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);

  /** The account's side: money out for Add money, money in for Take money out (rule 30). */
  protected readonly bankLegs = computed(() => {
    const value = this.value();
    const account = this.choosable().find((one) => one.id === value.accountId);
    return legsOf(
      leg(
        account,
        value.kind === 'WITHDRAWAL' ? 'in' : 'out',
        value.amount ?? '',
        value.date ?? '',
      ),
    );
  });

  constructor() {
    effect(() => {
      const first = this.choosable()[0];
      if (first && this.form.controls.accountId.value === '') {
        this.form.controls.accountId.setValue(first.id);
      }
    });
    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    const value = this.form.getRawValue();
    if (this.form.invalid || value.date > this.today) {
      this.form.markAllAsTouched();
      return;
    }
    const [bankMatchToken] = this.bankTokens();
    const request: RecordMoveRequest = {
      kind: value.kind,
      accountId: value.accountId,
      amount: value.amount.trim(),
      date: value.date,
    };
    if (bankMatchToken) {
      request.bankMatchToken = bankMatchToken;
    } else if (this.bankDeclined()) {
      request.bankRowsDeclined = true;
    }
    this.submitted.emit(request);
  }
}
