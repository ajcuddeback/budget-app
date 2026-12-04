import { addAmounts, compareAmounts, isAmount, sameAmount } from '../../../core/money';
import {
  CardPart,
  CardPaymentAnswerRequest,
  CardPaymentQuestion,
  CardPaymentRow,
  ImportAttention,
  OfferedCard,
  SameOne,
  SameOneAnswerRequest,
} from './import.models';

/**
 * The two per-row questions an import asks (docs/features/file-import.md, rule 13, #57 and #65),
 * as pure functions. **Nothing here computes money the server will trust**: the split's running
 * total is the person's own check that their parts add up, shown beside the field. The server
 * re-checks that the parts sum to the row exactly and writes what it computes.
 */

/** 2 to 5 cards (rule 13). */
export const MIN_SPLIT_PARTS = 2;
export const MAX_SPLIT_PARTS = 5;

/** What the person chose for a card question. `undefined` for a row means no answer yet. */
export type CardChoice =
  | { kind: 'CARD'; cardAccountId: string; pair: boolean }
  | { kind: 'SPLIT'; parts: SplitPart[] }
  | { kind: 'NOT_CARD' }
  /** On a card's own statement: yes, it is the same payment as the other account's row. */
  | { kind: 'PAIR' };

export interface SplitPart {
  cardAccountId: string;
  /** What the person typed. Validated before it is sent; never parsed to a number. */
  amount: string;
}

/** The suspected rows that name the recorded row they resemble: asked Same one / New one / Skip. */
export function likelyRows(attention: readonly ImportAttention[]): ImportAttention[] {
  return attention.filter(
    (item) => item.kind === 'SUSPECTED_DUPLICATE' && (item.likelyMatch ?? null) !== null,
  );
}

/** A row's effective answer: what was chosen, or Skip, and never Same one when it is not offered. */
export function effectiveAnswer(
  item: ImportAttention,
  answers: ReadonlyMap<number, SameOne>,
): SameOne {
  const chosen = answers.get(item.row) ?? 'SKIP';
  return chosen === 'SAME' && item.likelyMatch?.sameOffered === false ? 'SKIP' : chosen;
}

/** Every likely match is answered explicitly, so the older `INCLUDE` default can never decide one. */
export function answersFor(
  attention: readonly ImportAttention[],
  answers: ReadonlyMap<number, SameOne>,
): SameOneAnswerRequest[] {
  return likelyRows(attention).map((item) => ({
    row: item.row,
    sameOne: effectiveAnswer(item, answers),
  }));
}

/** How many likely matches will be written as new rows. */
export function newOnesCount(
  attention: readonly ImportAttention[],
  answers: ReadonlyMap<number, SameOne>,
): number {
  return likelyRows(attention).filter((item) => effectiveAnswer(item, answers) === 'NEW').length;
}

/**
 * The card questions to show: a likely match answered Same one or Skip is not written as a new row,
 * so a card question about it would count for nothing and is not asked.
 */
export function activeCardRows(
  rows: readonly CardPaymentRow[],
  attention: readonly ImportAttention[],
  answers: ReadonlyMap<number, SameOne>,
): CardPaymentRow[] {
  const likely = new Map(likelyRows(attention).map((item) => [item.row, item]));
  return rows.filter((row) => {
    const item = likely.get(row.row);
    return item === undefined || effectiveAnswer(item, answers) === 'NEW';
  });
}

/** The card the server suggested, pre-selected and never applied unseen; `undefined` if none. */
export function suggestedChoice(question: CardPaymentQuestion): CardChoice | undefined {
  if (question.side !== 'BANK' || question.suggested === null) {
    return undefined;
  }
  const card = question.cards.find((offered) => offered.accountId === question.suggested);
  return card
    ? { kind: 'CARD', cardAccountId: card.accountId, pair: card.pairWith !== null }
    : undefined;
}

