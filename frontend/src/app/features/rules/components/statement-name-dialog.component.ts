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
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account } from '../../accounts/data/account.models';
import { StatementNameDraft } from '../../bills/data/statement-names';
import { BillRule, RULE_MATCH_KINDS, RuleMatchKind, matchKindKey } from '../data/rules.models';

/** A statement name's longest text (`BillStatementName.TEXT_MAX`). */
const TEXT_MAX_LENGTH = 80;

/**
 * Change one of a bill's statement names from the Rules page (`docs/features/rules.md`, rule 6):
 * how it matches, its text and its account. Presentational: the page sends the bill's names back
 * through the bill form's own `PUT`.
 */
@Component({
  selector: 'app-statement-name-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './statement-name-dialog.component.html',
  styles: `
    .match-kind {
      margin: 0;
      padding: 0;
      border: 0;
    }
    .match-kind legend {
      padding: 0;
      margin-block-end: var(--space-1);
    }
  `,
})
export class StatementNameDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly name = input.required<BillRule>();
  readonly accounts = input<readonly Account[]>([]);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<StatementNameDraft>();
  readonly closed = output<void>();

  protected readonly kinds = RULE_MATCH_KINDS;
  protected readonly kindKey = matchKindKey;
  protected readonly openAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived || account.id === this.name().accountId),
  );

  readonly form = this.fb.group({
    matchKind: this.fb.control<RuleMatchKind>('CONTAINS'),
    matchText: ['', [Validators.required, Validators.maxLength(TEXT_MAX_LENGTH)]],
    accountId: [''],
  });

  protected readonly matchKind = signal<RuleMatchKind>('CONTAINS');

  constructor() {
    this.form.controls.matchKind.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((kind) => this.matchKind.set(kind));
    effect(() => {
      const name = this.name();
      this.form.reset({
        matchKind: name.matchKind,
        matchText: name.matchText,
        accountId: name.accountId ?? '',
      });
    });
  }

  protected submit(): void {
    const value = this.form.getRawValue();
    if (value.matchText.trim() === '') {
      this.form.controls.matchText.setErrors({ required: true });
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit({
      matchKind: value.matchKind,
      matchText: value.matchText.trim(),
      accountId: value.accountId === '' ? null : value.accountId,
    });
  }
}
