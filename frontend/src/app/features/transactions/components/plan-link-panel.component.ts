import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { startWith } from 'rxjs';
import { ApiError } from '../../../core/api-error';
import { debtBoxTicked } from '../../../core/debt-box';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { Transaction } from '../data/transaction.models';
import {
  AttachRequest,
  BillCandidate,
  IncomeCandidate,
  PlanCandidates,
  ReceivedPaycheck,
  amountDifferenceOf,
  billCandidateOf,
  billChoiceKey,
  buildAttach,
  hasCandidates,
  incomeChoiceKey,
  nearestBillDates,
  otherBillDates,
  replaceChoiceKey,
  SuggestedBy,
  suggestedByKey,
  suggestedCandidate,
} from '../data/plan-link.models';

/**
 * "Is this a bill?" / "Which paycheck is this?" (#112).
 *
 * An inline card on the ledger, not a modal: the transaction is already saved, so this is a
 * follow-up question that can be ignored with "Not now" and never blocks recording the next one.
 * It opens on the server's `suggested` candidate and on nothing else: this component never ranks or
 * guesses, and never works out an amount. Linking marks the occurrence paid, or the paycheck
 * received, from the transaction as recorded. It writes no second transaction and moves no money.
 *
 * Presentational: inputs in, outputs out.
 */
