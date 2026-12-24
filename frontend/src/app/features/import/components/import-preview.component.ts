import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { CardChoice, activeCardRows, likelyRows } from '../data/import-answers';
import { rowProblemKey, sameAmount } from '../data/import-data';
import { ImportAttention, ImportPreview, RuledRow, SameOne } from '../data/import.models';
import { ImportCardQuestionComponent } from './import-card-question.component';
import { ImportSameOneComponent } from './import-same-one.component';

/**
 * What a preview says will happen: the counts, the money, the rows that need a look, and the first
 * rows to be added.
 *
 * Presentational. It renders the server's figures and reports which suspected rows the person
 * ticked; it decides nothing. Three rules are visible here:
 *
 * - **No amount is parsed.** Money in, money out and both balances are the server's arithmetic,
 *   handed to the money pipe as strings (ADR-0006). The one comparison — does the bank's balance
 *   match ours — is done on the text by {@link sameAmount}, never as numbers.
 * - **Every payee and cell from the file is text, isolated.** Interpolated, never bound as HTML, and
 *   inside `<bdi>` so a right-to-left override in somebody's statement cannot reorder the words
 *   around it.
 * - **Suspected rows are excluded unless ticked** (decision 3). Each checkbox's label names the
 *   row — date, payee, amount — so a screen reader hears which one it is.
 */
@Component({
  selector: 'app-import-preview',
  imports: [
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ImportSameOneComponent,
    ImportCardQuestionComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './import-preview.component.html',
  styleUrl: './import-preview.component.css',
})
export class ImportPreviewComponent {
  readonly preview = input.required<ImportPreview>();
  /** The suspected rows the person has ticked. */
  readonly included = input.required<ReadonlySet<number>>();
  /** `name •1234`, already composed by the page. */
  readonly accountLabel = input.required<string>();

  /** #57: the answer per likely match; a row not here is Skip. */
  readonly answers = input<ReadonlyMap<number, SameOne>>(new Map());
  /** #65: the choice per card question, the server's suggestion included. */
  readonly cardChoices = input<ReadonlyMap<number, CardChoice>>(new Map());
  /** How many card questions still need an answer before the commit. */
  readonly unresolved = input(0);
  /** #97: rows the person chose to save as the file has them, with no rule applied. */
  readonly ruleSkipped = input<ReadonlySet<number>>(new Set());

  readonly toggled = output<number>();
  readonly answered = output<{ row: number; answer: SameOne }>();
  readonly cardChosen = output<{ row: number; choice: CardChoice | null }>();
  readonly includeAllRequested = output<void>();
  readonly excludeAllRequested = output<void>();
  readonly ruleToggled = output<number>();

  protected readonly rowProblemKey = rowProblemKey;

  protected readonly currency = computed(() => this.preview().account.currency);

  /** #97: what each rule will do, by row, for the review and the sample. */
  protected readonly ruled = computed(() => this.preview().rules ?? []);
  private readonly ruledByRow = computed(() => {
    const byRow = new Map<number, RuledRow>();
    for (const row of this.ruled()) {
      byRow.set(row.row, row);
    }
    return byRow;
  });

  /** The rule's category for a sample row, unless the person left the row out. */
  protected ruleCategory(row: number): string | null {
    if (this.ruleSkipped().has(row)) {
      return null;
    }
    return this.ruledByRow().get(row)?.categoryName ?? null;
  }

  protected readonly suspected = computed(() =>
    this.byKind('SUSPECTED_DUPLICATE').filter((item) => (item.likelyMatch ?? null) === null),
  );
  /** Suspected rows that name the recorded row they resemble: asked Same one / New one / Skip. */
  protected readonly likely = computed(() => likelyRows(this.preview().attention));
  /** The card questions that count: a likely match not written as a new row is not asked one. */
  protected readonly cardRows = computed(() =>
    activeCardRows(this.preview().cardPayments ?? [], this.preview().attention, this.answers()),
  );
  protected readonly duplicates = computed(() => this.byKind('DUPLICATE'));
  protected readonly unreadable = computed(() => this.byKind('UNREADABLE'));

  /** For OFX: what the bank says the balance is, and whether ours will agree after the import. */
  protected readonly bank = computed(() => {
    const preview = this.preview();
    const bankBalance = preview.statement?.bankClosingBalance ?? null;
    if (bankBalance === null || preview.balanceAfter === null) {
      return null;
    }
    return {
      bank: bankBalance,
      after: preview.balanceAfter,
      matches: sameAmount(bankBalance, preview.balanceAfter),
    };
  });

  protected answerOf(row: number): SameOne {
    return this.answers().get(row) ?? 'SKIP';
  }

  protected outgoing(amount: string | null): boolean {
    return (amount ?? '').trimStart().startsWith('-');
  }

  private byKind(kind: ImportAttention['kind']): ImportAttention[] {
    return this.preview().attention.filter((item) => item.kind === kind);
  }
}
