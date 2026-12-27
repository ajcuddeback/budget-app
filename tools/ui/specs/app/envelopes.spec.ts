import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The envelopes screen: `docs/features/envelopes.md`, UI section.
 *
 * Four of these assertions are the feature's rules rather than UI taste, and are here so a later
 * redesign cannot quietly drop them:
 *
 * - **What is LEFT is the headline.** The running total sits underneath it, not above. That
 *   ordering is the whole feature: it is the number somebody acts on while still in the shop.
 * - **An overspent envelope shows a negative figure.** Clamping to zero would hide exactly what
 *   the person needs to know, and there is no rollover to absorb it (ADR-0031).
 * - **Logging spend asks for an amount and nothing else.** This is the 81-times-a-month action.
 * - **The log says where every row came from.** A figure typed and one taken from a transaction
 *   are different kinds of claim and must never be presented identically.
 */

test.describe('envelopes, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('leads with what is left, and totals the month', async ({ page, ui }) => {
    await page.goto('/envelopes');

    await expect(page.getByRole('heading', { name: 'Envelopes', level: 1 })).toBeVisible();
    const envelopes = page.getByRole('region', { name: 'Your envelopes' });

    await expect(envelopes.getByText('Groceries').first()).toBeVisible();
    // The remaining figure, not the spend, is the big number on each row.
    await expect(envelopes.locator('.envelope-remaining').first()).toContainText('$116.70');
    await expect(envelopes.locator('.envelope-running').first()).toContainText('$283.30');
    // Safe to total here where it is not across accounts: one household, one currency. The
    // archived "Summer trip" is deliberately not in it — a retired envelope is not part of the
    // month's plan.
    await expect(envelopes.locator('.totals')).toContainText('$700.00');

    await ui.shot('envelopes-list');
    expect(await ui.a11y('envelopes, populated')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('shows an overspent envelope as negative rather than clamping it', async ({ page, ui }) => {
    await page.goto('/envelopes');

    const overspent = page.locator('.envelope').filter({ hasText: 'Eating Out' });
    await expect(overspent.locator('.envelope-remaining')).toContainText('-$11.20');
    await expect(overspent.locator('.envelope-remaining')).toContainText('over');
    // Marked, not merely coloured, so it survives greyscale and a colour-blind reader.
    await expect(overspent.locator('.meter.overspent')).toBeVisible();

    await ui.shot('envelopes-overspent');
    expect(await ui.a11y('envelopes, one overspent')).toBe(0);
    ui.noErrors();
  });

  test('logs spend from an amount and nothing else', async ({ page, ui }) => {
    await page.goto('/envelopes');

    await page
      .locator('.envelope')
      .filter({ hasText: 'Groceries' })
      .getByRole('button', { name: 'Log spend' })
      .click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('heading', { name: /Log spend in Groceries/ })).toBeVisible();
    // Everything but the amount says it is optional, and nothing else is required to submit.
    await expect(dialog.getByLabel('Amount')).toHaveAttribute('inputmode', 'decimal');

    await dialog.getByLabel('Amount').fill('18.40');

    await ui.shot('envelopes-quick-add');
    expect(await ui.a11y('quick add')).toBe(0);

    await dialog.getByRole('button', { name: 'Log it' }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(page.getByRole('status').filter({ hasText: 'Logged' })).toBeVisible();

    ui.noErrors();
  });

  test('the envelope and log-spend dialogs open again after Escape', async ({ page, ui }) => {
    await page.goto('/envelopes');
    const openers = [
      page.getByRole('button', { name: 'Add an envelope' }),
      page
        .locator('.envelope')
        .filter({ hasText: 'Groceries' })
        .getByRole('button', { name: 'Log spend' }),
    ];

    for (const opener of openers) {
      await opener.click();
      await expect(page.getByRole('dialog')).toBeVisible();
      await page.keyboard.press('Escape');
      await expect(page.getByRole('dialog')).toHaveCount(0);

      await opener.click();
      await expect(page.getByRole('dialog')).toBeVisible();
      await page.keyboard.press('Escape');
    }
    ui.noErrors();
  });

  test('says where every row of the log came from', async ({ page, ui }) => {
    await page.goto('/envelopes');

    await page
      .locator('.envelope')
      .filter({ hasText: 'Groceries' })
      .getByRole('button', { name: /Show 3 entries/ })
      .click();

    const log = page.locator('.log').first();
    await expect(log.getByText('Typed')).toBeVisible();
    await expect(log.getByText('From a transaction').first()).toBeVisible();
    await expect(log.getByText('$104.75')).toBeVisible();

    await ui.shot('envelopes-log');
    expect(await ui.a11y('envelope log')).toBe(0);
    ui.noErrors();
  });

  test('says what deleting an envelope takes and what it keeps', async ({ page, ui }) => {
    await page.goto('/envelopes');

    await page
      .locator('.envelope')
      .filter({ hasText: 'Groceries' })
      .getByRole('button', { name: 'Delete' })
      .click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByText(/Transactions stay/)).toBeVisible();

    await ui.shot('envelopes-delete-confirm');
    expect(await ui.a11y('envelope delete confirmation')).toBe(0);
    ui.noErrors();
  });

  test('moves to another month and shows its own envelopes', async ({ page, ui }) => {
    await page.goto('/envelopes');

    await page.getByRole('button', { name: 'Previous month' }).click();

    // July has no fixtures, so this is also the empty state — the one most people see first.
    await expect(page.getByText(/An amount you decide on/)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add your first envelope' })).toBeVisible();

    await ui.shot('envelopes-empty');
    expect(await ui.a11y('envelopes, empty month')).toBe(0);
    ui.noErrors();
  });

  test('renders on a phone without anything running off the side', async ({ page, ui }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/envelopes');

    await expect(page.getByText('Groceries').first()).toBeVisible();

    await ui.shot('envelopes-list-phone');
    await ui.noOverflow();
    expect(await ui.a11y('envelopes on a phone')).toBe(0);
    ui.noErrors();
  });
});

