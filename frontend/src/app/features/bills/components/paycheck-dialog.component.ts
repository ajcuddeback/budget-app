import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { startWith } from 'rxjs';
import { ApiError } from '../../../core/api-error';
import { trimAmount } from '../../../core/money';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import {
  TransactionCandidate,
  suggestedByKey,
  suggestedRow,
} from '../../transactions/data/plan-link.models';
import { Paycheck, ReceivePaycheckRequest } from '../data/bills.models';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** How the paycheck's money is accounted for. Receiving never leaves it as a bare tick (#115). */
export type DepositChoice =
  /** Record the deposit in the source's account. */
  | { kind: 'record'; bankRowsDeclined?: boolean }
  /** Use a deposit already recorded; its own amount is the paycheck's. */
  | { kind: 'link'; transactionId: string }
  /** Use the row the bank already brought in (rule 30). */
  | { kind: 'bank'; token: string }
  /**
   * A deposit is already behind it, and only the amount is corrected. A deposit it is only
   * linked to goes back as `transactionId`, so the link stays and no money moves; one it recorded
   * is amended where it is, by the amount alone (no `recordDeposit`, which would re-record it in
   * the source's current account).
   */
  | { kind: 'keep'; transactionId?: string };

/** What the dialog hands back. */
export interface PaycheckSubmission {
  receivedAmount: string;
  deposit: DepositChoice;
}

/** The request for a submission. `requireDeposit` is always sent: a receipt records or links. */
export function receiveRequest(submission: PaycheckSubmission): ReceivePaycheckRequest {
  switch (submission.deposit.kind) {
    case 'record':
      return {
        receivedAmount: submission.receivedAmount,
        recordDeposit: true,
        requireDeposit: true,
        ...(submission.deposit.bankRowsDeclined ? { bankRowsDeclined: true } : {}),
      };
    case 'link':
      // No amount is sent: the server takes the plan figure, not the deposit's own amount.
      return { transactionId: submission.deposit.transactionId, requireDeposit: true };
    case 'bank':
      return {
        receivedAmount: submission.receivedAmount,
        bankMatchToken: submission.deposit.token,
        requireDeposit: true,
      };
    case 'keep':
      return {
        receivedAmount: submission.receivedAmount,
        ...(submission.deposit.transactionId
          ? { transactionId: submission.deposit.transactionId }
          : {}),
        requireDeposit: true,
      };
  }
}

/**
 * Mark a paycheck received with what really arrived (ADR-0044).
 *
 * Receiving means money arrived, so it **records the deposit in the source's account** or **uses a
 * deposit already recorded** (#115). There is no third choice of ticking it with nothing behind it.
 * The amount opens filled in with the plan figure (for an hourly wage, the low end), and is the
 * thing to correct when recording. A deposit that is used is linked with no amount sent, and the
 * paycheck then counts the plan figure (a follow-up: it should count the deposit's).
 *
 * A paycheck whose deposit is a transaction this receipt did not record keeps it, and only the
 * amount can change. With no account on the source, the choice is the deposit already recorded.
 *
 * The deposits are asked for as it opens. When the server points at one (a charge rule, or the
 * payer's name), *Use a deposit already recorded* opens chosen with that row, so one confirm links
 * it; the person can still switch to recording one.
 */
