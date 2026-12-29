import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { amount, applyServerFieldErrors } from '../../../shared/forms/validators';
import {
  Account,
  BalanceCorrectionPreview,
  BalanceCorrectionRequest,
  isCard,
} from '../data/account.models';
import { cardCorrection, cardFigure } from '../data/signed-balance';
import { BalanceFieldComponent } from './balance-field.component';

const NOTE_MAX_LENGTH = 500;

/**
 * **Correct balance** (#133): the bank's figure and the day it was true.
 *
 * Presentational. It reports what was typed (`inputsChanged`, `null` while it is not yet a valid
 * request) and renders the figures the page hands back from the server's preview. **It does no
 * money arithmetic**: what Nightjar Budget has, the correction and today's balance are all the
 * server's. Save is offered only against a preview of the very values on the form, and never for a
 * correction of nothing.
 *
 * A card is asked what is **owed**, as the bank shows it, and its figures read as owed too (#147).
 * The form still holds, and sends, the ledger's signed string: owing 523.10 is `-523.10`.
 */
@Component({
  selector: 'app-correct-balance',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BalanceFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './correct-balance.component.html',
  styleUrl: './correct-balance.component.css',
})
export class CorrectBalanceComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly account = input.required<Account>();
  /** Today as `YYYY-MM-DD`: the latest date offered, and the default. */
  readonly today = input.required<string>();
  /** The bank's figure and day, when the correction starts from a linked account's balance. */
  readonly prefill = input<BalanceCorrectionRequest | null>(null);
  /** The server's figures for what is on the form, or `null` while there are none yet. */
  readonly preview = input<BalanceCorrectionPreview | null>(null);
  readonly previewing = input(false);
  readonly previewError = input<ApiError | null>(null);
  /** The server said the balance already matches (`422 balance-already-matches`). */
  readonly alreadyMatches = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The request the form now describes, or `null` while it is incomplete or invalid. */
  readonly inputsChanged = output<BalanceCorrectionRequest | null>();
  readonly submitted = output<BalanceCorrectionRequest>();
  readonly closed = output<void>();

  /** A card is asked, and told, what is owed. */
  protected readonly card = computed(() => isCard(this.account()));
  protected readonly cardHave = cardFigure;
  protected readonly cardDifference = cardCorrection;

  readonly form = this.fb.group({
    statedBalance: ['', [Validators.required, amount]],
    asOf: ['', [Validators.required]],
    note: ['', [Validators.maxLength(NOTE_MAX_LENGTH)]],
  });

  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });

  /** The request the form describes right now, or `null`. */
  private readonly request = computed<BalanceCorrectionRequest | null>(() => {
    const value = this.formValue();
    const stated = (value.statedBalance ?? '').trim();
    const asOf = value.asOf ?? '';
    const note = (value.note ?? '').trim();
    if (
      stated === '' ||
      this.form.controls.statedBalance.invalid ||
      !/^\d{4}-\d{2}-\d{2}$/.test(asOf) ||
      asOf > this.today() ||
      note.length > NOTE_MAX_LENGTH
    ) {
      return null;
    }
    return { statedBalance: stated, asOf, ...(note !== '' ? { note } : {}) };
  });

  /** The preview is for what is on the form, not for what was there a moment ago. */
  private readonly current = computed(() => {
    const preview = this.preview();
    const request = this.request();
    return preview !== null &&
      request !== null &&
      preview.asOf === request.asOf &&
      compareAmounts(preview.statedBalance, request.statedBalance) === 0
      ? preview
      : null;
  });

  protected readonly shown = computed(() => (this.alreadyMatches() ? null : this.current()));
  protected readonly matches = computed(() => {
    if (this.alreadyMatches()) {
      return true;
    }
    const preview = this.current();
    return preview !== null && compareAmounts(preview.difference, '0') === 0;
  });
  protected readonly canSave = computed(
    () => !this.busy() && !this.matches() && this.request() !== null && this.current() !== null,
  );

  constructor() {
    effect(() => {
      const bank = this.prefill();
      const asOf = bank?.asOf;
      this.form.reset({
        statedBalance: bank?.statedBalance ?? '',
        asOf: asOf && asOf <= this.today() ? asOf : this.today(),
        note: '',
      });
    });
    effect(() => {
      this.inputsChanged.emit(this.request());
    });
    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const request = this.request();
    if (request !== null && this.canSave()) {
      this.submitted.emit(request);
    }
  }
}
