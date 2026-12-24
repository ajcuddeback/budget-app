import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { UsageThresholds } from '../../../shared/credit-usage';
import { applyServerFieldErrors } from '../../../shared/forms/validators';

/** A whole number, 1 to 100. */
const PERCENT = /^\d{1,3}$/;

/**
 * **Usage notes**: when the app says a card is getting full, for everyone in the household (#31
 * part 2). Three whole percentages, each above the last, and a switch. The server checks the order
 * again and names the field it refuses.
 */
@Component({
  selector: 'app-usage-thresholds',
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
      aria-labelledby="usage-thresholds-title"
      (dismissed)="closed.emit()"
    >
      <form [formGroup]="form" (ngSubmit)="submit()" class="stack" novalidate>
        <h2 class="dialog-title" id="usage-thresholds-title">
          {{ 'creditUsage.levelsTitle' | t }}
        </h2>
        <p>{{ 'creditUsage.levelsLede' | t }}</p>

        <app-error-alert [error]="error()" />

        <div class="field">
          <label class="checkbox" for="usage-on">
            <input id="usage-on" type="checkbox" formControlName="warningsOn" />
            <span>{{ 'creditUsage.levelsOn' | t }}</span>
          </label>
        </div>

        @for (field of fields; track field.name) {
          <div class="field">
            <label [for]="'usage-' + field.name">{{ field.label | t }}</label>
            <input
              class="input input-short"
              type="text"
              inputmode="numeric"
              autocomplete="off"
              dir="ltr"
              [id]="'usage-' + field.name"
              [formControlName]="field.name"
              [attr.aria-describedby]="'usage-hint usage-' + field.name + '-error'"
              [attr.aria-invalid]="
                form.controls[field.name].invalid && form.controls[field.name].touched
                  ? 'true'
                  : null
              "
            />
            <app-field-error
              [control]="form.controls[field.name]"
              [errorId]="'usage-' + field.name + '-error'"
            />
          </div>
        }
        <p class="field-hint" id="usage-hint">{{ 'creditUsage.levelsHint' | t }}</p>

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
  styles: `
    .input-short {
      max-inline-size: 8rem;
    }
  `,
})
export class UsageThresholdsComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly thresholds = input.required<UsageThresholds>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<UsageThresholds>();
  readonly closed = output<void>();

  protected readonly fields = [
    { name: 'notePercent', label: 'creditUsage.notePercent' },
    { name: 'warningPercent', label: 'creditUsage.warningPercent' },
    { name: 'highPercent', label: 'creditUsage.highPercent' },
  ] as const;

  readonly form = this.fb.group({
    warningsOn: [true],
    notePercent: ['', [Validators.required, Validators.pattern(PERCENT)]],
    warningPercent: ['', [Validators.required, Validators.pattern(PERCENT)]],
    highPercent: ['', [Validators.required, Validators.pattern(PERCENT)]],
  });

  constructor() {
    effect(() => {
      const now = this.thresholds();
      this.form.reset({
        warningsOn: now.warningsOn,
        notePercent: `${now.notePercent}`,
        warningPercent: `${now.warningPercent}`,
        highPercent: `${now.highPercent}`,
      });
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
    const value = this.form.getRawValue();
    this.submitted.emit({
      warningsOn: value.warningsOn,
      notePercent: Number.parseInt(value.notePercent, 10),
      warningPercent: Number.parseInt(value.warningPercent, 10),
      highPercent: Number.parseInt(value.highPercent, 10),
    });
  }
}
