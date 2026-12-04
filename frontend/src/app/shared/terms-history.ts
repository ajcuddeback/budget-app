import { MessageKey, MessageParams } from '../core/i18n/messages';

/**
 * One row of a bill's amount history or a debt's terms history, already in words (ADR-0056).
 *
 * `from` is *"From Jan 1, 2027"* or *"From the start"*; `changes` are only the fields that moved
 * against the row before it, *"$45.00 → $48.00"*. The page that owns the rows words them, because
 * wording needs the household's locale and currency, which the list component never sees.
 */
export interface TermsHistoryRow {
  id: string;
  from: string;
  changes: readonly string[];
  /** The first row has always applied and is never removable. */
  removable: boolean;
}

/** What the wording needs from the locale. `I18nService` satisfies it; a test passes English. */
export interface TermsWords {
  t(key: MessageKey, params?: MessageParams): string;
  /** A decimal string as money in `currency`; `''` for anything that is not an amount. */
  formatMoney(amount: string | null | undefined, currency: string): string;
  /** A calendar date, `YYYY-MM-DD`, as the locale writes it. */
  formatDate(iso: string | null | undefined): string;
  /** A month, `YYYY-MM`, as the locale writes it: "January 2027". */
  formatMonth(period: string | null | undefined): string;
  /** A rate as a statement prints it, without the percent sign. */
  formatRate(rate: string | null | undefined): string;
}

/** *"old → new"*, the one shape every changed figure is told in. */
export function arrow(words: TermsWords, from: string, to: string): string {
  return words.t('terms.change', { from, to });
}
