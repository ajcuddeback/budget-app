import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Envelope } from '../../envelopes/data/envelope.models';
import { Transaction } from '../data/transaction.models';

/**
 * "Put in envelope": count a transaction already recorded against one of its month's envelopes.
 *
 * The person chooses; nothing is pre-selected, because a transaction never files itself
 * (docs/features/envelopes.md). The entry takes the transaction's figure, and the account is not
 * touched — the money already left it.
 */
@Component({
  selector: 'app-put-in-envelope',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './put-in-envelope.component.html',
})
export class PutInEnvelopeComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly transaction = input.required<Transaction>();
  /** The open envelopes of the transaction's month. */
  readonly envelopes = input.required<readonly Envelope[]>();
  readonly loading = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<string>();
  readonly closed = output<void>();

  readonly form = this.fb.group({ envelopeId: ['', [Validators.required]] });

  constructor() {
    effect(() => {
      this.transaction();
      this.form.reset({ envelopeId: '' });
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
    this.submitted.emit(this.form.getRawValue().envelopeId);
  }
}