/** What each row's choice is: the person's, else the server's suggestion, else none. */
export function effectiveChoices(
  rows: readonly CardPaymentRow[],
  chosen: ReadonlyMap<number, CardChoice>,
): Map<number, CardChoice> {
  const result = new Map<number, CardChoice>();
  for (const row of rows) {
    const choice = chosen.get(row.row) ?? suggestedChoice(row.cardPayment);
    if (choice) {
      result.set(row.row, choice);
    }
  }
  return result;
}

const PART_AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** A part the server would accept: a positive decimal string with at most four decimals. */
export function validPartAmount(text: string): boolean {
  const trimmed = text.trim();
  return PART_AMOUNT.test(trimmed) && compareAmounts(trimmed, '0') === 1;
}

function unsigned(amount: string): string {
  return amount.startsWith('-') ? amount.slice(1) : amount;
}

function negate(amount: string): string {
  return amount.startsWith('-') ? amount.slice(1) : `-${amount}`;
}

export interface SplitSummary {
  /** What is left to give a card, as a decimal string; negative when the parts are over. */
  remaining: string | null;
  /** Every part is a card and a valid amount, the cards differ, and the parts sum exactly. */
  exact: boolean;
}

/** The split's live check against the row's amount (its sign is the statement's, ignored here). */
export function splitSummary(rowAmount: string, parts: readonly SplitPart[]): SplitSummary {
  const whole = unsigned(rowAmount.trim());
  const counted = parts.filter((part) => validPartAmount(part.amount));
  const remaining = isAmount(whole)
    ? addAmounts([whole, ...counted.map((part) => negate(part.amount.trim()))])
    : null;
  const cards = new Set(parts.map((part) => part.cardAccountId));
  const exact =
    parts.length >= MIN_SPLIT_PARTS &&
    parts.length <= MAX_SPLIT_PARTS &&
    counted.length === parts.length &&
    !cards.has('') &&
    cards.size === parts.length &&
    remaining !== null &&
    sameAmount(remaining, '0');
  return { remaining, exact };
}

export type ChoiceProblem = 'unanswered' | 'split';

/** Why a row cannot be committed yet, or `null`. A card's own statement defaults to No. */
export function choiceProblem(
  row: CardPaymentRow,
  choice: CardChoice | undefined,
): ChoiceProblem | null {
  if (choice === undefined) {
    return row.cardPayment.side === 'BANK' ? 'unanswered' : null;
  }
  if (choice.kind === 'SPLIT') {
    return splitSummary(row.amount, choice.parts).exact ? null : 'split';
  }
  return null;
}

/** How many questions still stop the commit. */
export function unresolvedCount(
  rows: readonly CardPaymentRow[],
  choices: ReadonlyMap<number, CardChoice>,
): number {
  return rows.filter((row) => choiceProblem(row, choices.get(row.row)) !== null).length;
}

/** The wire form. A card's own statement with no answer sends nothing: it imports as today. */
export function cardPaymentsFor(
  rows: readonly CardPaymentRow[],
  choices: ReadonlyMap<number, CardChoice>,
): CardPaymentAnswerRequest[] {
  const sent: CardPaymentAnswerRequest[] = [];
  for (const row of rows) {
    const choice = choices.get(row.row);
    if (choice === undefined) {
      continue;
    }
    switch (choice.kind) {
      case 'CARD':
        sent.push(
          choice.pair
            ? { row: row.row, kind: 'PAIR', cardAccountId: choice.cardAccountId }
            : { row: row.row, kind: 'CARD', cardAccountId: choice.cardAccountId },
        );
        break;
      case 'SPLIT':
        sent.push({
          row: row.row,
          kind: 'SPLIT',
          parts: choice.parts.map((part): CardPart => ({
            cardAccountId: part.cardAccountId,
            amount: part.amount.trim(),
          })),
        });
        break;
      case 'PAIR':
        sent.push({ row: row.row, kind: 'PAIR' });
        break;
      case 'NOT_CARD':
        sent.push({ row: row.row, kind: 'NOT_CARD' });
        break;
    }
  }
  return sent;
}

/** The offered card with this id, if the question lists it. */
export function cardById(
  question: CardPaymentQuestion,
  accountId: string,
): OfferedCard | undefined {
  return question.cards.find((card) => card.accountId === accountId);
}
