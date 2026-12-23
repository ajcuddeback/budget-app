/**
 * A balance typed as a figure and a side, never as a minus sign (#147).
 *
 * Keyboards do not reliably offer a minus: the iPhone number pad has none, and Samsung hides it
 * in a combined `.-` key. So a balance field asks for the figure, unsigned, and has an explicit
 * choice beside it for which side of zero it is on. The ledger's own sign is put back on here,
 * and nowhere else; the API still takes and sends a signed string (ADR-0006).
 *
 * **A card is asked what is owed**, as the bank shows it: owing 523.10 is stored as `-523.10`,
 * the ledger's sign for a card. Being in credit (paid more than was owed) is the other side.
 * **Any other account** is asked what it holds: in the black is positive, overdrawn negative.
 *
 * Nothing here parses an amount. The figure stays the string that was typed; only its sign moves.
 */

/** The ledger's sign of a balance: `true` when it is below zero. */
export type LedgerNegative = boolean;

/** A balance as a field shows it: the figure as typed, and which side of zero it is on. */
export interface SplitBalance {
  /** The figure without a sign, as typed or as the server sent it. */
  figure: string;
  /** The ledger's sign: below zero. On a card that means owed; on anything else, overdrawn. */
  negative: LedgerNegative;
}

const ZERO = /^0*(\.0*)?$/;

/** The side a field starts on when there is no figure yet: a card owes, an account holds. */
export function startingNegative(card: boolean): LedgerNegative {
  return card;
}

/** True when the figure is zero, or empty: no side to show and no sign to send. */
export function isZeroFigure(figure: string): boolean {
  return ZERO.test(figure.trim());
}

/**
 * The signed string to send for a figure and a side. An empty figure stays empty, a zero is never
 * given a minus, and anything that is not a figure is passed on for the validator to refuse.
 */
export function toLedger(figure: string, negative: LedgerNegative): string {
  const trimmed = figure.trim();
  if (trimmed === '' || isZeroFigure(trimmed) || !negative) {
    return trimmed;
  }
  return `-${trimmed}`;
}

/** A signed ledger string split into a figure and a side, ready for the field. */
export function fromLedger(ledger: string, card: boolean): SplitBalance {
  const trimmed = ledger.trim();
  if (trimmed.startsWith('-')) {
    const figure = trimmed.slice(1);
    return { figure, negative: isZeroFigure(figure) ? startingNegative(card) : true };
  }
  const figure = trimmed.startsWith('+') ? trimmed.slice(1) : trimmed;
  return { figure, negative: isZeroFigure(figure) ? startingNegative(card) : false };
}

/** What a keystroke left in the box, once a sign typed at the front has moved to the choice. */
export interface TypedFigure {
  figure: string;
  /** The side the typed sign chose, or `null` when none was typed. */
  negative: LedgerNegative | null;
}

/**
 * A sign typed at the front of the figure, for a keyboard that has one.
 *
 * It is read against the field's own label, which is the reading the choice beside it then shows:
 * a minus on *Balance* is overdrawn, and a minus on *Owed* is owed less than nothing, so in credit.
 * A plus is the label's own side. The sign is taken off the figure either way.
 */
export function readTypedSign(typed: string, card: boolean): TypedFigure {
  const lead = /^\s*([+-]+)/.exec(typed);
  if (!lead) {
    return { figure: typed, negative: null };
  }
  const minus = lead[1].endsWith('-');
  const figure = typed.slice(lead[0].length);
  // On a card the label says "owed", the ledger's negative side; a minus turns that round.
  return { figure, negative: card ? !minus : minus };
}

/** What a server figure says of a card: owed (or nothing owed), or in credit. */
export interface CardFigure {
  owed: boolean;
  /** The figure without its sign, for the money formatter. */
  figure: string;
}

/** A card balance from the server, as the person reads it: owed when below zero. */
export function cardFigure(ledger: string): CardFigure {
  const trimmed = ledger.trim();
  if (trimmed.startsWith('-')) {
    return { owed: true, figure: trimmed.slice(1) };
  }
  // Zero is shown as nothing owed, never as "in credit".
  return { owed: isZeroFigure(trimmed), figure: trimmed };
}

/**
 * A correction on a card, as the person reads it: a negative correction adds to what is owed. The
 * server's figure, with its sign read out in words; no arithmetic.
 */
export function cardCorrection(ledger: string): { moreOwed: boolean; figure: string } {
  const trimmed = ledger.trim();
  return trimmed.startsWith('-')
    ? { moreOwed: true, figure: trimmed.slice(1) }
    : { moreOwed: false, figure: trimmed };
}
