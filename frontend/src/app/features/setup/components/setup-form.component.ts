import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  computed,
  inject,
  Injector,
  input,
  output,
  signal,
} from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { CurrencyNamePipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { CurrencyFieldComponent } from '../../../shared/components/currency-field.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { currencyCode, maxBytes } from '../../../shared/forms/validators';
import { FirstUserRequest } from '../../../core/setup.models';

const MINIMUM_PASSWORD_LENGTH = 12;
const MAXIMUM_PASSWORD_BYTES = 72;

type Step = 1 | 2 | 3;

/** The fields each step checks before moving on; the last step only shows what was entered. */
const STEP_FIELDS = {
  1: ['displayName', 'email', 'password'],
  2: ['householdName', 'baseCurrency'],
  3: [],
} as const;

/**
 * The create-first-account form, in three steps: you, your household, a summary. Presentational:
 * nothing is sent until the last step, which emits all five fields at once, so a reload starts over
 * and the server sees the same single request as before the steps existed.
 */
@Component({
  selector: 'app-setup-form',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    CurrencyNamePipe,
    FieldErrorComponent,
    CurrencyFieldComponent,
    IconComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './setup-form.component.html',
})
export class SetupFormComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly busy = input(false);
  readonly submitted = output<FirstUserRequest>();

  readonly minimumLength = MINIMUM_PASSWORD_LENGTH;
  readonly form = this.fb.group({
    displayName: ['', [Validators.required, Validators.maxLength(100)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(254)]],
    password: [
      '',
      [
        Validators.required,
        Validators.minLength(MINIMUM_PASSWORD_LENGTH),
        maxBytes(MAXIMUM_PASSWORD_BYTES),
      ],
    ],
    householdName: ['', [Validators.required, Validators.maxLength(100)]],
    baseCurrency: ['USD', [Validators.required, currencyCode]],
  });

  protected readonly step = signal<Step>(1);
  protected readonly submitLabel = computed<MessageKey>(() => {
    if (this.step() < 3) {
      return 'setup.continue';
    }
    return this.busy() ? 'setup.creating' : 'setup.create';
  });

  /**
   * Called by the page after a create that did not go through: the password is never left sitting
   * in the field, and the person goes back to step 1, where it is typed again.
   */
  clearPassword(): void {
    this.form.controls.password.reset('');
    this.goTo(1);
  }

  protected next(): void {
    if (this.busy()) {
      return;
    }
    const current = this.step();
    const controls = STEP_FIELDS[current].map((name) => this.form.controls[name]);
    if (controls.some((control) => control.invalid)) {
      controls.forEach((control) => control.markAsTouched());
      return;
    }
    if (current < 3) {
      this.goTo((current + 1) as Step);
      return;
    }
    const value = this.form.getRawValue();
    this.submitted.emit({
      ...value,
      email: value.email.trim(),
      displayName: value.displayName.trim(),
      householdName: value.householdName.trim(),
    });
  }

  protected back(): void {
    this.goTo((this.step() - 1) as Step);
  }

  /** Each step replaces the last, so focus moves to its heading and a screen reader reads it. */
  private goTo(step: Step): void {
    this.step.set(step);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#setup-heading')?.focus(),
      { injector: this.injector },
    );
  }
}
