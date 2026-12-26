import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { magnitude } from '../../../core/money';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import {
  CardChoice,
  MAX_SPLIT_PARTS,
  MIN_SPLIT_PARTS,
  SplitPart,
  cardById,
  splitSummary,
} from '../data/import-answers';
import { CardPaymentRow, OfferedCard } from '../data/import.models';

/**
 * One card question (#65): which card a payment in the statement was for, or that it was not a
 * card payment, or that it was split across two to five cards.
 *
 * Presentational. The server's suggestion arrives as the pre-selected `choice`; the person can
 * change it, and nothing is applied unseen. **The split's running total is for the person**: the
 * parts are typed as decimal strings and added exactly (`core/money`), the commit waits until they
 * match the row, and the server checks again and writes what it computes.
 *
 * On a card's own statement (`side: 'CARD'`) the only question is whether the incoming row is the
 * same payment as another account's outgoing one.
 */
@Component({
  selector: 'app-import-card-question',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './import-card-question.component.html',
  styleUrl: './import-choice.css',
})
export class ImportCardQuestionComponent {
  readonly row = input.required<CardPaymentRow>();
  /** `undefined` while nothing is chosen. */
  readonly choice = input<CardChoice | undefined>(undefined);
  readonly currency = input.required<string>();

  /** `null` clears the answer: on a card's own statement, No is no answer at all. */
  readonly chosen = output<CardChoice | null>();

  protected readonly minParts = MIN_SPLIT_PARTS;
  protected readonly maxParts = MAX_SPLIT_PARTS;

  protected readonly question = computed(() => this.row().cardPayment);
  protected readonly isBank = computed(() => this.question().side === 'BANK');

  /** The amount without its sign: the question says "$300.00", not "-$300.00". */
  protected readonly shown = computed(() => magnitude(this.row().amount));

  protected readonly selected = computed(() => {
    const choice = this.choice();
    switch (choice?.kind) {
      case 'CARD':
        return `card:${choice.cardAccountId}`;
      case 'SPLIT':
        return 'split';
      case 'NOT_CARD':
        return 'not';
      default:
        return '';
    }
  });

  protected readonly canSplit = computed(() => this.question().cards.length >= MIN_SPLIT_PARTS);

  /** The chosen card's own matching row, when it has one: offered as "same payment?". */
  protected readonly pairing = computed(() => {
    const choice = this.choice();
    if (choice?.kind !== 'CARD') {
      return null;
    }
    const card = cardById(this.question(), choice.cardAccountId);
    return card?.pairWith ? { card, with: card.pairWith, yes: choice.pair } : null;
  });

  protected readonly parts = computed<readonly SplitPart[]>(() => {
    const choice = this.choice();
    return choice?.kind === 'SPLIT' ? choice.parts : [];
  });

  protected readonly summary = computed(() => splitSummary(this.row().amount, this.parts()));

  protected readonly canAddPart = computed(
    () =>
      this.parts().length < MAX_SPLIT_PARTS && this.parts().length < this.question().cards.length,
  );

  protected readonly sideIsYes = computed(() => this.choice()?.kind === 'PAIR');

  protected pickCard(card: OfferedCard): void {
    this.chosen.emit({ kind: 'CARD', cardAccountId: card.accountId, pair: card.pairWith !== null });
  }

  protected setPair(yes: boolean): void {
    const choice = this.choice();
    if (choice?.kind === 'CARD') {
      this.chosen.emit({ ...choice, pair: yes });
    }
  }

  protected pickSplit(): void {
    const cards = this.question().cards;
    this.chosen.emit({
      kind: 'SPLIT',
      parts: cards.slice(0, MIN_SPLIT_PARTS).map((card) => ({
        cardAccountId: card.accountId,
        amount: '',
      })),
    });
  }

  protected pickNot(): void {
    this.chosen.emit({ kind: 'NOT_CARD' });
  }

  protected setPartCard(index: number, cardAccountId: string): void {
    this.changeParts((parts) =>
      parts.map((part, at) => (at === index ? { ...part, cardAccountId } : part)),
    );
  }

  protected setPartAmount(index: number, amount: string): void {
    this.changeParts((parts) =>
      parts.map((part, at) => (at === index ? { ...part, amount } : part)),
    );
  }

  protected addPart(): void {
    const used = new Set(this.parts().map((part) => part.cardAccountId));
    const next = this.question().cards.find((card) => !used.has(card.accountId));
    if (next) {
      this.changeParts((parts) => [...parts, { cardAccountId: next.accountId, amount: '' }]);
    }
  }

  protected removePart(index: number): void {
    this.changeParts((parts) => parts.filter((_, at) => at !== index));
  }

  /** Cards another part has not taken, plus this part's own. */
  protected optionsFor(index: number): readonly OfferedCard[] {
    const taken = new Set(
      this.parts()
        .filter((_, at) => at !== index)
        .map((part) => part.cardAccountId),
    );
    return this.question().cards.filter((card) => !taken.has(card.accountId));
  }

  protected pairYes(yes: boolean): void {
    this.chosen.emit(yes ? { kind: 'PAIR' } : null);
  }

  private changeParts(change: (parts: readonly SplitPart[]) => SplitPart[]): void {
    this.chosen.emit({ kind: 'SPLIT', parts: change(this.parts()) });
  }
}
