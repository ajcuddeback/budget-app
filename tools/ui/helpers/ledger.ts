import type { Locator, Page } from '@playwright/test';
import { expect } from '@playwright/test';

/**
 * The redesigned ledger (transactions.md, *Redesign (A)*), as a person finds things on it.
 *
 * - **It opens on the whole current month**, first day to last. Every fixture row is in August 2026,
 *   so a spec pins the browser's clock to the demo household's day before it loads the page, or the
 *   month in view is empty. {@link openLedger} does both.
 * - **A row is one button**, named by its own aria-label: "Greenfield Market, minus $92.15, Needs a
 *   category, Today". There are no per-row buttons any more.
 * - **What can be done with a row is in the detail panel**, inside the shared `app-sheet`: a side
 *   panel from 64rem, a modal bottom sheet below. A writer's panel rows are buttons whose names
 *   start with their label ("What was it?", "Put in an envelope", …).
 */

/** The demo household's day, which every ledger fixture is dated around. */
export const LEDGER_DAY = new Date('2026-08-20T12:00:00Z');

/** Pins the clock to {@link LEDGER_DAY} (unless the spec already has) and opens a ledger URL. */
export async function openLedger(
  page: Page,
  path = '/transactions',
  options: { clock?: boolean } = {},
): Promise<void> {
  if (options.clock !== false) {
    await page.clock.setFixedTime(LEDGER_DAY);
  }
  await page.goto(path);
}

/**
 * The list itself. Scoped to it, not the page: the filter form's options and the detail panel
 * carry the same payee and category names, and a page-wide assertion would pass on either while
 * the list rendered nothing.
 */
export function ledger(page: Page): Locator {
  return page.locator('.ledger');
}

/** A ledger row, by the start of what it says: `ledgerRow(page, 'Greenfield Market, minus $92.15')`. */
export function ledgerRow(page: Page, said: string | RegExp): Locator {
  const name = typeof said === 'string' ? new RegExp(`^${escapeRegExp(said)}`) : said;
  return ledger(page).getByRole('button', { name });
}

/**
 * The detail panel, whichever viewport draws it: the shared `app-sheet`'s `<dialog>`, named by the
 * payee. From 64rem it is a non-modal side panel; below, a modal sheet from the bottom. Found by
 * the sheet rather than by name, because the name is the row's payee.
 */
export function detailPanel(page: Page): Locator {
  return page.locator('app-sheet dialog');
}

/** The sheet's own close button, "Close". */
export function closeButton(panel: Locator): Locator {
  return panel.getByRole('button', { name: 'Close', exact: true });
}

/**
 * A form or confirmation: every open dialog but the detail panel's. When one opens over the panel
 * there are two `<dialog>`s on the page, and `getByRole('dialog')` would match both.
 */
export function formDialog(page: Page): Locator {
  return page.locator('dialog:not(app-sheet dialog)');
}

/** Opens a row's detail panel and waits for it. */
export async function openRow(page: Page, said: string | RegExp): Promise<Locator> {
  await ledgerRow(page, said).first().click();
  const panel = detailPanel(page);
  await expect(panel).toBeVisible();
  return panel;
}

/**
 * One of the panel's rows a writer can press, by its label ("What was it?", "Put in an envelope").
 * A row that offers picks first (*What was it?* with the payee's earlier categories) is a group of
 * buttons named by its label; its own action, **Other…**, is the last of them.
 */
export function panelRow(panel: Locator, label: string): Locator {
  return panel
    .getByRole('button', { name: new RegExp(`^${escapeRegExp(label)}`) })
    .or(panel.getByRole('group', { name: label, exact: true }).getByRole('button').last());
}

/**
 * Opens the edit dialog from a row's panel, through "Split, tags or a note", the one panel row that
 * every ordinary row has. Returns the dialog.
 */
export async function editRow(page: Page, said: string | RegExp): Promise<Locator> {
  const panel = await openRow(page, said);
  await panelRow(panel, 'Split, tags or a note').click();
  const dialog = formDialog(page);
  await expect(dialog.getByRole('heading', { name: 'Edit transaction' })).toBeVisible();
  return dialog;
}

/**
 * Opens *Add spending*: the header's primary pill. Returns the dialog.
 */
export async function openAddSpending(page: Page): Promise<Locator> {
  await page.getByRole('button', { name: 'Add spending' }).first().click();
  const dialog = formDialog(page);
  await expect(dialog.getByRole('heading', { name: 'Add spending' })).toBeVisible();
  return dialog;
}

/** The filter bar, "Narrow the list". */
export function ledgerFilters(page: Page): Locator {
  return page.getByRole('form', { name: 'Narrow the list' });
}

/**
 * Opens the filter bar's **More** (category, tag, from and to). Scoped to the filter bar: the main
 * navigation has a More of its own.
 */
export async function openMoreFilters(page: Page): Promise<void> {
  const more = ledgerFilters(page).getByText('More', { exact: true });
  const details = ledgerFilters(page).locator('details', {
    has: page.getByText('More', { exact: true }),
  });
  if ((await details.getAttribute('open')) === null) {
    await more.click();
  }
}

/** Opens Add spending's "+ Category, note, tags or split", where the rest of the fields live. */
export async function openMoreFields(dialog: Locator): Promise<void> {
  const summary = dialog.page().getByText('+ Category, note, tags or split');
  const details = dialog.locator('details', { has: summary });
  if ((await details.getAttribute('open')) === null) {
    await summary.click();
  }
}

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
