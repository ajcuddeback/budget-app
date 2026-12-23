import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';

let nextId = 0;

/**
 * The SimpleFIN setup token field, for connecting and reconnecting. The token is a credential: the
 * field is obscured, it is cleared the moment it is sent, and nothing keeps it (rule 5).
 */
@Component({
  selector: 'app-bank-token-form',
  imports: [ReactiveFormsModule, TranslatePipe, FieldErrorComponent, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form [formGroup]="form" (ngSubmit)="submit()" class="stack" novalidate>
      <app-error-alert [error]="error()" />
      <div class="field">
        <label [for]="id">{{ 'bank.token.label' | t }}</label>
        <input
          class="input"
          type="password"
          autocomplete="off"
          autocapitalize="none"
          spellcheck="false"
          dir="ltr"
          data-1p-ignore
          data-lpignore="true"
          formControlName="token"
          [id]="id"
          [attr.aria-describedby]="id + '-hint ' + id + '-error'"
        />
        <p class="field-hint" [id]="id + '-hint'">{{ 'bank.token.hint' | t }}</p>
        <app-field-error [control]="form.controls.token" [errorId]="id + '-error'" />
      </div>
      <div class="cluster">
        <button type="submit" class="btn btn-primary" [disabled]="busy()">
          {{ (busy() ? 'bank.connecting' : submitKey()) | t }}
        </button>
        @if (cancellable()) {
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="cancelled.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
        }
      </div>
    </form>
  `,
})
export class BankTokenFormComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly submitKey = input<'bank.connect' | 'bank.reconnect'>('bank.connect');
  readonly cancellable = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<string>();
  readonly cancelled = output<void>();

  protected readonly id = `bank-token-${nextId++}`;
  readonly form = this.fb.group({ token: ['', [Validators.required, Validators.maxLength(4096)]] });

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    const token = this.form.controls.token.value.trim();
    if (this.form.invalid || token === '') {
      this.form.controls.token.setErrors({ required: true });
      this.form.markAllAsTouched();
      return;
    }
    this.form.reset({ token: '' });
    this.submitted.emit(token);
  }
}