@Component({
  selector: 'app-paycheck-dialog',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
    DateOnlyPipe,
    MoneyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './paycheck-dialog.component.html',
})
export class PaycheckDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The income source's name, for the title. */
  readonly name = input.required<string>();
  readonly paycheck = input.required<Paycheck>();
  /** The source's account, into which the deposit would be recorded; null when it has none. */
  readonly accountName = input<string | null>(null);
  /** The source's account id, for finding the bank's row; null when it has none. */
  readonly accountId = input<string | null>(null);
  /** Whether that account is linked to the bank. */
  readonly accountLinked = input(false);
  /** Money in near the pay date that nothing owns, from the page, nearest first. */
  readonly deposits = input<readonly TransactionCandidate[]>([]);
  readonly depositsLoading = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The amount, as typed: a string from the keystroke to the database (ADR-0006). */
  readonly submitted = output<PaycheckSubmission>();
  /** The dialog opened, or "Use a deposit already recorded" was chosen: the page reads them. */
  readonly depositsWanted = output<void>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    receivedAmount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    mode: ['record' as 'record' | 'link'],
    transactionId: [''],
  });
  private readonly mode = toSignal(
    this.form.controls.mode.valueChanges.pipe(startWith(this.form.controls.mode.value)),
    { initialValue: 'record' as 'record' | 'link' },
  );

  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly typed = signal('');
  protected readonly bankLegs = computed(() => {
    const id = this.accountId();
    const name = this.accountName();
    if (!id || name === null || this.linking() || this.paycheck().received) {
      return [];
    }
    return legsOf(
      leg(
        { id, name, bank: this.accountLinked() || null },
        'in',
        this.typed(),
        this.paycheck().payDate,
      ),
    );
  });

  /** A deposit that is only linked is not this dialog's to move. */
  protected readonly linkedOnly = computed(() => {
    const paycheck = this.paycheck();
    return (
      paycheck.received && paycheck.transactionId !== null && paycheck.recordedTransaction !== true
    );
  });
  /** Received with the deposit this receipt recorded: re-stating it amends that one (ADR-0045). */
  private readonly recordedHere = computed(() => {
    const paycheck = this.paycheck();
    return paycheck.received && paycheck.recordedTransaction === true;
  });
  /** Record a new deposit: never beside one it already has. */
  protected readonly canRecord = computed(
    () => this.accountName() !== null && !this.linkedOnly() && !this.recordedHere(),
  );
  /** No other deposit is offered beside one already behind it: the server would refuse it. */
  protected readonly canLink = computed(() => !this.linkedOnly() && !this.recordedHere());
  /** What happens to the deposit it already has, when only the amount is corrected. */
  protected readonly keepsNoteKey = computed<MessageKey | null>(() =>
    this.linkedOnly()
      ? 'bills.income.keepsLinkedNote'
      : this.recordedHere()
        ? 'bills.income.keepsRecordedNote'
        : null,
  );
  protected readonly linking = computed(() => this.canLink() && this.mode() === 'link');

  /** Asked once a paycheck; a new paycheck asks again. */
  private askedFor = '';
  private readonly selectedDeposit = toSignal(this.form.controls.transactionId.valueChanges, {
    initialValue: '',
  });
  /** Why the deposit list opened on its row, while that row is still the one chosen. */
  protected readonly suggestionKey = computed(() => {
    const row = suggestedRow(this.deposits());
    return row && this.linking() && this.selectedDeposit() === row.id
      ? suggestedByKey(row.suggestedBy)
      : null;
  });
  /** The deposits are still being read and could be the answer: Received waits for them. */
  protected readonly waitingForDeposits = computed(() => this.canLink() && this.depositsLoading());

  /**
   * No account to record into and no deposit to link: Received would have nothing to do. The deposit
   * has to be recorded first, so the button waits and the way there is shown (#115).
   */
  protected readonly noWayToReceive = computed(
    () =>
      !this.canRecord() &&
      this.canLink() &&
      !this.depositsLoading() &&
      this.deposits().length === 0,
  );

  constructor() {
    this.form.controls.receivedAmount.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((amount) => this.typed.set(amount));

    effect(() => {
      const paycheck = this.paycheck();
      this.typed.set(trimAmount(paycheck.receivedAmount ?? paycheck.plannedAmount));
      this.form.reset({
        receivedAmount: trimAmount(paycheck.receivedAmount ?? paycheck.plannedAmount),
        mode: this.canRecord() ? 'record' : 'link',
        transactionId: '',
      });
    });

    effect(() => {
      // A used deposit brings its own amount, so the typed one is not asked for (or checked).
      const amount = this.form.controls.receivedAmount;
      if (this.linking()) {
        amount.disable({ emitEvent: false });
      } else {
        amount.enable({ emitEvent: false });
      }
    });

    effect(() => {
      // A paycheck not yet received reads its deposits on opening, to offer the one that is it.
      const paycheck = this.paycheck();
      const wanted = this.linking() || (this.canLink() && !paycheck.received);
      const key = `${paycheck.incomeSourceId}|${paycheck.payDate}`;
      if (wanted && this.askedFor !== key) {
        this.askedFor = key;
        this.depositsWanted.emit();
      }
    });

    effect(() => {
      const row = suggestedRow(this.deposits());
      // Anything the person has done in the dialog, the amount typed too, is their choice.
      if (
        row &&
        this.canLink() &&
        !this.paycheck().received &&
        untracked(() => this.form.pristine)
      ) {
        this.form.patchValue({ mode: 'link', transactionId: row.id });
      }
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking() || this.waitingForDeposits()) {
      return;
    }
    if (this.linking()) {
      const transactionId = this.form.controls.transactionId.value;
      if (transactionId === '') {
        this.form.controls.transactionId.markAsTouched();
        return;
      }
      this.submitted.emit({
        receivedAmount: '',
        deposit: { kind: 'link', transactionId },
      });
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const receivedAmount = this.form.controls.receivedAmount.value.trim();
    const [token] = this.bankTokens();
    this.submitted.emit({
      receivedAmount,
      // A deposit already behind it keeps it (0.9.2 review): one only linked goes back by id, and
      // one this receipt recorded is amended in its own account by the amount alone. Recording
      // it again would move a past deposit to the source's current account.
      deposit: this.linkedOnly()
        ? { kind: 'keep', transactionId: this.paycheck().transactionId ?? undefined }
        : this.recordedHere()
          ? { kind: 'keep' }
          : token
            ? { kind: 'bank', token }
            : { kind: 'record', ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}) },
    });
  }
}
