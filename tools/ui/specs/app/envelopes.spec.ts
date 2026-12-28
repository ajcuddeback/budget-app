import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Budget's *This month* tab: `docs/features/envelopes.md`, *Redesign (A)*.
 *
 * Four of these assertions are the feature's rules rather than UI taste, and are here so a later
 * redesign cannot quietly drop them:
 *
 * - **What is LEFT is the headline** of every envelope card; what was spent sits under it.
 * - **An overspent envelope says how far over it is.** Clamping to zero would hide exactly what
 *   the person needs to know, and there is no rollover to absorb it (ADR-0031).
 * - **Logging spend asks for an amount and nothing else.** This is the 81-times-a-month action.
 * - **The log says where every row came from.** A figure typed and one taken from a transaction
 *   are different kinds of claim and must never be presented identically.
 */

const card = (page: import('@playwright/test').Page, name: string) =>
  page.getByRole('button', { name: new RegExp(`^${name}, `) });

test.describe('Budget, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test("leads with what is still free, then each envelope's left", async ({ page, ui }) => {
    await page.goto('/budget');

    await expect(page.getByRole('heading', { name: 'Budget', level: 1 })).toBeVisible();
    await expect(
      page.getByRole('heading', { name: /Still free this month|Over plan this month/ }),
    ).toBeVisible();
    const groceries = card(page, 'Groceries');
    await expect(groceries).toContainText('$116.70');
    await expect(groceries).toContainText('Spent $283.30 of $400.00');
    // Safe to total here where it is not across accounts: one household, one currency. The
    // archived "Summer trip" is deliberately not in it — a retired envelope is not part of the
    // month's plan.
    await expect(page.getByText(/left of \$700\.00/)).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Spending by category' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Bills this month' })).toBeVisible();

    await ui.shot('budget');
    expect(await ui.a11y('budget, populated')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says how far over an overspent envelope is, and offers the one fix', async ({
    page,
    ui,
  }) => {
    await page.goto('/budget');

    await expect(card(page, 'Eating Out')).toContainText('Over by $11.20');
    await expect(page.getByText('Eating Out went $11.20 over.')).toBeVisible();
    // A planning figure that moves no money says so (CLAUDE.md #13).
    await expect(
      page.getByText('Raising the plan moves no money. Still free stays the same.'),
    ).toBeVisible();

    await page.getByRole('button', { name: /^Raise to / }).click();
    await expect(page.getByText(/Eating Out's plan is now/)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Undo' })).toBeVisible();

    await ui.shot('budget-raised');
    expect(await ui.a11y('budget, after the fix')).toBe(0);
    ui.noErrors();
  });

  test('logs spend from an amount and nothing else', async ({ page, ui }) => {
    await page.goto('/budget');

    await card(page, 'Groceries').click();
    const log = page.getByRole('dialog', { name: 'Groceries' });
    await log.getByRole('button', { name: 'Log spend' }).click();

    const dialog = page.getByRole('dialog', { name: /Log spend in Groceries/ });
    // Everything but the amount says it is optional, and nothing else is required to submit.
    await expect(dialog.getByLabel('Amount')).toHaveAttribute('inputmode', 'decimal');
    await dialog.getByLabel('Amount').fill('18.40');

    await ui.shot('budget-quick-add');
    expect(await ui.a11y('quick add')).toBe(0);

    await dialog.getByRole('button', { name: 'Log it' }).click();
    await expect(dialog).toHaveCount(0);
    await expect(page.getByRole('status').filter({ hasText: 'Logged' })).toBeVisible();
    ui.noErrors();
  });

  test('the envelope and log-spend dialogs open again after Escape', async ({ page, ui }) => {
    await page.goto('/budget');

    await page.getByRole('button', { name: 'New envelope' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toHaveCount(0);

    await card(page, 'Groceries').click();
    const log = page.getByRole('dialog', { name: 'Groceries' });
    for (let round = 0; round < 2; round++) {
      await log.getByRole('button', { name: 'Log spend' }).click();
      await expect(page.getByRole('dialog', { name: /Log spend in Groceries/ })).toBeVisible();
      await page.keyboard.press('Escape');
      await expect(page.getByRole('dialog', { name: /Log spend in Groceries/ })).toHaveCount(0);
    }
    ui.noErrors();
  });

  test('says where every row of the log came from', async ({ page, ui }) => {
    await page.goto('/budget');

    await card(page, 'Groceries').click();
    const log = page.getByRole('dialog', { name: 'Groceries' });
    await expect(log.getByText('Typed')).toBeVisible();
    await expect(log.getByText('From a transaction').first()).toBeVisible();
    await expect(log.getByText('$104.75')).toBeVisible();

    await ui.shot('budget-log');
    expect(await ui.a11y('envelope log')).toBe(0);
    ui.noErrors();
  });

  test('says what deleting an envelope takes and what it keeps', async ({ page, ui }) => {
    await page.goto('/budget');

    await card(page, 'Groceries').click();
    await page
      .getByRole('dialog', { name: 'Groceries' })
      .getByRole('button', { name: 'Delete' })
      .first()
      .click();

    const dialog = page.getByRole('dialog', { name: /Delete Groceries/ });
    await expect(dialog.getByText(/Transactions stay/)).toBeVisible();

    await ui.shot('budget-delete-confirm');
    expect(await ui.a11y('envelope delete confirmation')).toBe(0);
    ui.noErrors();
  });

  test('a month with none is a fresh page', async ({ page, ui }) => {
    await page.goto('/budget');

    await page.getByRole('button', { name: 'Previous month' }).click();

    // July has no fixtures, so this is also the empty state — the one most people see first.
    await expect(page.getByRole('heading', { name: 'July is a fresh page' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add an envelope' })).toBeVisible();

    await ui.shot('budget-fresh');
    expect(await ui.a11y('budget, fresh month')).toBe(0);
    ui.noErrors();
  });

  test('renders on a phone without anything running off the side', async ({ page, ui }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/budget');

    await expect(card(page, 'Groceries')).toBeVisible();

    await ui.shot('budget-phone');
    await ui.noOverflow();
    expect(await ui.a11y('budget on a phone')).toBe(0);

    await card(page, 'Groceries').click();
    await expect(page.getByRole('dialog', { name: 'Groceries' })).toBeVisible();
    await ui.shot('budget-log-phone');
    ui.noErrors();
  });

  test('/envelopes still opens Budget', async ({ page }) => {
    await page.goto('/envelopes');
    await expect(page).toHaveURL(/\/budget/);
  });
});

/**
 * Repeating envelopes (ADR-0051), with the browser's clock at the demo instant so "this month" is
 * August, the month the fixtures describe.
 */
test.describe('Budget, envelopes that repeat every month', () => {
  test.beforeEach(async ({ page }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', today: '2026-08-20' });
  });

  test('says which repeat, and offers last month to repeat', async ({ page, ui }) => {
    await page.goto('/budget');

    await expect(card(page, 'Groceries')).toContainText('Every month');
    await expect(page.getByRole('heading', { name: 'Repeat this every month?' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Repeat Gifts every month' })).toBeVisible();
    // On this month, there is no "This month" to go back to.
    await expect(page.getByRole('button', { name: 'This month', exact: true })).toHaveCount(0);
    await expect(page.getByText('12 days to go.')).toBeVisible();

    await ui.shot('budget-repeating');
    expect(await ui.a11y('budget, repeating')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds an envelope to this month, amount first and repeating', async ({ page, ui }) => {
    await page.goto('/budget?add=this-month');

    const dialog = page.getByRole('dialog');
    await expect(
      dialog.getByRole('heading', { name: 'Add an envelope to August 2026' }),
    ).toBeVisible();
    await expect(dialog.getByLabel('Repeats every month')).toBeChecked();
    await expect(dialog.getByLabel('Month', { exact: true })).toHaveCount(0);
    await dialog.getByLabel('Amount').fill('2000');
    await dialog.getByLabel('Name').fill('Groceries');

    await ui.shot('budget-add-to-this-month');
    expect(await ui.a11y('add envelope to this month')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('asks which months an edit of a repeat reaches', async ({ page, ui }) => {
    await page.goto('/budget');
    await card(page, 'Groceries').click();
    await page
      .getByRole('dialog', { name: 'Groceries' })
      .getByRole('button', { name: 'Edit' })
      .first()
      .click();

    const dialog = page.getByRole('dialog', { name: 'Edit envelope' });
    await expect(dialog.getByLabel('This month only')).toBeChecked();
    await dialog.getByLabel('This month and later').check();

    await ui.shot('budget-edit-repeat');
    expect(await ui.a11y('edit a repeating envelope')).toBe(0);
    ui.noErrors();
  });

  test('stops a repeat from a month chosen', async ({ page, ui }) => {
    await page.goto('/budget');
    await card(page, 'Groceries').click();
    await page
      .getByRole('dialog', { name: 'Groceries' })
      .getByRole('button', { name: 'Stop repeating' })
      .click();

    const dialog = page.getByRole('dialog', { name: 'Stop repeating Groceries?' });
    await expect(dialog.getByLabel('First month without it')).toHaveValue('2026-09');

    await ui.shot('budget-stop-repeating');
    expect(await ui.a11y('stop repeating')).toBe(0);
    ui.noErrors();
  });

  test('Home leaves adding to Budget, one tap away', async ({ page, ui }) => {
    // Home's Envelopes card has no add button: its All link opens Budget, whose New envelope adds
    // one to the month on screen (redesign-a.md, owner decision 12).
    await page.goto('/home');
    const card = page.getByRole('region', { name: 'Envelopes', exact: true });
    await expect(card.getByRole('link', { name: 'Add envelope to this month' })).toHaveCount(0);
    await card.getByRole('link', { name: /^All/ }).click();
    await expect(page).toHaveURL(/\/budget/);
    await page.getByRole('button', { name: 'New envelope' }).click();

    await expect(
      page.getByRole('dialog').getByRole('heading', { name: 'Add an envelope', exact: true }),
    ).toBeVisible();
    ui.noErrors();
  });

  test('in the dark theme', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.goto('/budget');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('heading', { name: 'Repeat this every month?' })).toBeVisible();

    await ui.shot('budget-dark');
    expect(await ui.a11y('budget, dark')).toBe(0);

    await card(page, 'Groceries').click();
    await ui.shot('budget-log-dark');
    expect(await ui.a11y('envelope log, dark')).toBe(0);

    await page.keyboard.press('Escape');
    await page.getByRole('button', { name: 'Previous month' }).click();
    await ui.shot('budget-fresh-dark');
    ui.noErrors();
  });
});

test.describe('Budget, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('offers a viewer the figures and nothing that writes', async ({ page, ui }) => {
    await page.goto('/budget');

    await expect(card(page, 'Groceries')).toContainText('$116.70');
    for (const name of ['New envelope', 'Add an envelope', /^Raise to /, 'Leave it']) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
    }
    // Reading the log is not a write, so it opens; nothing in it writes.
    await card(page, 'Groceries').click();
    const log = page.getByRole('dialog', { name: 'Groceries' });
    await expect(log.getByText('$104.75')).toBeVisible();
    await expect(log.getByRole('button', { name: 'Log spend' })).toHaveCount(0);

    await ui.shot('budget-viewer');
    expect(await ui.a11y('budget as a viewer')).toBe(0);
    ui.noErrors();
  });
});