/**
 * Repeating envelopes (ADR-0051), with the browser's clock at the demo instant so "this month" is
 * August, the month the fixtures describe.
 */
test.describe('envelopes that repeat every month', () => {
  test.beforeEach(async ({ page }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', today: '2026-08-20' });
  });

  test('says which repeat, and offers last month to repeat', async ({ page, ui }) => {
    await page.goto('/envelopes');

    const groceries = page.locator('.envelope').filter({ hasText: 'Groceries' });
    await expect(groceries.getByText('Repeats every month')).toBeVisible();
    await expect(groceries.getByRole('button', { name: 'Stop repeating' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Repeat this every month?' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Repeat Gifts every month' })).toBeVisible();
    // On this month, there is no "This month" to go back to.
    await expect(page.getByRole('button', { name: 'This month', exact: true })).toHaveCount(0);

    await ui.shot('envelopes-repeating');
    expect(await ui.a11y('envelopes, repeating')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds an envelope to this month, amount first and repeating', async ({ page, ui }) => {
    await page.goto('/envelopes');
    await page.getByRole('button', { name: 'Add envelope to this month' }).click();

    const dialog = page.getByRole('dialog');
    await expect(
      dialog.getByRole('heading', { name: 'Add an envelope to August 2026' }),
    ).toBeVisible();
    await expect(dialog.getByLabel('Repeats every month')).toBeChecked();
    await expect(dialog.getByLabel('Month', { exact: true })).toHaveCount(0);
    await dialog.getByLabel('Amount').fill('2000');
    await dialog.getByLabel('Name').fill('Groceries');

    await ui.shot('envelopes-add-to-this-month');
    expect(await ui.a11y('add envelope to this month')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('asks which months an edit of a repeat reaches', async ({ page, ui }) => {
    await page.goto('/envelopes');
    await page
      .locator('.envelope')
      .filter({ hasText: 'Groceries' })
      .getByRole('button', { name: 'Edit' })
      .click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByLabel('This month only')).toBeChecked();
    await dialog.getByLabel('This month and later').check();

    await ui.shot('envelopes-edit-repeat');
    expect(await ui.a11y('edit a repeating envelope')).toBe(0);
    ui.noErrors();
  });

  test('stops a repeat from a month chosen', async ({ page, ui }) => {
    await page.goto('/envelopes');
    await page
      .locator('.envelope')
      .filter({ hasText: 'Groceries' })
      .getByRole('button', { name: 'Stop repeating' })
      .click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('heading', { name: 'Stop repeating Groceries?' })).toBeVisible();
    await expect(dialog.getByLabel('First month without it')).toHaveValue('2026-09');

    await ui.shot('envelopes-stop-repeating');
    expect(await ui.a11y('stop repeating')).toBe(0);
    ui.noErrors();
  });

  test('Home leaves the quick action to Budget, one tap away', async ({ page, ui }) => {
    // Phase 2 took "Add to this month" off Home's Envelopes card: its All link opens Budget.
    await page.goto('/home');
    const card = page.getByRole('region', { name: 'Envelopes', exact: true });
    await expect(card.getByRole('link', { name: 'Add envelope to this month' })).toHaveCount(0);
    await card.getByRole('link', { name: /^All/ }).click();
    await expect(page).toHaveURL(/\/budget/);
    await page.getByRole('button', { name: 'Add envelope to this month' }).click();

    await expect(
      page.getByRole('dialog').getByRole('heading', { name: 'Add an envelope to August 2026' }),
    ).toBeVisible();
    ui.noErrors();
  });

  test('in the dark theme', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await page.goto('/envelopes');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('heading', { name: 'Repeat this every month?' })).toBeVisible();

    await ui.shot('envelopes-repeating-dark');
    expect(await ui.a11y('envelopes, repeating, dark')).toBe(0);

    await page.getByRole('button', { name: 'Add envelope to this month' }).click();
    await ui.shot('envelopes-add-to-this-month-dark');
    expect(await ui.a11y('add envelope to this month, dark')).toBe(0);
    ui.noErrors();
  });
});

test.describe('envelopes, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('offers a viewer the figures and nothing to click', async ({ page, ui }) => {
    await page.goto('/envelopes');

    await expect(page.getByText('$116.70')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Log spend' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Add an envelope' })).toHaveCount(0);
    // Reading the log is not a write, so it stays.
    await expect(page.getByRole('button', { name: /Show 3 entries/ })).toBeVisible();

    await ui.shot('envelopes-viewer');
    expect(await ui.a11y('envelopes as a viewer')).toBe(0);
    ui.noErrors();
  });
});
