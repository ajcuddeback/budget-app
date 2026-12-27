import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { maxBytes } from '../../../shared/forms/validators';
import { ChangePasswordRequest } from '../data/password.service';

const MINIMUM_PASSWORD_LENGTH = 12;
const MAXIMUM_PASSWORD_BYTES = 72;

/**
 * Change your own password: the current one, then the new one, with the same rule as setup. The
 * current one is cleared by the page after a refusal, so a password is never left in a field.
 */
@Component({
  selector: 'app-password-form',
  imports: [ReactiveFormsModule, TranslatePipe, FieldErrorComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form class="stack" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <div class="field">
        <label for="password-current">{{ 'password.current' | t }}</label>
        <input
          id="password-current"
          class="input"
          type="password"
          formControlName="currentPassword"
          autocomplete="current-password"
          aria-describedby="password-current-error"
          [attr.aria-invalid]="
            form.controls.currentPassword.invalid && form.controls.currentPassword.touched
              ? 'true'
              : null
          "
        />
        <app-field-error
          [control]="form.controls.currentPassword"
          errorId="password-current-error"
        />
      </div>

      <div class="field">
        <label for="password-new">{{ 'password.new' | t }}</label>
        <input
          id="password-new"
          class="input"
          type="password"
          formControlName="newPassword"
          autocomplete="new-password"
          aria-describedby="password-new-hint password-new-error"
          [attr.aria-invalid]="
            form.controls.newPassword.invalid && form.controls.newPassword.touched ? 'true' : null
          "
        />
        <p class="field-hint" id="password-new-hint">
          {{ 'setup.passwordHint' | t: { min: minimumLength } }}
        </p>
        <app-field-error [control]="form.controls.newPassword" errorId="password-new-error" />
      </div>

      <p class="field-hint">{{ 'password.signsOut' | t }}</p>

      <div class="cluster">
        <button type="submit" class="btn btn-primary" [disabled]="busy()">
          {{ (busy() ? 'password.saving' : 'password.save') | t }}
        </button>
        <button type="button" class="btn btn-ghost" [disabled]="busy()" (click)="cancelled.emit()">
          {{ 'common.cancel' | t }}
        </button>
      </div>
    </form>
  `,
})
export class PasswordFormComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly busy = input(false);
  readonly submitted = output<ChangePasswordRequest>();
  readonly cancelled = output();

  readonly minimumLength = MINIMUM_PASSWORD_LENGTH;
  readonly form = this.fb.group({
    currentPassword: ['', [Validators.required, maxBytes(MAXIMUM_PASSWORD_BYTES)]],
    newPassword: [
      '',
      [
        Validators.required,
        Validators.minLength(MINIMUM_PASSWORD_LENGTH),
        maxBytes(MAXIMUM_PASSWORD_BYTES),
      ],
    ],
  });

  clearCurrent(): void {
    this.form.controls.currentPassword.reset('');
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit(this.form.getRawValue());
  }
}