@Component({
  selector: 'app-plan-link-panel',
  imports: [ReactiveFormsModule, TranslatePipe, MoneyPipe, DateOnlyPipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './plan-link-panel.component.html',
  styleUrl: './plan-link-panel.component.css',
})
export class PlanLinkPanelComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly i18n = inject(I18nService);

  readonly transaction = input.required<Transaction>();
  /** `null` while loading, or when the candidates could not be read. */
  readonly candidates = input<PlanCandidates | null>(null);
  readonly loading = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly attached = output<AttachRequest>();
  readonly unlinked = output<void>();
  readonly dismissed = output<void>();
  /** "Show all paychecks" (0.10.2): the owner re-reads the candidates with `wider=true`. */
  readonly widerRequested = output<void>();

  private readonly heading = viewChild<ElementRef<HTMLElement>>('heading');

  readonly form = this.fb.group({
    choice: this.fb.control(''),
    remember: this.fb.control(false),
    recordDebt: this.fb.control(false),
  });
  private readonly chosen = toSignal(
    this.form.controls.choice.valueChanges.pipe(startWith(this.form.controls.choice.value)),
    { initialValue: '' },
  );
  /** The debt-plan prompt, as the weekly check-in asks it: only for the chosen bill's debt. */
  protected readonly loggedAlready = computed(
    () => billCandidateOf(this.candidates(), this.chosen())?.existingPayment ?? null,
  );
  protected readonly debtPrompt = computed(() => {
    const bill = billCandidateOf(this.candidates(), this.chosen());
    return bill?.debtPrompt && bill.debtName ? bill.debtName : null;
  });

  protected readonly outgoing = computed(() =>
    this.transaction().amount.trimStart().startsWith('-'),
  );
  /** Whether the bills' other dates are shown (0.8.2): each bill opens on its nearest date. */
  protected readonly otherDatesShown = signal(false);
  private readonly allBills = computed<readonly BillCandidate[]>(
    () => this.candidates()?.bills ?? [],
  );
  protected readonly otherDates = computed(() => otherBillDates(this.allBills()));
  protected readonly billChoices = computed<readonly BillCandidate[]>(() => {
    if (this.otherDatesShown()) {
      return this.allBills();
    }
    const nearest = nearestBillDates(this.allBills());
    // A suggestion on another date (a charge rule's) stays in view.
    const chosen = billCandidateOf(this.candidates(), this.chosen());
    return chosen && !nearest.includes(chosen) ? [...nearest, chosen] : nearest;
  });
  protected readonly incomeChoices = computed<readonly IncomeCandidate[]>(
    () => this.candidates()?.income ?? [],
  );
  /** Paychecks already marked received that this row may stand in for (0.10.2). */
  protected readonly receivedChoices = computed<readonly ReceivedPaycheck[]>(
    () => this.candidates()?.received ?? [],
  );
  /** The received paycheck chosen, whose recorded deposit gives way to this row. */
  protected readonly chosenReplace = computed(
    () => this.receivedChoices().find((one) => replaceChoiceKey(one) === this.chosen()) ?? null,
  );
  /** "Aug 1": a paycheck's date, as short as it goes. */
  protected shortDate(iso: string): string {
    return this.i18n.formatShortDate(iso);
  }
  /** "Show all paychecks": money in, until the wider list is the one shown. */
  protected readonly canWiden = computed(() => {
    const found = this.candidates();
    return !this.outgoing() && found !== null && found.kind === 'INCOME' && !found.wider;
  });
  protected readonly asking = computed(() => hasCandidates(this.candidates()));
  protected readonly linkedBill = computed(() => this.transaction().bill ?? null);
  /** Already counted by something in the plan, so the question is "unlink?" and not "which?". */
  protected readonly linkedIncome = computed(() => this.transaction().income ?? null);
  protected readonly linked = computed(
    () =>
      this.linkedBill() !== null ||
      this.linkedIncome() !== null ||
      this.candidates()?.reason === 'ALREADY_PLANNED',
  );
  protected readonly canUnlink = computed(
    () =>
      this.linkedBill() !== null ||
      this.linkedIncome() !== null ||
      (this.linked() && !this.outgoing()),
  );
  protected readonly payee = computed(
    () => this.transaction().payeeName ?? this.transaction().accountName,
  );
  /** "Remember this for <payee>" is for a bill, and only a transaction with a payee can have a rule. */
  protected readonly canRemember = computed(
    () => this.outgoing() && this.transaction().payeeName !== null,
  );
  protected readonly titleKey = computed<MessageKey>(() =>
    this.linked()
      ? 'planLink.linkedTitle'
      : this.outgoing()
        ? 'planLink.billTitle'
        : 'planLink.incomeTitle',
  );
  protected readonly submitKey = computed<MessageKey>(() =>
    this.outgoing()
      ? 'planLink.linkBill'
      : this.chosenReplace()
        ? 'planLink.useBankDeposit'
        : 'planLink.linkIncome',
  );
  /** What the empty list says: money out as before; money in offers the wider list (0.10.2). */
  protected readonly noneKey = computed<MessageKey>(() =>
    this.outgoing() || this.candidates()?.kind !== 'INCOME'
      ? 'planLink.none'
      : this.candidates()?.wider
        ? 'planLink.noneWider'
        : 'planLink.noneIncome',
  );
  protected readonly replaceKey = replaceChoiceKey;
  protected readonly differenceOf = amountDifferenceOf;

  /** Why a received paycheck's deposit cannot be replaced, in words. */
  protected notReplaceableKey(paycheck: ReceivedPaycheck): MessageKey {
    switch (paycheck.notReplaceable) {
      case 'RECONCILED':
        return 'planLink.notReplaceable.RECONCILED';
      case 'FROM_BANK':
        return 'planLink.notReplaceable.FROM_BANK';
      case 'TRANSFER':
        return 'planLink.notReplaceable.TRANSFER';
      default:
        return 'planLink.notReplaceable.EDITED';
    }
  }
  protected readonly billKey = billChoiceKey;
  protected readonly incomeKey = incomeChoiceKey;

  /** The tag on the suggested candidate: why, when known, and the name match otherwise. */
  protected suggestionTag(by: SuggestedBy | null): MessageKey {
    return suggestedByKey(by) ?? 'planLink.suggestedName';
  }

  /** What the failure says here, where a code means something particular to linking. */
  protected readonly specificError = computed<MessageKey | null>(() => {
    switch (this.error()?.code) {
      case 'transaction-recorded-by-bill':
        return 'planLink.recordedByBill';
      case 'transaction-recorded-by-income':
        return 'planLink.recordedByIncome';
      case 'conflict':
        return 'planLink.conflict';
      default:
        return null;
    }
  });

  constructor() {
    effect(() => {
      const candidates = this.candidates();
      const choice =
        suggestedCandidate(candidates, candidates?.kind === 'INCOME' ? 'IN' : 'OUT')?.key ?? '';
      this.otherDatesShown.set(false);
      this.form.reset({ choice, remember: false, recordDebt: this.debtBoxFor(choice) });
    });
    // The debt box starts as it does everywhere a bill is marked paid (ADR-0086, debt-box.ts):
    // ticked for a bill that pays a debt, unless a payment is already logged for that date. Before
    // 0.8.2 it started unticked here, and the AutoFin loan's bank row never reached the loan.
    effect(() => {
      const choice = this.chosen();
      untracked(() => {
        if (!this.form.controls.recordDebt.dirty) {
          this.form.controls.recordDebt.setValue(this.debtBoxFor(choice));
        }
      });
    });
    // Keyboard and screen-reader users arrive at the question, not at a card they have to find.
    effect(() => {
      const target = this.heading();
      if (target && !this.loading()) {
        target.nativeElement.focus();
      }
    });
  }

  protected submit(): void {
    const candidates = this.candidates();
    if (this.busy() || !candidates) {
      return;
    }
    const { choice, remember, recordDebt } = this.form.getRawValue();
    const request = buildAttach(
      candidates,
      choice,
      this.canRemember() && remember,
      this.debtPrompt() !== null && recordDebt,
    );
    if (request) {
      this.attached.emit(request);
    }
  }

  private debtBoxFor(choice: string): boolean {
    const bill = billCandidateOf(this.candidates(), choice);
    return debtBoxTicked(!!bill?.debtPrompt, bill?.existingPayment ?? null);
  }

  /** The transaction's size, unsigned: what a link records as paid. */
  protected readonly paidSize = computed(() => this.transaction().amount.trim().replace(/^-/, ''));

  /** The chosen bill's amount, for "Remember: {payee} charges of about {amount}…". */
  protected readonly chosenBill = computed(() => billCandidateOf(this.candidates(), this.chosen()));

  protected nameOf(candidate: BillCandidate | IncomeCandidate): string {
    return 'billName' in candidate ? candidate.billName : candidate.incomeSourceName;
  }
}
