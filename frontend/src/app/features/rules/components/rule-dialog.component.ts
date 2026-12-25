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
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { positiveAmount } from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { pickableCategories } from '../../categories/data/category-tree';
import { Category } from '../../categories/data/category.models';
import {
  RULE_MATCH_KINDS,
  Rule,
  RuleDraft,
  RuleFormValue,
  RuleMatchKind,
  matchKindKey,
  trimAmount,
  RULE_MOVE_PREFIX,
} from '../data/rules.models';

/** A payee's longest name, and so a rule's longest text (`ck_payee_rules_match_text_length`). */
const TEXT_MAX_LENGTH = 80;

/**
 * Add a rule, or change one (`docs/features/transaction-rules.md`, UI).
 *
 * Presentational: it checks for the person's benefit, the server checks for everyone's, and it
 * emits what they typed. A rule needs something to do — a category, a new name, or both — and the
 * form says so before the round trip rather than offering a `400`.
 */
@Component({
  selector: 'app-rule-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './rule-dialog.component.html',
  styles: `
    /* The match choice is the app's pill choice (.two-way): no box of its own around it. */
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
export class RuleDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The rule being changed, or `null` to add one. */
  readonly rule = input<Rule | null>(null);
  /** What "Create a rule from this row" fills in, for a new rule. */
  readonly draft = input<RuleDraft | null>(null);
  readonly categories = input.required<readonly Category[]>();
  readonly accounts = input<readonly Account[]>([]);
  /** #161: the investments a rule may file matching rows to as money moved. */
  readonly investments = input<readonly { id: string; name: string }[]>([]);
  protected readonly movePrefix = RULE_MOVE_PREFIX;
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<RuleFormValue>();
  readonly closed = output<void>();

  protected readonly kinds = RULE_MATCH_KINDS;
  protected readonly kindKey = matchKindKey;
  protected readonly editing = computed(() => this.rule() !== null);
  protected readonly titleKey = computed<MessageKey>(() =>
    this.editing() ? 'rules.editTitle' : 'rules.addTitle',
  );
  protected readonly choosableCategories = computed(() => pickableCategories(this.categories()));
  protected readonly openAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived || account.id === this.rule()?.accountId),
  );

  readonly form = this.fb.group({
    matchKind: this.fb.control<RuleMatchKind>('CONTAINS'),
    matchText: ['', [Validators.required, Validators.maxLength(TEXT_MAX_LENGTH)]],
    accountId: [''],
    amountMin: ['', [positiveAmount]],
    amountMax: ['', [positiveAmount]],
    categoryId: [''],
    renameTo: ['', [Validators.maxLength(TEXT_MAX_LENGTH)]],
  });

  /** Set when Save was pressed with neither a category nor a new name. */
  protected readonly nothingToDo = signal(false);

  /** The chosen match, so its pill can be drawn as chosen. */
  protected readonly matchKind = signal<RuleMatchKind>('CONTAINS');

  constructor() {
    this.form.controls.matchKind.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((kind) => this.matchKind.set(kind));
    effect(() => {
      const rule = this.rule();
      const draft = rule ? null : this.draft();
      this.form.reset({
        matchKind: rule?.matchKind ?? (draft ? 'EXACT' : 'CONTAINS'),
        matchText: rule?.matchText ?? draft?.matchText ?? '',
        accountId: rule?.accountId ?? '',
        amountMin: trimAmount(rule?.amountMin ?? null),
        amountMax: trimAmount(rule?.amountMax ?? null),
        // A rule's archived category is kept, so an edit does not drop it unasked.
        categoryId: rule?.investmentId
          ? RULE_MOVE_PREFIX + rule.investmentId
          : (rule?.categoryId ?? draft?.categoryId ?? ''),
        renameTo: rule?.renameTo ?? '',
      });
      this.nothingToDo.set(false);
    });
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    if (value.categoryId === '' && value.renameTo.trim() === '') {
      this.nothingToDo.set(true);
      return;
    }
    if (value.matchText.trim() === '') {
      this.form.controls.matchText.setErrors({ required: true });
      this.form.controls.matchText.markAsTouched();
      return;
    }
    this.nothingToDo.set(false);
    this.submitted.emit(value);
  }
}
