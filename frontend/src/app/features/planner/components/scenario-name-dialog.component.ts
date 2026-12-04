import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';

const NAME_MAX_LENGTH = 80;

/**
 * A scenario's name: for a new one, a rename and a duplicate. Presentational. The server decides
 * uniqueness (`scenario-name-taken`) and trims; this only mirrors the length for quick feedback.
 */
@Component({
  selector: 'app-scenario-name-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog
      appModal
      class="dialog"
      aria-labelledby="scenario-name-title"
      (dismissed)="closed.emit()"
    >
      <form [formGroup]="form" (ngSubmit)="submit()" class="stack">
        <h2 class="card-title" id="scenario-name-title">{{ titleKey() | t }}</h2>
        <app-error-alert [error]="error()" />
        <div class="field">
          <label for="scenario-name">{{ 'planner.name' | t }}</label>
          <input
            id="scenario-name"
            class="input"
            type="text"
            autocomplete="off"
            [maxlength]="maxLength"
            formControlName="name"
            aria-describedby="scenario-name-error"
            [attr.aria-invalid]="
              form.controls.name.invalid && form.controls.name.touched ? 'true' : null
            "
          />
          <app-field-error [control]="form.controls.name" errorId="scenario-name-error" />
        </div>
        <div class="cluster dialog-actions">
          <button type="submit" class="btn btn-primary" [disabled]="busy()">
            {{ (busy() ? 'common.saving' : 'common.save') | t }}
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
export class ScenarioNameDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly titleKey = input.required<MessageKey>();
  readonly name = input('');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<string>();
  readonly closed = output<void>();

  protected readonly maxLength = NAME_MAX_LENGTH;
  readonly form = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(NAME_MAX_LENGTH)]],
  });

  constructor() {
    effect(() => this.form.reset({ name: this.name() }, { emitEvent: false }));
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
    const name = this.form.controls.name.value.trim();
    if (this.form.invalid || name === '') {
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit(name);
  }
}
