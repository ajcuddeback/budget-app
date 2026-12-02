import { Injectable, signal } from '@angular/core';

/** The four sections of the debt detail page (#59). */
export type DebtTab = 'overview' | 'payments' | 'schedule' | 'terms';

export const DEBT_TABS: readonly DebtTab[] = ['overview', 'payments', 'schedule', 'terms'];

export function isDebtTab(candidate: string | null): candidate is DebtTab {
  return candidate !== null && (DEBT_TABS as readonly string[]).includes(candidate);
}

/**
 * The tab last chosen on a debt's page, kept in memory for the app's lifetime.
 *
 * Used only when the URL carries no `tab`; the URL always wins. Nothing is persisted: it is a
 * convenience for stepping between debts, not a preference worth storing.
 */
@Injectable({ providedIn: 'root' })
export class DebtTabService {
  readonly last = signal<DebtTab | null>(null);
}
