import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';

/**
 * **Stop repeating** from a chosen month: the first month without it. The earliest month offered
 * is this one; months already lived through are never changed (ADR-0051).
 */
@Component({
  selector: 'app-stop-repeating-dialog',
  imports: [ReactiveFormsModule, TranslatePipe, ModalDirective, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog class="dialog" appModal aria-labelledby="stop-title" (dismissed)="closed.emit()">
      <form [formGroup]="form" (ngSubmit)="submit()" class="stack">
        <h2 class="dialog-title" id="stop-title">
          {{ 'envelopes.stopTitle' | t: { name: name() } }}
        </h2>
        <app-error-alert [error]="error()" />
        <div class="field">
          <label for="stop-from">{{ 'envelopes.stopFrom' | t }}</label>
          <input
            id="stop-from"
            class="input"
            type="month"
            formControlName="from"
            [min]="earliest()"
            aria-describedby="stop-from-hint"
          />
          <p class="field-hint" id="stop-from-hint">{{ 'envelopes.stopHint' | t }}</p>
        </div>
        <div class="cluster dialog-actions">
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="closed.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
          <button type="submit" class="btn btn-primary" [disabled]="busy()">
            {{ 'envelopes.stopRepeating' | t }}
          </button>
        </div>
      </form>
    </dialog>
  `,
})
export class StopRepeatingDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly name = input.required<string>();
  /** The month suggested: the one after the envelope's, or this one if that is later. */
  readonly suggested = input.required<string>();
  /** This month, the earliest a repeat can stop from. */
  readonly earliest = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<string>();
  readonly closed = output<void>();

  readonly form = this.fb.group({ from: ['', [Validators.required]] });

  constructor() {
    effect(() => this.form.reset({ from: this.suggested() }));
  }

  protected submit(): void {
    if (this.busy() || this.form.invalid) {
      return;
    }
    this.submitted.emit(this.form.getRawValue().from);
  }
}
